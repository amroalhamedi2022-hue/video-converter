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

## Quality search milestone
Bounded independent candidate sweep inspired by per-title encoding. Lossless FFV1 source samples, same encoder options for trial and final, minimum across sample means, choose by sample bytes, full-file decode and metric gate, no-overwrite publication. No claim of globally optimal CRF or cross-codec equal RF. Full mean can mask local bad frames; minimum frame score is reported but not gated. VMAF opt-in only; no automatic substitution. Metric alignment based on normalized timestamps and exact frame counts; VFR/rotation/HDR require further validation. Desktop only until JNI integration.

## Android native integration
Dependency https://central.sonatype.com/artifact/dev.ffmpegkit-maintained/ffmpeg-kit-full/8.1.7 ; source https://github.com/ffmpegkit-maintained/ffmpeg ; corresponding source https://github.com/ffmpegkit-maintained/ffmpeg/blob/main/docs/CORRESPONDING-SOURCE.md . LGPL full avoids automatic selection of GPL x264/x265; actual encoder availability and ELF alignment must be tested. Kvazaar QP and VP9 CRF are different controls, no equal-quality claims. Internal cache staging doubles disk use, no persistent queue; save to SAF may leave incomplete destination on provider failure. No network permission; native demuxer/protocol allowlist is defense in depth, not a sandbox. Instrumentation test compiles in CI; must run on physical device/emulator. No release until license compliance verified.

Native runtime run 48507409435 failed at FFmpegKitConfig initialization: missing com.arthenica.smartexception.java.Exceptions. Added explicit smart-exception-java 0.2.1 dependency. Android smart path now experiments with three quality levels, up to three two-second lossless samples, same-mode full encode, exact frame counts and 2.5ms normalized timestamp check, complete SSIM mean gate and strict size reduction. Reports minimum frame SSIM; does not gate minimum or compare audio perceptual quality. No claims of operation until instrumentation passes. Full frame timestamp JSON can consume significant memory on long media; bounded streaming comparison and storage budget are future gates. No VMAF on Android yet.
