package com.zero.videoconverter;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import org.json.*;
import java.io.*;
import java.util.concurrent.CancellationException;

public final class BatchService extends Service {
    static final String START="com.zero.videoconverter.START_QUEUE",STOP="com.zero.videoconverter.STOP_QUEUE";
    static volatile boolean running;
    private volatile boolean stopped;
    private volatile NativeEngine.Job active;
    private Thread worker;
    private static final int NOTIFICATION=103;
    private Notification notification(String msg){
        Intent open=new Intent(this,BatchActivity.class);
        PendingIntent show=PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,BatchService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,"conversion").setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Video Converter").setContentText(msg).setOnlyAlertOnce(true).setOngoing(true)
            .setContentIntent(show).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
    }
    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("conversion","Media conversion",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){cancel();if(worker==null)stopSelf();return START_NOT_STICKY;}
        if(worker!=null)return START_NOT_STICKY;
        Notification n=notification("Preparing queue");
        if(Build.VERSION.SDK_INT>=35)startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
        else if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIFICATION,n);
        stopped=false;running=true;worker=new Thread(this::process,"persistent-media-queue");worker.start();
        return START_NOT_STICKY;
    }
    private void cancel(){stopped=true;NativeEngine.Job j=active;if(j!=null)j.cancel();}
    private void update(JSONObject queue,String status)throws JSONException{
        queue.put("status",status);BatchStore.write(this,queue);
        getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(status));
    }
    private void process(){
        JSONObject q=null;
        try{
            q=BatchStore.read(this);if(q==null)return;
            JSONArray entries=q.getJSONArray("entries");
            NativeEngine.Mode mode=NativeEngine.Mode.valueOf(q.getString("mode"));
            Uri tree=Uri.parse(q.getString("folder"));
            Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            for(int i=0;i<entries.length()&&!stopped;i++){
                JSONObject e=entries.getJSONObject(i);
                String state=e.getString("state");
                if(state.equals("DONE")||state.equals("FAILED"))continue;
                // If the process died during publication, do not delete a possibly
                // complete document or silently duplicate it.
                if(state.equals("PUBLISHING")){
                    e.put("state","FAILED");e.put("detail","Interrupted while saving; check output folder before retrying.");BatchStore.write(this,q);continue;
                }
                NativeEngine.Job job=new NativeEngine.Job();active=job;if(stopped)job.cancel();
                String workId=q.getString("id")+"-"+i;
                File work=new File(getCacheDir(),"queue-"+workId),src=new File(work,"source.media"),dest=new File(work,"result."+mode.extension);
                Uri created=null;boolean published=false;
                try{
                    clean(work);if(!work.mkdir())throw new IOException("Cannot create queue workspace");
                    e.put("state","RUNNING");e.remove("detail");update(q,"File "+(i+1)+"/"+entries.length()+" · importing");
                    try(InputStream in=getContentResolver().openInputStream(Uri.parse(e.getString("source")));OutputStream out=new FileOutputStream(src)){
                        if(in==null)throw new IOException("Cannot open input");transfer(in,out,job);
                    }
                    update(q,"File "+(i+1)+"/"+entries.length()+" · converting");
                    if(q.getBoolean("smart")||mode==NativeEngine.Mode.AUTO_MKV)AutoCompression.convert(job,src,dest,mode,.98,msg->{});
                    else job.convert(src,dest,mode,q.getInt("quality"),q.getBoolean("smaller"));
                    job.check();
                    e.put("state","PUBLISHING");update(q,"File "+(i+1)+"/"+entries.length()+" · saving");
                    created=DocumentsContract.createDocument(getContentResolver(),parent,mode.mime,e.getString("name"));
                    if(created==null)throw new IOException("Cannot create output document");
                    e.put("output",created.toString());BatchStore.write(this,q);
                    try(InputStream in=new FileInputStream(dest);OutputStream out=getContentResolver().openOutputStream(created,"w")){
                        if(out==null)throw new IOException("Cannot open output");transfer(in,out,job);out.flush();
                    }
                    job.check();e.put("state","DONE");e.put("detail",dest.length()+" bytes");BatchStore.write(this,q);published=true;
                }catch(CancellationException ex){
                    e.put("state",created==null?"PENDING":"FAILED");e.put("detail","Stopped");BatchStore.write(this,q);
                }catch(Exception|LinkageError ex){
                    e.put("state","FAILED");e.put("detail",String.valueOf(ex.getMessage()));BatchStore.write(this,q);
                }finally{
                    if(created!=null&&!published){
                        try{if(!DocumentsContract.deleteDocument(getContentResolver(),created))throw new IOException("Delete refused");}
                        catch(Exception ex){e.put("detail",e.optString("detail")+" · partial output may remain");BatchStore.write(this,q);}
                    }
                    clean(work);active=null;
                }
            }
            update(q,stopped?"Stopped · resume remaining files":"Queue finished");
        }catch(Exception|LinkageError e){
            if(q!=null)try{update(q,"Queue error: "+e.getMessage());}catch(Exception ignored){}
        }finally{
            new Handler(Looper.getMainLooper()).post(()->{worker=null;running=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();});
        }
    }
    private static void clean(File f){
        File[] children=f.listFiles();if(children!=null)for(File child:children)clean(child);f.delete();
    }
    private static void transfer(InputStream in,OutputStream out,NativeEngine.Job job)throws IOException{
        byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1){job.check();out.write(b,0,n);}job.check();
    }
    @Override public void onTimeout(int startId,int fgsType){cancel();stopSelf(startId);}
    @Override public void onDestroy(){cancel();super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
