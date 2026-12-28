package dev.observatory.probe;
import android.content.Context;
import org.json.*;

/** Called only after relay code has authenticated the sender and decrypted stats. */
final class RelayStatsCache {
    static void acceptVerified(Context c,RelayRegistry registry,RelayRegistry.Device sender,JSONObject raw)throws Exception{
        if(sender==null||sender.revoked||!sender.stats||registry.devices.get(sender.peer.id)!=sender)throw new SecurityException("Stats scope");
        UnifiedStats next=UnifiedStats.parse(raw,registry.ownerId,sender.peer.id);
        String key=next.device+"-"+next.day;
        android.content.SharedPreferences p=c.getSharedPreferences("observatory_remote_stats",Context.MODE_PRIVATE);
        String previous=p.getString(key,null);
        if(previous!=null){JSONObject old=new JSONObject(Store.get(c).open(previous));UnifiedStats prior=UnifiedStats.parse(old,registry.ownerId,sender.peer.id);if(next.revision<prior.revision)return;if(next.revision==prior.revision&&!RelayCrypto.canonical(old).equals(RelayCrypto.canonical(raw)))throw new SecurityException("Stats revision conflict");}
        if(!p.edit().putString(key,Store.get(c).seal(raw.toString())).commit())throw new java.io.IOException("Could not save stats");
    }
    static UnifiedStats read(Context c,RelayRegistry r,RelayRegistry.Device d,String day)throws Exception{
        if(d==null||d.revoked||!d.stats)return null;String key=d.peer.id+"-"+day;
        String sealed=c.getSharedPreferences("observatory_remote_stats",Context.MODE_PRIVATE).getString(key,null);
        return sealed==null?null:UnifiedStats.parse(new JSONObject(Store.get(c).open(sealed)),r.ownerId,d.peer.id);
    }
}
