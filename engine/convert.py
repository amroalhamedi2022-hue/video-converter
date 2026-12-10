"""Independent reference conversion engine; requires system ffmpeg/ffprobe."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile

PRESETS = {
    "h264": ("libx264", (18, 22, 26), "medium"),
    "hevc": ("libx265", (19, 23, 27), "medium"),
    "av1": ("libsvtav1", (24, 30, 36), "8"),
    "vp9": ("libvpx-vp9", (21, 30, 36), None),
}
QUALITY = {"high": 0, "balanced": 1, "small": 2}
VIDEO = {"mp4": {"h264", "hevc", "av1"}, "mkv": set(PRESETS), "webm": {"av1", "vp9"}, "mov": {"h264", "hevc"}}
AUDIO = {"m4a": "aac", "mp3": "libmp3lame", "flac": "flac", "wav": "pcm_s16le", "opus": "libopus", "ogg": "libvorbis"}

def probe(path):
    raw = subprocess.check_output(["ffprobe", "-v", "error", "-show_format", "-show_streams", "-of", "json", str(Path(path).resolve())])
    return json.loads(raw)

def command(source, output, codec="hevc", quality="balanced", audio_only=False, copy=False, crf=None):
    source, output = Path(source).resolve(), Path(output).resolve()
    ext = output.suffix.lower().lstrip(".")
    if source == output:
        raise ValueError("Source and output must differ")
    args = ["ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error", "-xerror", "-n", "-i", str(source)]
    if crf is not None and (audio_only or copy or not isinstance(crf, int) or not 0 <= crf <= 51):
        raise ValueError("Explicit CRF requires video re-encoding and a value in 0..51")
    if audio_only:
        if ext not in AUDIO:
            raise ValueError("Unsupported audio container")
        args += ["-map", "0:a:0", "-vn", "-sn", "-dn", "-c:a", "copy" if copy else AUDIO[ext]]
        if not copy and ext in {"m4a", "mp3", "opus", "ogg"}:
            args += ["-b:a", "192k" if ext != "opus" else "128k"]
    elif copy:
        if ext not in VIDEO:
            raise ValueError("Unsupported video container")
        args += ["-map", "0", "-c", "copy"]
    else:
        if codec not in VIDEO.get(ext, set()) or quality not in QUALITY:
            raise ValueError("Unsupported container/codec/quality combination")
        encoder, crfs, preset = PRESETS[codec]
        args += ["-map", "0:V:0", "-map", "0:a?", "-c:v", encoder, "-crf", str(crfs[QUALITY[quality]] if crf is None else crf), "-fps_mode:v", "passthrough"]
        if preset is not None:
            args += ["-preset", preset]
        if codec == "vp9":
            args += ["-b:v", "0", "-cpu-used", "3"]
        if ext == "webm":
            args += ["-c:a", "libopus", "-b:a", "128k"]
        else:
            args += ["-c:a", "aac", "-b:a", "192k"]
        # This early reference path intentionally maps video/audio only.
        # HDR and high-bit-depth preservation requires explicit validation before production use.
        if ext in {"mp4", "mov"} and codec == "hevc":
            args += ["-tag:v", "hvc1"]
    if ext in {"mp4", "mov", "m4a"}:
        args += ["-movflags", "+faststart"]
    return args + [str(output)]

def convert(source, output, codec="hevc", quality="balanced", audio_only=False, copy=False, smaller_only=False, crf=None):
    source, output = Path(source).resolve(), Path(output).resolve()
    if source == output or output.exists():
        raise FileExistsError("Refusing to overwrite source or existing output")
    if not source.is_file():
        raise FileNotFoundError(source)
    before = probe(source)
    if not audio_only and not copy:
        video = next((s for s in before["streams"] if s.get("codec_type") == "video" and not s.get("disposition", {}).get("attached_pic")), None)
        if not video:
            raise ValueError("No video stream")
        if video.get("color_transfer") in {"smpte2084", "arib-std-b67"} or video.get("pix_fmt", "") not in {"yuv420p", "yuvj420p", "nv12"}:
            raise ValueError("Reference encoder supports SDR 8-bit 4:2:0 only; use stream copy or wait for HDR validation")
        if any(s.get("codec_type") not in {"video", "audio"} for s in before["streams"]):
            raise ValueError("Subtitle/data preservation not implemented for re-encoding; use stream copy")
        if sum(s.get("codec_type") == "video" for s in before["streams"]) != 1:
            raise ValueError("Multiple video tracks not supported by reference encoder")
    with tempfile.TemporaryDirectory(prefix=".video-converter-", dir=output.parent) as temp:
        intermediate = Path(temp) / output.name
        subprocess.run(command(source, intermediate, codec, quality, audio_only, copy, crf), check=True)
        after = probe(intermediate)
        if not any(s.get("codec_type") == ("audio" if audio_only else "video") for s in after["streams"]):
            raise RuntimeError("Missing required output track")
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", str(intermediate), "-map", "0:v?", "-map", "0:a?", "-fps_mode:v", "passthrough", "-enc_time_base:v", "demux", "-f", "null", "-"], check=True)
        if smaller_only and intermediate.stat().st_size >= source.stat().st_size:
            raise ValueError("Output not smaller; source retained")
        # Atomic no-overwrite publication on filesystems supporting hard links.
        os.link(intermediate, output)
    return {"input_bytes": source.stat().st_size, "output_bytes": output.stat().st_size,
            "saving_percent": round(100 * (1 - output.stat().st_size / source.stat().st_size), 2)}

def main():
    p = argparse.ArgumentParser()
    p.add_argument("source")
    p.add_argument("output")
    p.add_argument("--codec", choices=PRESETS, default="hevc")
    p.add_argument("--quality", choices=QUALITY, default="balanced")
    p.add_argument("--audio-only", action="store_true")
    p.add_argument("--copy", action="store_true")
    p.add_argument("--smaller-only", action="store_true")
    a = p.parse_args()
    print(json.dumps(convert(a.source, a.output, a.codec, a.quality, a.audio_only, a.copy, a.smaller_only)))

if __name__ == "__main__":
    main()
