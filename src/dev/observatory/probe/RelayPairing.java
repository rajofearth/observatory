package dev.observatory.probe;
import org.json.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.SecretKeySpec;

/** Short-lived owner-signed invitation and proof-of-possession, matching the desktop authority. */
final class RelayPairing {
    static final long INVITE_MS=5*60000L,SKEW=5*60000L;
    static final class Offer {
        final JSONObject signed,payload;final String fingerprint,owner;final long expires;
        Offer(JSONObject s,JSONObject p,String f){signed=s;payload=p;fingerprint=f;owner=p.optString("owner_id");expires=p.optLong("expires_ms");}
    }
    static final class Candidate {
        final JSONObject request;final String fingerprint;
        Candidate(JSONObject r,String f){request=r;fingerprint=f;}
    }
    static void exact(JSONObject o,String... fields)throws Exception{Set<String> keys=new HashSet<>();Iterator<String> iter=o.keys();while(iter.hasNext())keys.add(iter.next());if(!keys.equals(new HashSet<>(Arrays.asList(fields))))throw new SecurityException("Unexpected signed fields");}
    static Offer offer(JSONObject envelope,long now)throws Exception{
        exact(envelope,"offer","offer_sig");JSONObject o=envelope.getJSONObject("offer");exact(o,"v","owner_id","owner_spki","invite_id","challenge","ecdh_spki","expires_ms");
        long exp=o.getLong("expires_ms");if(o.getInt("v")!=1||!RelayCrypto.uuid(o.getString("owner_id"))||!RelayCrypto.uuid(o.getString("invite_id"))||exp<now||exp>now+INVITE_MS+SKEW||RelayCrypto.unb64(o.getString("challenge")).length!=32)throw new SecurityException("Invitation expired or invalid");
        PublicKey owner=RelayCrypto.publicKey(o.getString("owner_spki"));RelayCrypto.publicKey(o.getString("ecdh_spki"));
        if(!RelayCrypto.verify(owner,"OBS1-PAIR-OFFER",o,envelope.getString("offer_sig")))throw new SecurityException("Invitation signature");
        return new Offer(envelope,o,RelayCrypto.hash(owner.getEncoded()));
    }
    static Candidate candidate(Offer o,RelayCrypto.Identity i,String confirmed,long now)throws Exception{
        Offer checked=offer(o.signed,now);if(!checked.fingerprint.equals(confirmed))throw new SecurityException("Owner fingerprint not confirmed");
        JSONObject d=new JSONObject().put("id",i.peer.id).put("label",i.peer.name).put("kind","phone").put("sign_spki",RelayCrypto.b64(i.signing.getPublic().getEncoded())).put("enc_spki",RelayCrypto.b64(i.exchange.getPublic().getEncoded()));
        JSONObject c=new JSONObject().put("v",1).put("invite_id",checked.payload.getString("invite_id")).put("owner_id",checked.owner).put("challenge",checked.payload.getString("challenge")).put("device",d);
        KeyAgreement agreement=KeyAgreement.getInstance("ECDH");agreement.init(i.exchange.getPrivate());agreement.doPhase(RelayCrypto.publicKey(checked.payload.getString("ecdh_spki")),true);byte[] shared=agreement.generateSecret();
        try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(shared,"HmacSHA256"));byte[] proof=mac.doFinal(RelayCrypto.bytes("OBS1-PAIR-ECDH\n"+RelayCrypto.canonical(c)));
            JSONObject r=new JSONObject().put("candidate",c).put("candidate_sig",RelayCrypto.sign(i.signing.getPrivate(),"OBS1-PAIR-CANDIDATE",c)).put("ecdh_proof",RelayCrypto.b64(proof));
            return new Candidate(r,RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(c))));
        }finally{Arrays.fill(shared,(byte)0);}
    }
    static RelayRegistry approval(Offer pending,RelayCrypto.Identity local,JSONObject signed,long now)throws Exception{
        Offer o=offer(pending.signed,now);RelayRegistry r=RelayRegistry.parse(signed,o.fingerprint,0);
        if(!r.ownerId.equals(o.owner))throw new SecurityException("Wrong owner");RelayRegistry.Device d=r.own(local);
        if(!"phone".equals(d.kind))throw new SecurityException("Wrong device type");
        JSONArray rows=signed.getJSONObject("registry").getJSONArray("devices");boolean found=false;
        for(int n=0;n<rows.length();n++){JSONObject row=rows.getJSONObject(n);if(local.peer.id.equals(row.getString("id"))){long paired=row.getLong("paired_ms");found=paired>0&&paired<=o.expires&&paired>=o.expires-INVITE_MS-SKEW;}}
        if(!found)throw new SecurityException("Approval outside invitation window");return r;
    }
}
