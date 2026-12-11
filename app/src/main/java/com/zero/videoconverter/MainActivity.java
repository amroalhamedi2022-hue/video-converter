package com.zero.videoconverter;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.view.*;
import android.widget.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

public final class MainActivity extends Activity {
    private int surface,canvas,ink,muted,edge,accent;
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable background(int color,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        boolean night=(getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        surface=night?0xff19232f:0xffffffff;canvas=night?0xff101820:0xfff4f6fa;ink=night?0xffedf3fa:0xff17233b;muted=night?0xffaebdce:0xff596579;edge=night?0xff344252:0xffe0e5ed;accent=night?0xff83c8f4:0xff176d9a;
        getWindow().setStatusBarColor(canvas);getWindow().setNavigationBarColor(!night&&android.os.Build.VERSION.SDK_INT<27?0xff17233b:canvas);
        getWindow().getDecorView().setSystemUiVisibility(night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(canvas);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);int p=dp(24);root.setPadding(p,p,p,p);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(p+b.left,p+b.top,p+b.right,p+b.bottom);return insets;
        });
        scroll.addView(root);
        TextView title=new TextView(this);title.setText("Video Converter");title.setTextSize(30);title.setTypeface(null,Typeface.BOLD);title.setTextColor(ink);root.addView(title);
        TextView intro=new TextView(this);intro.setText("Convert, compress and edit · Offline");intro.setTextSize(15);intro.setTextColor(muted);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);ip.bottomMargin=dp(24);root.addView(intro,ip);
        row(root,new String[]{"Convert video","Compress video"},new String[]{"MP4, MKV, WebM and more","Smart quality or target size"},new int[]{android.R.drawable.ic_media_play,android.R.drawable.ic_menu_manage},new Runnable[]{()->convert("video"),()->convert("compress")});
        row(root,new String[]{"Extract audio","Convert audio"},new String[]{"Save the soundtrack","MP3, FLAC, AAC and more"},new int[]{android.R.drawable.ic_lock_silent_mode_off,android.R.drawable.ic_menu_sort_by_size},new Runnable[]{()->convert("audio"),()->convert("audio")});
        row(root,new String[]{"Media tools","Batch conversion"},new String[]{"Trim, join, rotate, subtitles","Saved queue · background work"},new int[]{android.R.drawable.ic_menu_crop,android.R.drawable.ic_menu_agenda},new Runnable[]{()->startActivity(new Intent(this,MediaToolsActivity.class)),()->startActivity(new Intent(this,BatchActivity.class))});
        row(root,new String[]{"Media info","All formats"},new String[]{"Codec, tracks and color details","Advanced conversion options"},new int[]{android.R.drawable.ic_menu_info_details,android.R.drawable.ic_menu_preferences},new Runnable[]{()->startActivity(new Intent(this,MediaInfoActivity.class)),()->convert("all")});
        setContentView(scroll);
    }
    private void convert(String group){startActivity(new Intent(this,NativeConvertActivity.class).putExtra("category",group));}
    private void row(LinearLayout root,String[] titles,String[] descriptions,int[] icons,Runnable[] actions){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setBaselineAligned(false);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(12);root.addView(row,rp);
        for(int i=0;i<2;i++){
            final Runnable action=actions[i];
            LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setPadding(dp(16),dp(16),dp(16),dp(16));
            tile.setBackground(background(surface,edge,18));tile.setMinimumHeight(dp(140));tile.setClickable(true);tile.setFocusable(true);
            tile.setOnClickListener(v->action.run());tile.setContentDescription(titles[i]+". "+descriptions[i]);
            ImageView icon=new ImageView(this);icon.setImageResource(icons[i]);icon.setColorFilter(accent);tile.addView(icon,new LinearLayout.LayoutParams(dp(32),dp(32)));
            TextView title=new TextView(this);title.setText(titles[i]);title.setTextSize(17);title.setTextColor(ink);title.setTypeface(null,Typeface.BOLD);
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=dp(12);tile.addView(title,tp);
            TextView desc=new TextView(this);desc.setText(descriptions[i]);desc.setTextColor(muted);desc.setTextSize(13);tile.addView(desc);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);if(i==0)lp.rightMargin=dp(12);row.addView(tile,lp);
        }
    }
}
