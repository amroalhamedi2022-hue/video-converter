package com.zero.videoconverter;

import android.app.Activity;
import android.os.*;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import android.view.View;
import android.view.WindowInsets;
import org.json.*;
import java.util.*;

public final class BatchActivity extends Activity {
    private final ArrayList<Uri> inputs=new ArrayList<>();
    private Uri folder;
    private TextView status,log;
    private Spinner modes,quality;
    private EditText target;
    private CheckBox smart,smaller;
    private Button select,choose,start,resume,cancel;
    private String lastQueueText="";
    private ProgressBar progress;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable poll=new Runnable(){public void run(){refresh();handler.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.addView(root);
        TextView title=new TextView(this);title.setText("Batch conversion");title.setTextSize(26);root.addView(title);
        status=new TextView(this);root.addView(status);
        select=button(root,"Choose media files",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),1));
        choose=button(root,"Choose output folder",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION),2));
        modes=new Spinner(this);modes.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,NativeEngine.Mode.values()));root.addView(modes);
        quality=new Spinner(this);quality.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"High · Smart SSIM 0.99","Balanced · Smart SSIM 0.98","Small · Smart SSIM 0.95"}));quality.setSelection(1);root.addView(quality);
        smart=new CheckBox(this);smart.setText("Smart HEVC/VP9/AV1");root.addView(smart);
        smaller=new CheckBox(this);smaller.setText("Reject larger outputs");root.addView(smaller);
        target=new EditText(this);target.setHint("Target MB per file (Target file size mode only)");target.setInputType(8194);root.addView(target);
        start=button(root,"Create new queue",v->newQueue());
        resume=button(root,"Resume saved queue",v->launch());
        cancel=button(root,"Stop queue",v->startService(new Intent(this,BatchService.class).setAction(BatchService.STOP)));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);root.addView(progress);
        log=new TextView(this);root.addView(log);
        setContentView(scroll);refresh();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},10);
    }
    private Button button(LinearLayout r,String text,View.OnClickListener l){Button b=new Button(this);b.setText(text);b.setOnClickListener(l);r.addView(b);return b;}
    private void refresh(){
        boolean busy=BatchService.running;
        select.setEnabled(!busy);choose.setEnabled(!busy);modes.setEnabled(!busy);quality.setEnabled(!busy);smart.setEnabled(!busy);smaller.setEnabled(!busy);
        target.setEnabled(!busy);start.setEnabled(!busy&&!inputs.isEmpty()&&folder!=null);cancel.setEnabled(busy);
        try{
            JSONObject q=BatchStore.read(this);boolean remaining=false;
            if(q!=null){
                JSONArray entries=q.getJSONArray("entries");StringBuilder b=new StringBuilder();int finished=0;
                for(int i=0;i<entries.length();i++){
                    JSONObject e=entries.getJSONObject(i);String state=e.getString("state");
                    if(state.equals("DONE")||state.equals("FAILED"))finished++;else remaining=true;
                    b.append(i+1).append(". ").append(state).append(" · ").append(e.getString("name")).append("\n").append(e.optString("detail")).append("\n");
                }
                progress.setMax(entries.length());progress.setProgress(finished);String display=b.toString();if(!display.equals(lastQueueText)){log.setText(display);lastQueueText=display;}
                status.setText((busy?"Running · ":"Saved queue · ")+q.optString("status")+(inputs.isEmpty()?"":" · "+inputs.size()+" new file(s) selected"));
            }else status.setText(inputs.size()+" file(s) selected · "+(folder==null?"choose output folder":"output folder selected"));
            resume.setEnabled(!busy&&remaining);
        }catch(Exception e){status.setText("Queue error: "+e.getMessage());resume.setEnabled(false);}
    }
    @Override protected void onResume(){super.onResume();handler.removeCallbacks(poll);handler.post(poll);}
    @Override protected void onPause(){handler.removeCallbacks(poll);super.onPause();}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||BatchService.running)return;
        try{
            if(request==1){
                LinkedHashSet<Uri> unique=new LinkedHashSet<>();
                if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++){Uri u=data.getClipData().getItemAt(i).getUri();if(u!=null)unique.add(u);}
                else if(data.getData()!=null)unique.add(data.getData());
                for(Uri u:unique)getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                inputs.clear();inputs.addAll(unique);
            }else if(request==2&&data.getData()!=null){
                Uri u=data.getData();getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);folder=u;
            }
            refresh();
        }catch(SecurityException e){new android.app.AlertDialog.Builder(this).setMessage("This provider does not grant persistent access. Choose local storage.").setPositiveButton("OK",null).show();}
    }
    private void newQueue(){
        if(BatchService.running||inputs.isEmpty()||folder==null)return;
        NativeEngine.Mode mode=(NativeEngine.Mode)modes.getSelectedItem();
        boolean adaptive=smart.isChecked()||mode==NativeEngine.Mode.AUTO_MKV;
        if(adaptive&&!AutoCompression.isSmartMode(mode)){status.setText("Smart mode requires HEVC, VP9 or AV1");return;}
        try{
            JSONObject previous=BatchStore.read(this);
            if(previous!=null){new android.app.AlertDialog.Builder(this).setMessage("Replace the saved queue? Completed output files will remain.").setNegativeButton("Cancel",null)
                .setPositiveButton("Replace",(d,w)->saveAndLaunch(mode,adaptive)).show();}
            else saveAndLaunch(mode,adaptive);
        }catch(Exception e){status.setText(e.getMessage());}
    }
    private void saveAndLaunch(NativeEngine.Mode mode,boolean adaptive){
        try{
            if(BatchService.running)return;
            long bytes=mode==NativeEngine.Mode.TARGET_MKV?TargetSize.parseMB(target.getText().toString()):0;
            JSONObject queue=BatchStore.create(inputs,folder,mode,quality.getSelectedItemPosition(),adaptive,smaller.isChecked());
            queue.put("targetBytes",bytes);BatchStore.write(this,queue);launch();
        }catch(Exception e){status.setText("Cannot save queue: "+e.getMessage());}
    }
    private void launch(){
        if(BatchService.running)return;
        try{startForegroundService(new Intent(this,BatchService.class).setAction(BatchService.START));}
        catch(Exception e){status.setText("Cannot start queue: "+e.getMessage());}
    }
}
