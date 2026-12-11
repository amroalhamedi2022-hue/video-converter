package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TargetSizeTest {
    @Test public void planner(){
        assertEquals(1250000L,TargetSize.parseMB("1.25"));
        assertEquals(.98,TargetSize.threshold(1),0);
        assertTrue(TargetSize.threshold(0)>TargetSize.threshold(2));
        long rate=TargetSize.initialRate(100000,12000,4);
        assertTrue(rate>16000);
        assertTrue(TargetSize.nextRate(rate,125000,100000,12000)<rate);
    }
    @Test public void rejectImpossibleBudget(){
        try{TargetSize.initialRate(32768,32000,60);fail("Expected rejection");}
        catch(IllegalArgumentException expected){}
    }
    @Test public void targetEncode()throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"target-test-"+UUID.randomUUID());
        assertTrue(root.mkdir());
        File source=new File(root,"source.mkv"),out=new File(root,"result.mkv");NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-f","lavfi","-i","sine=frequency=440","-t","4","-c:v","ffv1","-pix_fmt","yuv420p","-colorspace","smpte170m","-c:a","aac",source.getAbsolutePath()});
            long original=source.length();
            TargetSize.convert(job,source,out,100000,true,msg->{});
            assertTrue(out.length()>0&&out.length()<=100000&&out.length()<original);
            assertEquals(original,source.length());
            assertEquals("vp9",SmartNative.video(job.probe(out)).getString("codec_name"));
            NativeEngine.verifyMkv(job.probe(source),job.probe(out),false);
        }finally{File[] children=root.listFiles();if(children!=null)for(File child:children)child.delete();root.delete();}
    }
    @Test public void rejectExistingOutput()throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"target-existing-"+UUID.randomUUID());
        assertTrue(root.mkdir());File out=new File(root,"result.mkv");
        try{
            try(FileOutputStream stream=new FileOutputStream(out)){stream.write(42);}
            try{TargetSize.convert(new NativeEngine.Job(),new File(root,"source.mkv"),out,100000,false,s->{});fail("Must reject overwrite");}
            catch(IOException expected){assertEquals(1,out.length());}
        }finally{out.delete();root.delete();}
    }
}
