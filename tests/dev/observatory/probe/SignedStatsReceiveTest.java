package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
/** Synthetic desktop signed summary and Android dedicated receive gate. */
final class SignedStatsReceiveTest {
    static int checks;
    static void ok(boolean b,String msg){checks++;if(!b)throw new AssertionError(msg);}
    static void reject(RelayMobileTest.Throwing r)throws Exception{try{r.run();throw new AssertionError("Invalid summary accepted");}catch(SecurityException|IOException|java.security.GeneralSecurityException|JSONException expected){checks++;}}
    static final String DAY="2026-12-28",ZONE="Asia/Kolkata";
    static final long START=LocalDate.parse(DAY).atStartOfDay(ZoneId.of(ZONE)).toInstant().toEpochMilli();
    static JSONObject obj(Object... a)throws Exception{JSONObject j=new JSONObject();for(int n=0;n<a.length;n+=2)j.put((String)a[n],a[n+1]==null?JSONObject.NULL:a[n+1]);return j;}
    static JSONObject doc(RelayCrypto.Identity d,String source,long rev)throws Exception{return obj("v",2,"identity_id",d.peer.identity,"device_id",d.peer.id,"source_id",source,"day",DAY,"timezone",ZONE,"day_start_ms",START,"day_end_ms",START+86400000,"revision",rev,"source_kind","aggregate","coverage",obj("observed_ms",14400000,"unknown_ms",72000000),"report",obj("metric","windows_foreground","used_ms",7200000,"idle_ms",1800000,"locked_ms",null),"intervals",new JSONArray(),"details",obj("apps",new JSONArray().put(obj("app","Synthetic Editor","used_ms",3600000)),"apps_truncated",false,"movement",null,"health",obj("at_ms",START+3000000,"battery_percent",72,"memory_available_bytes",3000000000L,"storage_free_bytes",9000000000L,"mobile_bytes",null,"wifi_bytes",null)));}
    static RelayIncoming.Item transfer(File root,JSONObject doc,RelayCrypto.Identity signer,RelayCrypto.Identity dest,RelayRegistry r,String name)throws Exception{
        JSONObject signed=StatsExportProtocol.signed(doc,signer);
        RelayFileQueue.Transfer t=RelayFileQueue.stage(root,new ByteArrayInputStream(RelayCrypto.bytes(RelayCrypto.canonical(signed))),name,StatsExportProtocol.MIME,"stats",signer,dest.peer,null);
        return RelayIncoming.verify(t.manifest,t.signature,RelayHttp.hash(t.manifest),dest,r);
    }
    static RelayIncoming.Source chunks(File root){return (item,n)->Files.readAllBytes(new File(new File(root,item.id()),n+".bin").toPath());}
    public static void main(String[] args)throws Exception{
        JSONObject f=StatsExportProtocolTest.fixture(),sr=f.getJSONObject("registry");String owner=sr.getJSONObject("registry").getString("owner_id");
        RelayRegistry reg=RelayRegistry.parse(sr,f.getString("owner_fingerprint"),0);
        RelayCrypto.Identity phone=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),desktop=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        String source=RelayCrypto.newId();JSONObject d=doc(desktop,source,1),signed=StatsExportProtocol.signed(d,desktop);
        SignedStats first=SignedStats.parse(signed,owner,desktop.peer,"desktop");
        ok(first.base.used==7200000L&&first.apps.size()==1&&first.health.getLong("battery_percent")==72,"typed aggregate");
        ok(first.base.locked==null&&first.base.unknown==72000000L&&first.document.getJSONArray("intervals").length()==0,"null unknown/no invented intervals");
        reject(()->SignedStats.parse(signed,phone.peer.id,desktop.peer,"desktop"));
        reject(()->SignedStats.parse(signed,owner,phone.peer,"desktop"));
        reject(()->SignedStats.parse(signed,owner,desktop.peer,"phone"));
        JSONObject tampered=new JSONObject(signed.toString());tampered.getJSONObject("doc").getJSONObject("report").put("used_ms",1);
        reject(()->SignedStats.parse(tampered,owner,desktop.peer,"desktop"));
        JSONObject extra=doc(desktop,source,2);extra.getJSONObject("details").put("raw",true);
        reject(()->SignedStats.parse(StatsExportProtocol.signed(extra,desktop),owner,desktop.peer,"desktop"));
        JSONObject route=doc(desktop,source,2);route.getJSONObject("details").put("movement",obj("steps",null,"distance_m",null,"route",new JSONArray(),"route_truncated",false));
        reject(()->SignedStats.parse(StatsExportProtocol.signed(route,desktop),owner,desktop.peer,"desktop"));
        JSONObject privateLabel=doc(desktop,source,2);privateLabel.getJSONObject("details").getJSONArray("apps").getJSONObject(0).put("app","C:/private");
        reject(()->SignedStats.parse(StatsExportProtocol.signed(privateLabel,desktop),owner,desktop.peer,"desktop"));
        JSONObject next=doc(desktop,source,2);SignedStats second=SignedStats.parse(StatsExportProtocol.signed(next,desktop),owner,desktop.peer,"desktop");
        ok(SignedStats.advance(first,second)&&!SignedStats.advance(second,first)&&!SignedStats.advance(first,first),"revision/replay");
        JSONObject sameRev=doc(desktop,source,1);sameRev.getJSONObject("report").put("used_ms",10);
        reject(()->SignedStats.advance(first,SignedStats.parse(StatsExportProtocol.signed(sameRev,desktop),owner,desktop.peer,"desktop")));
        reject(()->SignedStats.advance(first,SignedStats.parse(StatsExportProtocol.signed(doc(desktop,RelayCrypto.newId(),2),desktop),owner,desktop.peer,"desktop")));
        File root=Files.createTempDirectory("signed-stats-receive").toFile(),receipts=new File(root,"receipts"),saved=new File(root,"durable");
        try{
            RelayIncoming.Item item=transfer(root,d,desktop,phone,reg,"obs-stats-"+DAY+".json");
            int[] count={0,0};RelayIncoming.StatsSink sink=verified->{count[0]++;try(FileOutputStream out=new FileOutputStream(saved)){out.write(RelayCrypto.bytes(RelayCrypto.canonical(verified.envelope)));out.getFD().sync();}};
            RelayIncoming.Ack ack=(entry,proof)->{ok(saved.isFile()&&new File(receipts,entry.id()+".json").isFile(),"durable before ACK");ok(RelayCrypto.verify(phone.peer.signing,"OBS1-RECEIPT",proof.getJSONObject("receipt"),proof.getString("receipt_sig")),"signed ACK");count[1]++;};
            reject(()->RelayIncoming.receiveStats(item,phone,reg,receipts,verified->{throw new IOException("synthetic storage failure");},chunks(root),ack));
            ok(count[1]==0&&!new File(receipts,item.id()+".json").exists(),"failed durable store no ACK");
            RelayIncoming.receiveStats(item,phone,reg,receipts,sink,chunks(root),ack);
            RelayIncoming.receiveStats(item,phone,reg,receipts,sink,chunks(root),ack);
            ok(count[0]==2&&count[1]==2,"retry revalidates durable summary before ACK");
            RelayIncoming.Item wrong=transfer(root,d,desktop,phone,reg,"obs-stats-2026-12-27.json");
            reject(()->RelayIncoming.receiveStats(wrong,phone,reg,receipts,sink,chunks(root),ack));
            reject(()->RelayIncoming.receiveStats(item,phone,reg,receipts,sink,(entry,index)->{byte[] c=chunks(root).read(entry,index);c[0]^=1;return c;},ack));
            reject(()->RelayIncoming.receive(item,phone,reg,new File(root,"ordinary"),null,chunks(root),ack,null));
            reject(()->RelayFileQueue.stage(root,new ByteArrayInputStream(RelayCrypto.bytes("fixture")),"bad.json",StatsExportProtocol.MIME,"file",desktop,phone.peer,null));
            ok(count[0]==2&&count[1]==2,"invalid input never reaches persistence or ACK");
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
        System.out.println("Signed desktop summary receive, validation, scope, revision and durable ACK: "+checks+" checks PASS");
    }
}
