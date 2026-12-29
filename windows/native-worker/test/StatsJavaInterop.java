package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
/** Synthetic exact Android exporter/relay contract counterpart, no actual device/owner data. */
public final class StatsJavaInterop {
 static void need(boolean b,String s){if(!b)throw new AssertionError(s);}
 static JSONObject read(File f)throws Exception{return new JSONObject(new String(Files.readAllBytes(f.toPath()),java.nio.charset.StandardCharsets.UTF_8));}
 public static void main(String[] args)throws Exception{
  String phase=args[0];int port=Integer.parseInt(args[1]);File root=new File(args[2]);JSONObject fixture=read(new File(args[3])),vec=read(new File(args[4]));need(fixture.getString("warning").startsWith("SYNTHETIC TEST KEYS ONLY")&&vec.getString("warning").startsWith("SYNTHETIC TEST VECTOR ONLY"),"synthetic only");
  JSONObject signedRegistry=fixture.getJSONObject("registry");String owner=signedRegistry.getJSONObject("registry").getString("owner_id");RelayRegistry reg=RelayRegistry.parse(signedRegistry,fixture.getString("owner_fingerprint"),0);RelayCrypto.Identity phone=RelayMobileTest.identity(fixture.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(fixture.getJSONObject("receiver"),"Synthetic desktop",owner);
  JSONObject signed=new JSONObject(vec.getJSONObject("signed").toString());JSONObject doc=signed.getJSONObject("doc");String kind="stats",mime=StatsExportProtocol.MIME;
  if("newer".equals(phase)||"conflict".equals(phase)){doc.put("revision",2);if("conflict".equals(phase))doc.getJSONObject("details").put("apps",new JSONArray());signed=StatsExportProtocol.signed(doc,phone);}
  else if("tamper".equals(phase)){String sig=signed.getString("signature");signed.put("signature",(sig.charAt(0)=='A'?"B":"A")+sig.substring(1));}
  else if("wrong-owner".equals(phase)){doc.put("identity_id",RelayCrypto.newId());signed=StatsExportProtocol.signed(doc,phone);}
  else if("wrong-kind".equals(phase))kind="file";
  else need("normal".equals(phase)||"duplicate".equals(phase)||"stale".equals(phase),"phase");
  byte[] payload=RelayCrypto.bytes(RelayCrypto.canonical(signed));RelayFileQueue.Transfer t=RelayFileQueue.stage(new File(root,"java-outbound"),new ByteArrayInputStream(payload),"obs-stats-"+doc.getString("day")+".json",mime,kind,phone,pc.peer,null);
  RelayHttp http=RelayHttp.loopbackForTests(port,phone,reg,()->{});need(!http.sendOrPoll(t,null),"wait for receipt");System.out.println("PASS Java signed fixture staged: "+phase);
 }
}
