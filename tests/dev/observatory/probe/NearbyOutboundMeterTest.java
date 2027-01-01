package dev.observatory.probe;
final class NearbyOutboundMeterTest{
 static void ok(boolean v){if(!v)throw new AssertionError("Meter state");}
 public static void main(String[]args){NearbyOutboundMeter m=new NearbyOutboundMeter();String id=RelayCrypto.newId();long s=1_000_000_000L;m.sent(id,0,1048576+16,0);m.sent(id,0,1048576+16,s);ok(m.snapshot(id,s).bytes==1048576&&m.snapshot(id,s).rate==2097152);m.sent(id,1,100+16,2*s);ok(m.snapshot(id,2*s).bytes==1048676);ok(m.snapshot(id,10*s).rate==-1);System.out.println("Nearby sent-byte meter: duplicate chunk does not inflate progress; stale speed hidden");}
}
