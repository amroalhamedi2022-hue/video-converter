package com.zero.videoconverter;

import java.io.*;
import java.util.*;
import org.json.*;

final class MediaTools {
    enum Operation {
        TRIM("Trim accurately","mp4","video/mp4"),
        MERGE("Join two videos","mp4","video/mp4"),
        ROTATE_RIGHT("Rotate 90° right","mp4","video/mp4"),
        ROTATE_LEFT("Rotate 90° left","mp4","video/mp4"),
        MUTE("Remove audio without re-encoding","mkv","video/x-matroska"),
        FRAME("Extract a PNG frame","png","image/png"),
        SUBTITLE_EXTRACT("Extract text subtitles (SRT)","srt","application/x-subrip"),
        SUBTITLE_ADD("Add SRT subtitles without re-encoding","mkv","video/x-matroska");
        final String title,extension,mime;
        Operation(String t,String e,String m){title=t;extension=e;mime=m;}
        @Override public String toString(){return title;}
    }
    private static JSONObject checked(NativeEngine.Job job,File src,boolean copy)throws Exception{
        JSONObject info=job.probe(src);
        NativeEngine.validateInput(info,copy?NativeEngine.Mode.MKV_COPY:NativeEngine.Mode.MP4_MPEG4);
        if(NativeEngine.trackCount(info,"video")!=1)throw new IllegalArgumentException("One video track required");
        if(!copy){
            JSONObject v=SmartNative.video(info);
            JSONObject tags=v.optJSONObject("tags");
            if(tags!=null&&tags.has("rotate"))throw new IllegalArgumentException("Source has rotation metadata; normalize separately");
            JSONArray side=v.optJSONArray("side_data_list");
            if(side!=null)for(int i=0;i<side.length();i++)if(side.getJSONObject(i).has("rotation"))throw new IllegalArgumentException("Source has rotation metadata");
        }else{
            JSONArray streams=info.getJSONArray("streams");
            for(int i=0;i<streams.length();i++){
                String type=streams.getJSONObject(i).optString("codec_type");
                if(!Arrays.asList("audio","video","subtitle","attachment").contains(type))throw new IllegalArgumentException("Cannot safely preserve extra data tracks");
            }
        }
        return info;
    }
    private static double duration(JSONObject info)throws JSONException{
        double d=SmartNative.video(info).optDouble("duration",Double.NaN);
        if(!Double.isFinite(d))d=info.getJSONObject("format").optDouble("duration",Double.NaN);
        if(!Double.isFinite(d)||d<=0)throw new IllegalArgumentException("Unknown video duration");
        return d;
    }
    private static String seconds(double x){
        if(!Double.isFinite(x)||x<0)throw new IllegalArgumentException("Invalid time");
        return String.format(Locale.US,"%.6f",x);
    }
    private static void input(List<String> args,File source){
        Collections.addAll(args,"-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-threads","2","-i",source.getAbsolutePath());
    }
    private static void ensureDimensions(JSONObject a,JSONObject b,boolean rotate)throws JSONException{
        int w=a.getInt("width"),h=a.getInt("height");
        if(b.getInt("width")!=(rotate?h:w)||b.getInt("height")!=(rotate?w:h))
            throw new IOExceptionUnchecked("Unexpected output dimensions");
    }
    private static final class IOExceptionUnchecked extends IllegalStateException{
        IOExceptionUnchecked(String message){super(message);}
    }
    static void run(NativeEngine.Job job,File first,File second,File dest,Operation op,double start,double end)throws Exception{
        if(first.getCanonicalFile().equals(dest.getCanonicalFile())||dest.exists()||(second!=null&&second.getCanonicalFile().equals(dest.getCanonicalFile())))
            throw new IOException("Refusing overwrite");
        if(!dest.getName().endsWith("."+op.extension))throw new IllegalArgumentException("Incorrect output extension");
        if(op==Operation.SUBTITLE_ADD||op==Operation.SUBTITLE_EXTRACT){
            if(op==Operation.SUBTITLE_EXTRACT&&(!Double.isFinite(start)||start<1||start>Integer.MAX_VALUE||start!=Math.floor(start)))throw new IllegalArgumentException("Enter a subtitle track number");
            SubtitleTools.run(job,first,second,dest,op==Operation.SUBTITLE_ADD,(int)start-1);return;
        }
        JSONObject before=checked(job,first,op==Operation.MUTE);
        JSONObject video=SmartNative.video(before);
        int audio=NativeEngine.trackCount(before,"audio");
        double expected=duration(before);
        ArrayList<String> args=new ArrayList<>(Arrays.asList("-nostdin","-hide_banner","-v","error","-xerror","-n"));
        input(args,first);
        try{
            if(op==Operation.FRAME){
                if(start<0||start>=expected)throw new IllegalArgumentException("Frame time must be inside the video");
                Collections.addAll(args,"-ss",seconds(start),"-map","0:V:0","-frames:v","1","-an","-sn","-c:v","png","-threads:v","1","-f","image2","-update","1",dest.getAbsolutePath());
                job.execute(args.toArray(new String[0]));
                android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inJustDecodeBounds=true;
                android.graphics.BitmapFactory.decodeFile(dest.getAbsolutePath(),opts);
                if(opts.outWidth!=video.getInt("width")||opts.outHeight!=video.getInt("height")||dest.length()==0)throw new IOException("Invalid PNG");
            }else{
                if(op==Operation.MUTE){
                    Collections.addAll(args,"-map","0","-map","-0:a?","-c","copy");
                }else{
                    if(op==Operation.MERGE){
                        if(second==null)throw new IllegalArgumentException("Choose the second video");
                        JSONObject other=checked(job,second,false);JSONObject v2=SmartNative.video(other);
                        ensureDimensions(video,v2,false);
                        if(!video.optString("sample_aspect_ratio").equals(v2.optString("sample_aspect_ratio")))throw new IllegalArgumentException("Aspect ratios differ");
                        for(String tag:new String[]{"color_space","color_range","color_primaries","color_transfer"})
                            if(!video.optString(tag).equals(v2.optString(tag)))throw new IllegalArgumentException("Color metadata differs");
                        int otherAudio=NativeEngine.trackCount(other,"audio");
                        if(audio!=otherAudio||audio>1)throw new IllegalArgumentException("Join requires both videos silent or both with one audio track");
                        input(args,second);
                        String filter="[0:v:0]setpts=PTS-STARTPTS[v0];[1:v:0]setpts=PTS-STARTPTS[v1];";
                        if(audio==1)filter+="[0:a:0]aresample=48000,aformat=channel_layouts=stereo,asetpts=PTS-STARTPTS[a0];[1:a:0]aresample=48000,aformat=channel_layouts=stereo,asetpts=PTS-STARTPTS[a1];[v0][a0][v1][a1]concat=n=2:v=1:a=1[v][a]";
                        else filter+="[v0][v1]concat=n=2:v=1:a=0[v]";
                        Collections.addAll(args,"-filter_complex_threads","2","-filter_complex",filter,"-map","[v]");
                        if(audio==1)Collections.addAll(args,"-map","[a]");
                        expected+=duration(other);
                    }else{
                        if(op==Operation.TRIM){
                            if(start<0||end<=start||end>expected+.001)throw new IllegalArgumentException("Invalid trim range");
                            Collections.addAll(args,"-ss",seconds(start),"-t",seconds(end-start));expected=end-start;
                        }
                        Collections.addAll(args,"-map","0:V:0","-map","0:a?");
                        if(op==Operation.ROTATE_RIGHT||op==Operation.ROTATE_LEFT)Collections.addAll(args,"-vf",op==Operation.ROTATE_RIGHT?"transpose=clock":"transpose=cclock");
                    }
                    Collections.addAll(args,"-c:v","mpeg4","-q:v","2","-pix_fmt","yuv420p","-threads:v","2","-fps_mode:v","passthrough","-c:a","aac","-b:a","192k","-movflags","+faststart");
                }
                // Trim/join changes the timeline, so do not copy stale chapter times.
                if(op==Operation.TRIM||op==Operation.MERGE)Collections.addAll(args,"-map_chapters","-1");
                args.add(dest.getAbsolutePath());job.execute(args.toArray(new String[0]));
                JSONObject after=job.probe(dest);
                boolean rotate=op==Operation.ROTATE_RIGHT||op==Operation.ROTATE_LEFT;
                ensureDimensions(video,SmartNative.video(after),rotate);
                if(NativeEngine.trackCount(after,"audio")!=(op==Operation.MUTE?0:audio))throw new IOException("Unexpected audio count");
                if(op==Operation.MUTE){
                    for(String type:new String[]{"video","subtitle","attachment"})if(NativeEngine.trackCount(before,type)!=NativeEngine.trackCount(after,type))throw new IOException("Lost "+type+" track");
                    if(!video.optString("codec_name").equals(SmartNative.video(after).optString("codec_name")))throw new IOException("Video codec changed");
                }
                if(Math.abs(duration(after)-expected)>Math.max(.20,expected*.005))throw new IOException("Unexpected output duration");
                job.execute(new String[]{"-nostdin","-v","error","-xerror","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-i",dest.getAbsolutePath(),"-map","0:v?","-map","0:a?","-fps_mode:v","passthrough","-enc_time_base:v","1:1000000","-f","null","-"});
            }
            job.check();
        }catch(Exception|LinkageError failure){dest.delete();throw failure;}
    }
}
