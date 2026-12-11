package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MediaToolsTest {
    private void exercise(MediaTools.Operation op)throws Exception{
        File root=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"tools-test-"+UUID.randomUUID());assertTrue(root.mkdir());
        File first=new File(root,"source.mkv"),second=new File(root,"second.mkv"),out=new File(root,"out."+op.extension);
        NativeEngine.Job job=new NativeEngine.Job();
        try{
            job.execute(new String[]{"-nostdin","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24","-f","lavfi","-i","sine=frequency=440","-t","2","-pix_fmt","yuv420p","-colorspace","smpte170m","-c:v","mpeg4","-c:a","aac",first.getAbsolutePath()});
            if(op==MediaTools.Operation.MERGE)java.nio.file.Files.copy(first.toPath(),second.toPath());
            long bytes=first.length();
            MediaTools.run(job,first,op==MediaTools.Operation.MERGE?second:null,out,op,.5,1.5);
            assertTrue(out.isFile()&&out.length()>0);
            assertEquals(bytes,first.length());
        }finally{File[] children=root.listFiles();if(children!=null)for(File child:children)child.delete();root.delete();}
    }
    @Test public void trim()throws Exception{exercise(MediaTools.Operation.TRIM);}
    @Test public void merge()throws Exception{exercise(MediaTools.Operation.MERGE);}
    @Test public void rotateRight()throws Exception{exercise(MediaTools.Operation.ROTATE_RIGHT);}
    @Test public void rotateLeft()throws Exception{exercise(MediaTools.Operation.ROTATE_LEFT);}
    @Test public void mute()throws Exception{exercise(MediaTools.Operation.MUTE);}
    @Test public void frame()throws Exception{exercise(MediaTools.Operation.FRAME);}
}
