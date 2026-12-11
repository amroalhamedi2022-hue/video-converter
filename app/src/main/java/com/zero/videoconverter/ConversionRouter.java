package com.zero.videoconverter;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.net.Uri;
import android.os.*;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

@androidx.annotation.OptIn(markerClass=UnstableApi.class)
final class ConversionRouter {
    static boolean system(NativeEngine.Mode mode){
        return mode==NativeEngine.Mode.MP4_FAST||mode==NativeEngine.Mode.MP4_H264||mode==NativeEngine.Mode.MP4_HEVC;
    }
    static boolean supports(String mime,int w,int h,boolean hardwareOnly){
        for(MediaCodecInfo c:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
            if(!c.isEncoder()||(hardwareOnly&&(Build.VERSION.SDK_INT<29||!c.isHardwareAccelerated())))continue;
            try{
                MediaCodecInfo.VideoCapabilities v=c.getCapabilitiesForType(mime).getVideoCapabilities();
                if(v!=null&&v.isSizeSupported(w,h))return true;
            }catch(IllegalArgumentException ignored){}
        }
        return false;
    }
    static int bitrate(int width,int height,double fps,int q,boolean hevc){
        double[] factors={.13,.085,.055};
        if(width<=0||height<=0||q<0||q>=factors.length||!Double.isFinite(fps)||fps<=0)throw new IllegalArgumentException("Invalid bitrate request");
        return (int)Math.max(128000,Math.min(100000000,(double)width*height*fps*factors[q]*(hevc?.72:1)));
    }
    static String convert(Context context,NativeEngine.Job job,File source,File dest,NativeEngine.Mode mode,int q,boolean smart,boolean smaller,SmartNative.Progress progress)throws Exception{
        return convert(context,job,source,dest,mode,q,smart,smaller,0,progress);
    }
    static String convert(Context context,NativeEngine.Job job,File source,File dest,NativeEngine.Mode mode,int q,boolean smart,boolean smaller,long targetBytes,SmartNative.Progress progress)throws Exception{
        if(mode==NativeEngine.Mode.TARGET_MKV){
            if(smart)throw new IllegalArgumentException("Choose either a size limit or smart quality");
            return TargetSize.convert(job,source,dest,targetBytes,smaller,progress);
        }
        if(smart||mode==NativeEngine.Mode.AUTO_MKV)return AutoCompression.convert(job,source,dest,mode,TargetSize.threshold(q),progress).summary();
        if(!system(mode)){job.convert(source,dest,mode,q,smaller);return mode.encoder;}
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Conversion requires a worker thread");
        JSONObject info=job.probe(source);
        NativeEngine.validateInput(info,mode);
        if(NativeEngine.trackCount(info,"audio")>1)throw new IllegalArgumentException("System MP4 path supports one audio track; choose a software mode for multiple tracks");
        JSONObject video=SmartNative.video(info);int width=video.getInt("width"),height=video.getInt("height");
        if(video.optJSONObject("tags")!=null&&video.getJSONObject("tags").has("rotate"))throw new IllegalArgumentException("Rotated source requires a validated rotation path");
        JSONArray side=video.optJSONArray("side_data_list");
        if(side!=null)for(int i=0;i<side.length();i++)if(side.getJSONObject(i).has("rotation"))throw new IllegalArgumentException("Rotated source requires a validated rotation path");
        String[] fraction=video.optString("avg_frame_rate","30/1").split("/");
        double fps=fraction.length==2?Double.parseDouble(fraction[0])/Double.parseDouble(fraction[1]):30;
        if(!Double.isFinite(fps)||fps<=0)fps=30;
        ArrayList<String> candidates=new ArrayList<>();
        if(mode==NativeEngine.Mode.MP4_FAST){
            if(supports(MimeTypes.VIDEO_H265,width,height,true))candidates.add(MimeTypes.VIDEO_H265);
            if(supports(MimeTypes.VIDEO_H264,width,height,false))candidates.add(MimeTypes.VIDEO_H264);
            if(!candidates.contains(MimeTypes.VIDEO_H265)&&supports(MimeTypes.VIDEO_H265,width,height,false))candidates.add(MimeTypes.VIDEO_H265);
        }else candidates.add(mode==NativeEngine.Mode.MP4_HEVC?MimeTypes.VIDEO_H265:MimeTypes.VIDEO_H264);
        List<String> errors=new ArrayList<>();
        for(String mime:candidates){
            job.check();
            try{
                boolean hevc=mime.equals(MimeTypes.VIDEO_H265);
                progress.update("Android system "+(hevc?"HEVC":"H.264"));
                export(context,job,source,dest,mime,bitrate(width,height,fps,q,hevc),progress);
                JSONObject output=SmartNative.video(job.probe(dest));
                if(!output.optString("codec_name").equals(hevc?"hevc":"h264")||output.getInt("width")!=width||output.getInt("height")!=height)
                    throw new IOException("Unexpected system encoder codec or dimensions");
                job.verifyOutput(source,dest,mode,info,smaller);
                return hevc?"Android HEVC":"Android H.264";
            }catch(CancellationException e){dest.delete();throw e;}
            catch(Exception e){errors.add(mime+": "+e.getMessage());if(dest.exists()&&!dest.delete())throw new IOException("Cannot clean failed system output");}
        }
        if(mode==NativeEngine.Mode.MP4_FAST){
            progress.update("Software HEVC fallback");
            try{job.convert(source,dest,NativeEngine.Mode.HEVC_MP4,q,smaller);return "Software HEVC";}
            catch(CancellationException e){throw e;}catch(Exception e){errors.add("Software HEVC: "+e.getMessage());}
        }
        throw new IOException("No compatible MP4 conversion succeeded: "+String.join(" | ",errors));
    }
    private static void export(Context context,NativeEngine.Job job,File source,File dest,String mime,int rate,SmartNative.Progress progress)throws Exception{
        if(dest.exists()||source.equals(dest))throw new IOException("Refusing overwrite");
        Handler handler=new Handler(Looper.getMainLooper());
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<Transformer> active=new AtomicReference<>();
        AtomicReference<Exception> error=new AtomicReference<>();
        Context app=context.getApplicationContext();
        handler.post(()->{
            try{
                job.check();
                DefaultEncoderFactory factory=new DefaultEncoderFactory.Builder(app).setEnableFallback(false)
                    .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(rate).build()).build();
                Transformer t=new Transformer.Builder(app).setEncoderFactory(factory).setVideoMimeType(mime)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(new Transformer.Listener(){
                        @Override public void onCompleted(Composition c,ExportResult r){active.set(null);done.countDown();}
                        @Override public void onError(Composition c,ExportResult r,ExportException e){error.set(e);active.set(null);done.countDown();}
                    }).build();
                active.set(t);
                t.start(new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source))).build(),dest.getAbsolutePath());
            }catch(Exception e){Transformer t=active.getAndSet(null);if(t!=null)t.cancel();error.set(e);done.countDown();}
        });
        while(!done.await(400,TimeUnit.MILLISECONDS)){
            if(job.cancelled){
                handler.post(()->{Transformer t=active.getAndSet(null);if(t!=null)t.cancel();done.countDown();});
                done.await();job.check();
            }
            handler.post(()->{
                Transformer t=active.get();if(t!=null){
                    ProgressHolder h=new ProgressHolder();
                    if(t.getProgress(h)==Transformer.PROGRESS_STATE_AVAILABLE)progress.update("System encoding "+h.progress+"%");
                }
            });
        }
        job.check();
        if(error.get()!=null)throw error.get();
        if(!dest.isFile()||dest.length()==0)throw new IOException("System encoder produced no output");
    }
}
