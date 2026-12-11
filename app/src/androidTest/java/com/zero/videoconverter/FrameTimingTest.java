package com.zero.videoconverter;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.concurrent.CancellationException;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class FrameTimingTest {
    private String json(String... times){
        StringBuilder b=new StringBuilder("{\"frames\":[");
        for(int i=0;i<times.length;i++){if(i>0)b.append(",");b.append("{\"best_effort_timestamp_time\":\"").append(times[i]).append("\"}");}
        return b.append("]}").toString();
    }
    private double[] parse(String text,int max)throws Exception{return SmartNative.parseTimes(new NativeEngine.Job(),new StringReader(text),max);}
    @Test public void normalizeTiming()throws Exception{assertArrayEquals(new double[]{0,.04,.10},parse(json("5","5.04","5.10"),10),.000001);}
    @Test public void rejectDuplicate()throws Exception{try{parse(json("1","1"),10);fail("Duplicate");}catch(IOException expected){}}
    @Test public void rejectBudgetOverflow()throws Exception{try{parse(json("1","2"),1);fail("Budget");}catch(IOException expected){}}
    @Test public void rejectMissingTimestamp()throws Exception{try{parse(json("N/A"),10);fail("Missing");}catch(IOException expected){}}
    @Test public void cancellation()throws Exception{
        NativeEngine.Job job=new NativeEngine.Job();job.cancel();
        try{SmartNative.parseTimes(job,new StringReader(json("0")),10);fail("Cancelled");}catch(CancellationException expected){}
    }
}
