import csv, tempfile, unittest
from pathlib import Path
import numpy as np
from PIL import Image, ImageFilter
from quality_probe import resolve_images, subject_features, calibrate, BAD, flags, choose

class Tests(unittest.TestCase):
    def test_mapping_ignores_holdout_and_ambiguity(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t); (p/'P001.jpg').touch(); (p/'P002.jpg').touch()
            self.assertEqual(list(resolve_images(p,{'P001': 'Acceptable'})),['P001'])
            (p/'P001-copy.jpg').touch()
            with self.assertRaises(ValueError): resolve_images(p,{'P001':'Acceptable'})
    def test_explicit_mapping_no_outside_file(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t);root=p/'root';root.mkdir();(p/'P001.jpg').touch()
            m=p/'map.csv';m.write_text('review_id,preview_path\nP001,../P001.jpg\n')
            with self.assertRaises(ValueError): resolve_images(root,{'P001':'Acceptable'},m)
    def test_no_subject_abstains(self):
        im=Image.new('RGB',(768,768),'gray')
        row,_=subject_features(im,np.zeros((100,100),np.float32))
        self.assertEqual(row['status'],'uncertain'); self.assertFalse(flags(row,(10,10)))
    def test_blurred_subject_vs_sharp_background(self):
        y,x=np.indices((768,768)); rng=np.random.default_rng(19)
        # Random high contrast fine detail, preserved background outside subject mask.
        arr=(rng.integers(0,2,(768,768))*180+40).astype('uint8')
        image=Image.fromarray(arr).convert('RGB');mask=np.zeros((768,768),np.float32);mask[150:618,150:618]=.99
        soft=image.filter(ImageFilter.GaussianBlur(2.5)); a=np.array(image);a[150:618,150:618]=np.array(soft)[150:618,150:618]
        s,_=subject_features(image,mask); b,_=subject_features(Image.fromarray(a),mask)
        self.assertEqual(s['status'],'scored'); self.assertEqual(b['status'],'scored')
        self.assertGreater(s['edge768'],b['edge768']);self.assertGreater(s['lap768'],b['lap768'])
    def test_low_texture_is_uncertain(self):
        row,_=subject_features(Image.new('RGB',(768,768),'gray'),np.ones((100,100),np.float32))
        self.assertEqual(row['status'],'uncertain')
    def test_calibration_no_flags_for_protected_or_unknown(self):
        def r(l,e,k,status='scored'):return dict(label=l,status=status,edge384=e,edge768=e,lap384=k,lap768=k)
        rows=[r(BAD,.7,.1) for _ in range(6)]+[r('Acceptable',2.4,.7),r('Intentional blur with a sharp subject',2.5,.7),r('Unsure',.1,.1,'uncertain')]
        met,fit,loo=calibrate(rows); self.assertTrue(met['feasibility_gate']);self.assertFalse(met['exclusion_enabled']);self.assertEqual(sum(fit),6)
        rows.append(r('Acceptable',.7,.1));met,_,_=calibrate(rows);self.assertFalse(met['feasibility_gate'])
    def test_loo_rejects_single_positive(self):
        r=dict(label=BAD,status='scored',edge384=.7,edge768=.7,lap384=.1,lap768=.1)
        met,_,_=calibrate([r]); self.assertFalse(met['feasibility_gate'])
if __name__=='__main__':unittest.main()
