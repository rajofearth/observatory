package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;

final class NearbySocketBenchmark {
 static final long MIB=1048576L;
 static final class Data extends InputStream{long left,pos;Data(long n){left=n;}public int read(){if(left--<=0)return -1;return (int)((pos++*31+11)&255);}public int read(byte[] b,int o,int n){if(left<=0)return -1;int k=(int)Math.min(left,n);for(int j=0;j<k;j++)b[o+j]=(byte)((pos++*31+11)&255);left-=k;return k;}}
 static final class Dest implements RelayIncoming.Destination {File temp;boolean durable;Dest(File f){temp=f;}public OutputStream openNew(RelayIncoming.Meta m,String id)throws Exception{return new FileOutputStream(temp){public void close()throws IOException{getFD().sync();super.close();}};}public void finish(RelayIncoming.Meta m)throws Exception{RelayIncoming.verifyReadback(new FileInputStream(temp),m);durable=true;}public void abort(){if(!durable)temp.delete();}}
 static void ok(boolean b,String msg){if(!b)throw new AssertionError(msg);}
 static long time(){return System.nanoTime();}
 static double sec(long n){return n/1e9;}
 static final class Pairset {NearbyTrust.Pair a,b;Pairset()throws Exception{long t=System.currentTimeMillis();RelayCrypto.Identity i=RelayCrypto.identity(RelayCrypto.newId(),"Phone"),j=RelayCrypto.identity(RelayCrypto.newId(),"Computer");NearbyTrust.Hello x=NearbyTrust.verifyHello(NearbyTrust.createHello(i,"",t),t),y=NearbyTrust.verifyHello(NearbyTrust.createHello(j,x.nonce(),t),t);a=NearbyTrust.session(i,x,y,t);b=NearbyTrust.session(j,x,y,t);NearbyTrust.verifyConfirm(a,NearbyTrust.confirm(b,true));NearbyTrust.verifyConfirm(b,NearbyTrust.confirm(a,true));}}
 static void delete(File f)throws Exception{if(f.isDirectory()){File[] fs=f.listFiles();if(fs!=null)for(File x:fs)delete(x);}if(f.exists()&&!f.delete())throw new IOException("Synthetic cleanup");}
 static JSONObject scenario(String name,long[] lengths,int interruption)throws Exception{
  File root=Files.createTempDirectory("nearby-bench-owned-").toFile();Pairset p=new Pairset();NearbyFileExchange tx=new NearbyFileExchange(p.a,new File(root,"out"),new NearbyTrust.Replay());ArrayList<RelayFileQueue.Transfer> queued=new ArrayList<>();long total=0,start=time();try{
   for(int n=0;n<lengths.length;n++){queued.add(tx.queue(new Data(lengths[n]),"fixture-"+n+".bin","application/octet-stream",null));total+=lengths[n];}double prep=sec(time()-start);final int[] reads={0},attempts={0};final long[] wire={0};long transfer=time();boolean interrupted=false;double retryDelay=0;
   try(NearbySocket.Server server=new NearbySocket.Server(InetAddress.getLoopbackAddress(),true,q->{if("read".equals(q.getJSONObject("body").getString("op"))){if(interruption>=0&&attempts[0]==0&&reads[0]>=interruption){attempts[0]++;throw new EOFException("synthetic disconnect");}reads[0]++;}return tx.process(q,System.currentTimeMillis());})){
    List<RelayIncoming.Item> items;try(NearbySocket.Client client=new NearbySocket.Client(InetAddress.getLoopbackAddress(),server.port(),true)){items=NearbyFileExchange.list(p.b,client);}
    ok(items.size()==lengths.length,"all batch files listed");
    for(RelayIncoming.Item item:items){boolean done=false;while(!done){
     try(NearbySocket.Client client=new NearbySocket.Client(InetAddress.getLoopbackAddress(),server.port(),true)){
      Dest dest=new Dest(new File(root,"saved-"+item.id()));long[] prior={0};NearbyFileExchange.receive(p.b,item,new File(root,"receipts"),dest,client,null,new File(root,"cache"),n->{wire[0]+=n-prior[0];prior[0]=n;});ok(dest.durable,"readback");done=true;
     }catch(Exception ex){if(interruption<0||interrupted)throw ex;interrupted=true;long rt=time();Thread.sleep(60);retryDelay=sec(time()-rt);}
    }}
    for(RelayFileQueue.Transfer t:queued)ok(RelayFileQueue.verifiedReceipt(t,p.a.remote),"signed receipt");
    try(NearbySocket.Client client=new NearbySocket.Client(InetAddress.getLoopbackAddress(),server.port(),true)){ok(NearbyFileExchange.list(p.b,client).isEmpty(),"no duplicate deliveries");}
   }
   double seconds=sec(time()-transfer);long chunks=0;for(RelayFileQueue.Transfer t:queued)chunks+=t.chunks();ok(reads[0]==chunks,"no retransmitted verified chunks");ok(wire[0]==total+chunks*16,"exact payload bytes");ok(interrupted==(interruption>=0),"interruption expected");
   return new JSONObject().put("scenario",name).put("files",lengths.length).put("plaintext_bytes",total).put("ciphertext_payload_bytes",wire[0]).put("chunks",chunks).put("network_chunk_reads",reads[0]).put("stage_seconds",prep).put("receive_verify_ack_seconds",seconds).put("payload_mib_s",total/MIB/seconds).put("interrupted",interrupted).put("reconnect_wait_seconds",retryDelay).put("verified_receipts",queued.size());
  }finally{delete(root);}
 }
 public static void main(String[] args)throws Exception{
  for(Object[] v:new Object[][]{{"1 MiB",new long[]{MIB},-1},{"10 MiB",new long[]{10*MIB},-1},{"100 MiB",new long[]{100*MIB},-1},{"3 files / 30 MiB",new long[]{10*MIB,10*MIB,10*MIB},-1},{"100 MiB / disconnect after 12 chunks",new long[]{100*MIB},12}})System.out.println(scenario((String)v[0],(long[])v[1],(Integer)v[2]));
  Pairset p=new Pairset();try(NearbySocket.Server server=new NearbySocket.Server(InetAddress.getLoopbackAddress(),true,q->q)){long t=time();try(Socket raw=new Socket(InetAddress.getLoopbackAddress(),server.port())){raw.setSoTimeout(16000);raw.getOutputStream().write(new byte[]{0,0,0,100});raw.getOutputStream().flush();ok(raw.getInputStream().read()==-1,"partial frame closed");}double timeout=sec(time()-t);ok(timeout>=10&&timeout<16,"bounded timeout");try(NearbySocket.Client c=new NearbySocket.Client(InetAddress.getLoopbackAddress(),server.port(),true)){JSONObject a=new JSONObject().put("ping",1);ok(c.call(a).getInt("ping")==1&&c.call(a).getInt("ping")==1,"persistent connection alive");}System.out.println(new JSONObject().put("partial_frame_timeout_seconds",timeout).put("persistent_connection_two_frames",true));}
 }
}
