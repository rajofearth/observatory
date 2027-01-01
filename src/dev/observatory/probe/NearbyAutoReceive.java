package dev.observatory.probe;
import java.util.*;
/** Foreground transfer policy only; signed trust, manifests and receipts are still verified by the transport. */
final class NearbyAutoReceive {
    private int cursor;private volatile boolean paused;
    static final int MAX_BATCH=16;
    boolean paused(){return paused;}
    void pause(){paused=true;} void resume(){paused=false;}
    synchronized String next(List<String> visible,Set<String> trusted){
        if(paused)return null;
        ArrayList<String> candidates=new ArrayList<>();
        for(String id:visible)if(trusted.contains(id)&&!candidates.contains(id))candidates.add(id);
        Collections.sort(candidates);
        if(candidates.isEmpty())return null;
        String id=candidates.get(Math.floorMod(cursor,candidates.size()));cursor=(cursor+1)%candidates.size();return id;
    }
    static long requiredSpace(long fileSize){if(fileSize<0||fileSize>RelayFileQueue.NEARBY_MAX_FILE)throw new IllegalArgumentException("File limit");return 2*fileSize+32L*1024*1024;}
}
