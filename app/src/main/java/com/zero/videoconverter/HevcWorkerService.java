package com.zero.videoconverter;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import com.arthenica.ffmpegkit.*;

public final class HevcWorkerService extends Service {
    static final int RUN=1,RESULT=2,TERMINATE=3;
    private boolean used;
    private final Messenger endpoint=new Messenger(new Handler(Looper.getMainLooper(),msg->{
        if(msg.what==TERMINATE){android.os.Process.killProcess(android.os.Process.myPid());return true;}
        if(msg.what!=RUN)return false;
        if(used){respond(msg.replyTo,false,"HEVC worker already used");return true;}
        used=true;
        final String[] args=msg.getData().getStringArray("args");final Messenger reply=msg.replyTo;
        new Thread(()->{
            try{
                if(args==null)throw new IllegalArgumentException("Missing encoding request");
                FFmpegSession s=FFmpegKit.executeWithArguments(args);
                respond(reply,ReturnCode.isSuccess(s.getReturnCode()),NativeEngine.Job.tail(s.getOutput()));
            }catch(Exception|LinkageError e){respond(reply,false,String.valueOf(e.getMessage()));}
        },"single-hevc-encode").start();
        return true;
    }));
    private static void respond(Messenger reply,boolean ok,String detail){
        if(reply==null){android.os.Process.killProcess(android.os.Process.myPid());return;}
        Message m=Message.obtain(null,RESULT);Bundle b=new Bundle();b.putBoolean("success",ok);b.putString("detail",detail);m.setData(b);
        try{reply.send(m);}catch(RemoteException e){android.os.Process.killProcess(android.os.Process.myPid());}
    }
    @Override public IBinder onBind(Intent intent){return endpoint.getBinder();}
    @Override public void onDestroy(){super.onDestroy();android.os.Process.killProcess(android.os.Process.myPid());}
}
