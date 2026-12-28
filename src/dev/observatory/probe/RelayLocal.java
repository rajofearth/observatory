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
    static RelayPairing.Offer pending(Context c)throws Exception{
        String sealed=pref(c).getString("pair_offer",null);return sealed==null?null:RelayPairing.offer(new JSONObject(Store.get(c).open(sealed)),System.currentTimeMillis());
    }
    static synchronized RelayPairing.Candidate beginPair(Context c,RelayPairing.Offer offer,String confirmed)throws Exception{
        if(registry(c)!=null)throw new SecurityException("This phone already has an owner");
        RelayCrypto.Identity i=create(c);RelayPairing.Candidate candidate=RelayPairing.candidate(offer,i,confirmed,System.currentTimeMillis());
        if(!pref(c).edit().putString("pair_offer",Store.get(c).seal(offer.signed.toString())).putString("pair_candidate",Store.get(c).seal(candidate.request.toString())).putString("pair_candidate_fp",candidate.fingerprint).commit())throw new IOException("Could not save invitation");return candidate;
    }
    static RelayPairing.Candidate pendingCandidate(Context c)throws Exception{
        if(pending(c)==null)return null;String sealed=pref(c).getString("pair_candidate",null),fp=pref(c).getString("pair_candidate_fp",null);
        return sealed==null||fp==null?null:new RelayPairing.Candidate(new JSONObject(Store.get(c).open(sealed)),fp);
    }
    static synchronized RelayRegistry finishPair(Context c,JSONObject signed)throws Exception{
        RelayPairing.Offer o=pending(c);RelayCrypto.Identity i=identity(c);if(o==null||i==null)throw new SecurityException("Start a new verified invitation");
        RelayPairing.approval(o,i,signed,System.currentTimeMillis());RelayRegistry r=importRegistry(c,signed,o.fingerprint);
        pref(c).edit().remove("pair_offer").remove("pair_candidate").remove("pair_candidate_fp").commit();return r;
    }
    static RelayEndpoint endpoint(Context c)throws Exception{
        String sealed=pref(c).getString("relay_endpoint",null);RelayRegistry r=registry(c);RelayCrypto.Identity i=identity(c);
        if(sealed==null||r==null||i==null)return null;r.own(i);
        return RelayEndpoint.parse(new JSONObject(Store.get(c).open(sealed)),r,System.currentTimeMillis());
    }
    static synchronized RelayEndpoint installEndpoint(Context c,JSONObject signed)throws Exception{
        RelayRegistry r=registry(c);RelayCrypto.Identity i=identity(c);if(r==null||i==null)throw new SecurityException("Pair first");r.own(i);
        RelayEndpoint next=RelayEndpoint.parse(signed,r,System.currentTimeMillis());
        long previous=pref(c).getLong("relay_endpoint_issued",0);if(next.issued<previous)throw new SecurityException("Endpoint rollback");
        String stored=pref(c).getString("relay_endpoint",null);
        if(next.issued==previous&&stored!=null&&!RelayCrypto.canonical(new JSONObject(Store.get(c).open(stored))).equals(RelayCrypto.canonical(signed)))throw new SecurityException("Conflicting endpoint");
        if(!pref(c).edit().putString("relay_endpoint",Store.get(c).seal(signed.toString())).putLong("relay_endpoint_issued",next.issued).commit())throw new IOException("Could not save endpoint");return next;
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
