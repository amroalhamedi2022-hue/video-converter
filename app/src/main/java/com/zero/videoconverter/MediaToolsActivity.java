package com.zero.videoconverter;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.util.UUID;

public final class MediaToolsActivity extends Activity {
    private Uri first,second;private File ready;private MediaTools.Operation readyOp;
    private Spinner operation;private EditText start,end;private TextView status;
    private Button select,select2,run,save,cancel;private NativeEngine.Job active;
    private boolean busy,destroyed;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.addView(root);
        TextView title=new TextView(this);title.setText("Media tools");title.setTextSize(28);root.addView(title);
        status=new TextView(this);status.setText("Local media processing");root.addView(status);
        operation=new Spinner(this);operation.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,MediaTools.Operation.values()));root.addView(operation);
        select=button(root,"Choose video",v->pick(1));select2=button(root,"Choose second video",v->pick(2));
        start=new EditText(this);start.setHint("Start / frame time (seconds)");start.setInputType(8194);start.setText("0");root.addView(start);
        end=new EditText(this);end.setHint("End time (seconds)");end.setInputType(8194);root.addView(end);
        run=button(root,"Process",v->begin());cancel=button(root,"Cancel",v->{if(active!=null)active.cancel();});
        save=button(root,"Save result",v->{if(ready!=null&&!busy)startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(readyOp.mime).putExtra(Intent.EXTRA_TITLE,"edited."+readyOp.extension),3);});
        operation.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){controls();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        setContentView(scroll);controls();
    }
    private Button button(LinearLayout root,String text,View.OnClickListener l){Button b=new Button(this);b.setText(text);b.setOnClickListener(l);root.addView(b);return b;}
    private void pick(int code){boolean srt=code==2&&operation.getSelectedItem()==MediaTools.Operation.SUBTITLE_ADD;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(srt?"*/*":"video/*").addCategory(Intent.CATEGORY_OPENABLE),code);}
    private void controls(){
        MediaTools.Operation op=(MediaTools.Operation)operation.getSelectedItem();
        boolean merge=op==MediaTools.Operation.MERGE||op==MediaTools.Operation.SUBTITLE_ADD,trim=op==MediaTools.Operation.TRIM;
        select2.setText(op==MediaTools.Operation.SUBTITLE_ADD?"Choose SRT subtitle":"Choose second video");
        start.setHint(op==MediaTools.Operation.SUBTITLE_EXTRACT?"Subtitle track number (starts at 1)":"Start / frame time (seconds)");
        select2.setVisibility(merge?View.VISIBLE:View.GONE);start.setVisibility(trim||op==MediaTools.Operation.FRAME||op==MediaTools.Operation.SUBTITLE_EXTRACT?View.VISIBLE:View.GONE);end.setVisibility(trim?View.VISIBLE:View.GONE);
        select.setEnabled(!busy);select2.setEnabled(!busy);operation.setEnabled(!busy);start.setEnabled(!busy);end.setEnabled(!busy);
        run.setEnabled(!busy&&first!=null&&(!merge||second!=null)&&ready==null);save.setEnabled(!busy&&ready!=null);cancel.setEnabled(active!=null);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null||busy)return;
        if(req==1||req==2){
            if(ready!=null)ready.delete();ready=null;
            if(req==1)first=data.getData();else second=data.getData();
            status.setText("Video selected");controls();
        }else if(req==3&&ready!=null){
            File file=ready;Uri uri=data.getData();busy=true;controls();
            new Thread(()->{
                boolean ok=false;String msg;
                try{
                    if(uri.equals(first)||uri.equals(second))throw new IOException("Refusing to replace input");
                    SafeStorage.publish(getContentResolver(),file,uri,null);ok=true;msg="Saved and verified (SHA-256)";
                }catch(Exception e){msg="Save failed; result retained. "+e.getMessage();}
                final boolean saved=ok;final String message=msg;runOnUiThread(()->{busy=false;if(saved||destroyed){file.delete();ready=null;}if(!destroyed){status.setText(message);controls();}});
            }).start();
        }
    }
    private static void copy(InputStream in,OutputStream out,NativeEngine.Job job)throws IOException{
        byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1){if(job!=null)job.check();out.write(b,0,n);}if(job!=null)job.check();
    }
    private void stage(Uri uri,File f,NativeEngine.Job job)throws IOException{
        try{SafeStorage.stage(getContentResolver(),uri,f,job);}catch(IOException e){throw e;}catch(Exception e){throw new IOException(e);}
    }
    private void begin(){
        if(busy||first==null||BatchService.running)return;
        final MediaTools.Operation op=(MediaTools.Operation)operation.getSelectedItem();final Uri a=first,b=second;
        final double from,to;
        try{from=op==MediaTools.Operation.TRIM||op==MediaTools.Operation.FRAME||op==MediaTools.Operation.SUBTITLE_EXTRACT?Double.parseDouble(start.getText().toString()):0;to=op==MediaTools.Operation.TRIM?Double.parseDouble(end.getText().toString()):0;}
        catch(NumberFormatException e){status.setText("Enter valid seconds");return;}
        NativeEngine.Job job=new NativeEngine.Job();active=job;busy=true;controls();status.setText("Processing…");
        new Thread(()->{
            File work=new File(getCacheDir(),"tools-"+UUID.randomUUID()),src=new File(work,"first.media"),other=new File(work,"second.media"),out=new File(work,"out."+op.extension);
            File published=null;String message;
            try{
                if(!work.mkdir())throw new IOException("Cannot create workspace");stage(a,src,job);
                if(op==MediaTools.Operation.MERGE||op==MediaTools.Operation.SUBTITLE_ADD)stage(b,other,job);
                MediaTools.run(job,src,(op==MediaTools.Operation.MERGE||op==MediaTools.Operation.SUBTITLE_ADD)?other:null,out,op,from,to);
                File target=new File(getCacheDir(),"edited-"+UUID.randomUUID()+"."+op.extension);
                if(!out.renameTo(target))throw new IOException("Cannot publish result");published=target;message="Verified result · "+target.length()+" bytes";
            }catch(Exception|LinkageError e){message=String.valueOf(e.getMessage());}
            finally{src.delete();other.delete();out.delete();work.delete();}
            final File file=published;final String msg=message;
            runOnUiThread(()->{active=null;busy=false;if(destroyed||job.cancelled){if(file!=null)file.delete();if(!destroyed){status.setText("Cancelled");controls();}return;}ready=file;readyOp=op;status.setText(msg);controls();});
        },"media-tools").start();
    }
    @Override protected void onDestroy(){destroyed=true;if(active!=null)active.cancel();if(ready!=null&&!busy)ready.delete();super.onDestroy();}
}
