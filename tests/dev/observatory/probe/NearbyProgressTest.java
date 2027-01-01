package dev.observatory.probe;
import java.util.*;
final class NearbyProgressTest {
 static void ok(boolean v){if(!v)throw new AssertionError("Progress state");}
 public static void main(String[] args){long s=1_000_000_000L;NearbyProgress p=new NearbyProgress(Arrays.asList(new NearbyProgress.FileSize("One",1000),new NearbyProgress.FileSize("Two",2000)),0);p.begin(0);ok(p.view(0).etaSeconds==-1);p.verified(200,s/2);ok(p.view(s/2).rate==-1);p.networkDelta(500,s);p.verified(700,s);NearbyProgress.View v=p.view(s);ok(v.rate==500&&v.fileDone==700&&v.totalDone==700&&v.etaSeconds==5);
 p.pause(2*s);ok(p.view(2*s).rate==-1);p.resume(3*s);p.verified(700,3*s);ok(p.view(3*s).rate==-1);p.verified(1000,4*s);p.verifying(4*s);ok(p.view(4*s).phase==NearbyProgress.Phase.VERIFYING);p.confirmed(4*s);p.begin(5*s);p.verified(400,5*s);p.pause(5*s);p.resume(5*s);ok(p.view(5*s).index==2&&p.view(5*s).count==2&&p.view(5*s).totalDone==1000);p.verified(2000,6*s);p.verifying(6*s);p.confirmed(6*s);ok(p.view(6*s).totalDone==3000&&p.view(6*s).phase==NearbyProgress.Phase.COMPLETED);System.out.println("Nearby per-file and batch progress, no fabricated rate/ETA, pause/resume, durable completion PASS");}
}
