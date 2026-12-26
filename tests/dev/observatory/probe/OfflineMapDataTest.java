package dev.observatory.probe;
import java.io.*;
import org.json.*;
import java.util.*;
final class OfflineMapDataTest {
 static void check(boolean x,String why){if(!x)throw new AssertionError(why);}
 static void fail(String raw)throws Exception{try{OfflineMapData.parse(raw);throw new AssertionError("bad map accepted");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
   OfflineMapData m=OfflineMapData.read(new FileInputStream(args.length>0?args[0]:"res/raw/london_map.gz"));
   check(m.covers(51.505,-.175,51.50852,-.16932),"fictional route in real public coverage");
   check(!m.covers(.012,-145,.01552,-144.99432),"Pacific no coverage");
   check(!m.covers(51.49,-.175,51.508,-.169),"partial bounds not represented as full");
   check(m.features.size()>1000,"actual OSM features");Set<Integer> kinds=new HashSet<>();for(OfflineMapData.Feature f:m.features)kinds.add(f.kind);
   check(kinds.contains(0)&&kinds.contains(1)&&kinds.contains(3)&&kinds.contains(7),"water, vegetation, paths, roads");
   String raw="{\"schema\":1,\"name\":\"Test\",\"source\":\"OpenStreetMap\",\"license\":\"ODbL-1.0\",\"bounds\":[51,-1,52,0],\"features\":[[3,\"footway\",[51.5,-0.5,51.6,-0.6]]]}";
   check(OfflineMapData.parse(raw).features.size()==1,"valid imported region");
   fail(raw.replace("ODbL-1.0","unknown"));fail(raw.replace("51.6","999"));fail(raw.replace("[51,-1,52,0]","[0,-1,52,0]"));fail(raw.replace("[3,","[0,"));
   System.out.println("Offline OSM map checks passed, "+m.features.size()+" features, coverage and invalid import rejection");
 }
}
