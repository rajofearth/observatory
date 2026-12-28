package dev.observatory.probe;

import org.json.*;
import java.io.IOException;
import java.time.*;
import java.util.*;

/** Device-specific observed coverage; no artificial combined unique screen-time total. */
final class UnifiedStats {
    final String device,metric,day,timezone,kind;final Long used,observed,unknown,idle,locked;final long revision;
    private UnifiedStats(String device,String metric,String day,String tz,String kind,Long used,Long observed,Long unknown,Long idle,Long locked,long rev){this.device=device;this.metric=metric;this.day=day;timezone=tz;this.kind=kind;this.used=used;this.observed=observed;this.unknown=unknown;this.idle=idle;this.locked=locked;revision=rev;}
    private static Long optional(JSONObject j,String key,long limit)throws Exception{
        if(!j.has(key)||j.isNull(key))return null;Object raw=j.get(key);if(!(raw instanceof Number)||((Number)raw).doubleValue()!=((Number)raw).longValue())throw new IOException("Invalid coverage");
        long n=((Number)raw).longValue();if(n<0||n>limit)throw new IOException("Invalid coverage");return n;
    }
    static UnifiedStats parse(JSONObject j,String identity,String sender)throws Exception{
        if(j.getInt("v")!=1||!identity.equals(j.getString("identity_id"))||!sender.equals(j.getString("device_id"))||!RelayCrypto.uuid(j.getString("source_id")))throw new IOException("Stats identity");
        String day=j.getString("day"),tz=j.getString("timezone"),kind=j.getString("source_kind");LocalDate date=LocalDate.parse(day);ZoneId zone=ZoneId.of(tz);
        long start=date.atStartOfDay(zone).toInstant().toEpochMilli(),end=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        if(j.getLong("day_start_ms")!=start||j.getLong("day_end_ms")!=end||!(kind.equals("aggregate")||kind.equals("interval")))throw new IOException("Stats day");
        long rev=j.getLong("revision");if(rev<0)throw new IOException("Stats revision");JSONObject c=j.getJSONObject("coverage"),r=j.getJSONObject("report");
        String metric=r.getString("metric");if(!metric.equals("windows_foreground")&&!metric.equals("android_screen"))throw new IOException("Stats metric");
        long limit=end-start;Long observed=optional(c,"observed_ms",limit),unknown=optional(c,"unknown_ms",limit),used=optional(r,"used_ms",limit),idle=optional(r,"idle_ms",limit),locked=optional(r,"locked_ms",limit);
        if(observed!=null&&unknown!=null&&observed+unknown>limit||used!=null&&observed!=null&&used>observed)throw new IOException("Stats coverage");
        JSONArray intervals=j.getJSONArray("intervals");if(intervals.length()>10000||kind.equals("aggregate")&&intervals.length()!=0)throw new IOException("Stats interval scope");
        long previous=start;for(int i=0;i<intervals.length();i++){JSONObject v=intervals.getJSONObject(i);long lo=v.getLong("start_ms"),hi=v.getLong("end_ms");String status=v.getString("status");if(lo<previous||hi<=lo||hi>end||!Arrays.asList("active","screen","idle","locked","unobserved").contains(status))throw new IOException("Stats interval order");previous=hi;}
        return new UnifiedStats(sender,metric,day,tz,kind,used,observed,unknown,idle,locked,rev);
    }
}
