package dev.observatory.probe;
import org.json.*;
import java.net.*;
import java.security.*;
import java.util.*;

/** Owner-signed cloud descriptor; no arbitrary endpoint field or production default. */
final class RelayEndpoint {
    final JSONObject signed;final String origin,path;final long issued,expires;
    private RelayEndpoint(JSONObject s,JSONObject p){signed=s;origin=p.optString("origin");path=p.optString("path");issued=p.optLong("issued_ms");expires=p.optLong("expires_ms");}
    static RelayEndpoint parse(JSONObject envelope,RelayRegistry r,long now)throws Exception{
        RelayPairing.exact(envelope,"endpoint","endpoint_sig");JSONObject p=envelope.getJSONObject("endpoint");RelayPairing.exact(p,"v","owner_id","origin","path","issued_ms","expires_ms");
        long from=p.getLong("issued_ms"),until=p.getLong("expires_ms");if(p.getInt("v")!=1||!r.ownerId.equals(p.getString("owner_id"))||from<=0||from>now+300000L||until<=now||until<=from||until-from>365L*86400000L||!"/api/v1/relay".equals(p.getString("path")))throw new SecurityException("Endpoint descriptor expired or invalid");
        String origin=p.getString("origin");URI u=new URI(origin);String host=u.getHost();
        if(!"https".equals(u.getScheme())||host==null||!origin.equals("https://"+host)||host.length()>253||!host.equals(host.toLowerCase(Locale.ROOT))||!host.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")||!host.substring(host.lastIndexOf('.')+1).matches("[a-z][a-z0-9-]*")||host.matches(".*\\.(local|localhost|lan|home|internal|test|invalid|example|onion)$")||host.equals("localhost"))throw new SecurityException("Endpoint must be a canonical public HTTPS origin");
        PublicKey owner=RelayCrypto.publicKey(r.signed.getJSONObject("registry").getString("owner_spki"));if(!RelayCrypto.verify(owner,"OBS1-ENDPOINT",p,envelope.getString("endpoint_sig")))throw new SecurityException("Endpoint signature");
        return new RelayEndpoint(envelope,p);
    }
    URL url()throws Exception{return new URL(origin+path);}
}
