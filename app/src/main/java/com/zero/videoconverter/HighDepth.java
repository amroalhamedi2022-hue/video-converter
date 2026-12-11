package com.zero.videoconverter;

import org.json.*;
import java.io.*;
import java.util.*;

final class HighDepth {
    private static final String[] KEYS={"color_space","color_primaries","color_transfer","color_range"};
    static void validateVideo(JSONObject video){
        if(!"yuv420p10le".equals(video.optString("pix_fmt")))throw new IllegalArgumentException("Select 10-bit 4:2:0 input");
        if(!Arrays.asList("bt709","bt2020nc").contains(video.optString("color_space"))
            ||!Arrays.asList("bt709","bt2020").contains(video.optString("color_primaries"))
            ||!Arrays.asList("bt709","smpte2084","arib-std-b67").contains(video.optString("color_transfer"))
            ||!Arrays.asList("tv","pc").contains(video.optString("color_range")))
            throw new IllegalArgumentException("10-bit mode requires explicit supported color tags");
        String tr=video.optString("color_transfer");
        if(!tr.equals("bt709")&&(!video.optString("color_primaries").equals("bt2020")||!video.optString("color_space").equals("bt2020nc")))
            throw new IllegalArgumentException("PQ/HLG requires BT.2020 color tags");
        JSONObject tags=video.optJSONObject("tags");
        if(tags!=null&&tags.has("rotate"))throw new IllegalArgumentException("Rotated video needs a separate path");
        JSONArray side=video.optJSONArray("side_data_list");
        if(side!=null&&side.length()>0)throw new IllegalArgumentException("Advanced HDR/rotation side data requires stream copy");
    }
    static void colorArgs(List<String> args,JSONObject v){
        Collections.addAll(args,"-colorspace",v.optString("color_space"),"-color_primaries",v.optString("color_primaries"),
            "-color_trc",v.optString("color_transfer"),"-color_range",v.optString("color_range"));
    }
    static void preflight(NativeEngine.Job job,File source,JSONObject info)throws Exception{
        JSONObject v=SmartNative.video(info);validateVideo(v);
        double duration=v.optDouble("duration",Double.NaN);
        if(!Double.isFinite(duration))duration=info.getJSONObject("format").optDouble("duration",Double.NaN);
        String[] rate=v.optString("avg_frame_rate","0/1").split("/");
        double fps=rate.length==2?Double.parseDouble(rate[0])/Double.parseDouble(rate[1]):0;
        if(!Double.isFinite(duration)||duration<=0||!Double.isFinite(fps)||fps<=0||duration*fps>120000)
            throw new IllegalArgumentException("10-bit validation currently limited to approximately 120,000 frames");
        JSONArray frames=new JSONObject(job.probeRaw(source,"-select_streams","v:0","-show_frames","-show_entries","frame=best_effort_timestamp_time:frame_side_data=side_data_type")).getJSONArray("frames");
        if(frames.length()==0||frames.length()>120000)throw new IllegalArgumentException("Unsupported frame count");
        for(int i=0;i<frames.length();i++){
            job.check();JSONArray side=frames.getJSONObject(i).optJSONArray("side_data_list");
            if(side!=null&&side.length()>0)throw new IllegalArgumentException("Frame side data is not supported in 10-bit conversion; use stream copy");
        }
    }
    static void verify(NativeEngine.Job job,File source,File dest,JSONObject before,JSONObject after)throws Exception{
        JSONObject a=SmartNative.video(before),b=SmartNative.video(after);
        if(!"av1".equals(b.optString("codec_name"))||!"yuv420p10le".equals(b.optString("pix_fmt"))||
           a.getInt("width")!=b.getInt("width")||a.getInt("height")!=b.getInt("height"))
            throw new IOException("10-bit AV1 format or dimensions changed");
        for(String key:KEYS)if(!a.optString(key).equals(b.optString(key)))throw new IOException("Color tag changed: "+key);
        double[] x=SmartNative.times(job,source),y=SmartNative.times(job,dest);
        if(x.length!=y.length)throw new IOException("Frame count changed");
        for(int i=0;i<x.length;i++)if(Math.abs(x[i]-y[i])>.0025)throw new IOException("Frame timing changed");
    }
}
