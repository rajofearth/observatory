package dev.observatory.probe;

public class NearbyResolveQueueTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        check(NearbyResolveQueue.matchesType("_observatory._tcp."));
        check(NearbyResolveQueue.matchesType("_OBSERVATORY._TCP.local."));
        check(!NearbyResolveQueue.matchesType("_observatory._tcp.other."));
        check(!NearbyResolveQueue.matchesType("_observatory_tcp"));
        java.net.InetAddress own=java.net.InetAddress.getByName("192.168.10.2");
        check(NearbyResolveQueue.sameLink(own,java.net.InetAddress.getByName("192.168.10.3"),24));
        check(!NearbyResolveQueue.sameLink(own,java.net.InetAddress.getByName("192.168.11.3"),24));
        check(!NearbyResolveQueue.sameLink(own,java.net.InetAddress.getByName("192.168.10.255"),24));
        check(!NearbyResolveQueue.sameLink(own,java.net.InetAddress.getByName("192.168.10.0"),24));
        check(!NearbyResolveQueue.sameLink(own,own,24));
        NearbyResolveQueue<String> q=new NearbyResolveQueue<>();
        check(q.found("PC","a",0));check(!q.found("PC","duplicate",0));check(q.found("phone","b",0));
        NearbyResolveQueue.Entry<String> pc=q.take(0);check(pc.name.equals("PC")&&pc.attempts==1);check(q.take(0)==null);
        // Regression: first resolve fails, duplicate FOUND isn't necessary to recover.
        check(q.complete(pc,true,10));check(q.take(11).name.equals("phone"));
        // One active resolver prevents concurrent invocations.
        check(q.take(800)==null);q.clear();
        check(q.found("PC","a",0));pc=q.take(0);check(q.complete(pc,true,10));
        check(q.take(759)==null&&q.delay(759)==1);check(q.take(760)==pc&&pc.attempts==2);
        check(q.complete(pc,true,770));check(q.take(2269)==null);check(q.take(2270)==pc&&pc.attempts==3);
        check(q.complete(pc,true,2280));check(q.take(Long.MAX_VALUE)==null);
        q.lost("PC");check(q.found("PC","new",3000));NearbyResolveQueue.Entry<String> old=q.take(3000);q.lost("PC");check(q.found("PC","newer",3001));
        check(q.take(3001)==null);check(!q.complete(old,false,3002));NearbyResolveQueue.Entry<String> fresh=q.take(3002);check(!q.complete(old,true,3003));check(q.complete(fresh,false,3004));
        q.clear();for(int i=0;i<32;i++)check(q.found("n"+i,"x",0));check(!q.found("overflow","x",0));
        q.clear();check(q.delay(0)==Long.MAX_VALUE);
        System.out.println("Nearby DNS-SD resolution: type normalization, bounded retries, serialized resolver, stale callbacks and capacity passed");
    }
}
