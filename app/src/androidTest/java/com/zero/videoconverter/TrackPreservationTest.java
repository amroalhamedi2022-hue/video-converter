package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TrackPreservationTest {
    interface Exercise{void run(File root,NativeEngine.Job job)throws Exception;}
    private void workspace(Exercise exercise)throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"tracks-"+UUID.randomUUID());
        assertTrue(root.mkdir());
        try{exercise.run(root,new NativeEngine.Job());}
        finally{File[] children=root.listFiles();if(children!=null)for(File f:children)f.delete();root.delete();}
    }
    private File multitrack(File root,NativeEngine.Job job)throws Exception{
        File srt=new File(root,"arabic.srt"),meta=new File(root,"chapters.txt"),src=new File(root,"input.mkv");
        Files.write(srt.toPath(),"1\n00:00:00,100 --> 00:00:00,900\nمرحبا بالعالم\n".getBytes(StandardCharsets.UTF_8));
        Files.write(meta.toPath(),";FFMETADATA1\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=0\nEND=1000\ntitle=Introduction\n".getBytes(StandardCharsets.UTF_8));
        job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24",
            "-f","lavfi","-i","sine=frequency=440","-f","lavfi","-i","sine=frequency=660","-i",srt.getAbsolutePath(),"-f","ffmetadata","-i",meta.getAbsolutePath(),
            "-t","1","-map","0:v","-map","1:a","-map","2:a","-map","3:s","-map_chapters","4","-c:v","ffv1","-pix_fmt","yuv420p","-colorspace","smpte170m",
            "-c:a","flac","-c:s","srt","-metadata:s:a:0","language=ara","-metadata:s:a:1","language=eng","-metadata:s:s:0","language=ara","-disposition:s:0","forced",src.getAbsolutePath()});
        return src;
    }
    @Test public void preserveAudioSubtitleChapters()throws Exception{
        workspace((root,job)->{
            File src=multitrack(root,job),out=new File(root,"result.mkv");
            job.convert(src,out,NativeEngine.Mode.VP9_MKV,1,false);
            JSONObject info=job.probe(out);
            assertEquals(2,NativeEngine.trackCount(info,"audio"));
            assertEquals(1,NativeEngine.trackCount(info,"subtitle"));
            assertEquals(1,info.getJSONArray("chapters").length());
            assertEquals("flac",NativeEngine.tracks(info,"audio").get(0).getString("codec_name"));
            File text=new File(root,"out.srt");
            job.execute(new String[]{"-nostdin","-v","error","-i",out.getAbsolutePath(),"-map","0:s:0","-c:s","srt",text.getAbsolutePath()});
            assertTrue(new String(Files.readAllBytes(text.toPath()),StandardCharsets.UTF_8).contains("مرحبا بالعالم"));
        });
    }
    @Test public void smartPreservesTracks()throws Exception{
        workspace((root,job)->{
            File src=multitrack(root,job),out=new File(root,"smart.mkv");
            SmartNative.Result r=SmartNative.convert(job,src,out,NativeEngine.Mode.VP9_MKV,.90,s->{});
            assertTrue(out.length()<src.length());assertTrue(r.score.mean>=.90);
            NativeEngine.verifyMkv(job.probe(src),job.probe(out),false);
        });
    }
    @Test public void av1Smart()throws Exception{
        workspace((root,job)->{
            File src=multitrack(root,job),out=new File(root,"av1.mkv");
            SmartNative.Result r=SmartNative.convert(job,src,out,NativeEngine.Mode.AV1,.90,s->{});
            assertTrue(out.length()<src.length());assertTrue(r.score.mean>=.90);
            NativeEngine.verifyMkv(job.probe(src),job.probe(out),false);
        });
    }
    @Test public void highBitDepthHdrRemux()throws Exception{
        workspace((root,job)->{
            File src=new File(root,"hdr.mkv"),out=new File(root,"copy.mkv");
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-t","1","-c:v","ffv1","-pix_fmt","yuv420p10le",
                "-color_primaries","bt2020","-color_trc","smpte2084","-colorspace","bt2020nc",src.getAbsolutePath()});
            job.convert(src,out,NativeEngine.Mode.MKV_COPY,1,false);
            JSONObject v=SmartNative.video(job.probe(out));
            assertEquals("yuv420p10le",v.getString("pix_fmt"));assertEquals("smpte2084",v.getString("color_transfer"));
        });
    }
    @Test public void rejectUnsafeHdrEncode()throws Exception{
        workspace((root,job)->{
            File src=new File(root,"hdr.mkv"),out=new File(root,"bad.mkv");
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-t","1","-c:v","ffv1","-pix_fmt","yuv420p10le","-color_trc","smpte2084",src.getAbsolutePath()});
            try{job.convert(src,out,NativeEngine.Mode.VP9_MKV,1,false);fail("HDR must be rejected by SDR path");}
            catch(IllegalArgumentException expected){assertFalse(out.exists());assertTrue(src.exists());}
        });
    }
}
