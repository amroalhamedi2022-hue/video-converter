package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NativeEngineTest {
    interface Check { void run(File root,NativeEngine.Job job,File src)throws Exception; }
    private void fixture(boolean lossless,Check check)throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"test-"+UUID.randomUUID());
        assertTrue(root.mkdir());File src=new File(root,"source.mkv");NativeEngine.Job job=new NativeEngine.Job();
        try {
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-f","lavfi","-i","sine=frequency=440","-t","1","-pix_fmt","yuv420p","-colorspace","smpte170m","-c:v",lossless?"ffv1":"mpeg4","-c:a","aac",src.getAbsolutePath()});
            check.run(root,job,src);
        }finally{File[] f=root.listFiles();if(f!=null)for(File x:f)x.delete();root.delete();}
    }
    private void mode(NativeEngine.Mode mode,String expected)throws Exception{
        fixture(false,(root,job,src)->{
            File out=new File(root,"converted."+mode.extension);
            job.convert(src,out,mode,1,false);assertTrue(out.length()>0);
            assertTrue(job.probe(out).getJSONArray("streams").toString().contains("\"codec_name\":\""+expected+"\""));
        });
    }
    @Test public void mp3()throws Exception{mode(NativeEngine.Mode.MP3,"mp3");}
    @Test public void aac()throws Exception{mode(NativeEngine.Mode.AAC,"aac");}
    @Test public void flac()throws Exception{mode(NativeEngine.Mode.FLAC,"flac");}
    @Test public void wav()throws Exception{mode(NativeEngine.Mode.WAV,"pcm_s16le");}
    @Test public void opus()throws Exception{mode(NativeEngine.Mode.OPUS,"opus");}
    @Test public void vorbis()throws Exception{mode(NativeEngine.Mode.VORBIS,"vorbis");}
    @Test public void m4aCopy()throws Exception{mode(NativeEngine.Mode.M4A_COPY,"aac");}
    @Test public void mp4Copy()throws Exception{mode(NativeEngine.Mode.MP4_COPY,"mpeg4");}
    @Test public void mkvCopy()throws Exception{mode(NativeEngine.Mode.MKV_COPY,"mpeg4");}
    @Test public void mpeg4()throws Exception{mode(NativeEngine.Mode.MP4_MPEG4,"mpeg4");}
    @Test public void vp9()throws Exception{mode(NativeEngine.Mode.VP9,"vp9");}
    @Test public void hevc()throws Exception{mode(NativeEngine.Mode.HEVC,"hevc");}
    @Test public void av1()throws Exception{mode(NativeEngine.Mode.AV1,"av1");}
    @Test public void vp9Mkv()throws Exception{mode(NativeEngine.Mode.VP9_MKV,"vp9");}
    @Test public void alac()throws Exception{mode(NativeEngine.Mode.ALAC,"alac");}
    @Test public void aiff()throws Exception{mode(NativeEngine.Mode.AIFF,"pcm_s16be");}
    @Test public void ac3()throws Exception{mode(NativeEngine.Mode.AC3,"ac3");}
    @Test public void wma()throws Exception{mode(NativeEngine.Mode.WMA,"wmav2");}
    @Test public void avi()throws Exception{mode(NativeEngine.Mode.AVI,"mpeg4");}
    @Test public void mov()throws Exception{mode(NativeEngine.Mode.MOV,"mpeg4");}
    @Test public void systemBitratePlanner(){
        assertTrue(ConversionRouter.bitrate(1920,1080,30,0,false)>ConversionRouter.bitrate(1920,1080,30,2,false));
        assertTrue(ConversionRouter.bitrate(1920,1080,30,1,false)>ConversionRouter.bitrate(1920,1080,30,1,true));
    }
    @Test public void hevcMp4()throws Exception{mode(NativeEngine.Mode.HEVC_MP4,"hevc");}
    @Test public void smartHevc()throws Exception{
        fixture(true,(root,job,src)->{
            File dest=new File(root,"smart-hevc.mkv");
            SmartNative.Result r=SmartNative.convert(job,src,dest,NativeEngine.Mode.HEVC,.90,s->{});
            assertTrue(dest.isFile()&&dest.length()<src.length());
            assertTrue(r.score.mean>=.90);
            assertEquals(24,r.score.frames);
        });
    }
    @Test public void autoCompression()throws Exception{
        fixture(true,(root,job,src)->{
            File dest=new File(root,"auto.mkv");
            AutoCompression.Result r=AutoCompression.convert(job,src,dest,NativeEngine.Mode.AUTO_MKV,.90,s->{});
            assertTrue(dest.isFile()&&dest.length()<src.length());
            assertTrue(r.quality.score.mean>=.90);
            assertEquals(24,r.quality.score.frames);
            assertEquals(dest.length(),r.bytes);
            assertTrue(r.mode==NativeEngine.Mode.HEVC||r.mode==NativeEngine.Mode.VP9_MKV);
        });
    }
    @Test public void smartCompression()throws Exception{
        fixture(true,(root,job,src)->{
            File dest=new File(root,"result.webm");
            SmartNative.Result r=SmartNative.convert(job,src,dest,NativeEngine.Mode.VP9,.90,s->{});
            assertTrue(dest.isFile()&&dest.length()<src.length());
            assertTrue(r.score.mean>=.90);assertEquals(24,r.score.frames);
        });
    }
}
