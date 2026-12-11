package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import android.os.ParcelFileDescriptor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.*;
import java.io.*;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HighDepthTest {
    private void exercise(String tr,String matrix,String primaries)throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"depth-"+UUID.randomUUID());
        assertTrue(root.mkdir());File src=new File(root,"input.mkv"),out=new File(root,"out.mkv");NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-t","1","-c:v","ffv1","-pix_fmt","yuv420p10le","-colorspace",matrix,"-color_primaries",primaries,"-color_trc",tr,"-color_range","tv",src.getAbsolutePath()});
            job.convert(src,out,NativeEngine.Mode.AV1_10,1,false);
            JSONObject v=SmartNative.video(job.probe(out));assertEquals("yuv420p10le",v.getString("pix_fmt"));assertEquals(tr,v.getString("color_transfer"));
            assertEquals(matrix,v.getString("color_space"));assertEquals(primaries,v.getString("color_primaries"));
        }finally{File[] children=root.listFiles();if(children!=null)for(File child:children)child.delete();root.delete();}
    }
    @Test public void sdr10()throws Exception{exercise("bt709","bt709","bt709");}
    @Test public void pq10()throws Exception{exercise("smpte2084","bt2020nc","bt2020");}
    @Test public void hlg10()throws Exception{exercise("arib-std-b67","bt2020nc","bt2020");}
    @Test public void advancedSideDataRejected()throws Exception{
        JSONObject v=new JSONObject("{\"pix_fmt\":\"yuv420p10le\",\"color_space\":\"bt2020nc\",\"color_primaries\":\"bt2020\",\"color_transfer\":\"smpte2084\",\"color_range\":\"tv\",\"side_data_list\":[{\"side_data_type\":\"Mastering display metadata\"}]}");
        try{HighDepth.validateVideo(v);fail("Advanced side data must be rejected");}catch(IllegalArgumentException expected){}
    }
    @Test public void descriptorProbe()throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"fd-"+UUID.randomUUID());assertTrue(root.mkdir());
        File src=new File(root,"audio.wav");NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","sine=frequency=440","-t","1","-c:a","pcm_s16le",src.getAbsolutePath()});
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(src,ParcelFileDescriptor.MODE_READ_ONLY)){
                JSONObject info=job.probe(new File("/proc/self/fd/"+fd.getFd()));
                assertEquals(1,NativeEngine.trackCount(info,"audio"));
                assertTrue(MediaInfoActivity.format(info,fd.getStatSize()).contains("pcm_s16le"));
            }
        }finally{src.delete();root.delete();}
    }
}
