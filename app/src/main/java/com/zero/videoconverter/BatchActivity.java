package com.zero.videoconverter;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.*;
import android.view.View;
import android.view.WindowInsets;
import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;

public final class BatchActivity extends Activity {
    private final ArrayList<Uri> inputs=new ArrayList<>();
    private Uri folder;
    private volatile boolean stopped;
    private volatile NativeEngine.Job active;
    private boolean busy,destroyed;
    private TextView status,log;
    private Spinner modes,quality;
    private CheckBox smart,smaller;
    private Button select,choose,start,cancel;
    private ProgressBar progress;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.addView(root);
        TextView title=new TextView(this);title.setText("Batch conversion");title.setTextSize(26);root.addView(title);
        status=new TextView(this);status.setText("Choose multiple files and an output folder. Keep this screen open.");root.addView(status);
        select=button(root,"Choose media files",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),1));
        choose=button(root,"Choose output folder",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION),2));
        modes=new Spinner(this);modes.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,NativeEngine.Mode.values()));root.addView(modes);
        quality=new Spinner(this);quality.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"High","Balanced","Small"}));quality.setSelection(1);root.addView(quality);
        smart=new CheckBox(this);smart.setText("Smart HEVC/VP9 (SSIM 0.98)");root.addView(smart);
        smaller=new CheckBox(this);smaller.setText("Reject larger outputs");root.addView(smaller);
        start=button(root,"Start queue",v->begin());
        cancel=button(root,"Stop queue",v->{stopped=true;NativeEngine.Job j=active;if(j!=null)j.cancel();status.setText("Stopping…");});
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);root.addView(progress);
        log=new TextView(this);root.addView(log);
        setContentView(scroll);controls();
    }
    private Button button(LinearLayout r,String text,View.OnClickListener l){Button b=new Button(this);b.setText(text);b.setOnClickListener(l);r.addView(b);return b;}
    private void controls(){
        select.setEnabled(!busy);choose.setEnabled(!busy);modes.setEnabled(!busy);quality.setEnabled(!busy);smart.setEnabled(!busy);smaller.setEnabled(!busy);
        start.setEnabled(!busy&&!inputs.isEmpty()&&folder!=null);cancel.setEnabled(busy);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||busy)return;
        if(request==1){
            LinkedHashSet<Uri> unique=new LinkedHashSet<>();
            if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++){Uri u=data.getClipData().getItemAt(i).getUri();if(u!=null)unique.add(u);}
            else if(data.getData()!=null)unique.add(data.getData());
            inputs.clear();inputs.addAll(unique);
        }else if(request==2)folder=data.getData();
        status.setText(inputs.size()+" file(s) selected · "+(folder==null?"choose output folder":"output folder selected"));controls();
    }
    private void begin(){
        if(busy||inputs.isEmpty()||folder==null)return;
        final NativeEngine.Mode mode=(NativeEngine.Mode)modes.getSelectedItem();
        final boolean adaptive=smart.isChecked()||mode==NativeEngine.Mode.AUTO_MKV,reject=smaller.isChecked();final int q=quality.getSelectedItemPosition();
        if(adaptive&&!AutoCompression.isSmartMode(mode)){status.setText("Smart mode requires HEVC or VP9");return;}
        final List<Uri> tasks=new ArrayList<>(inputs);final Uri tree=folder;
        busy=true;stopped=false;log.setText("");progress.setMax(tasks.size());progress.setProgress(0);controls();
        new Thread(()->{
            int ok=0,failed=0,finished=0;
            for(int index=0;index<tasks.size()&&!stopped;index++){
                final int number=index+1;
                NativeEngine.Job job=new NativeEngine.Job();active=job;
                if(stopped)job.cancel();
                File work=new File(getCacheDir(),"batch-"+UUID.randomUUID());
                File src=new File(work,"source.media"),dest=new File(work,"converted."+mode.extension);
                Uri target=null;
                boolean published=false;
                try{
                    job.check();
                    if(!work.mkdir())throw new IOException("Cannot create work directory");
                    update("File "+number+"/"+tasks.size()+" · importing");
                    try(InputStream in=getContentResolver().openInputStream(tasks.get(index));OutputStream out=new FileOutputStream(src)){
                        if(in==null)throw new IOException("Cannot read media");transfer(in,out,job);
                    }
                    update("File "+number+"/"+tasks.size()+" · converting");
                    if(adaptive)AutoCompression.convert(job,src,dest,mode,.98,m->update("File "+number+"/"+tasks.size()+" · "+m));
                    else job.convert(src,dest,mode,q,reject);
                    job.check();
                    Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
                    String filename="converted-"+UUID.randomUUID()+"."+mode.extension;
                    target=DocumentsContract.createDocument(getContentResolver(),parent,mode.mime,filename);
                    if(target==null)throw new IOException("Output provider rejected new document");
                    try(InputStream in=new FileInputStream(dest);OutputStream out=getContentResolver().openOutputStream(target,"w")){
                        if(out==null)throw new IOException("Cannot open new output");transfer(in,out,job);out.flush();
                    }
                    job.check();published=true;ok++;
                    append("#"+number+" saved "+filename+" ("+dest.length()+" bytes)");
                }catch(CancellationException e){append("#"+number+" cancelled");}
                catch(Exception|LinkageError e){failed++;append("#"+number+" failed: "+e.getMessage());}
                finally{
                    if(target!=null&&!published){
                        try{if(!DocumentsContract.deleteDocument(getContentResolver(),target))append("#"+number+" partial output may remain");}
                        catch(Exception cleanup){append("#"+number+" partial output may remain");}
                    }
                    src.delete();dest.delete();work.delete();active=null;
                }
                finished++;final int done=finished;runOnUiThread(()->{if(!destroyed)progress.setProgress(done);});
            }
            final String summary=(stopped?"Stopped":"Queue complete")+" · "+ok+" saved · "+failed+" failed · "+(tasks.size()-finished)+" not started";
            runOnUiThread(()->{busy=false;if(!destroyed){status.setText(summary);controls();}});
        },"conversion-queue").start();
    }
    private void update(String s){runOnUiThread(()->{if(!destroyed&&!stopped)status.setText(s);});}
    private void append(String s){runOnUiThread(()->{if(!destroyed)log.append(s+"\n");});}
    private static void transfer(InputStream in,OutputStream out,NativeEngine.Job job)throws IOException{
        byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1){job.check();out.write(b,0,n);}job.check();
    }
    @Override protected void onDestroy(){destroyed=true;stopped=true;NativeEngine.Job j=active;if(j!=null)j.cancel();super.onDestroy();}
}
