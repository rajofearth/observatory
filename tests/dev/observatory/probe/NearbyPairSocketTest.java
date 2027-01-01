package dev.observatory.probe;
import java.net.*;
import java.util.*;
import org.json.*;

final class NearbyPairSocketTest {
 static void ok(boolean v,String what){if(!v)throw new AssertionError(what);}
 public static void main(String[] args)throws Exception{
  RelayCrypto.Identity a=RelayCrypto.identity(RelayCrypto.newId(),"Phone"),b=RelayCrypto.identity(RelayCrypto.newId(),"Computer");
  Map<String,RelayCrypto.Peer> pins=new HashMap<>();
  NearbyPairBroker broker=new NearbyPairBroker(b,new NearbyPairBroker.Trust(){public RelayCrypto.Peer known(String id){return pins.get(id);}public void remember(NearbyTrust.Pair p){pins.put(p.remote.id,p.remote);}});
  InetAddress loop=InetAddress.getLoopbackAddress();
  try(NearbySocket.Server server=new NearbySocket.Server(loop,true,q->{
   long now=System.currentTimeMillis();
   if("hello".equals(q.getString("type"))) return broker.hello(q.getJSONObject("hello"),now);
   return broker.remoteConfirmation(q.getString("transcript"),q.getJSONObject("confirmation"),now);
  })) {
   long now=System.currentTimeMillis();
   NearbyTrust.Hello hello=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",now),now);
   NearbySocket.Client stale=new NearbySocket.Client(loop,server.port(),true);
   JSONObject r=stale.call(new JSONObject().put("type","hello").put("hello",hello.signed));
   NearbyTrust.Pair pair=NearbyTrust.session(a,hello,NearbyTrust.verifyHello(r.getJSONObject("hello"),now),now);
   JSONObject q=new JSONObject().put("type","confirm").put("transcript",pair.transcript).put("confirmation",NearbyTrust.confirm(pair,true));
   ok(pins.isEmpty(),"untrusted before Sas"); Thread.sleep(NearbySocket.IDLE_MS+1500);
   try{stale.call(q);throw new AssertionError("old idle socket incorrectly survived");}catch(java.io.IOException expected){}finally{stale.close();}
   ok(pins.isEmpty(),"old socket no trust");
   JSONObject wait=NearbySocket.pairCall(new NearbySocket.Client(loop,server.port(),true),q);
   ok("waiting".equals(wait.getString("status"))&&pins.isEmpty(),"fresh poll cannot bypass human");
   broker.confirmLocal(pair.transcript,true,System.currentTimeMillis());
   JSONObject done=NearbySocket.pairCall(new NearbySocket.Client(loop,server.port(),true),q);
   NearbyTrust.verifyConfirm(pair,done.getJSONObject("confirmation"));
   ok(pins.containsKey(a.peer.id),"both confirmed");
   JSONObject repeat=NearbySocket.pairCall(new NearbySocket.Client(loop,server.port(),true),q);
   NearbyTrust.verifyConfirm(pair,repeat.getJSONObject("confirmation"));
   System.out.println("PASS actual TCP: 13.5s human delay kills old socket; fresh exact signed polls wait, confirm, and retry safely.");
  }
 }
}
