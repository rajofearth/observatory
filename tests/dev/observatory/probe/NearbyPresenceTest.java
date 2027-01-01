package dev.observatory.probe;
public final class NearbyPresenceTest{
 static void check(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  for(int i=0;i<8;i++){boolean screen=(i&1)!=0,service=(i&2)!=0,optIn=(i&4)!=0;check(NearbyRunPolicy.active(screen,service,optIn)==(screen||(service&&optIn)));} /* Saved opt-in alone never starts the runtime. */NearbyPresence p=new NearbyPresence();String id="trusted",a="LAN/1:2",b="LAN/1:3";
  check(p.due(id,a,0));check(!p.online(id,a,0));p.success(id,a,1);check(p.online(id,a,15001));check(!p.online(id,a,15002));
  check(!p.due(id,a,200));check(p.due(id,b,200));check(!p.online(id,b,200));p.success(id,a,201);check(!p.online(id,b,201));p.success(id,b,202);check(p.online(id,b,203));
  p.failure(id,b,204);check(!p.online(id,b,204));check(!p.due(id,b,1203));check(p.due(id,b,1204));
  p.reset();check(!p.online(id,b,1204));check(p.due(id,b,1204));p.retain(java.util.Collections.emptySet());check(!p.online(id,b,1205));
  System.out.println("Nearby presence freshness, endpoint generation and reconnect backoff passed");
 }
}
