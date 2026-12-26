package dev.observatory.probe;

import java.nio.charset.StandardCharsets;
import org.json.*;

/** Transport-only aggregate detail reduction. The encrypted full envelope is never modified. */
final class ReportProjection {
    static final int MAX_BODY=250000, TARGET_BODY=245000;
    private static final String[] FIRST={
        "usage.apps","wifi_network.uid_buckets","mobile_network.uid_buckets",
        "notification_statistics.apps","calls.frequent_callers","playback.apps",
        "inventory.apps","inventory.permission_grants_by_name",
        "inventory.added_since_previous_inventory","inventory.removed_since_previous_inventory",
        "app_habits.top_apps","app_habits.inactive_candidates"
    };
    private static final String[] LAST={"battery.samples","audio_volume_samples","collector_health_samples","package_changes"};
    static int bytes(String text){return text.getBytes(StandardCharsets.UTF_8).length;}
    private static final class ListField{
        final JSONObject parent;final String path,key;final boolean newest;
        ListField(JSONObject data,String path,boolean newest){
            this.path=path;this.newest=newest;
            int dot=path.indexOf('.');
            parent=dot<0?data:data.optJSONObject(path.substring(0,dot));
            key=dot<0?path:path.substring(dot+1);
        }
        JSONArray array(){return parent==null?null:parent.optJSONArray(key);}
        int size(){JSONArray a=array();return a!=null&&a.length()>0?bytes(a.toString()):0;}
        void reduce(JSONObject details)throws JSONException{
            JSONArray array=array();int old=array.length(),next=old/2;
            JSONArray subset=new JSONArray();
            for(int i=0;i<next;i++)subset.put(array.get((newest?old-next:0)+i));
            JSONObject existing=details.optJSONObject(path);
            int original=existing!=null?existing.optInt("original_count",old):old;
            details.put(path,new JSONObject().put("original_count",original).put("included_count",next).put("selection",newest?"most_recent":"existing_order_prefix"));
            parent.put(key,subset);
        }
    }
    /** Returns unchanged bytes for reports within the exact server cap, a marked
     * aggregate-only projection if possible, or null if even the essential fields
     * are too large. No raw content or sensitive field is newly introduced. */
    static String forTransport(String full)throws JSONException{
        if(bytes(full)<=MAX_BODY)return full;
        JSONObject envelope=new JSONObject(full);JSONObject data=envelope.optJSONObject("data");
        if(data==null||"signal".equals(envelope.optString("kind")))return null;
        JSONObject details=new JSONObject();
        data.put("transport_projection",new JSONObject().put("limited",true)
            .put("reason","report_size_limit").put("limit_bytes",MAX_BODY)
            .put("full_detail","retained_on_device").put("omitted_list_detail",details));
        ListField[] fields=new ListField[FIRST.length+LAST.length];int i=0;
        for(String path:FIRST)fields[i++]=new ListField(data,path,false);
        for(String path:LAST)fields[i++]=new ListField(data,path,true);
        String result=envelope.toString();
        while(bytes(result)>TARGET_BODY){
            ListField largest=null;int size=0;
            for(ListField field:fields){int n=field.size();if(n>size){size=n;largest=field;}}
            if(largest==null)return null;
            largest.reduce(details);result=envelope.toString();
        }
        return result;
    }
}
