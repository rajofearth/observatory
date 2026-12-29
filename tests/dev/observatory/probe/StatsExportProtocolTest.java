package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
/** Synthetic authoritative report fixture; no phone/private data. */
final class StatsExportProtocolTest {
    static final String DAY="2026-12-28",ZONE="Asia/Kolkata";
    static final long START=LocalDate.parse(DAY).atStartOfDay(ZoneId.of(ZONE)).toInstant().toEpochMilli(),END=START+86400000L,NOW=START+86400000L+1000L;
    private static int checks;
    static void check(boolean pass,String msg){checks++;if(!pass)throw new AssertionError(msg);}
    static JSONObject obj(Object... a)throws Exception{JSONObject j=new JSONObject();for(int i=0;i<a.length;i+=2)j.put((String)a[i],a[i+1]==null?JSONObject.NULL:a[i+1]);return j;}
    static JSONObject fixture()throws Exception{return new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8));}
    static JSONObject report()throws Exception{return obj("period_start_ms",START,"period_end_ms",START+12*3600000L,"timezone",ZONE,
        "coverage",obj("live_sample_count",5),
        "usage",obj("usage_access",true,"observed_events",42,"screen_state_known_ms_estimate",8*3600000L,"screen_on_ms_estimate",3*3600000L,"apps",new JSONArray().put(obj("package","synthetic.secret.package","label","Synthetic Editor","foreground_ms_estimate",2000000)).put(obj("label","Synthetic Editor","foreground_ms_estimate",300000)).put(obj("label","Synthetic Browser","foreground_ms_estimate",400000)).put(obj("label","C:/secret/path","foreground_ms_estimate",10))),
        "motion",obj("steps_observed",1900,"step_distance_m_estimate",1368,"gps_fixes",25,"latitude",12345,"longitude",45678),
        "battery",obj("samples",new JSONArray().put(obj("ts",START+1000,"pct",88.4))),
        "collector_health_samples",new JSONArray().put(obj("ts",START+1000,"ram_available_bytes",1000000000L,"storage_available_bytes",2000000000L,"unnecessary","private")),
        "mobile_network",obj("available",true,"rx_bytes",1500,"tx_bytes",500,"uid_buckets",new JSONArray().put("secret uid")),
        "wifi_network",obj("available",false,"rx_bytes",9999999),
        "calls",obj("name","private caller"),"notification_statistics",obj("body","private notification"));
    }
    public static void main(String[] args)throws Exception{
        JSONObject f=fixture(),signedRegistry=f.getJSONObject("registry");String owner=signedRegistry.getJSONObject("registry").getString("owner_id");
        RelayCrypto.Identity phone=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),desktop=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        RelayRegistry registry=RelayRegistry.parse(signedRegistry,f.getString("owner_fingerprint"),0);
        JSONObject local=report(),doc=StatsExportProtocol.project(local,DAY,phone,true,1,NOW),d=doc.getJSONObject("details");
        check(doc.getInt("v")==2&&doc.getJSONArray("intervals").length()==0&&doc.getString("source_kind").equals("aggregate"),"no fabricated intervals");
        check(doc.getJSONObject("report").getLong("used_ms")==10800000L&&doc.getJSONObject("coverage").getLong("unknown_ms")==57600000L,"coverage partial day");
        check(d.getJSONArray("apps").length()==2&&d.getBoolean("apps_truncated")&&d.getJSONArray("apps").getJSONObject(0).getLong("used_ms")==2300000,"dedup labels and omit path");
        check(d.getJSONObject("movement").getLong("steps")==1900&&d.getJSONObject("movement").isNull("route"),"route never exported");
        check(d.getJSONObject("health").getLong("battery_percent")==88&&d.getJSONObject("health").getLong("mobile_bytes")==2000&&d.getJSONObject("health").isNull("wifi_bytes"),"typed health and unavailable network");
        JSONObject signed=StatsExportProtocol.signed(doc,phone);
        String wire=RelayCrypto.canonical(signed);check(!wire.contains("secret")&&!wire.contains("latitude")&&!wire.contains("private caller")&&!wire.contains("private notification")&&!wire.contains("synthetic.secret.package"),"minimum data allowlist");
        check(RelayCrypto.verify(phone.peer.signing,"OBS1-STATS",doc,signed.getString("signature")),"signature");
        check(StatsExportProtocol.destination(registry,phone,desktop.peer.id)!=null,"approved desktop");
        RelayMobileTest.reject(()->StatsExportProtocol.destination(registry,phone,phone.peer.id));checks++;
        RelayMobileTest.reject(()->StatsExportProtocol.destination(registry,desktop,phone.peer.id));checks++;
        JSONObject noApps=StatsExportProtocol.project(local,DAY,phone,false,2,NOW);check(noApps.getJSONObject("details").isNull("apps")&&!noApps.getJSONObject("details").getBoolean("apps_truncated"),"explicit opt-in app names");
        check(noApps.getString("source_id").equals(doc.getString("source_id")),"source stable");
        JSONObject missing=report();missing.getJSONObject("usage").put("observed_events",0);missing.getJSONObject("motion").put("steps_observed",0);missing.getJSONObject("battery").put("samples",new JSONArray());missing.put("collector_health_samples",new JSONArray());missing.getJSONObject("mobile_network").put("available",false);
        JSONObject absent=StatsExportProtocol.project(missing,DAY,phone,true,3,NOW);check(absent.getJSONObject("report").isNull("used_ms")&&absent.getJSONObject("coverage").isNull("unknown_ms")&&absent.getJSONObject("details").isNull("movement")&&absent.getJSONObject("details").isNull("health")&&absent.getJSONObject("details").isNull("apps"),"unknown not zero");
        JSONObject corrupt=report();corrupt.getJSONObject("coverage").put("local_read_incomplete",true);RelayMobileTest.reject(()->StatsExportProtocol.project(corrupt,DAY,phone,false,4,NOW));checks++;
        RelayMobileTest.reject(()->StatsExportProtocol.project(local,"2026-12-27",phone,false,4,NOW));checks++;
        RelayMobileTest.reject(()->StatsExportProtocol.project(local,DAY,phone,false,4,START));checks++;
        JSONObject large=report();JSONArray many=new JSONArray();for(int i=0;i<300;i++)many.put(obj("label","Fixture "+i,"foreground_ms_estimate",100+i));large.getJSONObject("usage").put("apps",many);
        JSONObject cap=StatsExportProtocol.project(large,DAY,phone,true,5,NOW).getJSONObject("details");check(cap.getJSONArray("apps").length()==128&&cap.getBoolean("apps_truncated"),"bounded app details");
        File root=Files.createTempDirectory("stats-fixture").toFile();
        try{
            RelayFileQueue.Transfer t=RelayFileQueue.stage(root,new ByteArrayInputStream(RelayCrypto.bytes(wire)),"obs-stats-"+DAY+".json",StatsExportProtocol.MIME,"stats",phone,desktop.peer,null);
            check(t.manifest.getString("kind").equals("stats")&&!RelayCrypto.canonical(t.manifest).contains("Synthetic Editor"),"encrypted stats transfer kind");
            File target=new File(root,"output");JSONObject receipt=RelayFileQueue.receiveSynthetic(t,phone.peer,desktop,target);check(Arrays.equals(Files.readAllBytes(target.toPath()),RelayCrypto.bytes(wire)),"decrypt exact signed doc");
            RelayFileQueue.acceptReceipt(t,desktop.peer,receipt.getJSONObject("receipt"),receipt.getString("receipt_sig"));check(RelayFileQueue.verifiedReceipt(t,desktop.peer),"signed receipt");
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(path->{try{Files.delete(path);}catch(Exception ignored){}});}
        if(args.length==1){
            JSONObject vector=obj("warning","SYNTHETIC TEST VECTOR ONLY","owner_id",owner,"phone_id",phone.peer.id,"desktop_id",desktop.peer.id,"phone_sign_spki",RelayCrypto.b64(phone.peer.signing.getEncoded()),"signed",signed,"no_apps",StatsExportProtocol.signed(noApps,phone),"missing",StatsExportProtocol.signed(absent,phone),"mime",StatsExportProtocol.MIME,"filename","obs-stats-"+DAY+".json");
            Files.write(Paths.get(args[0]),RelayCrypto.bytes(RelayCrypto.canonical(vector)));
        }
        System.out.println("Stats projection/signature/scope/encryption: "+checks+" checks PASS");
    }
}
