package dev.observatory.probe;

import org.json.*;
import java.io.IOException;
import java.util.*;

/** Authenticated typed v1/v2 summary. No arbitrary extra fields, private paths or coordinate payloads. */
final class SignedStats {
    static final int MAX_BYTES=192*1024;
    static final long SAFE=9007199254740991L;
    final UnifiedStats base; final String source,peerKind; final JSONObject document,envelope;
    final List<App> apps;final boolean appsTruncated;final JSONObject movement,health;
    static final class App {final String label;final long ms;App(String s,long n){label=s;ms=n;}}
    private SignedStats(UnifiedStats b,String source,String kind,JSONObject doc,JSONObject signed,List<App> apps,boolean trunc,JSONObject m,JSONObject h){base=b;this.source=source;peerKind=kind;document=doc;envelope=signed;this.apps=apps==null?null:Collections.unmodifiableList(apps);appsTruncated=trunc;movement=m;health=h;}
    static void exact(JSONObject j,String... keys)throws Exception{if(j==null||j.length()!=keys.length)throw new IOException("Summary fields");for(String k:keys)if(!j.has(k))throw new IOException("Missing summary field");}
    static long number(JSONObject j,String k,long min,long max)throws Exception{Object n=j.get(k);if(!(n instanceof Number))throw new IOException("Summary integer");long x=((Number)n).longValue();if(((Number)n).doubleValue()!=x||x<min||x>max)throw new IOException("Summary bounds");return x;}
    static Long optional(JSONObject j,String k,long max)throws Exception{return j.isNull(k)?null:number(j,k,0,max);}
    static boolean bool(JSONObject j,String k)throws Exception{Object b=j.get(k);if(!(b instanceof Boolean))throw new IOException("Summary boolean");return (Boolean)b;}
    private static String string(JSONObject j,String k,int max)throws Exception{Object s=j.get(k);if(!(s instanceof String)||RelayCrypto.bytes((String)s).length>max)throw new IOException("Summary text");return (String)s;}
    private static String label(JSONObject j,String k)throws Exception{String s=string(j,k,128);if(s.trim().isEmpty())throw new IOException("Empty app label");for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<32||c==127||c=='/'||c=='\\'||c==':'||c=='?'||c=='#'||c>=0x202a&&c<=0x202e||c>=0x2066&&c<=0x2069)throw new IOException("Private or unsafe app label");}return s;}
    static SignedStats parse(JSONObject signed,String owner,RelayCrypto.Peer sender,String peerKind)throws Exception{
        exact(signed,"doc","signature");if(sender==null||!owner.equals(sender.identity)||RelayCrypto.bytes(RelayCrypto.canonical(signed)).length>MAX_BYTES)throw new SecurityException("Summary owner or size");
        JSONObject doc=signed.getJSONObject("doc");String sig=string(signed,"signature",256);if(sig.isEmpty()||!RelayCrypto.verify(sender.signing,"OBS1-STATS",doc,sig))throw new SecurityException("Summary signature");
        long v=number(doc,"v",1,2);JSONObject base=new JSONObject(RelayCrypto.canonical(doc)),details=v==2?base.getJSONObject("details"):null;if(v==2){base.remove("details");base.put("v",1);}
        UnifiedStats b=UnifiedStats.parse(base,owner,sender.id);if(!("desktop".equals(peerKind)&&"windows_foreground".equals(b.metric)||"phone".equals(peerKind)&&"android_screen".equals(b.metric)))throw new SecurityException("Device metric mismatch");
        String source=string(base,"source_id",36);long start=number(base,"day_start_ms",0,SAFE),end=number(base,"day_end_ms",start+1,SAFE);
        // Desktop sharing never includes browsing domains, path-like metadata or URL.
        JSONArray intervals=base.getJSONArray("intervals");for(int i=0;i<intervals.length();i++){JSONObject a=intervals.getJSONObject(i);if("desktop".equals(peerKind)&&!a.isNull("domain"))throw new IOException("Browsing domains not shared");if(!a.isNull("app"))label(a,"app");}
        List<App> apps=null;boolean trunc=false;JSONObject movement=null,health=null;
        if(details!=null){
            exact(details,"apps","apps_truncated","movement","health");trunc=bool(details,"apps_truncated");
            if(details.isNull("apps")){if(trunc)throw new IOException("Unavailable app list");}
            else{JSONArray a=details.getJSONArray("apps");if(a.length()>128)throw new IOException("App list bound");apps=new ArrayList<>();Set<String> names=new HashSet<>();for(int i=0;i<a.length();i++){JSONObject row=a.getJSONObject(i);exact(row,"app","used_ms");String n=label(row,"app");if(!names.add(n))throw new IOException("Duplicate app label");apps.add(new App(n,number(row,"used_ms",0,end-start)));}}
            if(!details.isNull("movement")){movement=details.getJSONObject("movement");exact(movement,"steps","distance_m","route","route_truncated");if(!movement.isNull("route")||bool(movement,"route_truncated")||"desktop".equals(peerKind))throw new IOException("Movement scope");optional(movement,"steps",1000000);optional(movement,"distance_m",1000000);}
            if(!details.isNull("health")){health=details.getJSONObject("health");exact(health,"at_ms","battery_percent","memory_available_bytes","storage_free_bytes","mobile_bytes","wifi_bytes");number(health,"at_ms",start,end-1);optional(health,"battery_percent",100);for(String k:new String[]{"memory_available_bytes","storage_free_bytes","mobile_bytes","wifi_bytes"})optional(health,k,SAFE);}
        }
        return new SignedStats(b,source,peerKind,doc,signed,apps,trunc,movement,health);
    }
    /** Return true only when a newer exact source revision may replace a verified cached doc. */
    static boolean advance(SignedStats prior,SignedStats next)throws Exception{
        if(prior==null)return true;
        if(!prior.base.device.equals(next.base.device)||!prior.base.day.equals(next.base.day)||!prior.source.equals(next.source)||!prior.base.timezone.equals(next.base.timezone))throw new SecurityException("Summary source conflict");
        if(next.base.revision<prior.base.revision)return false;
        if(next.base.revision==prior.base.revision){if(!RelayCrypto.canonical(prior.document).equals(RelayCrypto.canonical(next.document)))throw new SecurityException("Summary revision conflict");return false;}
        return true;
    }
}
