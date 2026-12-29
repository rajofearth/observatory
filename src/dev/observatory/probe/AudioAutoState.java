package dev.observatory.probe;
import android.content.*;
import org.json.*;

/** Sealed durable opt-in, fail closed on stop/revoke/owner change; no audio or token in prefs. */
final class AudioAutoState {
    private static final String PREF="observatory_audio_delivery_v1";
    private static volatile boolean blocked=false;
    private static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    private static java.io.File tombstone(Context c){return new java.io.File(c.getNoBackupFilesDir(),"audio-delivery-stopped");}
    static synchronized AudioAutoGrant read(Context c)throws Exception{
        if(blocked||tombstone(c).exists()||pref(c).getBoolean("blocked",true))return null;
        String text=pref(c).getString("grant",null);return text==null?null:AudioAutoGrant.parse(new JSONObject(Store.get(c).open(text)));
    }
    static synchronized AudioAutoGrant current(Context c)throws Exception{
        AudioAutoGrant g=read(c);if(g==null)return null;
        try{g.verify(RelayLocal.registry(c),RelayLocal.identity(c),System.currentTimeMillis());return g;}
        catch(SecurityException invalid){stop(c);return null;}
    }
    static synchronized AudioAutoGrant start(Context c,String session,String desktop)throws Exception{
        if(current(c)!=null)throw new SecurityException("Stop previous automatic delivery first");
        if(!AudioAutoJob.visible(c))throw new SecurityException("Enable visible journal delivery notification");
        AudioAutoGrant g=AudioAutoGrant.create(session,desktop,RelayLocal.registry(c),RelayLocal.identity(c),System.currentTimeMillis());
        if(!pref(c).edit().putString("grant",Store.get(c).seal(g.json().toString())).putBoolean("blocked",false).commit())throw new java.io.IOException("Could not save delivery approval");
        java.io.File stopped=tombstone(c);if(stopped.exists()&&!stopped.delete())throw new java.io.IOException("Previous stop marker retained; approval not active");
        blocked=false;return g;
    }
    static synchronized void ended(Context c,String scope)throws Exception{
        AudioAutoGrant g=current(c);if(g==null||!scope.equals(g.id)||g.ended)return;
        if(!pref(c).edit().putString("grant",Store.get(c).seal(g.ended().json().toString())).commit())throw new java.io.IOException("Could not save capture end");
    }
    static synchronized void verify(Context c,AudioAutoGrant expected)throws Exception{
        AudioAutoGrant g=current(c);if(g==null||!g.id.equals(expected.id)||!g.session.equals(expected.session)||!g.desktop.equals(expected.desktop)||!AudioAutoJob.visible(c))throw new SecurityException("Automatic journal delivery stopped");
    }
    static synchronized void stop(Context c)throws Exception{
        blocked=true;boolean marker=false;
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(tombstone(c))){out.write(1);out.getFD().sync();marker=true;}catch(java.io.IOException ignored){}
        boolean prefSaved=pref(c).edit().remove("grant").putBoolean("blocked",true).commit();
        if(!marker&&!prefSaved)throw new java.io.IOException("Automatic delivery blocked until app restart; could not save stop");
    }
    static synchronized void finish(Context c,String scope)throws Exception{AudioAutoGrant g=read(c);if(g!=null&&scope.equals(g.id))stop(c);}
}
