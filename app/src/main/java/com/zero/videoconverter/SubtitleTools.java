package com.zero.videoconverter;

import java.io.*;
import java.util.*;
import org.json.*;

final class SubtitleTools {
    static final Set<String> TEXT=new HashSet<>(Arrays.asList("subrip","ass","ssa","webvtt","mov_text","text"));
    static void run(NativeEngine.Job job,File video,File subtitle,File dest,boolean add,int index)throws Exception{
        if(dest.exists()||video.getCanonicalFile().equals(dest.getCanonicalFile())||(subtitle!=null&&subtitle.getCanonicalFile().equals(dest.getCanonicalFile())))
            throw new IOException("Refusing overwrite");
        JSONObject before=job.probe(video);
        if(!NativeEngine.hasTrack(before,"video"))throw new IllegalArgumentException("Video required");
        ArrayList<String> args=new ArrayList<>(Arrays.asList("-nostdin","-v","error","-xerror","-n","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-i",video.getAbsolutePath()));
        try{
            if(add){
                if(subtitle==null||!subtitle.isFile()||subtitle.length()==0||subtitle.length()>16L*1024*1024)throw new IllegalArgumentException("Choose a valid SRT file (maximum 16 MiB)");
                Collections.addAll(args,"-protocol_whitelist","file,pipe","-f","srt","-i",subtitle.getAbsolutePath(),"-map","0","-map","1:s:0","-c","copy","-map_chapters","0",dest.getAbsolutePath());
                job.execute(args.toArray(new String[0]));
                JSONObject after=job.probe(dest);
                // Remove just the newly appended subtitle from the verification
                // view; all original tracks and chapters must still match.
                JSONArray streams=after.getJSONArray("streams");
                int last=-1,count=0;
                for(int i=0;i<streams.length();i++)if("subtitle".equals(streams.getJSONObject(i).optString("codec_type"))){last=i;count++;}
                if(count!=NativeEngine.trackCount(before,"subtitle")+1||last<0||!"subrip".equals(streams.getJSONObject(last).optString("codec_name")))throw new IOException("Subtitle insertion failed");
                streams.remove(last);
                NativeEngine.verifyMkv(before,after,true);
                job.execute(new String[]{"-nostdin","-v","error","-xerror","-protocol_whitelist","file,pipe","-format_whitelist",NativeEngine.FORMATS,"-i",dest.getAbsolutePath(),"-map","0:v?","-map","0:a?","-fps_mode:v","passthrough","-enc_time_base:v","1:1000000","-f","null","-"});
            }else{
                List<JSONObject> tracks=NativeEngine.tracks(before,"subtitle");
                if(index<0||index>=tracks.size()||!TEXT.contains(tracks.get(index).optString("codec_name")))throw new IllegalArgumentException("Select an existing text subtitle track (number starts at 1)");
                Collections.addAll(args,"-map","0:s:"+index,"-c:s","srt","-f","srt",dest.getAbsolutePath());
                job.execute(args.toArray(new String[0]));
            }
            if(!dest.isFile()||dest.length()==0)throw new IOException("Empty subtitle result");
            job.check();
        }catch(Exception|LinkageError e){dest.delete();throw e;}
    }
}
