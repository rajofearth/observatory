package dev.observatory.probe;

import org.json.*;
import java.io.IOException;
import java.time.*;
import java.util.*;

/** Narrow, bounded projection of a locally authoritative cached report. No source paths/routes/caller data. */
final class StatsExportProtocol {
    static final String MIME="application/vnd.observatory.stats-v1+json";
    static final int MAX_BYTES=192*1024,MAX_APPS=128;
    private static final long SAFE=9007199254740991L;
    private static final Object N=JSONObject.NULL;
    static String sourceId(String device){return UUID.nameUUIDFromBytes(RelayCrypto.bytes("Observatory Android daily aggregate v1\n"+device)).toString();}
    private static Long number(JSONObject j,String key,long min,long max){
        if(j==null)return null;Object raw=j.opt(key);if(!(raw instanceof Number))return null;
        Number n=(Number)raw;long x=n.longValue();return n.doubleValue()==x&&x>=min&&x<=max?x:null;
    }
    private static JSONObject object(Object... data)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<data.length;i+=2)j.put((String)data[i],data[i+1]==null?N:data[i+1]);return j;}
    private static boolean available(JSONObject j,String key){return j!=null&&Boolean.TRUE.equals(j.opt(key));}
    private static Long bytes(JSONObject j){if(!available(j,"available"))return null;Long rx=number(j,"rx_bytes",0,SAFE),tx=number(j,"tx_bytes",0,SAFE);return rx==null||tx==null||rx>SAFE-tx?null:rx+tx;}
    private static JSONObject latest(JSONArray rows,long start,long end){
        JSONObject best=null;long newest=-1;for(int i=0;rows!=null&&i<rows.length();i++){JSONObject row=rows.optJSONObject(i);Long t=number(row,"ts",start,end-1);if(t!=null&&t>newest){best=row;newest=t;}}return best;
    }
    private static boolean safeApp(String s){
        if(s==null||s.trim().isEmpty()||RelayCrypto.bytes(s).length>128)return false;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<32||c==127||c=='/'||c=='\\'||c==':'||c=='?'||c=='#'||c>=0x202a&&c<=0x202e||c>=0x2066&&c<=0x2069)return false;}
        return true;
    }
    static JSONObject project(JSONObject local,String requestedDay,RelayCrypto.Identity self,boolean includeApps,long rev,long now)throws Exception{
        if(local==null)throw new IOException("No cached local report for that day");
        JSONObject quality=local.optJSONObject("coverage");
        if(available(quality,"local_read_incomplete"))throw new IOException("Local report is incomplete; repair or refresh before sharing");
        String zone=local.getString("timezone");if(zone.length()>64||!ZoneId.getAvailableZoneIds().contains(zone)&&!zone.equals("UTC"))throw new IOException("Report timezone unavailable");
        LocalDate date=LocalDate.parse(requestedDay);if(!date.toString().equals(requestedDay))throw new IOException("Invalid date");
        ZoneId tz=ZoneId.of(zone);long start=date.atStartOfDay(tz).toInstant().toEpochMilli(),end=date.plusDays(1).atStartOfDay(tz).toInstant().toEpochMilli(),length=end-start;
        Long reportStart=number(local,"period_start_ms",0,SAFE),reportEnd=number(local,"period_end_ms",0,SAFE);
        if(reportStart==null||reportStart!=start||reportEnd==null||reportEnd<=start||reportEnd>end||reportEnd>now||length<72000000||length>100800000)throw new IOException("Cached report date/period mismatch");
        JSONObject usage=local.optJSONObject("usage");Long observed=null,unknown=null,used=null;
        Long events=number(usage,"observed_events",0,SAFE);
        boolean usageKnown=available(usage,"usage_access")&&events!=null&&events>0;
        if(usageKnown){
            observed=number(usage,"screen_state_known_ms_estimate",1,reportEnd-start);
            if(observed!=null){unknown=length-observed;used=number(usage,"screen_on_ms_estimate",0,observed);}
            // Don't manufacture a zero or a bound if screen coverage is inconsistent.
            if(used==null){observed=null;unknown=null;}
        }
        JSONArray apps=null;boolean truncated=false;
        if(includeApps&&usageKnown&&usage.optJSONArray("apps")!=null){
            apps=new JSONArray();Map<String,Long> totals=new TreeMap<>();JSONArray raw=usage.optJSONArray("apps");
            for(int i=0;i<raw.length();i++){
                JSONObject a=raw.optJSONObject(i);String label=a==null?null:a.optString("label",null);
                Long ms=number(a,"foreground_ms_estimate",0,reportEnd-start);
                if(ms==null||!safeApp(label)){truncated=true;continue;}
                long before=totals.getOrDefault(label,0L);if(ms>length-before){truncated=true;continue;}totals.put(label,before+ms);
            }
            List<Map.Entry<String,Long>> sorted=new ArrayList<>(totals.entrySet());
            sorted.sort((a,b)->{int q=Long.compare(b.getValue(),a.getValue());return q!=0?q:a.getKey().compareTo(b.getKey());});
            for(Map.Entry<String,Long> a:sorted){if(apps.length()==MAX_APPS){truncated=true;break;}apps.put(object("app",a.getKey(),"used_ms",a.getValue()));}
        }
        JSONObject motion=local.optJSONObject("motion");Long steps=number(motion,"steps_observed",1,1000000),distance=steps==null?null:number(motion,"step_distance_m_estimate",0,1000000);
        JSONObject movement=steps==null&&distance==null?null:object("steps",steps,"distance_m",distance,"route",null,"route_truncated",false);
        JSONObject h=latest(local.optJSONArray("collector_health_samples"),start,reportEnd),b=latest(local.optJSONObject("battery")==null?null:local.optJSONObject("battery").optJSONArray("samples"),start,reportEnd);
        Long ram=number(h,"ram_available_bytes",0,SAFE),storage=number(h,"storage_available_bytes",0,SAFE);
        Long stamp=number(h,"ts",start,reportEnd-1),batteryStamp=number(b,"ts",start,reportEnd-1);
        Long pct=null;if(b!=null){Object bp=b.opt("pct");if(bp instanceof Number){double x=((Number)bp).doubleValue();if(Double.isFinite(x)&&x>=0&&x<=100)pct=Math.round(x);}}
        // Hardware samples share one capture timestamp. Never attach a stale battery sample to current RAM.
        if(stamp!=null&&batteryStamp!=null&&!stamp.equals(batteryStamp)){if(stamp>batteryStamp)pct=null;else{ram=null;storage=null;stamp=batteryStamp;}}
        if(stamp==null)stamp=batteryStamp;
        Long mobile=bytes(local.optJSONObject("mobile_network")),wifi=bytes(local.optJSONObject("wifi_network"));
        JSONObject health=ram==null&&storage==null&&pct==null&&mobile==null&&wifi==null?null:object("at_ms",stamp==null?reportEnd-1:stamp,"battery_percent",pct,"memory_available_bytes",ram,"storage_free_bytes",storage,"mobile_bytes",mobile,"wifi_bytes",wifi);
        JSONObject base=object("v",1,"identity_id",self.peer.identity,"device_id",self.peer.id,"source_id",sourceId(self.peer.id),"day",requestedDay,"timezone",zone,"day_start_ms",start,"day_end_ms",end,"revision",rev,"source_kind","aggregate","coverage",object("observed_ms",observed,"unknown_ms",unknown),"report",object("metric","android_screen","used_ms",used,"idle_ms",null,"locked_ms",null),"intervals",new JSONArray());
        UnifiedStats.parse(base,self.peer.identity,self.peer.id);
        return base.put("v",2).put("details",object("apps",apps,"apps_truncated",truncated,"movement",movement,"health",health));
    }
    static JSONObject signed(JSONObject doc,RelayCrypto.Identity self)throws Exception{
        JSONObject out=object("doc",doc,"signature",RelayCrypto.sign(self.signing.getPrivate(),"OBS1-STATS",doc));
        if(RelayCrypto.bytes(RelayCrypto.canonical(out)).length>MAX_BYTES)throw new IOException("Summary exceeds size bound");return out;
    }
    static RelayRegistry.Device destination(RelayRegistry registry,RelayCrypto.Identity self,String destination)throws Exception{
        if(registry==null||self==null)throw new SecurityException("Pair first");
        RelayRegistry.Device own=registry.own(self),peer=registry.devices.get(destination);
        if(!own.stats||!own.send||peer==null||peer.revoked||!peer.stats||!peer.receive||!peer.kind.equals("desktop")||peer.peer.id.equals(self.peer.id)||!self.peer.identity.equals(registry.ownerId))throw new SecurityException("Desktop is not approved for summaries");
        return peer;
    }
}
