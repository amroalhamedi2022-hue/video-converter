package com.zero.videoconverter;

import com.arthenica.ffmpegkit.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CancellationException;
import org.json.*;

final class NativeEngine {
    // Avoid playlist, concat, network and other nested-input demuxers.
    static final String FORMATS = "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,asf,flv,mpeg,mpegts,mpegvideo,mp3,aac,wav,flac,ogg,opus,aiff,amr,ac3,eac3,dts,ape,au,caf,wv";
    enum Mode {
        MP4_FAST("MP4 • Auto fast conversion","mp4","video/mp4","system-auto",false,false),
        MP4_H264("MP4 • H.264 system codec","mp4","video/mp4","system-h264",false,false),
        MP4_HEVC("MP4 • HEVC system codec","mp4","video/mp4","system-hevc",false,false),
        HEVC_MP4("MP4 • HEVC software","mp4","video/mp4","libkvazaar",false,false),
        MP4_MPEG4("MP4 • MPEG-4 software","mp4","video/mp4","mpeg4",false,false),
        HEVC("MKV • HEVC software (Kvazaar)","mkv","video/x-matroska","libkvazaar",false,false),
        VP9("WebM • VP9 software","webm","video/webm","libvpx-vp9",false,false),
        AV1_10("MKV • AV1 10-bit (SDR / basic HDR)","mkv","video/x-matroska","libaom-av1",false,false),
        AV1("MKV • AV1 software","mkv","video/x-matroska","libaom-av1",false,false),
        VP9_MKV("MKV • VP9 software","mkv","video/x-matroska","libvpx-vp9",false,false),
        TARGET_MKV("MKV • Target file size","mkv","video/x-matroska","target-vp9",false,false),
        AUTO_MKV("MKV • Auto quality compression","mkv","video/x-matroska","auto",false,false),
        MP4_COPY("MP4 • stream copy","mp4","video/mp4","copy",false,true),
        MKV_COPY("MKV • stream copy","mkv","video/x-matroska","copy",false,true),
        MP3("MP3 • audio","mp3","audio/mpeg","libmp3lame",true,false),
        AAC("M4A • AAC audio","m4a","audio/mp4","aac",true,false),
        FLAC("FLAC • lossless audio encoding","flac","audio/flac","flac",true,false),
        WAV("WAV • PCM 16-bit audio","wav","audio/wav","pcm_s16le",true,false),
        OPUS("Opus • audio","opus","audio/ogg","libopus",true,false),
        VORBIS("Ogg • Vorbis audio","ogg","audio/ogg","libvorbis",true,false),
        ALAC("M4A • ALAC lossless","m4a","audio/mp4","alac",true,false),
        AIFF("AIFF • PCM 16-bit","aiff","audio/aiff","pcm_s16be",true,false),
        AC3("AC3 • Dolby Digital","ac3","audio/ac3","ac3",true,false),
        WMA("WMA • audio","wma","audio/x-ms-wma","wmav2",true,false),
        AVI("AVI • MPEG-4","avi","video/x-msvideo","mpeg4",false,false),
        MOV("MOV • MPEG-4","mov","video/quicktime","mpeg4",false,false),
        TS_COPY("TS • stream copy","ts","video/mp2t","copy",false,true),
        M4A_COPY("M4A • audio stream copy","m4a","audio/mp4","copy",true,true);
        final String title,extension,mime,encoder;
        final boolean audio,copy;
        Mode(String t,String e,String m,String enc,boolean a,boolean c) {
            title=t;extension=e;mime=m;encoder=enc;audio=a;copy=c;
        }
        @Override public String toString(){return title;}
    }
    static final class Job {
        volatile boolean cancelled;
        volatile Long sessionId;
        void cancel(){
            cancelled=true;
            Long id=sessionId;
            if(id!=null) FFmpegKit.cancel(id);
        }
        void check(){if(cancelled) throw new CancellationException();}
        void execute(String[] args) throws Exception {
            check();
            for(int i=0;i+1<args.length;i++)if(args[i].equals("-c:v")&&args[i+1].equals("libkvazaar")){HevcProcess.encode(this,args);return;}
            CountDownLatch done=new CountDownLatch(1);
            android.util.Log.i("VideoEngine","Start "+(args.length>0?args[args.length-1]:"command"));
            FFmpegSession session=FFmpegKit.executeWithArgumentsAsync(args,s->done.countDown());
            sessionId=session.getSessionId();
            if(cancelled) FFmpegKit.cancel(sessionId);
            try {done.await();}
            finally {sessionId=null;}
            check();
            android.util.Log.i("VideoEngine","Complete "+session.getSessionId()+" rc="+session.getReturnCode());
            if(!ReturnCode.isSuccess(session.getReturnCode()))
                throw new IllegalStateException("FFmpeg failed ("+session.getReturnCode()+"): "+tail(session.getOutput()));
        }
        static String tail(String s) { return s==null?"":s.substring(Math.max(0,s.length()-1600)); }
        JSONObject probe(File source) throws Exception {
            return new JSONObject(probeRaw(source,"-show_streams","-show_format","-show_chapters"));
        }
        String probeRaw(File source,String... options) throws Exception {
            check();
            CountDownLatch done=new CountDownLatch(1);
            ArrayList<String> args=new ArrayList<>(Arrays.asList("-v","quiet","-protocol_whitelist","file,pipe","-format_whitelist",FORMATS));
            Collections.addAll(args,options); Collections.addAll(args,"-of","json",source.getAbsolutePath());
            FFprobeSession session=FFprobeKit.executeWithArgumentsAsync(args.toArray(new String[0]),s->done.countDown());
            sessionId=session.getSessionId();
            if(cancelled) FFmpegKit.cancel(sessionId);
            try {done.await();} finally {sessionId=null;}
            check();
            if(!ReturnCode.isSuccess(session.getReturnCode())) throw new IllegalArgumentException("Unsupported or invalid local media");
            return session.getOutput();
        }
        // Write frame metadata directly to a private file instead of accumulating
        // FFprobe JSON and log messages in the Java heap.
        void probeFrameTimes(File source,File output)throws Exception{
            check();
            CountDownLatch done=new CountDownLatch(1);
            String[] args={"-v","quiet","-protocol_whitelist","file,pipe","-format_whitelist",FORMATS,
                "-select_streams","v:0","-show_frames","-show_entries","frame=best_effort_timestamp_time",
                "-of","compact=p=1:nk=0","-o",output.getAbsolutePath(),source.getAbsolutePath()};
            FFprobeSession session=FFprobeKit.executeWithArgumentsAsync(args,s->done.countDown());
            sessionId=session.getSessionId();
            if(cancelled)FFmpegKit.cancel(sessionId);
            try{done.await();}finally{sessionId=null;}
            check();
            if(!ReturnCode.isSuccess(session.getReturnCode())||!output.isFile()||output.length()==0)
                throw new java.io.IOException("Cannot read decoded frame timing");
        }
        void convert(File source,File dest,Mode mode,int quality,boolean smallerOnly) throws Exception {
            JSONObject before=probe(source);
            validateInput(before,mode);
            if(mode==Mode.AV1_10) HighDepth.preflight(this,source,before);
            if(source.getCanonicalFile().equals(dest.getCanonicalFile())||dest.exists())throw new java.io.IOException("Refusing overwrite");
            try{
                execute(arguments(source,dest,mode,quality,before));
                verifyOutput(source,dest,mode,before,smallerOnly);
            }catch(Exception|LinkageError failure){dest.delete();throw failure;}
        }
        void verifyOutput(File source,File dest,Mode mode,JSONObject before,boolean smallerOnly)throws Exception{
            JSONObject after=probe(dest);
            if(!dest.isFile() || dest.length()==0 || !hasTrack(after,mode.audio?"audio":"video"))
                throw new IllegalStateException("Output is missing the required track");
            if(!mode.audio && !mode.copy && trackCount(before,"audio")!=trackCount(after,"audio"))
                throw new IllegalStateException("Output lost audio tracks");
            if(mode.copy && !mode.audio && before.getJSONArray("streams").length()!=after.getJSONArray("streams").length())
                throw new IllegalStateException("Stream copy lost tracks");
            if(preserveMkv(mode))verifyMkv(before,after,mode.copy);
            if(mode==Mode.AV1_10)HighDepth.verify(this,source,dest,before,after);
            execute(new String[]{"-nostdin","-v","error","-xerror","-protocol_whitelist","file,pipe",
                "-format_whitelist",FORMATS,"-i",dest.getAbsolutePath(),"-map","0:v?","-map","0:a?",
                "-fps_mode:v","passthrough","-enc_time_base:v","1:1000000","-f","null","-"});
            if(smallerOnly && dest.length()>=source.length()) throw new IllegalStateException("Result is not smaller than the original");
            check();
        }
    }
    static boolean preserveMkv(Mode mode){
        return mode==Mode.HEVC||mode==Mode.VP9_MKV||mode==Mode.AV1||mode==Mode.AV1_10||mode==Mode.MKV_COPY;
    }
    static List<JSONObject> tracks(JSONObject info,String type)throws JSONException{
        List<JSONObject> result=new ArrayList<>();
        JSONArray streams=info.getJSONArray("streams");
        for(int i=0;i<streams.length();i++){
            JSONObject s=streams.getJSONObject(i);if(type.equals(s.optString("codec_type")))result.add(s);
        }
        return result;
    }
    static String tag(JSONObject s,String key){
        JSONObject tags=s.optJSONObject("tags");
        return tags==null?"":tags.optString(key,"");
    }
    static void verifyMkv(JSONObject before,JSONObject after,boolean allCopy)throws JSONException{
        for(String type:new String[]{"video","audio","subtitle","attachment"}){
            List<JSONObject> a=tracks(before,type),b=tracks(after,type);
            if(a.size()!=b.size())throw new IllegalStateException("Lost "+type+" track");
            for(int i=0;i<a.size();i++){
                JSONObject x=a.get(i),y=b.get(i);
                if(allCopy||!type.equals("video")){
                    if(!x.optString("codec_name").equals(y.optString("codec_name")))throw new IllegalStateException("Copied "+type+" codec changed");
                    if(type.equals("audio")&&(x.optInt("channels")!=y.optInt("channels")||!x.optString("sample_rate").equals(y.optString("sample_rate"))))
                        throw new IllegalStateException("Copied audio properties changed");
                }
                String language=tag(x,"language");
                if(!language.isEmpty()&&!language.equals("und")&&!language.equals(tag(y,"language")))
                    throw new IllegalStateException("Track language changed");
                JSONObject dx=x.optJSONObject("disposition"),dy=y.optJSONObject("disposition");
                if(dx!=null&&dx.optInt("forced")!=0&&(dy==null||dy.optInt("forced")==0))
                    throw new IllegalStateException("Forced track flag lost");
                if(type.equals("video")&&allCopy){
                    for(String key:new String[]{"width","height","pix_fmt","color_space","color_transfer","color_primaries","color_range"}){
                        String value=x.optString(key);
                        if(!value.isEmpty()&&!value.equals("unknown")&&!value.equals("unspecified")&&!value.equals(y.optString(key)))
                            throw new IllegalStateException("Copied video property changed: "+key);
                    }
                }
            }
        }
        JSONArray chapters=before.optJSONArray("chapters"),out=after.optJSONArray("chapters");
        int count=chapters==null?0:chapters.length();
        if(count!=(out==null?0:out.length()))throw new IllegalStateException("Chapter count changed");
        for(int i=0;i<count;i++){
            JSONObject x=chapters.getJSONObject(i),y=out.getJSONObject(i);
            if(Math.abs(x.getDouble("start_time")-y.getDouble("start_time"))>.005||
               Math.abs(x.getDouble("end_time")-y.getDouble("end_time"))>.005)
                throw new IllegalStateException("Chapter timing changed");
            if(!tag(x,"title").equals(tag(y,"title")))throw new IllegalStateException("Chapter title changed");
        }
    }
    static int trackCount(JSONObject info,String type) throws JSONException {
        int count=0; JSONArray streams=info.getJSONArray("streams");
        for(int i=0;i<streams.length();i++) if(type.equals(streams.getJSONObject(i).optString("codec_type"))) count++;
        return count;
    }
    static boolean hasTrack(JSONObject info,String type) throws JSONException {return trackCount(info,type)>0;}
    static void validateInput(JSONObject info,Mode mode) throws JSONException {
        if(!hasTrack(info,mode.audio?"audio":"video")) throw new IllegalArgumentException("Required input track is missing");
        if(mode.audio || mode.copy) return;
        if(trackCount(info,"video")!=1) throw new IllegalArgumentException("Use stream copy for multiple video tracks");
        JSONArray streams=info.getJSONArray("streams");
        for(int i=0;i<streams.length();i++){
            JSONObject stream=streams.getJSONObject(i); String type=stream.optString("codec_type");
            if(!type.equals("audio")&&!type.equals("video")&&!(preserveMkv(mode)&&(type.equals("subtitle")||type.equals("attachment")))) throw new IllegalArgumentException("Use MKV to preserve subtitles or attachments; unsupported data tracks require stream copy");
            if(type.equals("video")){
                String transfer=stream.optString("color_transfer");
                if(mode==Mode.AV1_10)HighDepth.validateVideo(stream);
                else if(!"yuv420p".equals(stream.optString("pix_fmt")) || transfer.equals("smpte2084") || transfer.equals("arib-std-b67"))
                    throw new IllegalArgumentException("Software video encoding currently supports SDR 8-bit 4:2:0 only");
                JSONObject disposition=stream.optJSONObject("disposition");
                if(disposition!=null && disposition.optInt("attached_pic")!=0) throw new IllegalArgumentException("Attached images are not supported as video");
                String field=stream.optString("field_order","unknown");
                if(!field.equals("progressive") && !field.equals("unknown")) throw new IllegalArgumentException("Interlaced video requires a separate processing path");
            }
        }
    }
    static String[] arguments(File source,File dest,Mode mode,int quality,JSONObject info) throws JSONException {
        if(mode==Mode.TARGET_MKV || mode==Mode.AUTO_MKV || mode==Mode.MP4_FAST || mode==Mode.MP4_H264 || mode==Mode.MP4_HEVC || quality<0 || quality>2 || source.equals(dest) || dest.exists()) throw new IllegalArgumentException("Unsafe conversion request");
        ArrayList<String> a=new ArrayList<>(Arrays.asList("-nostdin","-hide_banner","-v","error","-xerror","-n",
            "-protocol_whitelist","file,pipe","-format_whitelist",FORMATS,"-i",source.getAbsolutePath()));
        if(mode.audio){
            Collections.addAll(a,"-map","0:a:0","-vn","-sn","-dn","-c:a",mode.encoder);
            if(mode==Mode.MP3 || mode==Mode.AAC || mode==Mode.OPUS || mode==Mode.VORBIS || mode==Mode.AC3 || mode==Mode.WMA)
                Collections.addAll(a,"-b:a",new String[]{"256k","192k","96k"}[quality]);
        } else if(mode.copy) Collections.addAll(a,"-map","0","-c","copy");
        else {
            Collections.addAll(a,"-map","0:V:0","-map","0:a?","-c:v",mode.encoder,"-fps_mode:v","passthrough","-threads:v","2");
            if(mode==Mode.HEVC||mode==Mode.HEVC_MP4) Collections.addAll(a,"-b:v","0","-kvazaar-params","preset=medium,threads=2,owf=0,qp="+new String[]{"19","23","27"}[quality]);
            if(mode==Mode.VP9 || mode==Mode.VP9_MKV) {
                // libvpx profile 0 cannot signal RGB. Set an explicit compatible
                // matrix; preserve a known YUV matrix instead of overriding it.
                String matrix=SmartNative.video(info).optString("color_space","unknown");
                if(matrix.equals("unknown")||matrix.equals("unspecified")||matrix.equals("gbr")||matrix.isEmpty()) matrix=SmartNative.video(info).optInt("height")>576?"bt709":"smpte170m";
                if(!Arrays.asList("bt709","bt470bg","smpte170m","smpte240m","bt2020nc","bt2020c").contains(matrix))
                    throw new IllegalArgumentException("Unsupported VP9 color matrix: "+matrix);
                Collections.addAll(a,"-vf","setparams=colorspace="+matrix,"-pix_fmt","yuv420p","-colorspace",matrix,"-crf",new String[]{"21","30","36"}[quality],"-b:v","0","-cpu-used","4");
            }
            if(mode==Mode.AV1||mode==Mode.AV1_10) Collections.addAll(a,"-pix_fmt",mode==Mode.AV1_10?"yuv420p10le":"yuv420p","-crf",new String[]{"24","30","36"}[quality],"-b:v","0","-cpu-used","6");
            if(mode==Mode.AV1_10)HighDepth.colorArgs(a,SmartNative.video(info));
            if(mode==Mode.MP4_MPEG4||mode==Mode.AVI||mode==Mode.MOV) Collections.addAll(a,"-q:v",new String[]{"2","4","7"}[quality]);
            if(preserveMkv(mode)){
                // Keep every audio, subtitle and attachment payload unchanged.
                Collections.addAll(a,"-map","0:s?","-map","0:t?","-c:a","copy","-c:s","copy","-c:t","copy","-map_chapters","0");
            }else Collections.addAll(a,"-c:a",mode==Mode.VP9?"libopus":mode==Mode.AVI?"libmp3lame":"aac","-b:a","192k");
        }
        if(mode==Mode.HEVC_MP4)Collections.addAll(a,"-tag:v","hvc1");
        if(mode.extension.equals("mp4")||mode.extension.equals("m4a")||mode.extension.equals("mov")) Collections.addAll(a,"-movflags","+faststart");
        a.add(dest.getAbsolutePath());
        return a.toArray(new String[0]);
    }
}
