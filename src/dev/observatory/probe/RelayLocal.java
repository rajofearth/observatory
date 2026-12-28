package dev.observatory.probe;

import android.content.*;
import org.json.*;
import java.io.*;
import java.util.*;

/** Identity and registry live in existing local encrypted storage. No credentials in source. */
final class RelayLocal {
    private static final String PREF="observatory_devices";
    static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static RelayCrypto.Identity identity(Context c)throws Exception{
        String sealed=pref(c).getString("identity",null);return sealed==null?null:RelayCrypto.identity(new JSONObject(Store.get(c).open(sealed)));
    }
    static synchronized RelayCrypto.Identity create(Context c)throws Exception{
        RelayCrypto.Identity old=identity(c);if(old!=null)return old;
        RelayCrypto.Identity fresh=RelayCrypto.identity(RelayCrypto.newId(),"This phone");
        if(!pref(c).edit().putString("identity",Store.get(c).seal(RelayCrypto.identityJson(fresh).toString())).commit())throw new IOException("Could not save device");
        return fresh;
    }
    static RelayRegistry registry(Context c)throws Exception{
        String sealed=pref(c).getString("registry",null),fp=pref(c).getString("owner_fp",null);
        return sealed==null||fp==null?null:RelayRegistry.parse(new JSONObject(Store.get(c).open(sealed)),fp,pref(c).getLong("registry_version",0));
    }
    static synchronized RelayRegistry importRegistry(Context c,JSONObject envelope,String fingerprint)throws Exception{
        RelayCrypto.Identity local=identity(c);if(local==null)throw new IOException("Create your phone identity first.");
        RelayRegistry old=registry(c);
        String pinned=old==null?fingerprint:old.fingerprint;
        RelayRegistry next=RelayRegistry.parse(envelope,pinned,old==null?0:old.version);
        if(old!=null&&(!old.ownerId.equals(next.ownerId)||next.version==old.version&&!RelayCrypto.canonical(old.signed).equals(RelayCrypto.canonical(next.signed))))throw new SecurityException("Registry conflict");
        String label=local.peer.name;
        try{label=next.own(local).peer.name;}catch(SecurityException e){
            if(old==null)throw e; // first pin needs explicit approval; subsequent valid owner revocation must persist
        }
        RelayCrypto.Identity rebound=new RelayCrypto.Identity(next.ownerId,local.peer.id,label,local.signing,local.exchange);
        if(!pref(c).edit().putString("identity",Store.get(c).seal(RelayCrypto.identityJson(rebound).toString())).putString("registry",Store.get(c).seal(envelope.toString())).putString("owner_fp",next.fingerprint).putLong("registry_version",next.version).commit())throw new IOException("Could not save registry");
        return next;
    }
}
