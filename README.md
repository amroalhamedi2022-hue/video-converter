# Video Converter
Offline-first Android media conversion project. HandBrake-inspired constant quality and presets, independently implemented.

## Current milestone
- Desktop/reference FFmpeg CLI: H.264, HEVC, AV1, VP9, audio extraction, stream copy, safe temporary output, full decode validation.
- Android hardware export scaffold: local MP4 AVC/HEVC and AAC M4A; not yet device-tested.
- No claim of visually lossless compression. CRF is codec-specific; hardware bitrate is not CRF.

Run `python3 engine/convert.py input.mp4 output.mkv --codec hevc --quality balanced`.
Run `python3 -m unittest discover -s tests -v` with ffmpeg and ffprobe on PATH.
Android: JDK 17, SDK 35, Gradle 8.9; `gradle :app:assembleDebug`. Debug artifact is CI-only, not a release.

## Next gates
Native FFmpeg integration and licensing review, HDR/color and all-track preservation, sample-based quality search, persistent queue and foreground media-processing service, device benchmarking, signed release.
No source files from HandBrake copied. See docs/ENGINEERING.md.
