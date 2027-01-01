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
   System.out.println("PASS auto-receive policy, round robin/trust/revocation/pause, atomic 3-file publication, aborted no-save, exact batch bytes + durable signed receipts");
  }finally{clean(root);}
 }
}
