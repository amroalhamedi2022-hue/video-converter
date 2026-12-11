package com.zero.videoconverter;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

final class SmartNative {
    private static final Pattern SCORE=Pattern.compile("All:([0-9.]+)");
    interface Progress { void update(String text); }
    static final class Score {
        final double mean,minimum;
        final int frames;
        Score(double mean,double minimum,int frames){this.mean=mean;this.minimum=minimum;this.frames=frames;}
    }
    static double[] times(NativeEngine.Job job,File file) throws Exception {
        JSONArray frames=new JSONObject(job.probeRaw(file,"-select_streams","v:0","-show_frames","-show_entries","frame=best_effort_timestamp_time")).getJSONArray("frames");
        if(frames.length()==0)throw new IllegalArgumentException("No decoded frames");
        double[] t=new double[frames.length()];
        double start=frames.getJSONObject(0).getDouble("best_effort_timestamp_time");
        for(int i=0;i<t.length;i++){
            t[i]=frames.getJSONObject(i).getDouble("best_effort_timestamp_time")-start;
            if(!Double.isFinite(t[i])||(i>0&&t[i]<=t[i-1]))throw new IllegalArgumentException("Unsupported frame timestamps");
        }
        return t;
    }
    static JSONObject video(JSONObject info) throws JSONException {
        JSONArray a=info.getJSONArray("streams");
        for(int i=0;i<a.length();i++)if("video".equals(a.getJSONObject(i).optString("codec_type")))return a.getJSONObject(i);
        throw new IllegalArgumentException("No video");
    }
    static Score compare(NativeEngine.Job job,File reference,File output,File stats)throws Exception{
        JSONObject a=video(job.probe(reference)),b=video(job.probe(output));
        if(a.getInt("width")!=b.getInt("width")||a.getInt("height")!=b.getInt("height"))throw new IllegalArgumentException("Dimensions changed");
        double[] x=times(job,reference),y=times(job,output);
        if(x.length!=y.length)throw new IllegalArgumentException("Frame count differs");
        for(int i=0;i<x.length;i++)if(Math.abs(x[i]-y[i])>.0025)throw new IllegalArgumentException("Frame timing differs");
        String path=stats.getAbsolutePath();
        if(!path.matches("[A-Za-z0-9_./-]+"))throw new IllegalArgumentException("Unsupported private stats path");
        String filter="[0:v:0]settb=1/1000,setpts=N*40[a];[1:v:0]settb=1/1000,setpts=N*40[b];[a][b]ssim=stats_file="+path+":shortest=1:repeatlast=0[v]";
        try{
            job.execute(new String[]{"-nostdin","-v","error","-xerror","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-threads","2","-i",output.getAbsolutePath(),
                "-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-threads","2","-i",reference.getAbsolutePath(),"-filter_complex_threads","2","-filter_complex",filter,
                "-map","[v]","-an","-fps_mode","passthrough","-enc_time_base:v","1:1000","-f","null","-"});
            int count=0;double total=0,min=1;
            try(BufferedReader reader=new BufferedReader(new FileReader(stats))){
                String line;while((line=reader.readLine())!=null){
                    job.check();Matcher m=SCORE.matcher(line);if(!m.find())throw new IOException("Missing frame SSIM");
                    double score=Double.parseDouble(m.group(1));if(!Double.isFinite(score)||score<0||score>1)throw new IOException("Invalid SSIM");
                    count++;total+=score;min=Math.min(min,score);
                }
            }
            if(count!=x.length)throw new IOException("Incomplete metric coverage: "+count+"/"+x.length);
            return new Score(total/count,min,count);
        }finally{stats.delete();}
    }
    static final class Result{
        final int quality;final Score score;
        Result(int q,Score s){quality=q;score=s;}
    }
    static Result convert(NativeEngine.Job job,File source,File dest,NativeEngine.Mode mode,double threshold,Progress progress)throws Exception{
        if(mode!=NativeEngine.Mode.HEVC&&mode!=NativeEngine.Mode.VP9&&mode!=NativeEngine.Mode.VP9_MKV&&mode!=NativeEngine.Mode.AV1)throw new IllegalArgumentException("Smart mode supports HEVC, VP9 or AV1");
        if(!Double.isFinite(threshold)||threshold<=0||threshold>1||dest.exists())throw new IllegalArgumentException("Invalid smart request");
        JSONObject info=job.probe(source);NativeEngine.validateInput(info,mode);JSONObject v=video(info);
        if(v.optJSONObject("tags")!=null&&v.getJSONObject("tags").has("rotate"))throw new IllegalArgumentException("Rotated media requires another path");
        JSONArray side=v.optJSONArray("side_data_list");
        if(side!=null)for(int i=0;i<side.length();i++)if(side.getJSONObject(i).has("rotation"))throw new IllegalArgumentException("Rotated media requires another path");
        double duration=v.optDouble("duration",Double.NaN);
        if(!Double.isFinite(duration))duration=info.getJSONObject("format").optDouble("duration",Double.NaN);
        if(!Double.isFinite(duration)||duration<=0)throw new IllegalArgumentException("Unknown video duration");
        // Bound the FFprobe frame JSON workload until streaming comparison is implemented.
        String[] rate=v.optString("avg_frame_rate","0/1").split("/");
        double fps=rate.length==2?Double.parseDouble(rate[0])/Double.parseDouble(rate[1]):0;
        if(!Double.isFinite(fps)||fps<=0||duration*fps>120000||v.getInt("width")>3840||v.getInt("height")>2160)
            throw new IllegalArgumentException("Smart mode currently limited to 4K and approximately 120,000 frames; use manual conversion for larger media");
        double length=Math.min(2,duration);int count=duration<=2?1:3;
        File work=new File(dest.getParentFile(),"smart-"+UUID.randomUUID());if(!work.mkdir())throw new IOException("Cannot create sample directory");
        try{
            File[] refs=new File[count];
            for(int i=0;i<count;i++){
                progress.update("Preparing sample "+(i+1)+"/"+count);
                double start=count==1?0:i*(duration-length)/(count-1);
                refs[i]=new File(work,"ref"+i+".mkv");
                job.execute(new String[]{"-nostdin","-v","error","-xerror","-n","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-ss",Double.toString(start),"-i",source.getAbsolutePath(),
                    "-t",Double.toString(length),"-map","0:V:0","-an","-c:v","ffv1","-threads:v","2","-fps_mode","passthrough",refs[i].getAbsolutePath()});
            }
            List<long[]> ranked=new ArrayList<>();
            for(int q=0;q<3;q++){
                long bytes=0;double worst=1;
                for(int i=0;i<count;i++){
                    progress.update("Testing quality "+(q+1)+"/3 · sample "+(i+1)+"/"+count);
                    File trial=new File(work,"trial."+mode.extension);
                    job.execute(NativeEngine.arguments(refs[i],trial,mode,q,job.probe(refs[i])));
                    Score s=compare(job,refs[i],trial,new File(work,"ssim.log"));
                    worst=Math.min(worst,s.mean);bytes+=trial.length();if(!trial.delete())throw new IOException("Cannot clean sample");
                }
                if(worst>=threshold)ranked.add(new long[]{q,bytes});
            }
            ranked.sort(Comparator.comparingLong(a->a[1]));
            for(long[] candidate:ranked){
                int q=(int)candidate[0];progress.update("Encoding and verifying complete video");
                File trial=new File(work,"full."+mode.extension);
                job.convert(source,trial,mode,q,false);
                Score s=compare(job,source,trial,new File(work,"ssim.log"));
                job.check();
                if(s.mean>=threshold&&trial.length()<source.length()){
                    if(dest.exists()||!trial.renameTo(dest))throw new IOException("Cannot publish result");
                    return new Result(q,s);
                }
                if(!trial.delete())throw new IOException("Cannot clean rejected result");
            }
            throw new IllegalStateException("No tested setting reduces size and meets requested mean SSIM");
        }finally{File[] f=work.listFiles();if(f!=null)for(File item:f)item.delete();work.delete();}
    }
}
