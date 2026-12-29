package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Exact dedicated Android signed stats receiver, synthetic native source and disposable local fixture sink. */
public final class StatsReceiveJavaInterop {
 static void need(boolean b,String s){if(!b)throw new AssertionError(s);}
 static JSONObject read(File f)throws Exception{return new JSONObject(new String(Files.readAllBytes(f.toPath()),java.nio.charset.StandardCharsets.UTF_8));}
 static void write(File f,JSONObject doc)throws Exception{File tmp=new File(f.getPath()+".tmp");try(FileOutputStream o=new FileOutputStream(tmp)){o.write(RelayCrypto.bytes(RelayCrypto.canonical(doc)));o.getFD().sync();}Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
 public static void main(String[] args)throws Exception{
  String phase=args[0];int port=Integer.parseInt(args[1]);File root=new File(args[2]);JSONObject fixture=read(new File(args[3]));need(fixture.getString("warning").startsWith("SYNTHETIC TEST KEYS ONLY"),"synthetic only");
  JSONObject signedRegistry=fixture.getJSONObject("registry");String owner=signedRegistry.getJSONObject("registry").getString("owner_id");RelayRegistry reg=RelayRegistry.parse(signedRegistry,fixture.getString("owner_fingerprint"),0);
  RelayCrypto.Identity phone=RelayMobileTest.identity(fixture.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(fixture.getJSONObject("receiver"),"Synthetic desktop",owner);
  RelayHttp http=RelayHttp.loopbackForTests(port,phone,reg,()->{});List<RelayIncoming.Item> list=http.inbox();need(list.size()==1,"exact selected summary");RelayIncoming.Item item=list.get(0);need("stats".equals(item.manifest.getString("kind"))&&item.sender.peer.id.equals(pc.peer.id),"desktop stats only");
  File saved=new File(root,"android-summary.json");int[] writes={0},applies={0},acks={0};
  RelayIncoming.StatsSink sink=(verified)->{applies[0]++;JSONObject d=verified.document;need(d.getInt("v")==2&&d.getString("source_kind").equals("aggregate")&&d.getJSONArray("intervals").length()==0&&d.getJSONObject("report").getString("metric").equals("windows_foreground"),"typed aggregate only");need(d.getJSONObject("coverage").getLong("observed_ms")==14400000L&&d.getJSONObject("coverage").getLong("unknown_ms")==72000000L&&d.getJSONObject("report").getLong("used_ms")==7200000L,"truthful partial coverage");need(d.getJSONObject("details").isNull("movement")&&d.getJSONObject("details").getJSONObject("health").getInt("battery_percent")==67,"safe typed health");need(!RelayCrypto.canonical(d).contains("private.example"),"domain leaked");if(d.getInt("revision")==1)need(d.getJSONObject("details").isNull("apps"),"opt-out labels leaked");else if(!"conflict".equals(phase))need(d.getJSONObject("details").getJSONArray("apps").length()==2,"opt-in labels absent");
   if(saved.exists()){JSONObject prior=read(saved);long old=prior.getJSONObject("doc").getLong("revision"),rev=d.getLong("revision");if(old>rev)return;if(old==rev){if(!RelayCrypto.canonical(prior.getJSONObject("doc")).equals(RelayCrypto.canonical(d)))throw new SecurityException("same-revision conflict");return;}}
   write(saved,verified.envelope);writes[0]++;
  };
  RelayIncoming.Ack ack=(i,s)->{need(saved.isFile(),"ACK before durable summary");acks[0]++;http.acknowledge(i,s);};
  if("bad".equals(phase)||"conflict".equals(phase)){boolean denied=false;try{RelayIncoming.receiveStats(item,phone,reg,new File(root,"android-receipts"),sink,http::read,ack);}catch(Exception expected){denied=true;}need(denied&&writes[0]==0&&acks[0]==0,"invalid summary ACK");System.out.println("PASS Android rejected "+phase+" before store/ACK");return;}
  if("off".equals(phase)){boolean lost=false;try{RelayIncoming.receiveStats(item,phone,reg,new File(root,"android-receipts"),sink,http::read,(i,s)->{need(saved.isFile(),"ACK before durable summary");throw new IOException("synthetic lost ACK");});}catch(IOException expected){lost=true;}need(lost&&writes[0]==1,"forced lost ACK");}
  RelayIncoming.receiveStats(item,phone,reg,new File(root,"android-receipts"),sink,http::read,ack);
  need(acks[0]==1&&writes[0]==("stale".equals(phase)?0:1)&&read(saved).getJSONObject("doc").getInt("revision")==("off".equals(phase)?1:2),"Android revision durability");
  System.out.println("PASS Android exact signed native summary received, "+phase+", durable before signed ACK"+("off".equals(phase)?", lost ACK retry idempotent":""));
 }
}
