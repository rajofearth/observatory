package dev.observatory.probe;
import org.json.*;
import java.util.*;
/** Exact nearby signed JSON field validation only. */
final class RelayPairing {
    static void exact(JSONObject o,String... fields)throws Exception{Set<String> keys=new HashSet<>();Iterator<String> iter=o.keys();while(iter.hasNext())keys.add(iter.next());if(!keys.equals(new HashSet<>(Arrays.asList(fields))))throw new SecurityException("Unexpected signed fields");}
}
