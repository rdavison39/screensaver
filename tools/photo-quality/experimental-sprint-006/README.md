# SPRINT_006_BUILD_002 — internal calibration gate 1

BUILD_001 is accepted for development progression, not installed. This package contains the first executable part of BUILD_002, not a completed quality index or release. No Codex is required. The existing rejected six and 69 owner-labelled calibration previews are the only intended image inputs. The 45 holdout images remain sealed.

## Run on Windows

Extract this ZIP in Downloads. In your existing VS Code PowerShell terminal run the following, which explicitly permits dependency downloads and official model weights:

```powershell
Clear-Host
& "$env:USERPROFILE\Downloads\SPRINT_006_BUILD_002\Run-Calibrate.ps1" -InstallDependencies -AllowModelDownload
```

Python 3.10–3.13 x64 is required. The launcher first verifies the approved label counts and maps all 69 review IDs to local preview paths, before installing anything. The CPU environment is private to `Downloads\ScreenSaver\Sprint_006\BUILD_002-calibration\.venv`. Dependencies may use substantial disk and RAM (PyTorch CPU packages can be hundreds of MB); no global install, administrator rights or GPU needed. Network access is limited by the utility design to package/model downloads; image scoring itself is local, with no Immich requests. Two Torch CPU threads and one OpenCV thread are used. Rerun without install flags after a completed setup; use `-AllowModelDownload` if the model has not yet been cached. The private workspace contains local photo overlays; do not sync or share them. No background process or scheduled task is created.

The prior preview filename convention is not available in the uploaded reports. Automatic mapping looks for exact pseudonymous IDs such as P002 in a preview filename or immediate directory. If missing or ambiguous, it stops **before decoding images**. Do not rename or move original previews. An explicit `calibration_mapping.csv` in the output directory may map `review_id,preview_path` relative to Investigation_002. Only map verified calibration previews, never holdout files. The runner rejects duplicate and outside-root mappings. Return the preflight report if mapping fails.

## Outputs

- `Downloads\SPRINT_006_BUILD_002_CALIBRATION_REPORT.txt`: complete diagnostic output, also copied to clipboard.
- `BUILD_002-calibration\calibration_scores.csv`: scores, reasons, fitted and leave-one-out diagnostic flags. Safe to share for review; no photos or Immich IDs.
- `BUILD_002-calibration\calibration_metrics.json`: model/source hashes, runtime versions, confusion matrices and feasibility gate.
- `BUILD_002-calibration\calibration_review.html`: local-only green person-mask overlays, not proof of focus.
- `checkpoint.json`: resume cache tied to source code, model, labels and input hash; errors are retried. Do not treat this as a production quality index.

## Method and limits

Official TorchVision LR-ASPP MobileNetV3 segmentation, COCO/VOC person class. The pretrained model is loaded on CPU. Its weights are obtained only with explicit download permission; official hash prefix checked, full hash recorded. Segmentation is not intended-subject recognition. Small, low-confidence, texture-poor or competing regions can be uncertain. Masks are eroded before measuring two-scale interior edge/curvature ratios, reducing influence of background boundaries. Sharp evidence in a substantial competing region prevents an experimental flag. Low texture is not itself blur. A fixed small threshold grid is evaluated on labelled calibration, and leave-one-out checks repeat threshold selection without the test row. The internal feasibility gate requires at least 3 of 6 rejected photos flagged in both fit and leave-one-out, with zero protected or unsure flags in both. This is NOT a release accuracy guarantee. Small samples, proxy labels, selection bias and model subject errors limit conclusions. The entire tool is observation-only even if the gate passes. No index signing, transfer, Android integration, bulk analysis, or automatic exclusion yet. Independent validation requires separate review and a frozen configuration; don't open holdout for tuning.

Official reference: https://docs.pytorch.org/vision/stable/models/generated/torchvision.models.segmentation.lraspp_mobilenet_v3_large.html

## Verification

See `LOCAL_TEST_RESULTS.txt` for tests run in the authoring environment. Real model weights, Windows launcher execution, actual image accuracy, Windows performance and production integration are not verified here. The model might miss distant sports subjects or intentionally blurred people; the tool can report that failure rather than silently enable exclusion.

## FIX01 launcher correction
This replacement package fixes the Windows PowerShell native argument quoting in both Python checks. The classifier and tests are unchanged. Extract over the prior package and rerun the same launcher. No need to delete any existing workspace.
