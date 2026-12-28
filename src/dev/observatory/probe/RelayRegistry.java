package dev.observatory.probe;

import org.json.*;
import java.security.*;
import java.util.*;

/** Verify owner-pinned signed public registry. Revocation and scope are fail closed. */
final class RelayRegistry {
    final String ownerId,fingerprint;final long version;
    final Map<String,Device> devices;final JSONObject signed;
    static final class Device {
        final RelayCrypto.Peer peer;final String kind;final boolean send,receive,stats,revoked;
        Device(RelayCrypto.Peer peer,String kind,boolean send,boolean receive,boolean stats,boolean revoked){this.peer=peer;this.kind=kind;this.send=send;this.receive=receive;this.stats=stats;this.revoked=revoked;}
    }
    private RelayRegistry(String owner,String fp,long version,Map<String,Device> d,JSONObject s){this.ownerId=owner;fingerprint=fp;this.version=version;devices=Collections.unmodifiableMap(d);signed=s;}
    static RelayRegistry parse(JSONObject envelope,String expectedFingerprint,long minimumVersion)throws Exception{
        JSONObject r=envelope.getJSONObject("registry");if(r.getInt("v")!=1)throw new SecurityException("Registry schema");
        String owner=r.getString("owner_id");if(!RelayCrypto.uuid(owner))throw new SecurityException("Owner");
        PublicKey key=RelayCrypto.publicKey(r.getString("owner_spki"));String fp=RelayCrypto.hash(key.getEncoded());
        if(expectedFingerprint==null||!fp.equals(expectedFingerprint.replace(":","").toLowerCase(Locale.ROOT)))throw new SecurityException("Owner fingerprint mismatch");
        if(!RelayCrypto.verify(key,"OBS1-REGISTRY",r,envelope.getString("registry_sig")))throw new SecurityException("Registry signature");
        long version=r.getLong("version");if(version<1||version<minimumVersion)throw new SecurityException("Old registry");
        JSONArray a=r.getJSONArray("devices");if(a.length()>32)throw new SecurityException("Registry limit");
        Map<String,Device> devices=new LinkedHashMap<>();Set<String> keys=new HashSet<>();
        for(int i=0;i<a.length();i++){
            JSONObject d=a.getJSONObject(i);String id=d.getString("id"),name=d.getString("label"),kind=d.getString("kind");
            if(!Arrays.asList("phone","desktop","tablet","server").contains(kind)||devices.containsKey(id))throw new SecurityException("Device duplicate");
            PublicKey sign=RelayCrypto.publicKey(d.getString("sign_spki")),enc=RelayCrypto.publicKey(d.getString("enc_spki"));
            if(!keys.add(RelayCrypto.hash(sign.getEncoded()))||!keys.add(RelayCrypto.hash(enc.getEncoded())))throw new SecurityException("Duplicate key");
            RelayCrypto.Peer p=new RelayCrypto.Peer(owner,id,name,sign,enc);
            Set<String> scopes=new HashSet<>();JSONArray s=d.getJSONArray("scopes");for(int j=0;j<s.length();j++)scopes.add(s.getString(j));
            devices.put(id,new Device(p,kind,scopes.contains("relay:send"),scopes.contains("relay:receive"),scopes.contains("relay:stats"),d.getLong("revoked_ms")!=0));
        }
        return new RelayRegistry(owner,fp,version,devices,envelope);
    }
    Device own(RelayCrypto.Identity identity)throws Exception{
        Device d=devices.get(identity.peer.id);
        if(d==null||d.revoked||!MessageDigest.isEqual(d.peer.signing.getEncoded(),identity.signing.getPublic().getEncoded())||!MessageDigest.isEqual(d.peer.exchange.getEncoded(),identity.exchange.getPublic().getEncoded()))throw new SecurityException("Device not approved");
        return d;
    }
    List<Device> destinations(RelayCrypto.Identity identity)throws Exception{
        Device self=own(identity);List<Device> result=new ArrayList<>();if(!self.send)return result;
        for(Device d:devices.values())if(!d.revoked&&d.receive&&!d.peer.id.equals(identity.peer.id))result.add(d);return result;
    }
}
