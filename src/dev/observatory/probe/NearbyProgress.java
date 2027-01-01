package dev.observatory.probe;
import java.util.*;

/** Monotonic, rolling payload progress for a user-selected batch. Network bytes
 * are separate from verified bytes; replayed cache never increases speed. */
final class NearbyProgress {
    enum Phase {WAITING,TRANSFERRING,VERIFYING,COMPLETED,PAUSED}
    static final long WINDOW_NS=3_000_000_000L, MIN_SAMPLE_NS=250_000_000L;
    static final class FileSize {final String name;final long bytes;FileSize(String n,long b){if(n==null||n.isEmpty()||b<0)throw new IllegalArgumentException("Size");name=n;bytes=b;}}
    static final class Sample {final long ns,bytes;Sample(long n,long b){ns=n;bytes=b;}}
    static final class View {final String name;final int index,count;final long fileBytes,fileDone,totalBytes,totalDone,elapsedNs,rate,etaSeconds;final Phase phase;
        View(String n,int i,int c,long b,long d,long t,long td,long e,long r,long eta,Phase p){name=n;index=i;count=c;fileBytes=b;fileDone=d;totalBytes=t;totalDone=td;elapsedNs=e;rate=r;etaSeconds=eta;phase=p;}}
    final List<FileSize> files;final long total,start;final ArrayDeque<Sample> samples=new ArrayDeque<>();private int index=0;private long completed,verified,network,lastNs;private Phase phase=Phase.WAITING;
    NearbyProgress(List<FileSize> list,long now){if(list.isEmpty()||list.size()>16)throw new IllegalArgumentException("Batch size");files=Collections.unmodifiableList(new ArrayList<>(list));long bytes=0;for(FileSize f:files)bytes=Math.addExact(bytes,f.bytes);total=bytes;start=lastNs=now;samples.add(new Sample(now,0));}
    synchronized void begin(long now){tick(now);if(phase==Phase.COMPLETED)throw new IllegalStateException("Batch complete");phase=Phase.TRANSFERRING;samples.clear();samples.add(new Sample(now,network));}
    synchronized void verified(long cumulative,long now){tick(now);if(cumulative<verified||cumulative>files.get(index).bytes||phase!=Phase.TRANSFERRING)throw new IllegalArgumentException("Verified bytes");verified=cumulative;}
    synchronized void networkDelta(long bytes,long now){tick(now);if(bytes<0||phase!=Phase.TRANSFERRING)throw new IllegalArgumentException("Network bytes");network=Math.addExact(network,bytes);samples.addLast(new Sample(now,network));trim(now);}
    synchronized void verifying(long now){tick(now);if(verified!=files.get(index).bytes)throw new IllegalStateException("File incomplete");phase=Phase.VERIFYING;}
    synchronized void confirmed(long now){tick(now);if(phase!=Phase.VERIFYING)throw new IllegalStateException("Durable receipt required");completed+=verified;if(index==files.size()-1){phase=Phase.COMPLETED;return;}index++;verified=0;phase=Phase.WAITING;samples.clear();samples.add(new Sample(now,network));}
    synchronized void pause(long now){tick(now);if(phase!=Phase.COMPLETED){phase=Phase.PAUSED;samples.clear();}}
    synchronized void resume(long now){tick(now);if(phase!=Phase.PAUSED)throw new IllegalStateException("Not paused");verified=0;begin(now);}
    private void tick(long now){lastNs=Math.max(lastNs,now);}
    private void trim(long now){while(samples.size()>1&&samples.peekFirst().ns<now-WINDOW_NS)samples.removeFirst();while(samples.size()>64)samples.removeFirst();}
    synchronized View view(long now){tick(now);now=lastNs;trim(now);Sample oldest=samples.peekFirst();long rate=-1,eta=-1;long done=phase==Phase.COMPLETED?total:completed+verified;
        if(phase==Phase.TRANSFERRING&&oldest!=null&&now-oldest.ns>=MIN_SAMPLE_NS&&network>oldest.bytes&&samples.peekLast().ns>=now-WINDOW_NS){rate=(long)((network-oldest.bytes)*1e9/(now-oldest.ns));if(rate>0&&done<total)eta=(total-done+rate-1)/rate;}
        FileSize f=files.get(index);return new View(f.name,index+1,files.size(),f.bytes,phase==Phase.COMPLETED?f.bytes:verified,total,done,now-start,rate,eta,phase);
    }
}
