"""Check packaged native ABI, ELF segment alignment and archive layout.
Run against an existing APK; no signing keys are accessed.
"""
import argparse, hashlib, json, struct, sys, zipfile
from pathlib import Path

def loads(data):
    if len(data)<64 or data[:4]!=b"\x7fELF" or data[4]!=2 or data[5]!=1:
        raise ValueError("Expected little-endian ELF64")
    offset=struct.unpack_from("<Q",data,32)[0]
    entry_size,count=struct.unpack_from("<HH",data,54)
    if entry_size<56 or count==0 or offset+entry_size*count>len(data):
        raise ValueError("Invalid ELF program header table")
    entries=[]
    for i in range(count):
        kind,flags,off,va,pa,filesz,memsz,align=struct.unpack_from("<IIQQQQQQ",data,offset+i*entry_size)
        if kind==1:
            entries.append({"alignment":align,"congruent_16k":off%16384==va%16384})
    if not entries:raise ValueError("No LOAD segments")
    return entries

def audit(path, expected_abis=('arm64-v8a','x86_64')):
    abis=set();libraries=[];errors=[]
    with zipfile.ZipFile(path) as archive,open(path,"rb") as raw:
        for info in archive.infolist():
            parts=info.filename.split("/")
            if len(parts)!=3 or parts[0]!="lib" or not parts[2].endswith(".so"):continue
            abis.add(parts[1])
            try:
                segments=loads(archive.read(info))
                raw.seek(info.header_offset)
                header=raw.read(30)
                if len(header)!=30 or header[:4]!=b"PK\x03\x04":raise ValueError("Invalid local ZIP header")
                name_len,extra_len=struct.unpack_from("<HH",header,26)
                start=info.header_offset+30+name_len+extra_len
                uncompressed=info.compress_type==zipfile.ZIP_STORED
                ok=all(s["alignment"]>=16384 and s["congruent_16k"] for s in segments) and (not uncompressed or start%16384==0)
                libraries.append({"path":info.filename,"bytes":info.file_size,"load_segments":segments,"uncompressed":uncompressed,"zip_offset":start,"compatible":ok})
                if not ok:errors.append(info.filename+": 16 KiB alignment failure")
            except ValueError as e:errors.append(info.filename+": "+str(e))
        for unexpected in abis-set(expected_abis):errors.append("Unexpected ABI "+unexpected)
        for abi in expected_abis:
            if abi not in abis:errors.append("Missing ABI "+abi)
            for lib in ("libavcodec.so","libavformat.so","libavutil.so"):
                if "lib/"+abi+"/"+lib not in archive.namelist():errors.append("Missing "+abi+"/"+lib)
    digest=hashlib.sha256()
    with open(path,"rb") as file:
        for block in iter(lambda:file.read(1024*1024),b""):digest.update(block)
    return {"apk":str(path),"bytes":Path(path).stat().st_size,"sha256":digest.hexdigest(),"abis":sorted(abis),"libraries":libraries,"errors":errors}

def main():
    p=argparse.ArgumentParser();p.add_argument("apk");p.add_argument("--report",required=True);p.add_argument("--abi",action="append",choices=["arm64-v8a","x86_64"]);a=p.parse_args()
    report=audit(a.apk,tuple(a.abi or ["arm64-v8a","x86_64"]));Path(a.report).write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps({k:v for k,v in report.items() if k!="libraries"},indent=2))
    return 1 if report["errors"] else 0
if __name__=="__main__":sys.exit(main())
