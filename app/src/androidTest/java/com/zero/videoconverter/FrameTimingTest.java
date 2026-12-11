package com.zero.videoconverter;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.concurrent.CancellationException;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FrameTimingTest {
    private double[] parse(String text,int max)throws Exception{
        return SmartNative.parseTimes(new NativeEngine.Job(),new StringReader(text),max);
    }
    @Test public void normalizeTiming()throws Exception{
        assertArrayEquals(new double[]{0,.04,.10},parse("frame|best_effort_timestamp_time=5.000000\nframe|best_effort_timestamp_time=5.040000\nframe|best_effort_timestamp_time=5.100000\n",10),.000001);
    }
    @Test public void rejectDuplicate()throws Exception{
        try{parse("frame|best_effort_timestamp_time=1\nframe|best_effort_timestamp_time=1\n",10);fail("Duplicate");}catch(IOException expected){}
    }
    @Test public void rejectBudgetOverflow()throws Exception{
        try{parse("frame|best_effort_timestamp_time=1\nframe|best_effort_timestamp_time=2\n",1);fail("Budget");}catch(IOException expected){}
    }
    @Test public void rejectMissingTimestamp()throws Exception{
        try{parse("frame|best_effort_timestamp_time=N/A\n",10);fail("Missing");}catch(IOException expected){}
    }
    @Test public void cancellation()throws Exception{
        NativeEngine.Job job=new NativeEngine.Job();job.cancel();
        try{SmartNative.parseTimes(job,new StringReader("frame|best_effort_timestamp_time=0\n"),10);fail("Cancelled");}catch(CancellationException expected){}
    }
}
