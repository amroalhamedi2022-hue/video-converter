package com.zero.videoconverter;

import android.content.Context;
import android.net.Uri;
import org.json.*;
import java.util.*;

final class BatchStore {
    private static final String PREF="batch_queue_v1";
    static synchronized JSONObject read(Context c){
        String value=c.getSharedPreferences(PREF,0).getString("queue",null);
        if(value==null)return null;
        try{return new JSONObject(value);}catch(JSONException e){throw new IllegalStateException("Queue data invalid",e);}
    }
    static synchronized void write(Context c,JSONObject q){
        if(!c.getSharedPreferences(PREF,0).edit().putString("queue",q.toString()).commit())
            throw new IllegalStateException("Cannot persist queue");
    }
    static JSONObject create(List<Uri> inputs,Uri folder,NativeEngine.Mode mode,int quality,boolean smart,boolean smaller)throws JSONException{
        JSONObject q=new JSONObject();
        q.put("id",UUID.randomUUID().toString());q.put("folder",folder.toString());
        q.put("mode",mode.name());q.put("quality",quality);q.put("smart",smart);q.put("smaller",smaller);
        JSONArray entries=new JSONArray();
        for(Uri u:inputs){
            JSONObject e=new JSONObject();e.put("source",u.toString());e.put("state","PENDING");
            e.put("name","converted-"+UUID.randomUUID()+"."+mode.extension);entries.put(e);
        }
        q.put("entries",entries);q.put("status","Ready");return q;
    }
}
