package dev.observatory.probe;
import java.util.*;

/** Sender-side progress only counts bytes put on the socket. It never labels
 * them verified/received before a signed receipt. A repeat index is not counted
 * twice toward unique file progress, though actual repeat bytes affect rate. */
final class NearbyOutboundMeter {
    static final long WINDOW=3_000_000_000L, MIN=250_000_000L;
    static final class Snapshot {final long bytes,rate;Snapshot(long b,long r){bytes=b;rate=r;}}
    private static final class State{final BitSet indices=new BitSet();final ArrayDeque<long[]> sample=new ArrayDeque<>();long unique,wire;long last;}
    private final LinkedHashMap<String,State> state=new LinkedHashMap<>();
    synchronized void sent(String id,int index,int bytes,long now){
        if(!RelayCrypto.uuid(id)||index<0||index>=1024||bytes<16||bytes>RelayIncoming.MAX_CHUNK)return;
        State s=state.get(id);if(s==null){if(state.size()>=64)return;s=new State();s.sample.add(new long[]{now,0});state.put(id,s);}
        if(!s.indices.get(index)){s.indices.set(index);s.unique+=bytes-16;}
        s.wire+=bytes-16;s.last=now;s.sample.add(new long[]{now,s.wire});trim(s,now);
    }
    private void trim(State s,long now){while(s.sample.size()>1&&s.sample.peekFirst()[0]<now-WINDOW)s.sample.removeFirst();while(s.sample.size()>64)s.sample.removeFirst();}
    synchronized Snapshot snapshot(String id,long now){State s=state.get(id);if(s==null)return new Snapshot(0,-1);trim(s,now);long[] first=s.sample.peekFirst();long rate=-1;if(first!=null&&now-s.last<=WINDOW&&now-first[0]>=MIN&&s.wire>first[1])rate=(long)((s.wire-first[1])*1e9/(now-first[0]));return new Snapshot(s.unique,rate);}
}
