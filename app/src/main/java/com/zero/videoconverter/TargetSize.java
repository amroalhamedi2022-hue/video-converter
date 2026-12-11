package com.zero.videoconverter;

import java.io.*;
import java.util.*;
import org.json.*;

final class TargetSize {
    static final long MIN_BYTES=32768;
    static long parseMB(String text){
        try{
            java.math.BigDecimal bytes=new java.math.BigDecimal(text.trim()).multiply(java.math.BigDecimal.valueOf(1000000));
            long result=bytes.longValueExact();
            if(result<MIN_BYTES||result>1000000000000L)throw new IllegalArgumentException();
            return result;
        }catch(RuntimeException e){throw new IllegalArgumentException("Enter a target between 0.032768 and 1000000 MB");}
    }
    static double threshold(int quality){
        if(quality<0||quality>2)throw new IllegalArgumentException("Invalid quality");
        return new double[]{.99,.98,.95}[quality];
    }
    static long initialRate(long budget,long fixed,double duration){
        if(!Double.isFinite(duration)||duration<=0||budget<MIN_BYTES||fixed<0||fixed>=budget)throw new IllegalArgumentException("Insufficient target size");
        double rate=(budget-fixed)*.90*8/duration;
        if(rate<16000)throw new IllegalArgumentException("Target leaves too little space for video");
        return (long)Math.min(100000000,rate);
    }
    static long nextRate(long rate,long actual,long target,long fixed){
        if(actual<=target||fixed>=target||actual<=fixed)throw new IllegalArgumentException("Invalid retry estimate");
        return Math.min(rate-1,(long)(rate*.88*(target-fixed)/(double)(actual-fixed)));
    }
    static String convert(NativeEngine.Job job,File source,File dest,long target,boolean smaller,SmartNative.Progress progress)throws Exception{
        if(target<MIN_BYTES||source.getCanonicalFile().equals(dest.getCanonicalFile())||dest.exists())throw new IOException("Unsafe target size request");
        JSONObject info=job.probe(source);NativeEngine.validateInput(info,NativeEngine.Mode.VP9_MKV);
        JSONObject v=SmartNative.video(info);
        JSONObject tags=v.optJSONObject("tags");if(tags!=null&&tags.has("rotate"))throw new IllegalArgumentException("Rotated media requires another mode");
        JSONArray side=v.optJSONArray("side_data_list");
        if(side!=null)for(int i=0;i<side.length();i++)if(side.getJSONObject(i).has("rotation"))throw new IllegalArgumentException("Rotated media requires another mode");
        double duration=v.optDouble("duration",Double.NaN);
        if(!Double.isFinite(duration))duration=info.getJSONObject("format").optDouble("duration",Double.NaN);
        long budget=smaller?Math.min(target,source.length()-1):target;
        File work=new File(dest.getParentFile(),"target-"+UUID.randomUUID());
        if(!work.mkdir())throw new IOException("Cannot create target workspace");
        try{
            long fixed=4096;
            if(NativeEngine.trackCount(info,"audio")>0||NativeEngine.trackCount(info,"subtitle")>0){
                File other=new File(work,"nonvideo.mkv");
                job.execute(new String[]{"-nostdin","-v","error","-xerror","-n","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-i",source.getAbsolutePath(),
                    "-map","0:a?","-map","0:s?","-map","0:t?","-map_chapters","0","-c","copy",other.getAbsolutePath()});
                fixed=Math.addExact(fixed,other.length());if(!other.delete())throw new IOException("Cannot clean estimate");
            }else if(NativeEngine.trackCount(info,"attachment")>0)throw new IllegalArgumentException("Target mode cannot estimate attachment-only overhead");
            long rate=initialRate(budget,fixed,duration);
            for(int i=0;i<3;i++){
                job.check();progress.update("Target size · attempt "+(i+1)+"/3");
                File trial=new File(work,"trial.mkv");
                ArrayList<String> args=new ArrayList<>(Arrays.asList(NativeEngine.arguments(source,trial,NativeEngine.Mode.VP9_MKV,1,info)));
                int crf=args.indexOf("-crf");if(crf<0)throw new IllegalStateException("Missing VP9 rate control");
                args.remove(crf);args.remove(crf);
                int bitrate=args.indexOf("-b:v");if(bitrate<0)throw new IllegalStateException("Missing bitrate");
                args.set(bitrate+1,Long.toString(rate));
                job.execute(args.toArray(new String[0]));
                if(trial.length()<=budget&&trial.length()>0){
                    job.verifyOutput(source,trial,NativeEngine.Mode.VP9_MKV,info,smaller);
                    JSONObject out=SmartNative.video(job.probe(trial));
                    if(!"vp9".equals(out.optString("codec_name"))||out.getInt("width")!=v.getInt("width")||out.getInt("height")!=v.getInt("height"))
                        throw new IOException("Unexpected output format");
                    job.check();
                    if(dest.exists()||!trial.renameTo(dest))throw new IOException("Cannot publish verified result");
                    return String.format(Locale.US,"Target %.3f MB · output %.3f MB · VP9",target/1000000.0,dest.length()/1000000.0);
                }
                long actual=trial.length();
                if(!trial.delete())throw new IOException("Cannot clean rejected result");
                rate=nextRate(rate,actual,budget,fixed);if(rate<16000)break;
            }
            throw new IOException("No tested bitrate met the size limit; try a larger target");
        }finally{File[] children=work.listFiles();if(children!=null)for(File child:children)child.delete();work.delete();}
    }
}
