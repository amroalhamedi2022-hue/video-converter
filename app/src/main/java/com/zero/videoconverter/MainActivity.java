package com.zero.videoconverter;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsets.Type;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.*;
import java.io.*;
import java.util.UUID;

@UnstableApi
public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Uri source;
    private File work, completed;
    private Transformer transformer;
    private TextView status;
    private Spinner modes;
    private ProgressBar progress;
    private Button pick, start, cancel, save, software, batch, tools;
    private boolean audioOutput, saving, destroyed;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (transformer == null) return;
            ProgressHolder holder = new ProgressHolder();
            int state = transformer.getProgress(holder);
            progress.setIndeterminate(state != Transformer.PROGRESS_STATE_AVAILABLE);
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) progress.setProgress(holder.progress);
            handler.postDelayed(this, 350);
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad,pad,pad,pad);
        if (android.os.Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener((v,insets) -> {
            android.graphics.Insets bars = insets.getInsets(Type.systemBars());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        ScrollView scroll = new ScrollView(this); scroll.addView(root);
        TextView title = new TextView(this); title.setText("Video Converter"); title.setTextSize(28); root.addView(title);
        software=button(root,"Convert & compress • all engines",v -> startActivity(new Intent(this,NativeConvertActivity.class)));
        batch=button(root,"Batch conversion",v -> startActivity(new Intent(this,BatchActivity.class)));
        tools=button(root,"Media tools",v -> startActivity(new Intent(this,MediaToolsActivity.class)));
        status = new TextView(this); status.setText("Choose local video or audio. Development build."); root.addView(status);
        pick = button(root,"Choose media",v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*"}); startActivityForResult(i,1);
        });
        modes = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            new String[]{"MP4 • H.264 compatibility","MP4 • HEVC efficiency","M4A • extract/convert AAC audio"});
        modes.setAdapter(a); root.addView(modes);
        start = button(root,"Convert",v -> begin());
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); progress.setMax(100); root.addView(progress);
        cancel = button(root,"Cancel",v -> abort());
        save = button(root,"Save result to device",v -> {
            if (completed == null || saving) return;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(audioOutput?"audio/mp4":"video/mp4").putExtra(Intent.EXTRA_TITLE,audioOutput?"converted.m4a":"converted.mp4");
            startActivityForResult(i,2);
        });
        setContentView(scroll); controls();
    }
    private Button button(LinearLayout root,String label,View.OnClickListener action) {
        Button b = new Button(this); b.setText(label); b.setOnClickListener(action); root.addView(b); return b;
    }
    private void controls() {
        boolean idle = transformer == null && !saving;
        software.setEnabled(idle);batch.setEnabled(idle);tools.setEnabled(idle);pick.setEnabled(idle); modes.setEnabled(idle); start.setEnabled(idle && source != null && completed == null);
        cancel.setEnabled(transformer != null); save.setEnabled(idle && completed != null);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == 1) {
            if (completed != null) completed.delete();
            completed = null; source = data.getData(); status.setText("Media selected"); controls();
        } else if (request == 2 && completed != null) {
            final Uri destination = data.getData(); final File file = completed;
            saving = true; controls();
            new Thread(() -> {
                String message;
                boolean ok = false;
                try (InputStream in = new FileInputStream(file); OutputStream out = getContentResolver().openOutputStream(destination,"w")) {
                    if (out == null) throw new IOException("Unable to open destination");
                    byte[] buffer = new byte[128*1024]; int n;
                    while ((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                    out.flush(); ok = true; message = "Saved successfully";
                } catch (Exception e) { message = "Save failed; private result retained: "+e.getMessage(); }
                final String resultText = message; final boolean success = ok;
                runOnUiThread(() -> {
                    saving = false;
                    if(success || destroyed) { file.delete(); completed=null; }
                    if(!destroyed) { status.setText(resultText); controls(); }
                });
            }).start();
        }
    }
    private void begin() {
        if(BatchService.running){status.setText("A batch queue is running. Stop it first.");return;}
        if(source == null || transformer != null) return;
        int mode = modes.getSelectedItemPosition(); audioOutput = mode == 2;
        work = new File(getCacheDir(),"export-"+UUID.randomUUID()+(audioOutput?".m4a":".mp4"));
        try {
            EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(source)).setRemoveVideo(audioOutput).build();
            Transformer.Builder builder = new Transformer.Builder(this).setAudioMimeType(MimeTypes.AUDIO_AAC);
            if(!audioOutput) builder.setVideoMimeType(mode==1?MimeTypes.VIDEO_H265:MimeTypes.VIDEO_H264);
            transformer = builder.addListener(new Transformer.Listener() {
                @Override public void onCompleted(Composition composition, ExportResult result) {
                    handler.removeCallbacks(tick); transformer=null;
                    progress.setIndeterminate(false); progress.setProgress(100);
                    if(work!=null && work.isFile() && work.length()>0) {
                        completed=work; work=null; status.setText("Converted: "+completed.length()+" bytes. Save result.");
                    } else { status.setText("Export produced no file"); cleanupWork(); }
                    controls();
                }
                @Override public void onError(Composition composition,ExportResult result,ExportException error) {
                    handler.removeCallbacks(tick); transformer=null; cleanupWork();
                    progress.setIndeterminate(false); progress.setProgress(0);
                    status.setText("Export failed: "+error.getMessage()); controls();
                }
            }).build();
            transformer.start(item,work.getAbsolutePath()); status.setText("Converting locally…"); controls(); handler.post(tick);
        } catch (Exception e) { abort(); status.setText("Cannot start: "+e.getMessage()); }
    }
    private void cleanupWork() { if(work!=null) work.delete(); work=null; }
    private void abort() {
        handler.removeCallbacks(tick);
        if(transformer!=null) transformer.cancel(); transformer=null; cleanupWork();
        progress.setIndeterminate(false); progress.setProgress(0); status.setText("Cancelled"); controls();
    }
    @Override protected void onDestroy() {
        destroyed=true; handler.removeCallbacks(tick);
        if(transformer!=null) transformer.cancel(); transformer=null; cleanupWork();
        if(completed!=null && !saving) completed.delete();
        super.onDestroy();
    }
}
