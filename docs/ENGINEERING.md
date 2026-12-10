# Engineering ledger
HandBrake references:
- https://handbrake.fr/docs/en/latest/workflow/adjust-quality.html
- https://handbrake.fr/docs/en/latest/technical/video-cq-vs-abr.html
- https://handbrake.fr/docs/en/latest/technical/video-presets-tunes.html
Use independent implementation; no copying upstream source until licensing reviewed.
CRF targets are provisional, not equivalent across codecs. Encoder presets change time/efficiency, not a guaranteed quality level. Never describe smaller lossy files as mathematically identical.

Android baseline uses Media3's native media pipeline, not desktop FFmpeg. Hardware support varies by device and container; do not advertise universal support. Initial UI has one job, no background persistence; cancelling when Activity is destroyed is deliberate. Output is app-private until exported by document picker. No internet permission.
Reference engine runs on host, rejects known unsupported HDR/high-bit-depth inputs for re-encoding, does not yet preserve every track or validate perceptual similarity. Never distribute system GPL FFmpeg as part of the app without compliance review.
Acceptance gates: CI compile; real tablet export; compare same test assets to HandBrake at matched codec and quality; VMAF/SSIM; source/output decode; rotation, VFR, HDR, multitrack; 4GB; Android foreground mediaProcessing timeouts and 16KB native pages; power/thermal and 120Hz UI. No signed build until verified.
