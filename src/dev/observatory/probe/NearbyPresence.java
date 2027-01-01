package dev.observatory.probe;
import java.util.*;
/** Authenticated reachability, not mere DNS-SD presence. Milliseconds are monotonic. */
final class NearbyPresence {
 static final long FRESH_MS=15000, MAX_RETRY_MS=30000;
 private static final class Entry {String endpoint;long verified=-1,next;int failures;}
 private final Map<String,Entry> entries=new HashMap<>();
 synchronized boolean due(String id,String endpoint,long now){
  Entry e=entries.get(id);
  if(e==null){if(entries.size()>=32)return false;e=new Entry();entries.put(id,e);}
  if(!endpoint.equals(e.endpoint)){e.endpoint=endpoint;e.verified=-1;e.failures=0;e.next=now;}
  return now>=e.next;
 }
 synchronized void success(String id,String endpoint,long now){Entry e=entries.get(id);if(e!=null&&endpoint.equals(e.endpoint)){e.verified=now;e.failures=0;e.next=now+3500;}}
 synchronized void failure(String id,String endpoint,long now){Entry e=entries.get(id);if(e!=null&&endpoint.equals(e.endpoint)){e.verified=-1;e.next=now+Math.min(MAX_RETRY_MS,1000L<<Math.min(5,e.failures++));}}
 synchronized boolean online(String id,String endpoint,long now){Entry e=entries.get(id);return e!=null&&endpoint.equals(e.endpoint)&&e.verified>=0&&now-e.verified<=FRESH_MS;}
 synchronized void retain(Set<String> trusted){entries.keySet().retainAll(trusted);}
 synchronized void reset(){entries.clear();}
}
