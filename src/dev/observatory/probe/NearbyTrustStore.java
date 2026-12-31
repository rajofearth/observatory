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
    public synchronized void forget(String id)throws Exception{if(!RelayCrypto.uuid(id))throw new SecurityException("Peer id");if(!prefs.edit().remove("peer-"+id).commit())throw new java.io.IOException("Could not revoke local file trust");}
}
