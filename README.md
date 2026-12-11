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

## Experimental smart compression (desktop reference)
`python3 -m engine.smart input.mp4 output.mkv --codec hevc --metric ssim --threshold 0.98`
The engine samples multiple positions, chooses a measured candidate, verifies the complete result, and refuses publication if it is larger or below the selected mean threshold. VMAF is opt-in and requires an FFmpeg build with libvmaf. SSIM is not a proof of visual or mathematical equivalence. Currently restricted to progressive SDR 8-bit 4:2:0 single-video inputs.

## Android native software route (experimental)
Pinned FFmpegKit maintained 8.1.7 LGPL full variant. More formats screen stages local input, invokes native FFmpeg/FFprobe using structured arguments, validates and fully decodes output, supports cancel and exports through SAF. Candidate formats: MP4/MKV/WebM; MP3/M4A/FLAC/WAV/Opus/Ogg. No claims of runtime support until device tests. Hardware Media3 screen retained. Smart SSIM/VMAF search remains host-only. No signed distribution until dependency/notice/source/relink compliance review and device verification.

Android experimental Smart compression checkbox for HEVC/VP9: sample-based candidate selection, full-file mean SSIM >= 0.98, strictly smaller result or reject. Not yet runtime-verified. VMAF remains desktop-only.

Experimental sequential batch UI: multiple local files, a common preset, optional Smart SSIM, output folder via SAF, unique output names, failure isolation and queue cancellation. Activity-bound, no persistence or background execution yet.

Experimental Auto MKV compares successful full-file quality-gated HEVC and VP9 encodes at the same requested mean SSIM threshold; chooses the smallest verified candidate (not a global optimum). Software only, can take substantially longer. Smart path has provisional 4K/120,000-frame budget. No automatic hardware/software routing yet.

Queue persistence update: SAF permissions and queue state persisted, explicit resume after interruption, foreground media-processing service while leaving screen. Interrupted publishing is flagged rather than automatically duplicated. Experimental new formats ALAC/AIFF/AC3/WMA/AVI/MOV/TS copy; test outcomes pending. Do not claim crash fixed until the new native run passes.

HandBrake benchmark: `python3 -m scripts.benchmark input.mkv --codec h264 --output report.json` (requires HandBrakeCLI and FFmpeg). Reports actual bytes, SSIM and elapsed time; not a matched-quality or mobile performance comparison.

Unified single/batch ConversionRouter: system H.264/HEVC MP4 modes, automatic fast MP4 checks hardware HEVC capability, tries supported system codecs, then software HEVC MP4. Strict requested codec and dimensions checked for system outputs, full decode and optional smaller-only gate. Bitrate presets are provisional, not quality equivalence. Real-device validation pending.

HEVC software encoder is now routed to a separate single-use Android process because repeat Kvazaar commands triggered a native mutex abort. Binder death returns a conversion error instead of crashing the main process. Verification pending.

Verified checkpoint: 17 host + 27 Android tests passed at da34d1e. Added experimental media tools (trim, merge two compatible files, rotate left/right, mute via stream copy, PNG frame) and AV1 MKV software conversion; new runtime verification pending. Trim/join re-encode and drop stale chapter timing. Editing screen is not the final design.

Stable checkpoint c20a21c: Verify 48724921539 and Android runtime 48724921508 passed (17 host, 34 Android). New MKV software compression preserves audio/subtitles/attachments via stream copy and checks track properties, language, forced flags and chapter timing; AV1 Smart is opt-in. Auto MKV remains HEVC/VP9, with same audio stream copy for both. HDR-tagged 10-bit MKV remux verification is added; HDR re-encoding remains explicitly rejected. New tests pending.

Verified checkpoint 80af63e: 17 host + 39 Android tests passed. Added target file size mode (decimal MB, VP9 MKV, audio/subtitle stream copy, up to three bitrate attempts, strict output size ceiling or failure) in single and batch UI. Smart quality presets now mean SSIM .99/.98/.95; Balanced retains previous .98 default. Target mode does not promise perceptual quality or exact output size. New tests pending.

Verified checkpoint b95f5b8: 17 host + 43 Android tests passed. Added an opt-in AV1 10-bit path for explicitly tagged SDR/PQ/HLG 4:2:0 inputs with no detected stream/frame side data; validates color tags, dimensions and frame timing. This is not full HDR10+/Dolby Vision support, and synthetic tags do not prove display fidelity. New categorized home routes into the verified common conversion engine, replaces redundant unverified old direct screen. Media info reads local seekable descriptors without copying the whole file. Runtime gates pending.

Verified checkpoint 4e533a8: 17 host + 48 Android tests passed. Added UTF-8 SRT insertion via MKV stream copy and text-subtitle extraction, shared storage staging reserve and SHA-256 read-back verification for single, tools and queue outputs. Android emulator gate now API 33. New tests pending. Some providers may not support read-back; results are not reported saved in that case.

Added automatic light/dark theme, app vector icon, context-sensitive conversion settings, and APK ABI/16 KiB alignment audit within the existing CI build. See docs/RELEASE.md for release gates. Not a final release or physical-device verification.

Android 13 runtime 48735094748 passed all 51 instrumentation tests; 17 host tests passed. Verify 48735094921 failed on API 27 theme attribute in minSdk 26 resources; corrected with version-qualified styles. Frame timing now uses FFprobe compact file output, bounded primitive array and fail-closed validation, rather than full frame JSON. Existing SSIM and timing tolerances unchanged. New verification pending. Added discard-result confirmation and less redundant queue text updates.

Run 48739767795 passed build, Lint and 16 KiB static checks; universal debug APK 74,019,213 bytes. Runtime 48739767839 failed 34/56 cases after introducing FFprobe -o, so restored known JSON invocation and switched only Java parser to JsonReader with actual 120k bound. Exact cause of subsequent probe failures unconfirmed. Added opt-in ARM64-only build (-ParmOnly=true) and audited size comparison. Not signed release.
