package com.zero.videoconverter;

import android.content.*;
import android.os.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

final class HevcProcess {
    static synchronized void encode(NativeEngine.Job job,String[] args)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("HEVC must run off the UI thread");
        Context context=EngineApplication.context();
        CountDownLatch connected=new CountDownLatch(1),answered=new CountDownLatch(1),dead=new CountDownLatch(1);
        AtomicReference<IBinder> remote=new AtomicReference<>();
        AtomicReference<Bundle> answer=new AtomicReference<>();
        IBinder.DeathRecipient death=()->{dead.countDown();connected.countDown();};
        Messenger reply=new Messenger(new Handler(Looper.getMainLooper(),msg->{
            if(msg.what!=HevcWorkerService.RESULT)return false;
            answer.set(msg.getData());answered.countDown();return true;
        }));
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,IBinder binder){
                // Never adopt a replacement process after the first connection.
                if(!remote.compareAndSet(null,binder))return;
                try{binder.linkToDeath(death,0);}catch(RemoteException e){dead.countDown();}
                connected.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name){dead.countDown();connected.countDown();}
            @Override public void onBindingDied(ComponentName name){dead.countDown();connected.countDown();}
            @Override public void onNullBinding(ComponentName name){dead.countDown();connected.countDown();}
        };
        boolean bound=false;
        try{
            job.check();
            bound=context.bindService(new Intent(context,HevcWorkerService.class),connection,Context.BIND_AUTO_CREATE);
            if(!bound)throw new IOException("Cannot bind isolated HEVC worker");
            long deadline=android.os.SystemClock.elapsedRealtime()+15000;
            while(!connected.await(200,TimeUnit.MILLISECONDS)){
                job.check();if(android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("HEVC worker connection timeout");
            }
            job.check();
            IBinder binder=remote.get();
            if(binder==null||dead.getCount()==0)throw new IOException("HEVC worker unavailable");
            Messenger worker=new Messenger(binder);
            Message request=Message.obtain(null,HevcWorkerService.RUN);request.replyTo=reply;
            Bundle payload=new Bundle();payload.putStringArray("args",args);request.setData(payload);worker.send(request);
            while(!answered.await(200,TimeUnit.MILLISECONDS)){
                job.check();
                if(dead.getCount()==0)throw new IOException("Native HEVC worker crashed; application retained");
            }
            job.check();
            Bundle result=answer.get();
            if(result==null||!result.getBoolean("success"))throw new IOException("HEVC failed: "+(result==null?"no result":result.getString("detail")));
        }finally{
            IBinder binder=remote.get();
            if(binder!=null){
                // Terminate this dedicated process even on a failed command. A fresh
                // process is required for every Kvazaar invocation.
                if(dead.getCount()!=0)try{new Messenger(binder).send(Message.obtain(null,HevcWorkerService.TERMINATE));}catch(RemoteException ignored){}
                boolean exited=dead.await(10,TimeUnit.SECONDS);
                try{binder.unlinkToDeath(death,0);}catch(java.util.NoSuchElementException ignored){}
                if(!exited)android.util.Log.w("VideoEngine","HEVC worker death acknowledgement timed out");
            }
            if(bound)context.unbindService(connection);
        }
    }
}
