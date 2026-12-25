package dev.observatory.probe;
import java.time.Instant;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;

/** Buckets instants into local clock hours without bridging DST boundaries. */
final class HourBuckets {
    private static final long HOUR = 3600000L;
    private final ZoneId zone;
    private final ZoneRules rules;
    HourBuckets(ZoneId zone) { this.zone = zone; this.rules = zone.getRules(); }
    HourBuckets() { this(ZoneId.systemDefault()); }
    ZoneId zone() { return zone; }
    int hour(long ms) {
        long local = ms + rules.getOffset(Instant.ofEpochMilli(ms)).getTotalSeconds() * 1000L;
        return (int)Math.floorMod(Math.floorDiv(local,HOUR),24L);
    }
    void add(long[] buckets,long start,long end) {
        for(long t=start;t<end;) {
            Instant time=Instant.ofEpochMilli(t);
            long local=t+rules.getOffset(time).getTotalSeconds()*1000L;
            long next=t+(HOUR-Math.floorMod(local,HOUR));
            ZoneOffsetTransition transition=rules.nextTransition(time);
            if(transition!=null) next=Math.min(next,transition.getInstant().toEpochMilli());
            next=Math.min(next,end);
            if(next<=t) throw new IllegalStateException("invalid hour boundary");
            int index=(int)Math.floorMod(Math.floorDiv(local,HOUR),24L);
            buckets[index]+=next-t; t=next;
        }
    }
}
