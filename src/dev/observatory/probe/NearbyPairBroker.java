package dev.observatory.probe;
import org.json.*;
import java.util.*;

/** Foreground pairing state: signed challenges and explicit confirmation on both
 * devices; a pending request alone cannot grant file access. */
final class NearbyPairBroker {
    interface Trust {RelayCrypto.Peer known(String id)throws Exception;void remember(NearbyTrust.Pair pair)throws Exception;default void forget(String id)throws Exception{throw new SecurityException("Trust revocation unsupported");}}
    static final class Pending {final NearbyTrust.Pair pair;final long expires;boolean localConfirmed;Pending(NearbyTrust.Pair p,long e){pair=p;expires=e;}}
    final RelayCrypto.Identity local;private final Trust trust;private final LinkedHashMap<String,Pending> pending=new LinkedHashMap<>();
    NearbyPairBroker(RelayCrypto.Identity i,Trust t){local=i;trust=t;}
    private void expire(long now){pending.values().removeIf(p->p.expires<now);}
    synchronized List<Pending> pending(long now){expire(now);return new ArrayList<>(pending.values());}
    synchronized JSONObject hello(JSONObject signed,long now)throws Exception{
        expire(now);NearbyTrust.Hello request=NearbyTrust.verifyHello(signed,now);if(request.peer.id.equals(local.peer.id)||!request.challenge().isEmpty())throw new SecurityException("Unexpected hello");
        RelayCrypto.Peer pin=trust.known(request.peer.id);if(pin!=null&&!NearbyTrust.same(pin,request.peer))throw new SecurityException("Peer identity changed");
        JSONObject answer=NearbyTrust.createHello(local,request.nonce(),now);NearbyTrust.Pair pair=NearbyTrust.session(local,request,NearbyTrust.verifyHello(answer,now),now);
        if(pending.size()>=4)throw new SecurityException("Pair requests full");
        if(pending.values().stream().anyMatch(p->p.pair.remote.id.equals(pair.remote.id)))throw new SecurityException("Pair request already pending");
        Pending p=new Pending(pair,now+NearbyTrust.WINDOW);pending.put(pair.transcript,p);
        return new JSONObject().put("hello",answer).put("transcript",pair.transcript);
    }
    synchronized void confirmLocal(String transcript,boolean accepted,long now)throws Exception{
        expire(now);Pending p=pending.get(transcript);if(p==null)throw new SecurityException("Pair request expired");
        if(!accepted){pending.remove(transcript);return;}p.localConfirmed=true;
    }
    synchronized JSONObject remoteConfirmation(String transcript,JSONObject signed,long now)throws Exception{
        expire(now);Pending p=pending.get(transcript);if(p==null)throw new SecurityException("Pair request expired");
        NearbyTrust.verifyConfirm(p.pair,signed);
        if(!p.localConfirmed)return new JSONObject().put("status","waiting");
        trust.remember(p.pair);return new JSONObject().put("status","confirmed").put("confirmation",NearbyTrust.confirm(p.pair,true));
        // Keep this exact confirmed transcript briefly so a lost response can be retried safely.
    }
    synchronized void forgetPeer(String id)throws Exception{pending.values().removeIf(p->p.pair.remote.id.equals(id));trust.forget(id);}
    synchronized void clear(){pending.clear();}
}
