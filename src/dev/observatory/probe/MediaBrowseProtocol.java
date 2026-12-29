package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Signed inner control contract carried only inside E2EE relay file envelopes. */
final class MediaBrowseProtocol {
    static final String MIME="application/vnd.observatory.media-v1+json";
    static final int MAX_PAGE=50,MAX_ITEMS=1000,MAX_SCAN_ROWS=5000,MAX_THUMB=65536,MAX_RANGE=1024*1024,MAX_REQUEST=16384;
    static final long REQUEST_MS=5*60000L,GRANT_MS=24*3600000L,SKEW=30000L;
    static final Set<String> OPS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList("list","thumbnail","range","navigate")));
    static final class Grant {
        final String id,from,to,label;final long issued,expires;final Set<String> ops;
        Grant(String id,String from,String to,String label,long issued,long expires,Set<String> ops)throws Exception{
            if(!RelayCrypto.uuid(id)||!RelayCrypto.uuid(from)||!RelayCrypto.uuid(to)||from.equals(to)||label==null||label.isEmpty()||label.length()>80||issued<=0||expires<=issued||expires-issued>GRANT_MS||!ops.contains("list")||!OPS.containsAll(ops))throw new SecurityException("Invalid scope");
            this.id=id;this.from=from;this.to=to;this.label=label;this.issued=issued;this.expires=expires;this.ops=Collections.unmodifiableSet(new TreeSet<>(ops));
        }
        boolean permits(String peer,String scope,String op,long now){return to.equals(peer)&&id.equals(scope)&&ops.contains(op)&&now>=issued-SKEW&&now<expires;}
        JSONObject document()throws Exception{return base("grant",RelayCrypto.newId(),id,from,to,issued,expires).put("label",label).put("ops",new JSONArray(ops)).put("max_page",MAX_PAGE).put("max_thumbnail_bytes",MAX_THUMB).put("max_range_bytes",MAX_RANGE);}
    }
    static boolean localTree(String scheme,String authority,boolean tree){return tree&&"content".equals(scheme)&&"com.android.externalstorage.documents".equals(authority);}
    static boolean queuedAllowed(Grant g,String scope,String peer,long responseExpiry,long now){return g!=null&&g.id.equals(scope)&&g.to.equals(peer)&&now>=g.issued-SKEW&&now<g.expires&&now<responseExpiry;}
    static boolean claim(JSONObject rows,JSONObject request)throws Exception{
        String id=request.getString("id"),hash=RelayHttp.hash(request);if(!RelayCrypto.uuid(id))throw new SecurityException("Request ID");
        if(rows.has(id)){if(!rows.getString(id).equals(hash))throw new SecurityException("Conflicting request ID");return false;}
        if(rows.length()>=1000)throw new IOException("Media request limit");rows.put(id,hash);return true;
    }
    static long integer(JSONObject o,String key)throws Exception{
        Object value=o.get(key);if(!(value instanceof Number))throw new SecurityException("Integer required");
        Number n=(Number)value;long x=n.longValue();if(n.doubleValue()!=x||Math.abs(n.doubleValue())>9007199254740991d)throw new SecurityException("Unsafe integer");return x;
    }
    static JSONObject base(String type,String id,String scope,String from,String to,long issued,long expires)throws JSONException{return new JSONObject().put("v",1).put("type",type).put("id",id).put("scope",scope).put("from",from).put("to",to).put("issued_ms",issued).put("expires_ms",expires);}
    static JSONObject sign(JSONObject doc,RelayCrypto.Identity id)throws Exception{if(!id.peer.id.equals(doc.getString("from")))throw new SecurityException("Sender mismatch");return new JSONObject().put("doc",doc).put("signature",RelayCrypto.sign(id.signing.getPrivate(),"OBS1-MEDIA",doc));}
    static String name(JSONObject doc)throws Exception{return "obs-media-"+doc.getString("id")+".json";}
    static JSONObject verify(JSONObject envelope,RelayCrypto.Peer sender,RelayCrypto.Identity recipient,long now)throws Exception{
        RelayPairing.exact(envelope,"doc","signature");JSONObject d=envelope.getJSONObject("doc");String type=d.getString("type");long issued=integer(d,"issued_ms"),expires=integer(d,"expires_ms");
        if(integer(d,"v")!=1||!RelayCrypto.uuid(d.getString("id"))||!RelayCrypto.uuid(d.getString("scope"))||!sender.id.equals(d.getString("from"))||!recipient.peer.id.equals(d.getString("to"))||!sender.identity.equals(recipient.peer.identity)||issued<=0||issued>now+SKEW||expires<=now||expires<=issued||expires-issued>("grant".equals(type)?GRANT_MS:REQUEST_MS)||!RelayCrypto.verify(sender.signing,"OBS1-MEDIA",d,envelope.getString("signature")))throw new SecurityException("Invalid signed media control");
        if("request".equals(type)){RelayPairing.exact(d,"v","type","id","scope","from","to","issued_ms","expires_ms","op","args");requestArgs(d.getString("op"),d.getJSONObject("args"));}
        else if("grant".equals(type)){RelayPairing.exact(d,"v","type","id","scope","from","to","issued_ms","expires_ms","label","ops","max_page","max_thumbnail_bytes","max_range_bytes");Set<String> ops=new HashSet<>();JSONArray a=d.getJSONArray("ops");for(int i=0;i<a.length();i++)if(!ops.add(a.getString(i)))throw new SecurityException("Duplicate scope");new Grant(d.getString("scope"),sender.id,recipient.peer.id,d.getString("label"),issued,expires,ops);if(d.getInt("max_page")!=MAX_PAGE||d.getInt("max_thumbnail_bytes")!=MAX_THUMB||d.getInt("max_range_bytes")!=MAX_RANGE)throw new SecurityException("Unsupported limits");}
        else if("response".equals(type)){RelayPairing.exact(d,"v","type","id","scope","from","to","issued_ms","expires_ms","op","status","data");responseData(d.getString("op"),d.getString("status"),d.getJSONObject("data"));}
        else if("revoke".equals(type))RelayPairing.exact(d,"v","type","id","scope","from","to","issued_ms","expires_ms");else throw new SecurityException("Unknown action");return d;
    }
    static void requestArgs(String op,JSONObject a)throws Exception{
        if("list".equals(op)){if(a.has("folder_id")){RelayPairing.exact(a,"cursor","limit","folder_id");if(!a.isNull("folder_id")&&!RelayCrypto.uuid(a.getString("folder_id")))throw new SecurityException("Opaque folder required");}else RelayPairing.exact(a,"cursor","limit");long n=integer(a,"limit");if(n<1||n>MAX_PAGE)throw new SecurityException("Page limit");if(!a.isNull("cursor")&&!a.getString("cursor").matches("[0-9a-f]{64}:[0-9]{1,4}:[0-9a-f]{64}"))throw new SecurityException("Invalid cursor");return;}
        if("range".equals(op)){RelayPairing.exact(a,"item_id","revision","offset","length");long n=integer(a,"offset"),l=integer(a,"length");if(n<0||l<1||l>MAX_RANGE||n>Long.MAX_VALUE-l)throw new SecurityException("Invalid range");}
        else if("thumbnail".equals(op))RelayPairing.exact(a,"item_id","revision");else throw new SecurityException("Unknown action");
        if(!RelayCrypto.uuid(a.getString("item_id"))||!a.getString("revision").matches("[0-9a-f]{64}"))throw new SecurityException("Opaque handle required");
    }
    static void responseData(String op,String status,JSONObject data)throws Exception{
        if(!OPS.contains(op)||"navigate".equals(op)||!Arrays.asList("ok","denied","stale","not_found","unsupported").contains(status))throw new SecurityException("Response schema");
        if(!"ok".equals(status)){if(data.length()!=0)throw new SecurityException("Unexpected error payload");return;}
        if("list".equals(op)){
            boolean navigation=data.has("folder_id");if(navigation){RelayPairing.exact(data,"snapshot","entries","next_cursor","folder_id");if(!data.isNull("folder_id")&&!RelayCrypto.uuid(data.getString("folder_id")))throw new SecurityException("Opaque folder required");}else RelayPairing.exact(data,"snapshot","entries","next_cursor");String snap=data.getString("snapshot");
            if(!snap.matches("[0-9a-f]{64}")||!data.isNull("next_cursor")&&!data.getString("next_cursor").matches("[0-9a-f]{64}:[0-9]{1,4}:[0-9a-f]{64}"))throw new SecurityException("Catalog schema");
            JSONArray a=data.getJSONArray("entries");if(a.length()>MAX_PAGE)throw new SecurityException("Page limit");Set<String> ids=new HashSet<>();
            for(int i=0;i<a.length();i++){JSONObject e=a.getJSONObject(i);if(navigation)RelayPairing.exact(e,"id","name","mime","bytes","modified_ms","revision","thumbnail","kind");else RelayPairing.exact(e,"id","name","mime","bytes","modified_ms","revision","thumbnail");Entry row=new Entry(e.getString("id"),e.getString("name"),e.getString("mime"),e.isNull("bytes")?null:integer(e,"bytes"),e.isNull("modified_ms")?null:integer(e,"modified_ms"),e.getBoolean("thumbnail"),navigation?e.getString("kind"):null);if(!ids.add(row.id)||!row.revision.equals(e.getString("revision")))throw new SecurityException("Media row mismatch");}
            return;
        }
        if("thumbnail".equals(op)){RelayPairing.exact(data,"item_id","revision","mime","payload_b64","sha256");if(!"image/jpeg".equals(data.getString("mime")))throw new SecurityException("Thumbnail MIME");}
        else RelayPairing.exact(data,"item_id","revision","offset","length","total","payload_b64","sha256");
        if(!RelayCrypto.uuid(data.getString("item_id"))||!data.getString("revision").matches("[0-9a-f]{64}"))throw new SecurityException("Invalid media handle");
        int max="thumbnail".equals(op)?MAX_THUMB:MAX_RANGE;String encoded=data.getString("payload_b64");if(encoded.length()>4*((max+2)/3))throw new SecurityException("Payload bound");byte[] bytes=RelayCrypto.unb64(encoded);
        if(bytes.length<1||bytes.length>max||!RelayCrypto.b64(bytes).equals(encoded)||!RelayCrypto.hash(bytes).equals(data.getString("sha256")))throw new SecurityException("Payload hash");
        if("range".equals(op)){long offset=integer(data,"offset"),length=integer(data,"length"),total=integer(data,"total");if(offset<0||length!=bytes.length||total<1||offset>total||length>total-offset)throw new SecurityException("Range mismatch");}
    }
    static JSONObject response(JSONObject req,Grant g,String status,JSONObject data,long now)throws Exception{
        if(now>=integer(req,"expires_ms")||!g.permits(req.getString("from"),req.getString("scope"),req.getString("op"),now))throw new SecurityException("Scope inactive");
        if("list".equals(req.getString("op"))&&"ok".equals(status)){
            JSONObject args=req.getJSONObject("args");boolean nav=g.ops.contains("navigate");
            if(nav!=data.has("folder_id")||!nav&&args.has("folder_id"))throw new SecurityException("Folder capability mismatch");
            if(nav&&!Objects.equals(args.isNull("folder_id")?null:args.getString("folder_id"),data.isNull("folder_id")?null:data.getString("folder_id")))throw new SecurityException("Folder response mismatch");
        }
        responseData(req.getString("op"),status,data);return base("response",req.getString("id"),g.id,g.from,g.to,now,Math.min(Math.min(now+REQUEST_MS,g.expires),integer(req,"expires_ms"))).put("op",req.getString("op")).put("status",status).put("data",data);
    }
    static byte[] hmac(byte[] key,String value)throws Exception{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));return m.doFinal(RelayCrypto.bytes(value));}
    static String opaqueId(byte[] key,String localHandle)throws Exception{byte[] b=hmac(key,"media-id\n"+localHandle);b[6]=(byte)((b[6]&15)|0x40);b[8]=(byte)((b[8]&63)|0x80);java.nio.ByteBuffer raw=java.nio.ByteBuffer.wrap(b);return new UUID(raw.getLong(),raw.getLong()).toString();}
    static final class Entry{
        final String id,name,mime,revision,kind;final Long bytes,modified;final boolean thumbnail;
        Entry(String id,String name,String mime,Long bytes,Long modified,boolean thumb)throws Exception{this(id,name,mime,bytes,modified,thumb,null);}
        Entry(String id,String name,String mime,Long bytes,Long modified,boolean thumb,String kind)throws Exception{
            boolean folder="folder".equals(kind);
            if(kind!=null&&!folder&&!"media".equals(kind)||folder&&(!"inode/directory".equals(mime)||bytes!=null||thumb))throw new SecurityException("Invalid folder row");
            if(!RelayCrypto.uuid(id)||name==null||!name.equals(RelayFileQueue.name(name))||mime==null||!folder&&!mime.matches("(image|video)/[A-Za-z0-9.+_-]+")||bytes!=null&&bytes<0||modified!=null&&modified<=0)throw new SecurityException("Invalid media row");
            this.id=id;this.name=name;this.mime=mime;this.bytes=bytes;this.modified=modified;thumbnail=thumb;this.kind=kind;
            JSONObject canonical=new JSONObject().put("id",id).put("name",name).put("mime",mime).put("bytes",bytes==null?JSONObject.NULL:bytes).put("modified_ms",modified==null?JSONObject.NULL:modified);if(kind!=null)canonical.put("kind",kind);revision=RelayHttp.hash(canonical);
        }
        JSONObject json()throws Exception{JSONObject j=new JSONObject().put("id",id).put("name",name).put("mime",mime).put("bytes",bytes==null?JSONObject.NULL:bytes).put("modified_ms",modified==null?JSONObject.NULL:modified).put("revision",revision).put("thumbnail",thumbnail);if(kind!=null)j.put("kind",kind);return j;}
    }
    static final class Catalog{
        final List<Entry> entries;final String snapshot;final Map<String,Entry> byId;final byte[] key;final boolean navigate;final String folder;
        Catalog(List<Entry> source,byte[] key)throws Exception{this(source,key,false,null);}
        Catalog(List<Entry> source,byte[] key,boolean navigate,String folder)throws Exception{
            this.navigate=navigate;this.folder=folder;if(!navigate&&folder!=null||folder!=null&&!RelayCrypto.uuid(folder))throw new SecurityException("Invalid folder");
            if(source.size()>MAX_ITEMS||key.length!=32)throw new IOException("Choose a smaller folder");
            List<Entry> sorted=new ArrayList<>(source);sorted.sort(Comparator.comparing((Entry e)->e.name.toLowerCase(Locale.ROOT)).thenComparing(e->e.id));
            Map<String,Entry> map=new HashMap<>();JSONArray a=new JSONArray();for(Entry e:sorted){if(navigate!=(e.kind!=null))throw new SecurityException("Mixed catalog");if(map.put(e.id,e)!=null)throw new SecurityException("Duplicate media handle");a.put(e.json());}
            entries=Collections.unmodifiableList(sorted);byId=Collections.unmodifiableMap(map);this.key=key.clone();snapshot=RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(navigate?new JSONObject().put("folder_id",folder==null?JSONObject.NULL:folder).put("entries",a):a)));
        }
        private String cursor(int offset)throws Exception{String p=snapshot+":"+offset;return p+":"+RelayCrypto.hex(hmac(key,"media-page\n"+p));}
        JSONObject page(String cursor,int limit)throws Exception{
            if(limit<1||limit>MAX_PAGE)throw new SecurityException("Page limit");int offset=0;
            if(cursor!=null){String[] s=cursor.split(":",-1);if(s.length!=3||!snapshot.equals(s[0])||!s[1].matches("[0-9]{1,4}"))throw new SecurityException("Stale catalog");offset=Integer.parseInt(s[1]);if(offset<0||offset>entries.size()||!cursor(offset).equals(cursor))throw new SecurityException("Invalid cursor");}
            int end=Math.min(entries.size(),offset+limit);JSONArray a=new JSONArray();for(int i=offset;i<end;i++)a.put(entries.get(i).json());
            JSONObject p=new JSONObject().put("snapshot",snapshot).put("entries",a).put("next_cursor",end<entries.size()?cursor(end):JSONObject.NULL);if(navigate)p.put("folder_id",folder==null?JSONObject.NULL:folder);return p;
        }
        Entry item(String id,String rev)throws Exception{Entry e=byId.get(id);if(e==null||"folder".equals(e.kind))throw new FileNotFoundException("Unknown media");if(!e.revision.equals(rev))throw new SecurityException("Stale media");return e;}
    }
    static void rangeBounds(Entry e,long offset,long length)throws Exception{
        if(e.bytes==null||e.modified==null||length<1||length>MAX_RANGE||offset<0||offset>e.bytes||length>e.bytes-offset)throw new IOException("Unsupported range");
    }
}
