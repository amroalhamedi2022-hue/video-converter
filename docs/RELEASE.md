# Release gate
No final release has been authorized or produced by this document.

- Verified host tests and Android API 33 runtime tests on the same commit.
- Native APK audit: both arm64-v8a and x86_64, FFmpeg shared libraries, 16 KiB ELF LOAD and ZIP alignment. See https://developer.android.com/guide/practices/page-sizes.
- Real ARM64 device install, conversions, thermal/battery and memory measurements, long media, >4 GiB, provider failure, background interruption and visual QA.
- Review all bundled dependencies, notices, exact corresponding source and relinking requirements before distribution.
- Keep release signing material outside Git. Use an owner-approved existing key or explicitly approved new key; never substitute debug signing.
- Build release only after gates pass: gradle :app:assembleRelease. Align unsigned APK before signing; verify using Android SDK apksigner verify --verbose --print-certs. See https://developer.android.com/tools/apksigner.
- Verify package id, version code, certificate fingerprint, APK SHA-256, install/update behavior. Publish a signed APK only after acceptance.
- No public release or signature continuity claim without verified signing access.
