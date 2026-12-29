package dev.observatory.probe;
import org.json.*;

/** Immutable one-session delivery grant, never authority to acquire a microphone. */
final class AudioAutoGrant {
    static final long MAX_AGE=24L*3600000L;
    final String id,session,owner,sender,desktop,registryHash;final long issued,expires;final boolean ended;
    private AudioAutoGrant(String id,String session,String owner,String sender,String desktop,String hash,long issued,long expires,boolean ended){this.id=id;this.session=session;this.owner=owner;this.sender=sender;this.desktop=desktop;registryHash=hash;this.issued=issued;this.expires=expires;this.ended=ended;}
    static AudioAutoGrant create(String session,String desktop,RelayRegistry r,RelayCrypto.Identity i,long now)throws Exception{
        AudioJournalProtocol.destination(r,i,desktop);
        if(!AudioJournalProtocol.id(session)||Long.parseLong(session.substring(0,13))>now||now-Long.parseLong(session.substring(0,13))>60000)throw new SecurityException("New session only");
        return new AudioAutoGrant(RelayCrypto.newId(),session,r.ownerId,i.peer.id,desktop,RelayHttp.hash(r.signed),now,now+MAX_AGE,false);
    }
    JSONObject json()throws Exception{return new JSONObject().put("v",1).put("id",id).put("session",session).put("owner",owner).put("sender",sender).put("desktop",desktop).put("registry_hash",registryHash).put("issued",issued).put("expires",expires).put("ended",ended);}
    static AudioAutoGrant parse(JSONObject j)throws Exception{
        SignedStats.exact(j,"v","id","session","owner","sender","desktop","registry_hash","issued","expires","ended");
        String id=j.getString("id"),s=j.getString("session"),o=j.getString("owner"),from=j.getString("sender"),to=j.getString("desktop"),hash=j.getString("registry_hash");
        long i=SignedStats.number(j,"issued",1,SignedStats.SAFE),x=SignedStats.number(j,"expires",1,SignedStats.SAFE);
        if(SignedStats.number(j,"v",1,1)!=1||!RelayCrypto.uuid(id)||!AudioJournalProtocol.id(s)||!RelayCrypto.uuid(o)||!RelayCrypto.uuid(from)||!RelayCrypto.uuid(to)||from.equals(to)||!hash.matches("[0-9a-f]{64}")||x-i!=MAX_AGE)throw new SecurityException("Grant fields");
        return new AudioAutoGrant(id,s,o,from,to,hash,i,x,SignedStats.bool(j,"ended"));
    }
    AudioAutoGrant ended() {return new AudioAutoGrant(id,session,owner,sender,desktop,registryHash,issued,expires,true);}
    void verify(RelayRegistry r,RelayCrypto.Identity i,long now)throws Exception{
        if(now<issued||now>=expires||r==null||i==null||!owner.equals(r.ownerId)||!sender.equals(i.peer.id)||!registryHash.equals(RelayHttp.hash(r.signed)))throw new SecurityException("Automatic journal approval expired or changed");
        AudioJournalProtocol.destination(r,i,desktop);
    }
    static boolean retryNeeded(int pending,long before,long after){return pending>0||before!=after;}
    boolean allows(String sessionId,String recipient,boolean finalized){return finalized&&session.equals(sessionId)&&desktop.equals(recipient);}
}
