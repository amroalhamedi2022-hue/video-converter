package com.zero.videoconverter;

import android.content.Context;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IntegrationGateTest {
    @Test public void systemH264FromVp9() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(context.getCacheDir(),"route-"+UUID.randomUUID());
        assertTrue(root.mkdir());
        File source=new File(root,"source.webm"),output=new File(root,"output.mp4");
        NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=320x240:rate=24","-t","1","-c:v","libvpx-vp9","-pix_fmt","yuv420p","-colorspace","smpte170m","-threads","2",source.getAbsolutePath()});
            assertTrue("Emulator must expose AVC encoder",ConversionRouter.supports("video/avc",320,240,false));
            assertEquals("Android H.264",ConversionRouter.convert(context,job,source,output,NativeEngine.Mode.MP4_H264,1,false,false,s->{}));
            assertEquals("h264",SmartNative.video(job.probe(output)).getString("codec_name"));
            assertTrue(source.isFile()&&output.length()>0);
        }finally{File[] children=root.listFiles();if(children!=null)for(File f:children)f.delete();root.delete();}
    }
    @Test public void savedQueueRetainsCompletedAndInterruptedStates() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        JSONObject before=BatchStore.create(Arrays.asList(Uri.parse("content://test/input/1"),Uri.parse("content://test/input/2")),Uri.parse("content://test/folder"),NativeEngine.Mode.AUTO_MKV,1,true,true);
        JSONArray entries=before.getJSONArray("entries");
        entries.getJSONObject(0).put("state","DONE");
        entries.getJSONObject(1).put("state","RUNNING");
        assertNotEquals(entries.getJSONObject(0).getString("name"),entries.getJSONObject(1).getString("name"));
        try{
            BatchStore.write(context,before);
            JSONObject after=BatchStore.read(context);
            assertEquals(before.toString(),after.toString());
            assertEquals("DONE",after.getJSONArray("entries").getJSONObject(0).getString("state"));
            assertEquals("RUNNING",after.getJSONArray("entries").getJSONObject(1).getString("state"));
        }finally{context.getSharedPreferences("batch_queue_v1",0).edit().clear().commit();}
    }
    @Test public void cancelledJobCannotStart() throws Exception {
        NativeEngine.Job job=new NativeEngine.Job();job.cancel();
        try{job.execute(new String[]{"-version"});fail("Cancelled job started");}
        catch(java.util.concurrent.CancellationException expected){}
    }
}
