"""Run an honest, repeatable host benchmark against HandBrakeCLI.
Same source, output container and video codec; report measured quality/size/time.
Requires ffmpeg, ffprobe, HandBrakeCLI. No claim of equal RF across encoders.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
import time
from engine.convert import convert
from engine.smart import compare, smart_convert

def measure(fn):
    start=time.monotonic()
    report=fn()
    return report,round(time.monotonic()-start,3)

def summarize(source,output,seconds,details):
    result=compare(source,output,"ssim")
    return {"bytes":output.stat().st_size,"saving_percent":round(100*(1-output.stat().st_size/source.stat().st_size),2),
            "seconds_including_engine_validation":seconds,"quality":result,"details":details}

def bench(source,codec,threshold):
    source=Path(source).resolve()
    if codec not in ("h264","hevc"):raise ValueError("Benchmark supports H.264/HEVC")
    with tempfile.TemporaryDirectory(prefix="vc-bench-") as directory:
        root=Path(directory)
        results={}
        encoder,rf=("x264",22) if codec=="h264" else ("x265",23)
        output=root/"handbrake.mkv"
        args=["HandBrakeCLI","-i",str(source),"-o",str(output),"-f","av_mkv","-e",encoder,"-q",str(rf),
              "--encoder-preset","medium","--crop-mode","none","--vfr","--all-audio","-E","av_aac","-B","192","--no-comb-detect","--no-deinterlace","--no-decomb"]
        _,seconds=measure(lambda:subprocess.run(args,check=True,capture_output=True,text=True))
        results["handbrake"]=summarize(source,output,seconds,{"rf":rf,"encoder":encoder})
        output=root/"reference.mkv"
        report,seconds=measure(lambda:convert(source,output,codec,"balanced"))
        results["reference"]=summarize(source,output,seconds,report)
        output=root/"smart.mkv"
        try:
            report,seconds=measure(lambda:smart_convert(source,output,codec,threshold=threshold,count=3,seconds=2))
            results["smart"]=summarize(source,output,seconds,report)
        except ValueError as e:
            results["smart"]={"rejected":str(e)}
        return {"source":source.name,"source_bytes":source.stat().st_size,"codec":codec,"results":results,
                "limitations":"Host synthetic or user-supplied SDR source; SSIM measures video only. HandBrake and our engine include different verification overhead; results are not matched-quality Pareto curves or phone benchmarks."}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("source");p.add_argument("--codec",choices=["h264","hevc"],default="h264");p.add_argument("--threshold",type=float,default=.98)
    p.add_argument("--output",required=True)
    a=p.parse_args()
    report=bench(a.source,a.codec,a.threshold)
    Path(a.output).write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))
if __name__=="__main__":main()
