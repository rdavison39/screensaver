"""Sprint 006 BUILD_002 internal calibration gate. No production eligibility output."""
from __future__ import annotations
import argparse, csv, hashlib, html, json, os, re, sys, time
from collections import Counter
from pathlib import Path

VERSION = 'SPRINT_006_BUILD_002-calibration-1'
LABELS = {'Acceptable', 'Intentional blur with a sharp subject', 'Unacceptably blurry', 'Unsure'}
BAD = 'Unacceptably blurry'
MODEL_URL = 'https://download.pytorch.org/models/lraspp_mobilenet_v3_large-d234d4ea.pth'
IMAGE_EXT = {'.jpg', '.jpeg', '.png', '.webp'}
ID_RE = re.compile(r'(?<![A-Za-z0-9])P\d{3}(?![A-Za-z0-9])', re.I)

def sha(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for data in iter(lambda:f.read(1024*1024), b''): h.update(data)
    return h.hexdigest()

def atomic_json(path, obj):
    tmp = path.with_suffix(path.suffix+'.tmp')
    tmp.write_text(json.dumps(obj, indent=2, allow_nan=False), encoding='utf-8')
    tmp.replace(path)

def labels_from(path):
    with path.open(encoding='utf-8-sig', newline='') as f:
        rows = list(csv.DictReader(f))
    result = {}
    for row in rows:
        if row.get('cohort','').strip().lower() != 'calibration': continue
        rid = row['review_id'].strip().upper(); lab = row['owner_classification'].strip()
        if not re.fullmatch(r'P\d{3}', rid) or lab not in LABELS or rid in result:
            raise ValueError('Invalid or duplicate calibration label')
        result[rid] = lab
    expected = Counter({'Acceptable':35,'Intentional blur with a sharp subject':26,BAD:6,'Unsure':2})
    if Counter(result.values()) != expected or hashlib.sha256(json.dumps(result,sort_keys=True,ensure_ascii=True).encode()).hexdigest() != 'd63b432e1aab5569aa945f5270a79fb73bd2fdcb42621b18a7d085f199831c70':
        raise ValueError('Calibration labels differ from approved 69-image set; stop and review')
    return result

def resolve_images(root, ids, mapping=None):
    """Path inventory only: never decode non-calibration files. Reject ambiguous matches."""
    root = root.resolve(); found = {i: [] for i in ids}
    def add(rid, p):
        p = p.resolve()
        if rid in found and p.is_relative_to(root) and p.is_file() and p.suffix.lower() in IMAGE_EXT and not any(s.lower() in {'holdout','holdouts'} for s in p.relative_to(root).parts):
            if p not in found[rid]: found[rid].append(p)
    if mapping:
        with mapping.open(encoding='utf-8-sig', newline='') as f:
            for row in csv.DictReader(f):
                rid = row['review_id'].strip().upper()
                if rid in found: add(rid, root / row['preview_path'])
    else:
        for p in root.rglob('*'):
            if p.suffix.lower() not in IMAGE_EXT or not p.is_file(): continue
            # Use explicit IDs in filename, or its immediate directory for e.g. P002/preview.jpg.
            matches = set(x.upper() for x in ID_RE.findall(p.stem))
            if not matches: matches = set(x.upper() for x in ID_RE.findall(p.parent.name))
            if len(matches)==1:
                rid = next(iter(matches))
                if rid in found and not any(s.lower() in {'holdout','holdouts'} for s in p.relative_to(root).parts): add(rid,p)
    missing = [i for i,ps in found.items() if not ps]
    ambiguous = [i for i,ps in found.items() if len(ps)>1]
    if missing or ambiguous:
        raise ValueError(f'Preview mapping incomplete. Missing: {missing}; ambiguous: {ambiguous}. Use explicit calibration-only mapping CSV (review_id,preview_path). No photos opened.')
    if len({ps[0] for ps in found.values()}) != len(found): raise ValueError('Preview mapping reuses an image')
    return {i:ps[0] for i,ps in found.items()}

def scale_image(image, size):
    from PIL import Image
    w,h = image.size; factor=min(size/max(w,h),1.0)
    return image.resize((max(1,round(w*factor)),max(1,round(h*factor))),Image.Resampling.LANCZOS)

class PersonModel:
    def __init__(self, cache, allow_download=False, threads=2):
        import torch, torchvision
        from torchvision.models.segmentation import lraspp_mobilenet_v3_large, LRASPP_MobileNet_V3_Large_Weights
        torch.set_num_threads(threads)
        torch.hub.set_dir(str(cache.resolve()))
        weights = LRASPP_MobileNet_V3_Large_Weights.COCO_WITH_VOC_LABELS_V1
        if weights.url != MODEL_URL: raise RuntimeError('Model URL differs from pinned model')
        p = cache/'checkpoints'/MODEL_URL.rsplit('/',1)[-1]
        if not p.exists() and not allow_download:
            raise RuntimeError('Model not cached. Rerun launcher with -AllowModelDownload to download official model weights.')
        if p.exists() and not sha(p).startswith('d234d4ea'):
            raise RuntimeError('Cached model checksum prefix mismatch; stop')
        self.model = lraspp_mobilenet_v3_large(weights=None, weights_backbone=None, num_classes=21)
        self.model.load_state_dict(weights.get_state_dict(progress=False,check_hash=True))
        self.model.eval()
        self.transform = weights.transforms()
        self.idx = weights.meta['categories'].index('person')
        self.provenance = {'model':weights.name, 'url':weights.url,'sha256':sha(p),'torch':torch.__version__,'torchvision':torchvision.__version__}
    def predict(self,image):
        import torch
        with torch.inference_mode():
            logits = self.model(self.transform(image).unsqueeze(0))['out']
            return logits.softmax(dim=1)[0,self.idx].cpu().numpy()

def subject_features(image, prob):
    import cv2, numpy as np
    cv2.setNumThreads(1)
    base = scale_image(image,768)
    rgb = np.asarray(base.convert('RGB'))
    h,w=rgb.shape[:2]
    p=cv2.resize(prob.astype('float32'),(w,h),interpolation=cv2.INTER_LINEAR)
    mask=(p>=0.65).astype('uint8')
    count, cc, stats, centers = cv2.connectedComponentsWithStats(mask,8)
    comps=[]
    for k in range(1,count):
        x,y,cw,ch,area=map(int,stats[k]); cx,cy=centers[k]
        if area<max(250,0.008*w*h) or min(cw,ch)<20: continue
        central=1.0-0.45*min(1.0, ((cx/w-.5)**2+(cy/h-.5)**2)**.5/.7071)
        comps.append((area*central,k,(x,y,cw,ch),area))
    comps.sort(reverse=True)
    if not comps: return {'status':'uncertain','reason':'no adequately sized confident person region','regions':0}, mask
    # Score all substantial competing regions, not just the sharpest background.
    selected=[c for c in comps if c[0]>=.40*comps[0][0]]
    if len(selected)>4: return {'status':'uncertain','reason':'too many competing subjects','regions':len(selected)},mask
    selected_mask=np.isin(cc,[c[1] for c in selected]).astype('uint8')
    measurements=[]
    for _,k,box,area in selected:
        region=(cc==k).astype('uint8')
        scores=[]
        for size in (384,768):
            resized=scale_image(image,size)
            grey=np.asarray(resized.convert('L'),dtype='float32')/255
            hh,ww=grey.shape
            m=cv2.resize(region,(ww,hh),interpolation=cv2.INTER_NEAREST)
            # Erode to avoid including the sharp boundary between person and background.
            m=cv2.erode(m,np.ones((5,5),dtype='uint8'),borderType=cv2.BORDER_CONSTANT,borderValue=0).astype(bool)
            if m.sum()<120 or min(box[2]*ww/w,box[3]*hh/h)<15: break
            fine=cv2.GaussianBlur(grey,(0,0),.75)
            coarse=cv2.GaussianBlur(grey,(0,0),2.0)
            def grad(g):
                gx=cv2.Sobel(g,cv2.CV_32F,1,0,ksize=3)/8
                gy=cv2.Sobel(g,cv2.CV_32F,0,1,ksize=3)/8
                return np.hypot(gx,gy)
            g1,g2=grad(fine),grad(coarse)
            # Restrict ratios to textured interior pixels, not flat or uncertain areas.
            informative=m & (g2>=.008)
            if informative.sum()<max(60,.035*m.sum()): break
            ratio=np.clip(g1[informative]/np.maximum(g2[informative],.008),0,5)
            lap=np.abs(cv2.Laplacian(fine,cv2.CV_32F,ksize=1))
            lr=np.clip(lap[informative]/np.maximum(g1[informative],.008),0,5)
            scores.append((float(np.quantile(ratio,.75)),float(np.quantile(lr,.75)),int(informative.sum())))
        if len(scores)!=2:
            return {'status':'uncertain','reason':'subject too small or low texture at one scale','regions':len(selected)},selected_mask
        measurements.append(scores)
    # Any competing sharp subject vetoes a proposed rejection at either scale.
    result={'status':'scored','reason':'person-mask interior; diagnostic only','regions':len(selected),
            'edge384':max(s[0][0] for s in measurements),'edge768':max(s[1][0] for s in measurements),
            'lap384':max(s[0][1] for s in measurements),'lap768':max(s[1][1] for s in measurements),
            'mask_fraction':float(selected_mask.mean())}
    return result, selected_mask

# Fixed small grid. Candidate flags require low edge and curvature ratios at BOTH scales.
GRID=[(e,l) for e in (.8,1.0,1.2,1.4,1.6,1.8,2.0,2.2) for l in (.12,.18,.24,.30,.36,.42,.50,.60)]
def flags(row, rule):
    if rule is None or row.get('status')!='scored': return False
    e,l=rule
    return max(row['edge384'],row['edge768'])<=e and max(row['lap384'],row['lap768'])<=l

def choose(rows):
    candidates=[]
    for rule in GRID:
        hit=sum(flags(r,rule) and r['label']==BAD for r in rows)
        false=sum(flags(r,rule) and r['label']!=BAD for r in rows)
        if hit and not false: candidates.append((-hit,*rule))
    return tuple(min(candidates)[1:]) if candidates else None

def summarize(rows,pred):
    return {label:{'total':sum(r['label']==label for r in rows),'flagged':sum(r['label']==label and p for r,p in zip(rows,pred))} for label in sorted(LABELS)}

def calibrate(rows):
    full=choose(rows); fitted=[flags(r,full) for r in rows]
    loo=[flags(r,choose(rows[:i]+rows[i+1:])) for i,r in enumerate(rows)]
    fit,cv=summarize(rows,fitted),summarize(rows,loo)
    gate=(fit[BAD]['flagged']>=3 and cv[BAD]['flagged']>=3 and all(fit[l]['flagged']==cv[l]['flagged']==0 for l in LABELS-{BAD}))
    return {'rule':full,'fit':fit,'leave_one_out':cv,'feasibility_gate':gate,'exclusion_enabled':False},fitted,loo

def main():
    p=argparse.ArgumentParser(); p.add_argument('--source',type=Path,required=True);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--mapping',type=Path);p.add_argument('--allow-download',action='store_true');p.add_argument('--preflight',action='store_true');a=p.parse_args()
    root=a.source.resolve(); out=a.output.resolve()
    if out==root or out.is_relative_to(root): raise ValueError('Output must be separate from source workspace')
    labels=labels_from(root/'owner_review_results.csv'); images=resolve_images(root,labels,a.mapping)
    print(f'Calibration-only preview mapping: {len(images)} of 69. Holdout excluded.',flush=True)
    if a.preflight: return
    out.mkdir(parents=True,exist_ok=True); private=out/'private';private.mkdir(exist_ok=True)
    from PIL import Image,ImageOps
    import numpy as np, cv2
    model=PersonModel(out/'model_cache',a.allow_download)
    print('Model loaded on CPU, two threads; no image network calls.',flush=True)
    provenance={'version':VERSION,'source_sha256':sha(Path(__file__)),'model':model.provenance,'numpy':np.__version__,'opencv':cv2.__version__,'label_sha256':sha(root/'owner_review_results.csv')}
    checkpoint=out/'checkpoint.json'; rows={}
    if checkpoint.exists():
        saved=json.loads(checkpoint.read_text(encoding='utf-8'))
        if saved.get('provenance')==provenance: rows=saved.get('rows',{})
    results=[]; start=time.monotonic(); failures=0
    for i,(rid,label) in enumerate(sorted(labels.items()),1):
        path=images[rid]; digest=sha(path); t=time.monotonic()
        prev=rows.get(rid)
        if prev and prev.get('preview_sha256')==digest and prev.get('status')!='error':
            row=prev
        else:
            row={'review_id':rid,'label':label,'preview_sha256':digest}
            try:
                with Image.open(path) as im: img=scale_image(ImageOps.exif_transpose(im).convert('RGB'),768)
                probability=model.predict(img)
                features,mask=subject_features(img,probability);row.update(features)
                # Local diagnostic illustration only; no image bytes in exported CSV/report.
                base=np.asarray(img).copy(); overlay=base.copy(); overlay[mask.astype(bool)]=(0,200,100)
                viz=Image.fromarray((.72*base+.28*overlay).astype('uint8'))
                viz.thumbnail((480,480));viz.save(private/f'{rid}.jpg',quality=87)
            except Exception as exc:
                row.update(status='error',reason=type(exc).__name__)
            row['seconds']=round(time.monotonic()-t,3);rows[rid]=row
            atomic_json(checkpoint,{'provenance':provenance,'rows':rows})
        if row['status']=='error': failures+=1
        results.append(row); print(f'{i:02}/69 {rid}: {row["status"]}',flush=True)
    metrics,fit,loo=calibrate(results)
    metrics.update(provenance=provenance,processed=len(results),failures=failures,subject_scored=sum(r['status']=='scored' for r in results),wall_seconds=round(time.monotonic()-start,2))
    if failures: metrics['feasibility_gate']=False
    atomic_json(out/'calibration_metrics.json',metrics)
    fields=['review_id','label','status','reason','regions','edge384','edge768','lap384','lap768','mask_fraction','seconds','fitted_flag','loo_flag']
    with (out/'calibration_scores.csv').open('w',encoding='utf-8-sig',newline='') as f:
        writer=csv.DictWriter(f,fieldnames=fields,extrasaction='ignore');writer.writeheader()
        for r,ff,ll in zip(results,fit,loo):writer.writerow(dict(r,fitted_flag=ff,loo_flag=ll))
    cards=[]
    for r,ff,ll in zip(results,fit,loo):
        rid=r['review_id']; img=f'<img src="private/{rid}.jpg">' if (private/f'{rid}.jpg').exists() else ''
        cards.append(f'<article>{img}<b>{rid} — {html.escape(r["label"])}</b><p>{html.escape(r["status"])}; fitted={ff}; LOO={ll}</p><small>{html.escape(r["reason"])}</small></article>')
    (out/'calibration_review.html').write_text('<!doctype html><meta charset="utf-8"><title>Local calibration only</title><style>body{font:16px system-ui;background:#171b22;color:#eee;margin:24px}main{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:18px}article{background:#262d36;padding:12px}img{display:block;width:100%;height:230px;object-fit:contain;margin-bottom:8px}</style><h1>BUILD_002 calibration masks</h1><p>Green: selected person regions, not proof of focus. No exclusions enabled.</p><main>'+''.join(cards)+'</main>',encoding='utf-8')
    print('\n===== BUILD_002 CALIBRATION RESULTS =====')
    print(json.dumps(metrics,indent=2));print('Holdout never decoded. All photos remain eligible. No production index generated.')
    print('Calibration feasibility gate: '+('PASS (independent validation still required)' if metrics['feasibility_gate'] else 'NOT MET'))
    if failures: return 2
    return 0

if __name__=='__main__':
    try: sys.exit(main())
    except Exception as e:
        print(f'BLOCKED: {type(e).__name__}: {e}',file=sys.stderr);sys.exit(1)
