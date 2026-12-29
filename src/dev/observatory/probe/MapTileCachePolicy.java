package dev.observatory.probe;
import java.util.Locale;
final class MapTileCachePolicy {
 static final long FALLBACK=7L*24*3600*1000,MAX_TTL=365L*24*3600*1000;
 static final class Policy {final long expires;final boolean store;Policy(long e,boolean s){expires=e;store=s;}}
 static Policy parse(long now,String cacheControl,long expiresHeader,long ageSeconds){
  long ttl=expiresHeader>0?Math.max(0,expiresHeader-now):FALLBACK;boolean store=true,revalidate=false;
  if(cacheControl!=null)for(String raw:cacheControl.split(",")){String token=raw.trim().toLowerCase(Locale.ROOT);
   if("no-store".equals(token))store=false;else if("no-cache".equals(token))revalidate=true;else if(token.startsWith("max-age="))try{long sec=Long.parseLong(token.substring(8).replace("\"",""));ttl=Math.max(0,Math.min(MAX_TTL,sec>MAX_TTL/1000?MAX_TTL:sec<0?0:sec*1000));}catch(NumberFormatException ignored){}
  }
  if(revalidate)ttl=0;long age=Math.max(0,Math.min(MAX_TTL/1000,ageSeconds))*1000;ttl=Math.max(0,Math.min(MAX_TTL,ttl)-age);
  return new Policy(now+ttl,store);
 }
}
