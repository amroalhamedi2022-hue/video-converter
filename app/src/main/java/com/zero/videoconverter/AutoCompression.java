package com.zero.videoconverter;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;

final class AutoCompression {
    static final class Result {
        final NativeEngine.Mode mode;
        final SmartNative.Result quality;
        final long bytes;
        Result(NativeEngine.Mode mode,SmartNative.Result quality,long bytes){this.mode=mode;this.quality=quality;this.bytes=bytes;}
        String summary(){return String.format(Locale.US,"%s · SSIM %.4f (min %.4f) · %d bytes",mode.encoder,quality.score.mean,quality.score.minimum,bytes);}
    }
    static boolean isSmartMode(NativeEngine.Mode mode){
        return mode==NativeEngine.Mode.HEVC||mode==NativeEngine.Mode.VP9||mode==NativeEngine.Mode.VP9_MKV||mode==NativeEngine.Mode.AV1||mode==NativeEngine.Mode.AUTO_MKV;
    }
    static Result convert(NativeEngine.Job job,File source,File dest,NativeEngine.Mode mode,double threshold,SmartNative.Progress progress)throws Exception{
        if(!isSmartMode(mode))throw new IllegalArgumentException("Select HEVC, VP9, AV1 or Auto MKV");
        if(source.equals(dest)||dest.exists())throw new IOException("Refusing to overwrite output");
        if(mode!=NativeEngine.Mode.AUTO_MKV){
            SmartNative.Result result=SmartNative.convert(job,source,dest,mode,threshold,progress);
            return new Result(mode,result,dest.length());
        }
        File root=new File(dest.getParentFile(),"auto-"+UUID.randomUUID());
        if(!root.mkdir())throw new IOException("Cannot create automatic compression workspace");
        File best=null;Result selected=null;ArrayList<String> failures=new ArrayList<>();
        try{
            for(NativeEngine.Mode candidate:new NativeEngine.Mode[]{NativeEngine.Mode.VP9_MKV,NativeEngine.Mode.HEVC}){
                job.check();
                File trial=new File(root,candidate.name()+".mkv");
                android.util.Log.i("VideoEngine","Auto candidate "+candidate.encoder);
                progress.update("Testing "+candidate.encoder);
                SmartNative.Result quality;
                try{
                    quality=SmartNative.convert(job,source,trial,candidate,threshold,m->progress.update(candidate.encoder+" · "+m));
                }catch(CancellationException e){throw e;}
                catch(Exception e){
                    failures.add(candidate.encoder+": "+e.getMessage());
                    trial.delete();job.check();continue;
                }
                long bytes=trial.length();
                if(selected==null||bytes<selected.bytes){
                    if(best!=null&&!best.delete())throw new IOException("Cannot clean previous candidate");
                    best=trial;selected=new Result(candidate,quality,bytes);
                }else if(!trial.delete())throw new IOException("Cannot clean rejected candidate");
            }
            job.check();
            if(selected==null||best==null||!best.isFile())throw new IllegalStateException("No verified automatic candidate. "+String.join(" | ",failures));
            if(dest.exists()||!best.renameTo(dest))throw new IOException("Cannot publish verified result");
            return selected;
        }finally{File[] files=root.listFiles();if(files!=null)for(File f:files)f.delete();root.delete();}
    }
}
