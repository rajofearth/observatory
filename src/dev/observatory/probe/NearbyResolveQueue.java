package dev.observatory.probe;

import java.util.LinkedHashMap;
import java.net.InetAddress;
import java.net.Inet4Address;

/** Bounded DNS-SD resolution state. The owner serializes calls; monotonic times
 * are injected so retry and lost/refound races can be tested without Android. */
final class NearbyResolveQueue<T> {
    static final int LIMIT=32,MAX_ATTEMPTS=3;
    static final class Entry<T> {
        final String name;final T info;int attempts;long due;
        Entry(String name,T info,long now){this.name=name;this.info=info;due=now;}
    }
    private final LinkedHashMap<String,Entry<T>> entries=new LinkedHashMap<>();
    private Entry<T> active;
    // Every listener has a new opaque DNS-SD name; identity stays in the signed TXT/handshake.
    static String sessionName(String id,String epoch){if(id==null||id.length()<8||epoch==null||!epoch.matches("[0-9a-f]{8}"))throw new IllegalArgumentException("Discovery instance");return "Observatory-"+id.substring(0,8)+"-"+epoch;}
    static boolean matchesType(String type){
        if(type==null)return false;
        if(type.endsWith("."))type=type.substring(0,type.length()-1);
        return "_observatory._tcp".equalsIgnoreCase(type)||"_observatory._tcp.local".equalsIgnoreCase(type);
    }
    static boolean sameLink(InetAddress local,InetAddress other,int prefix){
        if(!(local instanceof Inet4Address)||!(other instanceof Inet4Address)||prefix<1||prefix>30||local.equals(other))return false;
        byte[] a=local.getAddress(),b=other.getAddress();int left=prefix;boolean allZero=true,allOne=true;
        for(int i=0;i<4;i++){int used=Math.min(8,left),mask=(0xff<<(8-used))&0xff;left-=used;
            if(((a[i]^b[i])&mask)!=0)return false;
            int host=b[i]&(~mask&0xff);allZero&=host==0;allOne&=host==(~mask&0xff);}
        return !allZero&&!allOne;
    }
    boolean found(String name,T info,long now){
        if(name==null||name.isEmpty()||name.length()>255||entries.containsKey(name)||entries.size()>=LIMIT)return false;
        entries.put(name,new Entry<>(name,info,now));return true;
    }
    void lost(String name){entries.remove(name);}
    Entry<T> take(long now){
        if(active!=null)return null;
        for(Entry<T> e:entries.values())if(e.attempts<MAX_ATTEMPTS&&e.due<=now){active=e;e.attempts++;return e;}
        return null;
    }
    long delay(long now){
        if(active!=null)return Long.MAX_VALUE;
        long due=Long.MAX_VALUE;for(Entry<T> e:entries.values())if(e.attempts<MAX_ATTEMPTS)due=Math.min(due,e.due);
        return due==Long.MAX_VALUE?Long.MAX_VALUE:Math.max(0,due-now);
    }
    /** Return true only for the still-current announcement, never stale callbacks. */
    boolean complete(Entry<T> e,boolean retry,long now){
        if(active!=e)return false;active=null;
        if(entries.get(e.name)!=e)return false;
        if(retry&&e.attempts<MAX_ATTEMPTS)e.due=now+(750L<<(e.attempts-1));else e.attempts=MAX_ATTEMPTS;
        return true;
    }
    void clear(){entries.clear();active=null;}
}
