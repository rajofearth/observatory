package dev.observatory.probe;

import java.util.*;

/** Explicit user-selected tracking windows, not evidence that sensors were continuously available. */
final class CaptureWindows {
    static final class Marker {
        final long time;final boolean enabled;
        Marker(long time,boolean enabled){this.time=time;this.enabled=enabled;}
    }
    private final List<long[]> enabled=new ArrayList<>();
    CaptureWindows(long lo,long hi,boolean initial,List<Marker> chronological){
        long cursor=lo;boolean active=initial;
        for(Marker marker:chronological){
            long t=Math.max(lo,Math.min(hi,marker.time));
            if(t<cursor)continue;
            if(active&&t>cursor)enabled.add(new long[]{cursor,t});
            cursor=t;active=marker.enabled;
        }
        if(active&&hi>cursor)enabled.add(new long[]{cursor,hi});
    }
    long duration(long from,long to){
        if(to<=from)return 0;
        long result=0;
        for(long[] r:enabled)result+=Math.max(0,Math.min(to,r[1])-Math.max(from,r[0]));
        return result;
    }
    boolean continuous(long from,long to){return to>from&&duration(from,to)==to-from;}
}
