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
    @Test public void smartCompression() throws Exception {
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"smarttest-"+UUID.randomUUID());
        assertTrue(root.mkdir());
        File src=new File(root,"source.mkv"), dest=new File(root,"result.webm");
        NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-t","1","-c:v","ffv1","-pix_fmt","yuv420p",src.getAbsolutePath()});
            SmartNative.Result r=SmartNative.convert(job,src,dest,NativeEngine.Mode.VP9,.90,s->{});
            assertTrue(dest.isFile() && dest.length()<src.length());
            assertTrue(r.score.mean>=.90);
            assertEquals(24,r.score.frames);
        }finally{File[] f=root.listFiles();if(f!=null)for(File x:f)x.delete();root.delete();}
    }
    @Test public void localAudioAndVideo() throws Exception {
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"smoke-"+UUID.randomUUID());
        assertTrue(root.mkdir());
        File src=new File(root,"source.mkv"), mp3=new File(root,"sound.mp3"), webm=new File(root,"video.webm"), hevc=new File(root,"hevc.mkv"), copy=new File(root,"copy.mkv");
        NativeEngine.Job job=new NativeEngine.Job();
        try {
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-f","lavfi","-i","sine=frequency=440","-t","1","-c:v","mpeg4","-c:a","aac",src.getAbsolutePath()});
            job.convert(src,mp3,NativeEngine.Mode.MP3,1,false);
            job.convert(src,webm,NativeEngine.Mode.VP9,1,false);
            job.convert(src,hevc,NativeEngine.Mode.HEVC,1,false);
            job.convert(src,copy,NativeEngine.Mode.MKV_COPY,1,false);
            assertTrue(mp3.length()>0 && webm.length()>0 && hevc.length()>0 && copy.length()>0);
        }finally{for(File f:root.listFiles())f.delete();root.delete();}
    }
}
