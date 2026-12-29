package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Actual Android journal framing/staging with synthetic AAC silence only. */
public final class AudioJournalJavaInterop {
 static void need(boolean b,String s){if(!b)throw new AssertionError(s);}
 static JSONObject read(File f)throws Exception{return new JSONObject(new String(Files.readAllBytes(f.toPath()),java.nio.charset.StandardCharsets.UTF_8));}
 public static void main(String[] args)throws Exception{
  String phase=args[0];int port=Integer.parseInt(args[1]);File root=new File(args[2]);JSONObject fixture=read(new File(args[3])),vec=read(new File(args[4]));need(fixture.getString("warning").startsWith("SYNTHETIC TEST KEYS ONLY")&&vec.getString("warning").equals("SYNTHETIC AAC SILENCE ONLY"),"synthetic only");
  JSONObject signedRegistry=fixture.getJSONObject("registry");String owner=signedRegistry.getJSONObject("registry").getString("owner_id");RelayRegistry reg=RelayRegistry.parse(signedRegistry,fixture.getString("owner_fingerprint"),0);RelayCrypto.Identity phone=RelayMobileTest.identity(fixture.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(fixture.getJSONObject("receiver"),"Synthetic desktop",owner);AudioJournalProtocol.destination(reg,phone,pc.peer.id);
  byte[] audio=Files.readAllBytes(Paths.get(args[5]));need(RelayCrypto.hash(audio).equals(vec.getString("content_sha256")),"exact synthetic AAC");JSONObject template=vec.getJSONObject("doc");long started=template.getLong("started_ms");String session=template.getString("session_id"),clip=template.getString("clip_id");int index=template.getInt("segment_index");long duration=1000;
  if("late".equals(phase)){clip=(started+60000)+"-33333333333333333333333333333333";index=3;}
  else if("overlap".equals(phase)){clip=(started+500)+"-22222222222222222222222222222222";index=2;}
  else if("conflict".equals(phase))duration=2000;
  else if("container".equals(phase)){clip=(started+120000)+"-44444444444444444444444444444444";index=4;audio=RelayCrypto.bytes("SYNTHETIC NOT AN AUDIO CONTAINER");}
  else need("early".equals(phase)||"duplicate".equals(phase),"phase");
  JSONObject doc=AudioJournalProtocol.doc(phone,pc.peer,clip,session,index,duration,template.getString("timezone"),audio);
  byte[] frame="early".equals(phase)?RelayCrypto.unb64(vec.getString("frame_b64")):AudioJournalProtocol.frame(doc,audio,phone,pc.peer);
  RelayFileQueue.Transfer t=RelayFileQueue.stageAudio(new File(root,"java-outbound-"+phase),frame,clip,phone,pc.peer);RelayHttp http=RelayHttp.loopbackForTests(port,phone,reg,()->{});need(!http.sendOrPoll(t,null),"wait for receipt");System.out.println("PASS exact Java journal frame staged "+phase);
  Arrays.fill(audio,(byte)0);Arrays.fill(frame,(byte)0);
 }
}
