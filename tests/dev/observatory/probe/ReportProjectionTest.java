package dev.observatory.probe;

import org.json.*;
import java.util.*;

final class ReportProjectionTest {
    static void require(boolean x){if(!x)throw new AssertionError();}
    static JSONObject envelope(JSONObject data,String kind)throws Exception{
        return new JSONObject().put("schema",1).put("id","snapshot-1").put("kind",kind).put("date","2026-12-26").put("data",data);
    }
    static JSONArray list(int n)throws Exception{
        JSONArray a=new JSONArray();String label=String.join("",Collections.nCopies(120,"界"));
        for(int i=0;i<n;i++)a.put(new JSONObject().put("index",i).put("label",label));
        return a;
    }
    public static void main(String[] args)throws Exception{
        String small=envelope(new JSONObject().put("total",5),"snapshot").toString();
        require(small.equals(ReportProjection.forTransport(small)));
        JSONObject data=new JSONObject().put("usage",new JSONObject().put("screen_on_ms_estimate",300).put("apps",list(800)))
          .put("battery",new JSONObject().put("pct_discharged_observed",20).put("samples",list(600)))
          .put("collector_health_samples",list(400));
        String full=envelope(data,"daily").toString();require(ReportProjection.bytes(full)>250000);
        String projected=ReportProjection.forTransport(full);require(projected!=null&&ReportProjection.bytes(projected)<=245000);
        require(projected.equals(ReportProjection.forTransport(full)));require(projected.equals(ReportProjection.forTransport(projected)));
        JSONObject p=new JSONObject(projected),d=p.getJSONObject("data"),original=new JSONObject(full).getJSONObject("data");
        require("snapshot-1".equals(p.getString("id")));require(d.getJSONObject("usage").getInt("screen_on_ms_estimate")==300);
        require(d.getJSONObject("battery").getInt("pct_discharged_observed")==20);
        require(original.getJSONObject("usage").getJSONArray("apps").length()==800);
        require(original.getJSONObject("battery").getJSONArray("samples").length()==600);
        JSONObject omitted=d.getJSONObject("transport_projection").getJSONObject("omitted_list_detail");
        for(String key:Arrays.asList("usage.apps","battery.samples","collector_health_samples")){
            String[] path=key.split("\\.");JSONArray before=path.length==1?original.getJSONArray(path[0]):original.getJSONObject(path[0]).getJSONArray(path[1]);
            JSONArray after=path.length==1?d.getJSONArray(path[0]):d.getJSONObject(path[0]).getJSONArray(path[1]);
            if(after.length()<before.length()){
                JSONObject info=omitted.getJSONObject(key);
                require(info.getInt("original_count")==before.length()&&info.getInt("included_count")==after.length());
                if(after.length()>0)require(after.getJSONObject(0).getInt("index")==("usage.apps".equals(key)?0:before.length()-after.length()));
            }
        }
        String unbounded=envelope(new JSONObject().put("unknown",list(1000)),"daily").toString();require(ReportProjection.forTransport(unbounded)==null);
        require(ReportProjection.forTransport(envelope(data,"signal").toString())==null);
        if(args.length>0)java.nio.file.Files.write(java.nio.file.Paths.get(args[0]),projected.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("Transport projection: "+ReportProjection.bytes(full)+" -> "+ReportProjection.bytes(projected)+" UTF-8 bytes; totals/identity intact");
    }
}
