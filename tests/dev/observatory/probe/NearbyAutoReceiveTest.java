package dev.observatory.probe;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.json.*;
final class NearbyAutoReceiveTest {
 static void ok(boolean v,String label){if(!v)throw new AssertionError(label);}
 static void clean(File f){if(f.isDirectory())for(File x:Objects.requireNonNull(f.listFiles()))clean(x);f.delete();}
 public static void main(String[]args)throws Exception{
  NearbyAutoReceive policy=new NearbyAutoReceive();List<String> visible=Arrays.asList("b","unknown","a","b");Set<String> trusted=new HashSet<>(Arrays.asList("a","b"));
  ok("a".equals(policy.next(visible,trusted))&&"b".equals(policy.next(visible,trusted)),"trusted rotation");
  policy.pause();ok(policy.next(visible,trusted)==null,"sticky pause");policy.resume();trusted.clear();ok(policy.next(visible,trusted)==null,"revocation gate");ok(NearbyAutoReceive.requiredSpace(200L*1024*1024)==432L*1024*1024,"large quota reserve");
  RelayCrypto.Identity s=RelayCrypto.identity(RelayCrypto.newId(),"Sender"),r=RelayCrypto.identity(RelayCrypto.newId(),"Receiver"),u=RelayCrypto.identity(RelayCrypto.newId(),"Unknown");
  NearbyTrust.Pair tx=NearbyTrust.restored(s,r.peer),rx=NearbyTrust.restored(r,s.peer),unknown=NearbyTrust.restored(u,s.peer);
  File root=Files.createTempDirectory("nearby-auto-test").toFile();AtomicLong epoch=new AtomicLong(1);
  NearbyFileExchange service=new NearbyFileExchange(tx,new File(root,"out"),new NearbyTrust.Replay(),epoch::get);
  NearbyFileExchange.Channel wire=q->service.process(q,System.currentTimeMillis());
  Map<String,byte[]> expected=new HashMap<>();List<RelayFileQueue.Transfer> staged=new ArrayList<>();
  try{
   for(String name:new String[]{"a.pdf","b.png","c.txt"}){byte[] bytes=new byte[1050000];new Random(name.hashCode()).nextBytes(bytes);expected.put(name,bytes);staged.add(service.queue(new ByteArrayInputStream(bytes),name,name.endsWith(".pdf")?"application/pdf":name.endsWith(".png")?"image/png":"text/plain",null));ok(NearbyFileExchange.list(rx,wire).isEmpty(),"staging remains private");}
   epoch.incrementAndGet();List<RelayIncoming.Item> batch=NearbyFileExchange.list(rx,wire);ok(batch.size()==3,"whole batch released");try{NearbyFileExchange.list(unknown,wire);throw new AssertionError("unknown accepted");}catch(SecurityException expectedFailure){}
   NearbyProgress progress=new NearbyProgress(Arrays.asList(new NearbyProgress.FileSize("first",1050000),new NearbyProgress.FileSize("second",1050000),new NearbyProgress.FileSize("third",1050000)),System.nanoTime());
   int count=0;for(RelayIncoming.Item item:batch){RelayIncoming.Meta meta=RelayIncoming.metadata(item,rx.local);final ByteArrayOutputStream saved=new ByteArrayOutputStream();final boolean[] durable={false};
    RelayIncoming.Destination dest=new RelayIncoming.Destination(){public OutputStream openNew(RelayIncoming.Meta m,String id){saved.reset();return saved;}public void finish(RelayIncoming.Meta m)throws Exception{RelayIncoming.verifyReadback(new ByteArrayInputStream(saved.toByteArray()),m);durable[0]=true;}public void abort(){if(!durable[0])saved.reset();}};
    if(count==0){policy.pause();try{NearbyFileExchange.receive(rx,item,new File(root,"receipts"),dest,q->{if(policy.paused())throw new IOException("Paused");return wire.call(q);},null);throw new AssertionError("paused accepted");}catch(IOException expectedFailure){}ok(!durable[0],"cancel before save");policy.resume();}
    progress.begin(System.nanoTime());NearbyFileExchange.receive(rx,item,new File(root,"receipts"),dest,q->{if("ack".equals(q.getJSONObject("body").getString("op")))ok(durable[0],"receipt after durable verification");return wire.call(q);},n->{progress.verified(n,System.nanoTime());if(n==meta.length)progress.verifying(System.nanoTime());});
    progress.confirmed(System.nanoTime());ok(durable[0]&&Arrays.equals(expected.get(meta.name),saved.toByteArray()),"received exact bytes");count++;
   }
   ok(progress.view(System.nanoTime()).totalDone==3150000,"aggregate exact bytes");for(RelayFileQueue.Transfer f:staged)ok(RelayFileQueue.verifiedReceipt(f,tx.remote),"signed receipt");ok(NearbyFileExchange.list(rx,wire).isEmpty(),"no duplicate receipt delivery");
   // A new sender Activity/listener means different ephemeral TCP port, but the same signed identity.
   java.net.InetAddress loop=java.net.InetAddress.getLoopbackAddress();
   String oldName=NearbyResolveQueue.sessionName(s.peer.id,"00000001"),newName=NearbyResolveQueue.sessionName(s.peer.id,"00000002");
   ok(!oldName.equals(newName),"fresh listener instance");
   NearbySocket.Server first=new NearbySocket.Server(loop,true,wire::call);
   try(NearbySocket.Server second=new NearbySocket.Server(loop,true,wire::call)){
    ok(first.port()!=second.port(),"new listener port");
    for(int n=0;n<2;n++){
     byte[] payload=("independent batch "+n).getBytes("UTF-8");RelayFileQueue.Transfer f=service.queue(new ByteArrayInputStream(payload),"next-"+n+".txt","text/plain",null);
     int port=n==0?first.port():second.port();
     if(n==1){first.close();try(NearbySocket.Client stale=new NearbySocket.Client(loop,first.port(),true)){try{NearbyFileExchange.list(rx,stale);throw new AssertionError("old listener accepted");}catch(IOException expectedFailure){}}}
     policy.resume();trusted.add(s.peer.id);ok(s.peer.id.equals(policy.next(Collections.singletonList(s.peer.id),trusted)),"same trusted ID eligible without interaction");
     try(NearbySocket.Client c=new NearbySocket.Client(loop,port,true)){
      List<RelayIncoming.Item> offered=NearbyFileExchange.list(rx,c);ok(offered.size()==1,"next batch auto-listed");
      ByteArrayOutputStream received=new ByteArrayOutputStream();RelayIncoming.Destination destination=new RelayIncoming.Destination(){public OutputStream openNew(RelayIncoming.Meta m,String id){return received;}public void finish(RelayIncoming.Meta m)throws Exception{RelayIncoming.verifyReadback(new ByteArrayInputStream(received.toByteArray()),m);}public void abort(){}};
      NearbyFileExchange.receive(rx,offered.get(0),new File(root,"receipts"),destination,c,null);
      ok(Arrays.equals(payload,received.toByteArray())&&RelayFileQueue.verifiedReceipt(f,tx.remote),"sequential durable receipt");
      ok(NearbyFileExchange.list(rx,c).isEmpty(),"no repeated delivery");
     }
    }
   }finally{first.close();}
   policy.pause();ok(policy.next(Collections.singletonList(s.peer.id),trusted)==null,"sticky pause after second batch");policy.resume();trusted.remove(s.peer.id);ok(policy.next(Collections.singletonList(s.peer.id),trusted)==null,"revocation after restart");
   System.out.println("PASS auto-receive policy, atomic batch, actual distinct TCP listener ports and consecutive signed deliveries, pause/revocation, exact durable bytes and receipts");
  }finally{clean(root);}
 }
}
