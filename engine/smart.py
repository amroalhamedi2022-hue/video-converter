"""Bounded quality search, independent of HandBrake source. Host FFmpeg reference only."""
import argparse
from fractions import Fraction
import json
import math
import os
from pathlib import Path
import re
import subprocess
import tempfile
from .convert import PRESETS, VIDEO, command, convert, probe

CANDIDATES = {
    "h264": (18, 22, 26, 30),
    "hevc": (19, 23, 27, 31),
    "av1": (24, 30, 36, 42),
    "vp9": (21, 28, 35, 42),
}

def run(args, cwd=None):
    return subprocess.run(args, cwd=cwd, check=True, capture_output=True, text=True)

def sample_windows(duration, count=3, seconds=4):
    if not math.isfinite(duration) or duration <= 0 or count not in range(1, 6) or not 0 < seconds <= 10:
        raise ValueError("Invalid sample budget")
    length = min(seconds, duration)
    if duration <= length:
        return [(0.0, duration)]
    if count == 1:
        return [((duration-length)/2, length)]
    return [(i*(duration-length)/(count-1), length) for i in range(count)]

def video_info(path):
    info = probe(path)
    streams = info["streams"]
    videos = [s for s in streams if s.get("codec_type") == "video"]
    if len(videos) != 1 or any(s.get("codec_type") not in {"video","audio"} for s in streams):
        raise ValueError("Smart mode currently requires a single video track and optional audio")
    v = videos[0]
    if v.get("pix_fmt") != "yuv420p" or v.get("color_transfer") in {"smpte2084","arib-std-b67"} or v.get("field_order") not in {"progressive", "unknown", None}:
        raise ValueError("Smart mode currently supports progressive SDR 8-bit 4:2:0")
    if v.get("disposition", {}).get("attached_pic") or any("rotation" in s for s in v.get("side_data_list", [])) or v.get("tags", {}).get("rotate"):
        raise ValueError("Rotated media or attached images require a separate validated path")
    duration = float(v.get("duration") or info["format"]["duration"])
    fps = Fraction(v["avg_frame_rate"])
    if fps <= 0:
        raise ValueError("Invalid frame rate")
    return v, duration

def frame_times(path):
    result = run(["ffprobe","-v","error","-select_streams","v:0","-show_frames",
                  "-show_entries","frame=best_effort_timestamp_time","-of","json",str(Path(path).resolve())])
    values = [float(f["best_effort_timestamp_time"]) for f in json.loads(result.stdout)["frames"]]
    if not values or not all(math.isfinite(v) for v in values):
        raise ValueError("Missing frame timestamps")
    return [v-values[0] for v in values]

def compare(reference, distorted, metric="ssim"):
    reference, distorted = Path(reference).resolve(), Path(distorted).resolve()
    rv, _ = video_info(reference)
    dv, _ = video_info(distorted)
    if (rv["width"],rv["height"]) != (dv["width"],dv["height"]):
        raise ValueError("Dimensions differ")
    ref_times, out_times = frame_times(reference), frame_times(distorted)
    expected = len(ref_times)
    if len(out_times) != expected:
        raise ValueError("Frame count mismatch")
    if any(abs(a-b) > .0025 for a,b in zip(ref_times,out_times)):
        raise ValueError("Frame timing mismatch beyond 2.5 ms")
    # Different container timebases round timestamps slightly differently.
    # After independently validating frame timing, pair by decoded frame index.
    if metric not in {"ssim","vmaf"}:
        raise ValueError("Unknown quality metric")
    with tempfile.TemporaryDirectory(prefix="quality-") as work:
        common = "[0:v:0]settb=1/1000,setpts=N*40[a];[1:v:0]settb=1/1000,setpts=N*40[b];[a][b]"
        filter_name = "ssim=stats_file=frames.log:shortest=1:repeatlast=0" if metric == "ssim" else "libvmaf=log_fmt=json:log_path=frames.json:shortest=1:repeatlast=0"
        run(["ffmpeg","-nostdin","-v","error","-xerror","-i",str(distorted),"-i",str(reference),
             "-filter_complex",common+filter_name+"[v]","-map","[v]","-an","-fps_mode","passthrough","-enc_time_base:v","filter","-f","null","-"], cwd=work)
        if metric == "ssim":
            values = [float(x) for x in re.findall(r"All:([0-9.]+)", (Path(work)/"frames.log").read_text())]
        else:
            values = [float(f["metrics"]["vmaf"]) for f in json.loads((Path(work)/"frames.json").read_text())["frames"]]
        if len(values) != expected or not all(math.isfinite(v) for v in values):
            raise ValueError(f"Quality metric coverage: {len(values)} of {expected} frames")
        return {"mean": sum(values)/len(values), "minimum":min(values), "frames":expected}

