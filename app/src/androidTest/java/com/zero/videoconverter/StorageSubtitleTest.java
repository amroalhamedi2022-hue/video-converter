package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import android.content.Context;
import android.net.Uri;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class StorageSubtitleTest {
    @Test public void spaceGuard()throws Exception{
        SafeStorage.requireSpace(SafeStorage.RESERVE+100,100);
        try{SafeStorage.requireSpace(SafeStorage.RESERVE+100,101);fail("Insufficient space");}catch(IOException expected){}
    }
    @Test public void stageAndPublish()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(c.getCacheDir(),"storage-"+UUID.randomUUID());assertTrue(root.mkdir());
        File src=new File(root,"source.bin"),staged=new File(root,"staged.bin"),out=new File(root,"output.bin");
        try{
            byte[] payload=new byte[256*1024+13];new java.util.Random(7).nextBytes(payload);Files.write(src.toPath(),payload);
            assertEquals(payload.length,SafeStorage.stage(c.getContentResolver(),Uri.fromFile(src),staged,new NativeEngine.Job()));
            SafeStorage.publish(c.getContentResolver(),staged,Uri.fromFile(out),null);
            assertArrayEquals(payload,Files.readAllBytes(out.toPath()));assertArrayEquals(payload,Files.readAllBytes(src.toPath()));
        }finally{src.delete();staged.delete();out.delete();root.delete();}
    }
    @Test public void subtitleRoundTrip()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(c.getCacheDir(),"subtitle-"+UUID.randomUUID());assertTrue(root.mkdir());
        File src=new File(root,"source.mkv"),srt=new File(root,"arabic.srt"),mux=new File(root,"mux.mkv"),extracted=new File(root,"extracted.srt");
        NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-t","1","-c:v","ffv1",src.getAbsolutePath()});
            Files.write(srt.toPath(),"1\n00:00:00,100 --> 00:00:00,800\nمرحبا بالعالم\n".getBytes(StandardCharsets.UTF_8));
            MediaTools.run(job,src,srt,mux,MediaTools.Operation.SUBTITLE_ADD,0,0);
            assertEquals(1,NativeEngine.trackCount(job.probe(mux),"subtitle"));
            MediaTools.run(job,mux,null,extracted,MediaTools.Operation.SUBTITLE_EXTRACT,1,0);
            assertTrue(new String(Files.readAllBytes(extracted.toPath()),StandardCharsets.UTF_8).contains("مرحبا بالعالم"));
            assertEquals("ffv1",SmartNative.video(job.probe(mux)).getString("codec_name"));
        }finally{src.delete();srt.delete();mux.delete();extracted.delete();root.delete();}
    }
}
