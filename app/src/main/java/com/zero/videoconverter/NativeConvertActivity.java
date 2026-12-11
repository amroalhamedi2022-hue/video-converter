package com.zero.videoconverter;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.CancellationException;

public final class NativeConvertActivity extends Activity {
    private Uri source;
    private File completed;
    private NativeEngine.Mode completedMode;
    private NativeEngine.Job job;
    private boolean busy, destroyed;
    private TextView status;
    private Spinner mode,quality;
    private EditText target;
    private CheckBox smaller,smart;
    private Button pick,start,cancel,save,discard;
    private ProgressBar progress;
    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.addView(root);
        TextView title=new TextView(this);title.setText("Convert & compress");title.setTextSize(26);root.addView(title);
        status=new TextView(this);status.setText("Local conversion. Keep this screen open, or use batch for background work.");root.addView(status);
        pick=button(root,"Choose local media",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),1));
        mode=new Spinner(this);
        String group=getIntent().getStringExtra("category");
        java.util.ArrayList<NativeEngine.Mode> options=new java.util.ArrayList<>();
        for(NativeEngine.Mode candidate:NativeEngine.Mode.values()){
            if("audio".equals(group)&&!candidate.audio)continue;
            if("video".equals(group)&&candidate.audio)continue;
            if("compress".equals(group)&&!AutoCompression.isSmartMode(candidate)&&candidate!=NativeEngine.Mode.TARGET_MKV&&candidate!=NativeEngine.Mode.MP4_FAST&&candidate!=NativeEngine.Mode.AV1_10)continue;
            options.add(candidate);
        }
        mode.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));root.addView(mode);
        if("compress".equals(group)){int index=options.indexOf(NativeEngine.Mode.AUTO_MKV);if(index>=0)mode.setSelection(index);}
        if("audio".equals(group))title.setText("Audio conversion");
        else if("compress".equals(group))title.setText("Compress video");
        quality=new Spinner(this);quality.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"High · Smart SSIM 0.99","Balanced · Smart SSIM 0.98","Small · Smart SSIM 0.95"}));quality.setSelection(1);root.addView(quality);
        smaller=new CheckBox(this);smaller.setText("Reject output if not smaller");root.addView(smaller);
        smart=new CheckBox(this);smart.setText("Smart quality • HEVC/VP9/AV1");root.addView(smart);
        target=new EditText(this);target.setHint("Target MB (Target file size mode only)");target.setInputType(8194);root.addView(target);
        start=button(root,"Convert",v->begin());
        progress=new ProgressBar(this);root.addView(progress);
        cancel=button(root,"Cancel",v->{if(job!=null){job.cancel();status.setText("Cancelling…");}});
        save=button(root,"Save result",v->{
            if(completed==null||busy)return;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(completedMode.mime)
                .putExtra(Intent.EXTRA_TITLE,"converted."+completedMode.extension),2);
        });
        discard=button(root,"Discard result",v->{if(!busy&&completed!=null)new android.app.AlertDialog.Builder(this).setMessage("Discard this unsaved result? The original file is unchanged.").setNegativeButton("Keep",null).setPositiveButton("Discard",(d,w)->{completed.delete();completed=null;status.setText("Result discarded. Choose settings to convert again.");controls();}).show();});
        button(root,"Third-party notices",v->{
            String notice="FFmpegKit maintained 8.1.7 (LGPL variant). Corresponding source: github.com/ffmpegkit-maintained/ffmpeg/blob/main/docs/CORRESPONDING-SOURCE.md";
            try(InputStream in=getAssets().open("THIRD-PARTY-NOTICES.txt")){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)bytes.write(b,0,n);
                notice+="\n\n"+bytes.toString("UTF-8");
            }catch(IOException ignored){}
            new android.app.AlertDialog.Builder(this).setTitle("Open-source components").setMessage(notice).setPositiveButton("Close",null).show();
        });
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){controls();}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        setContentView(scroll);controls();
    }
    private Button button(LinearLayout r,String label,View.OnClickListener f){Button b=new Button(this);b.setText(label);b.setOnClickListener(f);r.addView(b);return b;}
    private void controls(){
        pick.setEnabled(!busy);start.setEnabled(!busy&&source!=null&&completed==null);
        NativeEngine.Mode selected=(NativeEngine.Mode)mode.getSelectedItem();
        boolean size=selected==NativeEngine.Mode.TARGET_MKV,auto=selected==NativeEngine.Mode.AUTO_MKV;
        boolean eligible=selected!=null&&AutoCompression.isSmartMode(selected);
        if(!eligible&&!busy)smart.setChecked(false);
        target.setVisibility(size?View.VISIBLE:View.GONE);smart.setVisibility(eligible&&!auto?View.VISIBLE:View.GONE);
        mode.setEnabled(!busy);quality.setEnabled(!busy&&!size&&selected!=null&&!selected.copy);smaller.setEnabled(!busy);smart.setEnabled(!busy);
        target.setEnabled(!busy);cancel.setEnabled(job!=null);save.setEnabled(!busy&&completed!=null);discard.setVisibility(completed!=null?View.VISIBLE:View.GONE);discard.setEnabled(!busy);progress.setVisibility(busy?View.VISIBLE:View.GONE);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(req==1&&!busy){if(completed!=null)completed.delete();completed=null;source=data.getData();status.setText("Media selected");controls();}
        else if(req==2&&completed!=null&&!busy){
            File file=completed;Uri target=data.getData();busy=true;controls();
            new Thread(()->{
                String message;boolean ok=false;
                try{
                    if(target.equals(source))throw new IOException("Refusing to replace original input");
                    SafeStorage.publish(getContentResolver(),file,target,null);ok=true;message="Saved and verified (SHA-256)";
                }catch(Exception e){message="Save failed. Private result retained: "+e.getMessage();}
                final boolean success=ok;final String msg=message;
                runOnUiThread(()->{busy=false;if(success||destroyed){file.delete();completed=null;}if(!destroyed){status.setText(msg);controls();}});
            }).start();
        }
    }
    private static void transfer(InputStream in,OutputStream out,NativeEngine.Job active)throws IOException{
        byte[] b=new byte[128*1024];int n;
        while((n=in.read(b))!=-1){if(active!=null)active.check();out.write(b,0,n);}
    }
    private void begin(){
        if(BatchService.running){status.setText("A batch queue is running. Stop it first.");return;}
        if(busy||source==null)return;
        Uri input=source;NativeEngine.Mode selected=(NativeEngine.Mode)mode.getSelectedItem();
        int q=quality.getSelectedItemPosition();boolean reject=smaller.isChecked();boolean adaptive=smart.isChecked()||selected==NativeEngine.Mode.AUTO_MKV;
        if(adaptive&&!AutoCompression.isSmartMode(selected)){status.setText("Choose HEVC, VP9, AV1 or Auto MKV for smart compression");return;}
        final long targetBytes;
        try{targetBytes=selected==NativeEngine.Mode.TARGET_MKV?TargetSize.parseMB(target.getText().toString()):0;}
        catch(IllegalArgumentException e){status.setText(e.getMessage());return;}
        NativeEngine.Job active=new NativeEngine.Job();job=active;busy=true;controls();status.setText("Preparing local input and converting…");
        new Thread(()->{
            File dir=new File(getCacheDir(),"native-"+UUID.randomUUID());File src=new File(dir,"source.media");
            File dest=new File(dir,"result."+selected.extension);
            String message;boolean ok=false;
            try{
                if(!dir.mkdir())throw new IOException("Cannot create work directory");
                SafeStorage.stage(getContentResolver(),input,src,active);
                String qualityReport="";
                qualityReport=" · "+ConversionRouter.convert(this,active,src,dest,selected,q,adaptive,reject,targetBytes,msg->runOnUiThread(()->{if(!destroyed)status.setText(msg);}));
                final String report=qualityReport;
                File finalFile=new File(getCacheDir(),"result-"+UUID.randomUUID()+"."+selected.extension);
                if(!dest.renameTo(finalFile))throw new IOException("Cannot publish private output");
                long oldSize=src.length();src.delete();dir.delete();
                runOnUiThread(()->{
                    busy=false;job=null;
                    if(destroyed||active.cancelled){finalFile.delete();if(!destroyed){status.setText("Cancelled");controls();}return;}
                    completed=finalFile;completedMode=selected;
                    status.setText("Verified output: "+finalFile.length()+" bytes (input "+oldSize+")."+report+" Save result.");controls();
                });
                ok=true;message="";
            }catch(CancellationException e){message="Cancelled";}
            catch(LinkageError|Exception e){message="Conversion failed: "+e.getMessage();}
            finally{src.delete();dest.delete();dir.delete();}
            if(!ok){final String msg=message;runOnUiThread(()->{busy=false;job=null;if(!destroyed){status.setText(msg);controls();}});}
        }).start();
    }
    @Override protected void onDestroy(){
        destroyed=true;if(job!=null)job.cancel();
        if(completed!=null&&!busy)completed.delete();
        super.onDestroy();
    }
}
