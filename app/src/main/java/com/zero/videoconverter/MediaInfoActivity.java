package com.zero.videoconverter;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.json.*;

public final class MediaInfoActivity extends Activity {
    private TextView info;private Button choose;private NativeEngine.Job active;private boolean destroyed;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        TextView title=new TextView(this);title.setText("Media information");title.setTextSize(28);root.addView(title);
        choose=new Button(this);choose.setText("Choose media");root.addView(choose);
        choose.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),1));
        info=new TextView(this);info.setTextSize(15);info.setTextIsSelectable(true);root.addView(info);
        ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=1||result!=RESULT_OK||data==null||data.getData()==null||active!=null)return;
        Uri uri=data.getData();NativeEngine.Job job=new NativeEngine.Job();active=job;choose.setEnabled(false);info.setText("Reading media…");
        new Thread(()->{
            String report;
            try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"r")){
                if(fd==null)throw new IOException("Cannot open media");
                // FD remains open during FFprobe. No full copy for seekable local providers.
                JSONObject metadata=job.probe(new File("/proc/self/fd/"+fd.getFd()));
                report=format(metadata,fd.getStatSize());
            }catch(Exception|LinkageError e){report="Cannot inspect this provider or media: "+e.getMessage();}
            final String text=report;runOnUiThread(()->{active=null;if(!destroyed){info.setText(text);choose.setEnabled(true);}});
        },"media-info").start();
    }
    static String format(JSONObject info,long size)throws JSONException{
        JSONObject f=info.getJSONObject("format");StringBuilder b=new StringBuilder();
        b.append("Container: ").append(f.optString("format_name","Unknown")).append("\n");
        b.append("Duration: ").append(f.optString("duration","Unknown")).append(" s\n");
        b.append("Size: ").append(size>=0?size:f.optLong("size",-1)).append(" bytes\n");
        b.append("Bitrate: ").append(f.optString("bit_rate","Unknown")).append(" bit/s\n");
        JSONArray streams=info.getJSONArray("streams");
        for(int i=0;i<streams.length();i++){
            JSONObject s=streams.getJSONObject(i);b.append("\nTrack ").append(i+1).append(" · ").append(s.optString("codec_type")).append("\n");
            for(String key:new String[]{"codec_name","profile","width","height","avg_frame_rate","pix_fmt","color_space","color_primaries","color_transfer","color_range","sample_rate","channels","bit_rate"})
                if(s.has(key))b.append(key).append(": ").append(s.optString(key)).append("\n");
            String language=NativeEngine.tag(s,"language");if(!language.isEmpty())b.append("Language: ").append(language).append("\n");
        }
        JSONArray chapters=info.optJSONArray("chapters");b.append("\nChapters: ").append(chapters==null?0:chapters.length());
        return b.toString();
    }
    @Override protected void onDestroy(){destroyed=true;if(active!=null)active.cancel();super.onDestroy();}
}
