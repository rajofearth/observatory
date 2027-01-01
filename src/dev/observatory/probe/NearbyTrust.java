package dev.observatory.probe;

import org.json.*;
import java.security.*;
import java.util.*;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Nearby file trust is deliberately separate from Observatory's owner registry.
 * Self-signed discovery is not authorization. Both screens must verify the fresh SAS.
 * No gallery, stats, journal or collection capability is created here. */
final class NearbyTrust {
    static final long WINDOW=120_000L;
    static final String HELLO="OBS-NEARBY-HELLO-1", CONFIRM="OBS-NEARBY-CONFIRM-1", REQUEST="OBS-NEARBY-REQUEST-1", RESPONSE="OBS-NEARBY-RESPONSE-1";
    static final int MAX_WIRE=4_300_000;
    static final class Hello {
        final JSONObject signed,body;final RelayCrypto.Peer peer;
        Hello(JSONObject s,JSONObject b,RelayCrypto.Peer p){signed=s;body=b;peer=p;}
        String nonce(){return body.optString("nonce");}
        String challenge(){return body.optString("challenge");}
    }
    static JSONObject signed(JSONObject p,PrivateKey key,String domain)throws Exception{return new JSONObject().put("body",p).put("sig",RelayCrypto.sign(key,domain,p));}
    static JSONObject createHello(RelayCrypto.Identity identity,String challenge,long now)throws Exception{
        if(!challenge.isEmpty()&&!challenge.matches("[a-f0-9]{64}"))throw new SecurityException("Invalid challenge");
        JSONObject p=new JSONObject().put("v",1).put("id",identity.peer.id).put("label",identity.peer.name)
            .put("sign_spki",RelayCrypto.b64(identity.signing.getPublic().getEncoded())).put("enc_spki",RelayCrypto.b64(identity.exchange.getPublic().getEncoded()))
            .put("nonce",RelayCrypto.hex(RelayCrypto.random(32))).put("challenge",challenge).put("time",now);
        return signed(p,identity.signing.getPrivate(),HELLO);
    }
    static Hello verifyHello(JSONObject signed,long now)throws Exception{
        RelayPairing.exact(signed,"body","sig");JSONObject b=signed.getJSONObject("body");RelayPairing.exact(b,"v","id","label","sign_spki","enc_spki","nonce","challenge","time");
        String id=b.getString("id"),name=b.getString("label"),nonce=b.getString("nonce"),challenge=b.getString("challenge");
        if(b.getInt("v")!=1||!RelayCrypto.uuid(id)||name.length()<1||name.length()>80||!name.equals(RelayFileQueue.name(name))||!nonce.matches("[a-f0-9]{64}")||(!challenge.isEmpty()&&!challenge.matches("[a-f0-9]{64}"))||b.getLong("time")<now-WINDOW||b.getLong("time")>now+WINDOW)throw new SecurityException("Invalid or expired hello");
        PublicKey sign=RelayCrypto.publicKey(b.getString("sign_spki")),enc=RelayCrypto.publicKey(b.getString("enc_spki"));
        if(MessageDigest.isEqual(sign.getEncoded(),enc.getEncoded())||!RelayCrypto.verify(sign,HELLO,b,signed.getString("sig")))throw new SecurityException("Invalid hello signature");
        return new Hello(signed,b,new RelayCrypto.Peer(id,id,name,sign,enc));
    }
    static String identityFingerprint(RelayCrypto.Peer p)throws Exception{return RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(new JSONObject().put("id",p.id).put("sign",RelayCrypto.b64(p.signing.getEncoded())).put("enc",RelayCrypto.b64(p.exchange.getEncoded())))));}
    static final class Pair {
        final RelayCrypto.Identity local;final RelayCrypto.Peer remote;final String transcript,sas,fingerprint;
        Pair(RelayCrypto.Identity i,RelayCrypto.Peer p,String t,String code,String fp){local=i;remote=p;transcript=t;sas=code;fingerprint=fp;}
    }
    static Pair session(RelayCrypto.Identity local,Hello initiator,Hello answer,long now)throws Exception{
        initiator=verifyHello(initiator.signed,now);answer=verifyHello(answer.signed,now);
        if(!initiator.challenge().isEmpty()||!answer.challenge().equals(initiator.nonce())||initiator.peer.id.equals(answer.peer.id)||initiator.nonce().equals(answer.nonce()))throw new SecurityException("Hello challenge mismatch");
        Hello us=initiator.peer.id.equals(local.peer.id)?initiator:answer.peer.id.equals(local.peer.id)?answer:null;
        if(us==null||!same(local.peer,us.peer))throw new SecurityException("Wrong local keys");
        Hello them=us==initiator?answer:initiator;String left=identityFingerprint(initiator.peer),right=identityFingerprint(answer.peer);
        if(left.equals(right))throw new SecurityException("Same identity");
        String pairId=UUID.nameUUIDFromBytes(RelayCrypto.bytes("OBS-NEARBY-PAIR-ID-1\n"+(left.compareTo(right)<0?left+right:right+left))).toString();
        String transcript=RelayCrypto.hash(RelayCrypto.bytes("OBS-NEARBY-TRANSCRIPT-1\n"+RelayCrypto.canonical(initiator.body)+"\n"+RelayCrypto.canonical(answer.body)));
        KeyAgreement ka=KeyAgreement.getInstance("ECDH");ka.init(local.exchange.getPrivate());ka.doPhase(them.peer.exchange,true);byte[] secret=ka.generateSecret();
        try{Mac h=Mac.getInstance("HmacSHA256");h.init(new SecretKeySpec(secret,"HmacSHA256"));byte[] tag=h.doFinal(RelayCrypto.bytes("OBS-NEARBY-SAS-1\n"+transcript));int n=((tag[0]&255)<<16)|((tag[1]&255)<<8)|(tag[2]&255);String code=String.format(Locale.ROOT,"%06d",n%1_000_000);
            return new Pair(new RelayCrypto.Identity(pairId,local.peer.id,local.peer.name,local.signing,local.exchange),new RelayCrypto.Peer(pairId,them.peer.id,them.peer.name,them.peer.signing,them.peer.exchange),transcript,code,identityFingerprint(them.peer));
        }finally{Arrays.fill(secret,(byte)0);}
    }
    static Pair restored(RelayCrypto.Identity local,RelayCrypto.Peer remote)throws Exception{
        String a=identityFingerprint(local.peer),b=identityFingerprint(remote);if(a.equals(b)||local.peer.id.equals(remote.id))throw new SecurityException("Same peer");
        String pairId=UUID.nameUUIDFromBytes(RelayCrypto.bytes("OBS-NEARBY-PAIR-ID-1\n"+(a.compareTo(b)<0?a+b:b+a))).toString();
        return new Pair(new RelayCrypto.Identity(pairId,local.peer.id,local.peer.name,local.signing,local.exchange),new RelayCrypto.Peer(pairId,remote.id,remote.name,remote.signing,remote.exchange),"","",b);
    }
    static boolean same(RelayCrypto.Peer a,RelayCrypto.Peer b){return a.id.equals(b.id)&&MessageDigest.isEqual(a.signing.getEncoded(),b.signing.getEncoded())&&MessageDigest.isEqual(a.exchange.getEncoded(),b.exchange.getEncoded());}
    static JSONObject confirm(Pair pair,boolean userConfirmed)throws Exception{
        if(!userConfirmed)throw new SecurityException("Human comparison required");
        return signed(new JSONObject().put("v",1).put("from",pair.local.peer.id).put("to",pair.remote.id).put("transcript",pair.transcript),pair.local.signing.getPrivate(),CONFIRM);
    }
    static void verifyConfirm(Pair pair,JSONObject signed)throws Exception{
        RelayPairing.exact(signed,"body","sig");JSONObject b=signed.getJSONObject("body");RelayPairing.exact(b,"v","from","to","transcript");
        if(b.getInt("v")!=1||!pair.remote.id.equals(b.getString("from"))||!pair.local.peer.id.equals(b.getString("to"))||!pair.transcript.equals(b.getString("transcript"))||!RelayCrypto.verify(pair.remote.signing,CONFIRM,b,signed.getString("sig")))throw new SecurityException("Pair confirmation mismatch");
    }
    static final class Replay {
        final LinkedHashMap<String,Long> seen=new LinkedHashMap<>();
        synchronized void accept(String from,String nonce,long ts,long now)throws Exception{
            Iterator<Map.Entry<String,Long>> it=seen.entrySet().iterator();while(it.hasNext())if(it.next().getValue()<now-WINDOW)it.remove();
            String key=from+":"+nonce;if(seen.containsKey(key)||seen.size()>=4096)throw new SecurityException("Replay or request budget");seen.put(key,ts);
        }
    }
    static JSONObject request(Pair pair,String op,JSONObject data,long now)throws Exception{
        if(!Arrays.asList("list","read","ack").contains(op))throw new SecurityException("Nearby file operation only");
        return signed(new JSONObject().put("v",1).put("op",op).put("from",pair.local.peer.id).put("to",pair.remote.id).put("time",now).put("nonce",RelayCrypto.hex(RelayCrypto.random(16))).put("data",data),pair.local.signing.getPrivate(),REQUEST);
    }
    static JSONObject verifyRequest(JSONObject s,Pair pair,Replay replay,long now)throws Exception{
        RelayPairing.exact(s,"body","sig");JSONObject b=s.getJSONObject("body");RelayPairing.exact(b,"v","op","from","to","time","nonce","data");
        long ts=b.getLong("time");String nonce=b.getString("nonce"),op=b.getString("op");
        if(b.getInt("v")!=1||!Arrays.asList("list","read","ack").contains(op)||!pair.remote.id.equals(b.getString("from"))||!pair.local.peer.id.equals(b.getString("to"))||ts<now-WINDOW||ts>now+WINDOW||!nonce.matches("[a-f0-9]{32}")||!RelayCrypto.verify(pair.remote.signing,REQUEST,b,s.getString("sig")))throw new SecurityException("Unapproved request");
        replay.accept(pair.remote.id,nonce,ts,now);return b;
    }
    static JSONObject response(Pair pair,JSONObject requestBody,JSONObject data)throws Exception{
        return signed(new JSONObject().put("v",1).put("from",pair.local.peer.id).put("to",pair.remote.id).put("request_sha256",RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(requestBody)))).put("data",data),pair.local.signing.getPrivate(),RESPONSE);
    }
    static JSONObject verifyResponse(Pair pair,JSONObject request,JSONObject signed)throws Exception{
        boolean binary=signed.has("chunk_payload");if(binary)RelayPairing.exact(signed,"body","sig","chunk_payload");else RelayPairing.exact(signed,"body","sig");JSONObject b=signed.getJSONObject("body");RelayPairing.exact(b,"v","from","to","request_sha256","data");
        if(b.getInt("v")!=1||!pair.remote.id.equals(b.getString("from"))||!pair.local.peer.id.equals(b.getString("to"))||!RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(request.getJSONObject("body")))).equals(b.getString("request_sha256"))||!RelayCrypto.verify(pair.remote.signing,RESPONSE,b,signed.getString("sig")))throw new SecurityException("Unverified response");
        JSONObject data=b.getJSONObject("data");
        if(binary){if(!"read".equals(request.getJSONObject("body").getString("op")))throw new SecurityException("Unexpected binary response");RelayPairing.exact(data,"id","index","payload_bytes","payload_sha256");int n=data.getInt("payload_bytes");String encoded=signed.getString("chunk_payload");if(n<16||n>RelayIncoming.MAX_CHUNK||encoded.length()>MAX_WIRE)throw new SecurityException("Chunk bound");
            byte[] bytes=RelayCrypto.unb64(encoded);if(bytes.length!=n||!RelayCrypto.hash(bytes).equals(data.getString("payload_sha256")))throw new SecurityException("Binary response hash");return new JSONObject().put("id",data.getString("id")).put("index",data.getInt("index")).put("payload",encoded);}
        if(data.has("payload_bytes")||data.has("payload_sha256"))throw new SecurityException("Missing binary response");return data;
    }
}
