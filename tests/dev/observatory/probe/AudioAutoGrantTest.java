package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Synthetic grant, revocation, finalized-only and offline ciphertext queue boundaries. */
final class AudioAutoGrantTest {
    static int checks=0;
    static void ok(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
    static void reject(RelayMobileTest.Throwing r)throws Exception{try{r.run();throw new AssertionError("Unauthorized delivery");}catch(SecurityException|IOException|GeneralSecurityException|JSONException expected){checks++;}}
    static JSONObject peer(RelayCrypto.Identity p,String kind,long revoked)throws Exception{return new JSONObject().put("id",p.peer.id).put("label",p.peer.name).put("kind",kind).put("sign_spki",RelayCrypto.b64(p.signing.getPublic().getEncoded())).put("enc_spki",RelayCrypto.b64(p.exchange.getPublic().getEncoded())).put("scopes",new JSONArray().put("relay:send").put("relay:receive").put("relay:stats")).put("revoked_ms",revoked);}
    static RelayRegistry registry(String owner,KeyPair key,RelayCrypto.Identity phone,RelayCrypto.Identity desktop,RelayCrypto.Identity other,long version,long revoked)throws Exception{
        JSONObject doc=new JSONObject().put("v",1).put("owner_id",owner).put("owner_spki",RelayCrypto.b64(key.getPublic().getEncoded())).put("version",version).put("devices",new JSONArray().put(peer(phone,"phone",0)).put(peer(desktop,"desktop",revoked)).put(peer(other,"desktop",0)));
        JSONObject envelope=new JSONObject().put("registry",doc).put("registry_sig",RelayCrypto.sign(key.getPrivate(),"OBS1-REGISTRY",doc));return RelayRegistry.parse(envelope,RelayCrypto.hash(key.getPublic().getEncoded()),1);
    }
    public static void main(String[] arg)throws Exception{
        String owner=RelayCrypto.newId();KeyPair key=RelayCrypto.pair();RelayCrypto.Identity phone=RelayCrypto.identity(owner,"Synthetic phone"),desktop=RelayCrypto.identity(owner,"Synthetic desktop"),other=RelayCrypto.identity(owner,"Other desktop");
        RelayRegistry current=registry(owner,key,phone,desktop,other,1,0);long now=1798432200000L;String session=now+"-1234567890abcdef1234567890abcdef",clip=(now+1000)+"-0123456789abcdef0123456789abcdef";
        AudioAutoGrant g=AudioAutoGrant.create(session,desktop.peer.id,current,phone,now);
        g.verify(current,phone,now+1);ok(g.allows(session,desktop.peer.id,true)&&!g.allows(session,desktop.peer.id,false),"completed clips only");
        ok(!g.allows(clip,desktop.peer.id,true)&&!g.allows(session,other.peer.id,true),"date/session/recipient scope");
        AudioAutoGrant restored=AudioAutoGrant.parse(g.json());restored.verify(current,phone,now+1);ok(restored.id.equals(g.id)&&restored.expires==now+86400000,"durable bounded consent");
        AudioAutoGrant ended=g.ended();ok(ended.ended&&ended.allows(session,desktop.peer.id,true),"mic stop permits only finalized approved clips");
        ok(AudioAutoGrant.retryNeeded(0,1,2)&&AudioAutoGrant.retryNeeded(1,2,2)&&!AudioAutoGrant.retryNeeded(0,2,2),"last-finalized race or pending receipt requires retry");
        reject(()->g.verify(current,phone,now-1));reject(()->g.verify(current,phone,now+AudioAutoGrant.MAX_AGE));
        reject(()->AudioAutoGrant.create(session,phone.peer.id,current,phone,now));
        reject(()->AudioAutoGrant.create((now-61000)+"-1234567890abcdef1234567890abcdef",desktop.peer.id,current,phone,now));
        RelayRegistry changed=registry(owner,key,phone,desktop,other,2,0),revoked=registry(owner,key,phone,desktop,other,3,now);
        reject(()->g.verify(changed,phone,now+1));reject(()->g.verify(revoked,phone,now+1));reject(()->AudioAutoGrant.create(session,desktop.peer.id,revoked,phone,now));
        JSONObject forged=g.json().put("expires",now+AudioAutoGrant.MAX_AGE*2);reject(()->AudioAutoGrant.parse(forged));
        byte[] audio=Files.readAllBytes(Paths.get("tests/fixtures/journal-silence-synthetic.m4a")),frame=AudioJournalProtocol.frame(AudioJournalProtocol.doc(phone,desktop.peer,clip,session,0,1000,"Asia/Kolkata",audio),audio,phone,desktop.peer);
        File root=Files.createTempDirectory("auto-journal").toFile();
        try{
            int[] check={0};RelayHttp.Gate cut=()->{if(++check[0]>=4)throw new SecurityException("Paused before atomic commit");};
            reject(()->RelayFileQueue.stageAudio(root,frame,clip,phone,desktop.peer,cut));ok(RelayFileQueue.list(root).isEmpty()&&root.listFiles().length==0,"cancelled staged partial not queued");
            RelayFileQueue.Transfer t=RelayFileQueue.stageAudio(root,frame,clip,phone,desktop.peer,()->g.verify(current,phone,now+1));
            ok(t.audioClip().equals(clip)&&!t.accepted()&&t.chunk(0).length>0,"offline protected ciphertext staged");
            // Connection failure to literal localhost only. No live credentials or network.
            try(java.net.ServerSocket closed=new java.net.ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress())){int port=closed.getLocalPort();closed.close();
                RelayHttp offline=RelayHttp.loopbackForTests(port,phone,current,()->g.verify(current,phone,now+1));
                reject(()->offline.sendOrPoll(t,null,()->g.verify(current,phone,now+1)));}
            ok(RelayFileQueue.list(root).size()==1&&t.chunk(0).length>0&&!t.accepted(),"offline queue retained without receipt");
            RelayFileQueue.cancelAudio(t);ok(t.audioCancelled(),"per-transfer pause");
            int[] network={0};RelayHttp blocked=RelayHttp.loopbackForTests(1,phone,current,()->{network[0]++;throw new SecurityException("No active grant");});
            reject(()->blocked.sendOrPoll(t,null,()->{throw new SecurityException("Paused");}));ok(network[0]==0,"pause blocks reserve before HTTP gate");
            ok(t.id().equals(RelayFileQueue.stageAudio(root,frame,clip,phone,desktop.peer).id()),"same durable ID after retry");
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
        System.out.println("Automatic journal grant, expiry/revocation, finalized scope, offline encrypted queue and stop gates: "+checks+" checks PASS");
    }
}
