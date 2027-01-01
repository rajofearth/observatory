package dev.observatory.probe;
import android.content.*;
import org.json.*;
import java.util.*;

/** Local encrypted direct-file-only trust; stored apart from owner registry. */
final class NearbyTrustStore implements NearbyPairBroker.Trust {
    private final Context app;private final SharedPreferences prefs;
    NearbyTrustStore(Context context){app=context.getApplicationContext();prefs=app.getSharedPreferences("observatory_nearby_files",Context.MODE_PRIVATE);}
    synchronized RelayCrypto.Identity identity()throws Exception{
        String sealed=prefs.getString("identity",null);if(sealed!=null)return RelayCrypto.identity(new JSONObject(Store.get(app).open(sealed)));
        String name=android.os.Build.MODEL;name=RelayFileQueue.name(name);if(name.length()>80)name=name.substring(0,80);
        RelayCrypto.Identity identity=RelayCrypto.identity(RelayCrypto.newId(),name);if(!prefs.edit().putString("identity",Store.get(app).seal(RelayCrypto.identityJson(identity).toString())).commit())throw new java.io.IOException("Nearby identity unavailable");return identity;
    }
    public synchronized RelayCrypto.Peer known(String id)throws Exception{
        if(!RelayCrypto.uuid(id))throw new SecurityException("Peer id");String sealed=prefs.getString("peer-"+id,null);return sealed==null?null:RelayCrypto.peer(new JSONObject(Store.get(app).open(sealed)));
    }
    public synchronized void remember(NearbyTrust.Pair pair)throws Exception{
        RelayCrypto.Peer previous=known(pair.remote.id);
        if(previous!=null&&!NearbyTrust.same(previous,pair.remote))throw new SecurityException("Peer identity changed; remove old peer first");
        if(previous==null&&peers().size()>=32)throw new SecurityException("Trusted peer limit");
        if(!prefs.edit().putString("peer-"+pair.remote.id,Store.get(app).seal(RelayCrypto.peerJson(pair.remote).toString())).commit())throw new java.io.IOException("Trust unavailable");
    }
    synchronized List<RelayCrypto.Peer> peers()throws Exception{
        List<RelayCrypto.Peer> out=new ArrayList<>();for(String key:prefs.getAll().keySet())if(key.startsWith("peer-")){RelayCrypto.Peer peer=known(key.substring(5));if(peer!=null)out.add(peer);}return out;
    }
    synchronized void rememberRoute(RelayCrypto.Peer peer,JSONObject hint,long now)throws Exception{
        RelayCrypto.Peer pin=known(peer.id);if(pin==null||!NearbyTrust.same(pin,peer))throw new SecurityException("No route trust");
        String key="route-"+peer.id;NearbyRoute.validateHint(hint,now);if(hint.length()==0)return;
        JSONObject bound=new JSONObject().put("fingerprint",NearbyTrust.identityFingerprint(pin)).put("endpoint",hint);
        if(!prefs.edit().putString(key,Store.get(app).seal(bound.toString())).commit())throw new java.io.IOException("Route state unavailable");
    }
    synchronized JSONObject route(RelayCrypto.Peer peer,long now)throws Exception{
        RelayCrypto.Peer pin=known(peer.id);if(pin==null||!NearbyTrust.same(pin,peer))return null;
        String sealed=prefs.getString("route-"+peer.id,null);if(sealed==null)return null;
        try{JSONObject d=new JSONObject(Store.get(app).open(sealed));RelayPairing.exact(d,"fingerprint","endpoint");
        if(!NearbyTrust.identityFingerprint(pin).equals(d.getString("fingerprint")))return null;
        return NearbyRoute.validateHint(d.getJSONObject("endpoint"),now);}catch(Exception e){return null;}
    }
    public synchronized void forget(String id)throws Exception{if(!RelayCrypto.uuid(id))throw new SecurityException("Peer id");if(!prefs.edit().remove("peer-"+id).remove("route-"+id).commit())throw new java.io.IOException("Could not revoke local file trust");}
}
