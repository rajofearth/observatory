package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class NearbyFileTest {
    interface Task {void run()throws Exception;}
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static void reject(Task t)throws Exception{try{t.run();throw new AssertionError("Accepted invalid request");}catch(SecurityException|IOException|java.security.GeneralSecurityException expected){}}
    public static void main(String[] args)throws Exception{
        long now=System.currentTimeMillis();RelayCrypto.Identity a=RelayCrypto.identity(RelayCrypto.newId(),"Phone"),b=RelayCrypto.identity(RelayCrypto.newId(),"Computer"),c=RelayCrypto.identity(RelayCrypto.newId(),"Unknown");
        NearbyTrust.Hello ha=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",now),now),hb=NearbyTrust.verifyHello(NearbyTrust.createHello(b,ha.nonce(),now),now);
        NearbyTrust.Pair pa=NearbyTrust.session(a,ha,hb,now),pb=NearbyTrust.session(b,ha,hb,now);
        check(pa.sas.equals(pb.sas)&&pa.sas.matches("[0-9]{6}")&&pa.local.peer.identity.equals(pb.local.peer.identity),"matching fresh SAS");
        reject(()->NearbyTrust.confirm(pa,false));NearbyTrust.verifyConfirm(pa,NearbyTrust.confirm(pb,true));NearbyTrust.verifyConfirm(pb,NearbyTrust.confirm(pa,true));
        reject(()->NearbyTrust.verifyHello(ha.signed,now+NearbyTrust.WINDOW+1));reject(()->NearbyTrust.session(c,ha,hb,now));NearbyTrust.Hello wrong=NearbyTrust.verifyHello(NearbyTrust.createHello(b,"",now),now);reject(()->NearbyTrust.session(a,ha,wrong,now));
        NearbyTrust.Hello newHello=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",now),now),newAnswer=NearbyTrust.verifyHello(NearbyTrust.createHello(b,newHello.nonce(),now),now);NearbyTrust.Pair next=NearbyTrust.session(a,newHello,newAnswer,now);
        check(!pa.transcript.equals(next.transcript),"new challenge changes transcript");reject(()->NearbyTrust.verifyConfirm(next,NearbyTrust.confirm(pb,true)));
        File temp=Files.createTempDirectory("nearby-files").toFile();NearbyFileExchange send=new NearbyFileExchange(pa,new File(temp,"outgoing"),new NearbyTrust.Replay());byte[] bytes=new byte[1048576+123];new Random(47).nextBytes(bytes);
        RelayFileQueue.Transfer queued=send.queue(new ByteArrayInputStream(bytes),"safe.bin","application/octet-stream",null);
        for(String reserved:new String[]{NearbyFileExchange.RESERVED_STATS,NearbyFileExchange.RESERVED_AUDIO,NearbyFileExchange.RESERVED_MEDIA})reject(()->send.queue(new ByteArrayInputStream(bytes),"reserved",reserved,null));
        JSONObject wrongKind=new JSONObject(queued.manifest.toString()).put("kind","audio");String wrongSig=RelayCrypto.sign(pa.local.signing.getPrivate(),"OBS1-MANIFEST",wrongKind);reject(()->RelayIncoming.verifyNearby(wrongKind,wrongSig,RelayHttp.hash(wrongKind),pb));
        NearbyFileExchange.Channel direct=q->send.process(q,System.currentTimeMillis());
        List<RelayIncoming.Item> items=NearbyFileExchange.list(pb,direct);check(items.size()==1,"one signed nearby file");
        ByteArrayOutputStream saved=new ByteArrayOutputStream();boolean[] durable={false};RelayIncoming.Destination dest=new RelayIncoming.Destination(){public OutputStream openNew(RelayIncoming.Meta m,String id){return saved;}public void finish(RelayIncoming.Meta m)throws Exception{RelayIncoming.verifyReadback(new ByteArrayInputStream(saved.toByteArray()),m);durable[0]=true;} public void abort(){}};
        NearbyFileExchange.receive(pb,items.get(0),new File(temp,"receipts"),dest,q->{if("ack".equals(q.getJSONObject("body").getString("op")))check(durable[0],"signed receipt after readback");return direct.call(q);},null);
        check(Arrays.equals(bytes,saved.toByteArray())&&queued.accepted()&&RelayFileQueue.verifiedReceipt(queued,pa.remote),"signed exact direct transfer and receipt");
        check(NearbyFileExchange.list(pb,direct).isEmpty(),"delivered removed from offered list");
        JSONObject q=NearbyTrust.request(pb,"list",new JSONObject(),now);direct.call(q);reject(()->direct.call(q));reject(()->NearbyTrust.request(pb,"camera",new JSONObject(),now));
        JSONObject tampered=NearbyTrust.request(pb,"list",new JSONObject(),now);tampered.getJSONObject("body").put("to",c.peer.id);reject(()->direct.call(tampered));
        System.out.println("Nearby trust and direct signed file transfer checks PASS; exact "+bytes.length+" bytes; no owner/gallery/recording scope");
    }
}
