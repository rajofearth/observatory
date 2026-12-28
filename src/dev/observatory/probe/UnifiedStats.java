package dev.observatory.probe;

import org.json.*;
import java.io.IOException;
import java.time.*;
import java.util.*;

/** Device-specific observed coverage; no artificial combined unique screen-time total. */
final class UnifiedStats {
    final String device,metric,day,timezone,kind;final Long used,observed,unknown,idle,locked;final long revision;
    private UnifiedStats(String device,String metric,String day,String tz,String kind,Long used,Long observed,Long unknown,Long idle,Long locked,long rev){this.device=device;this.metric=metric;this.day=day;timezone=tz;this.kind=kind;this.used=used;this.observed=observed;this.unknown=unknown;this.idle=idle;this.locked=locked;revision=rev;}
    private static void exact(JSONObject j,String... keys)throws Exception{
        if(j.length()!=keys.length)throw new IOException("Unknown or missing stats field");
        for(String key:keys)if(!j.has(key))throw new IOException("Missing stats field");
    }
    private static long number(JSONObject j,String key,long minimum,long limit)throws Exception{
        Object raw=j.get(key);if(!(raw instanceof Number)||((Number)raw).doubleValue()!=((Number)raw).longValue())throw new IOException("Invalid stats integer");
        long n=((Number)raw).longValue();if(n<minimum||n>limit)throw new IOException("Invalid stats range");return n;
    }
    private static Long optional(JSONObject j,String key,long limit)throws Exception{return j.isNull(key)?null:number(j,key,0,limit);}
    private static String text(JSONObject j,String key,int max,boolean nullable)throws Exception{
        if(nullable&&j.isNull(key))return null;
        Object raw=j.get(key);if(!(raw instanceof String))throw new IOException("Invalid stats text");
        String s=(String)raw;if(s.length()>max)throw new IOException("Stats text bounds");
        for(int i=0;i<s.length();i++)if(s.charAt(i)<32||s.charAt(i)==127)throw new IOException("Stats control characters");
        return s;
    }
    static UnifiedStats parse(JSONObject j,String identity,String sender)throws Exception{
        exact(j,"v","identity_id","device_id","source_id","day","timezone","day_start_ms","day_end_ms","revision","source_kind","coverage","report","intervals");
        if(number(j,"v",1,1)!=1||!identity.equals(text(j,"identity_id",36,false))||!sender.equals(text(j,"device_id",36,false))||!RelayCrypto.uuid(identity)||!RelayCrypto.uuid(sender)||!RelayCrypto.uuid(text(j,"source_id",36,false)))throw new IOException("Stats identity");
        String day=text(j,"day",10,false),tz=text(j,"timezone",64,false),kind=text(j,"source_kind",9,false);
        if(!day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IOException("Stats day");
        LocalDate date=LocalDate.parse(day);ZoneId zone=ZoneId.of(tz);
        long start=date.atStartOfDay(zone).toInstant().toEpochMilli(),end=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        if(number(j,"day_start_ms",0,9007199254740991L)!=start||number(j,"day_end_ms",0,9007199254740991L)!=end||!(kind.equals("aggregate")||kind.equals("interval")))throw new IOException("Stats day");
        long rev=number(j,"revision",0,2000000000L);JSONObject c=j.getJSONObject("coverage"),r=j.getJSONObject("report");
        exact(c,"observed_ms","unknown_ms");exact(r,"used_ms","metric","idle_ms","locked_ms");
        String metric=text(r,"metric",25,false);if(!metric.equals("windows_foreground")&&!metric.equals("android_screen"))throw new IOException("Stats metric");
        long limit=end-start;if(limit<20*3600000L||limit>28*3600000L)throw new IOException("Stats day duration");
        Long observed=optional(c,"observed_ms",limit),unknown=optional(c,"unknown_ms",limit),used=optional(r,"used_ms",limit),idle=optional(r,"idle_ms",limit),locked=optional(r,"locked_ms",limit);
        if(observed!=null&&unknown!=null&&observed+unknown>limit||used!=null&&observed!=null&&used>observed)throw new IOException("Stats coverage");
        JSONArray intervals=j.getJSONArray("intervals");if(intervals.length()>10000||kind.equals("aggregate")&&intervals.length()!=0)throw new IOException("Stats interval scope");
        long previous=start,measured=0,active=0,idles=0,locks=0;
        for(int i=0;i<intervals.length();i++){
            JSONObject v=intervals.getJSONObject(i);exact(v,"start_ms","end_ms","status","app","domain");
            long lo=number(v,"start_ms",start,end-1),hi=number(v,"end_ms",lo+1,end);String status=text(v,"status",12,false);
            if(lo<previous||!Arrays.asList("active","screen","idle","locked","unobserved").contains(status))throw new IOException("Stats interval order");
            if(status.equals("active")&&!metric.equals("windows_foreground")||status.equals("screen")&&!metric.equals("android_screen"))throw new IOException("Stats metric mismatch");
            String app=text(v,"app",128,true),domain=text(v,"domain",253,true);
            if(app!=null&&(app.indexOf('\\')>=0||app.indexOf('/')>=0||app.indexOf(':')>=0||app.indexOf('?')>=0||app.indexOf('#')>=0)||domain!=null&&!domain.isEmpty()&&(!domain.matches("[A-Za-z0-9.-]+")||domain.contains("..")))throw new IOException("Stats private path");
            long span=hi-lo;previous=hi;
            if(!status.equals("unobserved"))measured+=span;
            if(status.equals("active")||status.equals("screen"))active+=span;
            else if(status.equals("idle"))idles+=span;
            else if(status.equals("locked"))locks+=span;
        }
        if(kind.equals("interval")&&(used!=null&&used!=active||observed!=null&&observed!=measured||unknown!=null&&unknown!=limit-measured||idle!=null&&idle!=idles||locked!=null&&locked!=locks))throw new IOException("Stats interval aggregates");
        return new UnifiedStats(sender,metric,day,tz,kind,used,observed,unknown,idle,locked,rev);
    }
}
