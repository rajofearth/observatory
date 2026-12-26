package dev.observatory.probe;

import java.util.LinkedHashMap;
import java.util.Map;

/** In-process end times for callbacks captured before a deliberate pause.
 * After process death there are no outstanding callbacks. Unknown epochs fail closed. */
final class CaptureEpoch {
    private final Map<Long,Long> ends=new LinkedHashMap<Long,Long>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long,Long> entry){return size()>16;}
    };
    synchronized void end(long generation,long at){if(!ends.containsKey(generation))ends.put(generation,at);}
    synchronized long cutoff(long generation,long current,boolean active,long at){
        Long end=ends.get(generation);if(end!=null)return Math.min(at,end);
        return current==generation&&active?at:Long.MIN_VALUE;
    }
}
