package dev.observatory.probe;
import java.util.*;
import org.json.*;
final class NearbyPairBrokerTest{
 static void ok(boolean v){if(!v)throw new AssertionError("Pair trust");}
 static void reject(Task task)throws Exception{try{task.run();throw new AssertionError("Accepted failed pair");}catch(SecurityException expected){}}
 interface Task{void run()throws Exception;}
 public static void main(String[]args)throws Exception{
  long n=System.currentTimeMillis();RelayCrypto.Identity a=RelayCrypto.identity(RelayCrypto.newId(),"Phone"),b=RelayCrypto.identity(RelayCrypto.newId(),"Computer");Map<String,RelayCrypto.Peer> pins=new HashMap<>();
  NearbyPairBroker server=new NearbyPairBroker(b,new NearbyPairBroker.Trust(){public RelayCrypto.Peer known(String id){return pins.get(id);}public void remember(NearbyTrust.Pair p){pins.put(p.remote.id,p.remote);}public void forget(String id){pins.remove(id);}});
  NearbyTrust.Hello first=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",n),n);
  JSONObject response=server.hello(first.signed,n);NearbyTrust.Hello second=NearbyTrust.verifyHello(response.getJSONObject("hello"),n);NearbyTrust.Pair client=NearbyTrust.session(a,first,second,n);
  String t=response.getString("transcript");ok(client.transcript.equals(t)&&server.pending(n).get(0).pair.sas.equals(client.sas)&&pins.isEmpty());
  JSONObject confirm=NearbyTrust.confirm(client,true);ok(server.remoteConfirmation(t,confirm,n).getString("status").equals("waiting")&&pins.isEmpty());
  server.confirmLocal(t,true,n);JSONObject accepted=server.remoteConfirmation(t,confirm,n);NearbyTrust.verifyConfirm(client,accepted.getJSONObject("confirmation"));ok(pins.containsKey(a.peer.id));
  ok(server.remoteConfirmation(t,confirm,n).getString("status").equals("confirmed"));
    RelayCrypto.Identity spoofed=new RelayCrypto.Identity(a.peer.identity,a.peer.id,a.peer.name,RelayCrypto.pair(),RelayCrypto.pair());
  reject(()->server.hello(NearbyTrust.createHello(spoofed,"",n),n));
  server.forgetPeer(a.peer.id);ok(pins.isEmpty());reject(()->server.remoteConfirmation(t,confirm,n));ok(pins.isEmpty());
  NearbyTrust.Hello retryFirst=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",n),n);JSONObject retryResponse=server.hello(retryFirst.signed,n);NearbyTrust.Pair retryPair=NearbyTrust.session(a,retryFirst,NearbyTrust.verifyHello(retryResponse.getJSONObject("hello"),n),n);JSONObject retryConfirm=NearbyTrust.confirm(retryPair,true);
  reject(()->server.remoteConfirmation(retryPair.transcript,retryConfirm,n+NearbyTrust.WINDOW+1));ok(pins.isEmpty());
  System.out.println("Nearby pair broker: no trust until BOTH confirmations; unknown keys/replay/expiry/revoked transcript fenced");
 }
}