def choose_candidate(results, threshold):
    eligible = [x for x in results if x["worst_sample_mean"] >= threshold]
    if not eligible:
        raise ValueError("No sampled candidate reaches the requested threshold")
    return min(eligible, key=lambda x:(x["sample_bytes"],-x["worst_sample_mean"]))

def smart_convert(source, output, codec="hevc", metric="ssim", threshold=None, count=3, seconds=4, candidates=None):
    source, output = Path(source).resolve(), Path(output).resolve()
    if source == output or output.exists():
        raise FileExistsError("Refusing to overwrite source or output")
    if codec not in VIDEO.get(output.suffix.lower().lstrip("."),set()):
        raise ValueError("Incompatible codec/container")
    if metric not in {"ssim","vmaf"}:
        raise ValueError("Unsupported metric")
    limit = 1 if metric == "ssim" else 100
    threshold = (0.98 if metric == "ssim" else 95) if threshold is None else threshold
    if not 0 < threshold <= limit:
        raise ValueError("Invalid metric threshold")
    candidates = tuple(CANDIDATES[codec] if candidates is None else candidates)
    if not candidates or len(candidates) > 6 or any(not isinstance(v,int) or not 0 <= v <= 51 for v in candidates):
        raise ValueError("Invalid candidate budget")
    _, duration = video_info(source)
    windows = sample_windows(duration,count,seconds)
    with tempfile.TemporaryDirectory(prefix=".smart-",dir=output.parent) as work:
        root = Path(work)
        refs = []
        for i,(start,length) in enumerate(windows):
            ref = root/f"ref-{i}.mkv"
            run(["ffmpeg","-nostdin","-v","error","-xerror","-ss",str(start),"-i",str(source),
                 "-t",str(length),"-map","0:V:0","-an","-sn","-dn","-c:v","ffv1","-fps_mode","passthrough",str(ref)])
            refs.append(ref)
        results = []
        for crf in candidates:
            scores, total = [], 0
            for i,ref in enumerate(refs):
                trial = root/f"trial-{crf}-{i}{output.suffix}"
                run(command(ref,trial,codec,crf=crf))
                scores.append(compare(ref,trial,metric)["mean"])
                total += trial.stat().st_size
                trial.unlink()
            results.append({"crf":crf,"worst_sample_mean":min(scores),"sample_bytes":total})
        choose_candidate(results,threshold)
        # Retry other passing candidates if the full video differs from samples.
        ranked = sorted((x for x in results if x["worst_sample_mean"] >= threshold),key=lambda x:x["sample_bytes"])
        failures = []
        for candidate in ranked:
            trial = root/f"final-{candidate['crf']}{output.suffix}"
            report = convert(source,trial,codec,crf=candidate["crf"])
            full = compare(source,trial,metric)
            if full["mean"] < threshold or report["output_bytes"] >= report["input_bytes"]:
                failures.append({"crf":candidate["crf"],"quality":full["mean"],"bytes":report["output_bytes"]})
                trial.unlink()
                continue
            os.link(trial,output)
            return {**report,"codec":codec,"metric":metric,"threshold":threshold,"crf":candidate["crf"],
                    "sample_candidates":results,"full_quality":full,"rejected_full_candidates":failures}
        raise ValueError("No tested candidate is smaller and passes full-video mean quality; source retained")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("source");p.add_argument("output")
    p.add_argument("--codec",choices=CANDIDATES,default="hevc")
    p.add_argument("--metric",choices=["ssim","vmaf"],default="ssim")
    p.add_argument("--threshold",type=float)
    p.add_argument("--samples",type=int,default=3)
    p.add_argument("--sample-seconds",type=float,default=4)
    a=p.parse_args()
    print(json.dumps(smart_convert(a.source,a.output,a.codec,a.metric,a.threshold,a.samples,a.sample_seconds),indent=2))

if __name__ == "__main__":
    main()
