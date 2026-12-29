package dev.observatory.probe;

import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.util.Size;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.*;

/** One explicit read-only local folder grant. Never indexes all storage or transmits a URI/path. */
final class MediaBrowseStore {
    private static final String PREF="observatory_media_browse";
    private static final long CACHE_MS=30000;
    static final class Scope{
        final MediaBrowseProtocol.Grant grant;final Uri tree;final byte[] secret;
        Scope(MediaBrowseProtocol.Grant g,Uri tree,byte[] secret){grant=g;this.tree=tree;this.secret=secret;}
    }
    static final class Snapshot{
        final String scope;final long at;final MediaBrowseProtocol.Catalog catalog;final Map<String,Uri> handles;
        Snapshot(String scope,long at,MediaBrowseProtocol.Catalog catalog,Map<String,Uri> handles){this.scope=scope;this.at=at;this.catalog=catalog;this.handles=Collections.unmodifiableMap(handles);}
    }
    private static final int MAX_DEPTH=16,MAX_HANDLES=4096,MAX_CACHED_FOLDERS=8;
    private static final class Node{
        final Uri uri;final String parent;final boolean folder;final int depth;
        Node(Uri uri,String parent,boolean folder,int depth){this.uri=uri;this.parent=parent;this.folder=folder;this.depth=depth;}
    }
    // Never persist document IDs in an export, or crawl recursively. Handles must be discovered by explicit list requests.
    private static final Map<String,Node> discovered=new HashMap<>();
    private static final LinkedHashMap<String,Snapshot> caches=new LinkedHashMap<>(8,.75f,true);
    private static String activeScope;
    private static volatile boolean revoking;
    private static void reset(){discovered.clear();caches.clear();activeScope=null;}
    private static void activate(Scope s){if(!s.grant.id.equals(activeScope)){reset();activeScope=s.grant.id;}}
    private static Uri root(Scope s){return DocumentsContract.buildDocumentUriUsingTree(s.tree,DocumentsContract.getTreeDocumentId(s.tree));}
    private static String cacheKey(String folder){return folder==null?"":folder;}
    private static Node checked(Context c,Scope s,String id,boolean folder)throws Exception{
        current(c,s);Node n=discovered.get(id);if(n==null||n.folder!=folder)throw new FileNotFoundException("Unknown scoped handle; list from root again");
        Node cur=n;int steps=0;Uri base=root(s);
        while(true){if(++steps>MAX_DEPTH+1)throw new SecurityException("Folder depth exceeded");
            Node parent=cur.parent==null?null:discovered.get(cur.parent);
            if(cur.parent!=null&&(parent==null||!parent.folder||parent.depth!=cur.depth-1))throw new SecurityException("Unknown parent");
            Uri parentUri=parent==null?base:parent.uri;
            if(cur.uri.equals(parentUri)||!DocumentsContract.isChildDocument(c.getContentResolver(),parentUri,cur.uri))throw new SecurityException("Outside granted folder");
            if(parent==null)break;cur=parent;
        }return n;
    }
    private static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static Intent picker(){return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION).putExtra(Intent.EXTRA_LOCAL_ONLY,true);}
    static boolean allowedTree(Uri u){return u!=null&&MediaBrowseProtocol.localTree(u.getScheme(),u.getAuthority(),DocumentsContract.isTreeUri(u));}
    private static boolean readGranted(Context c,Uri root){for(UriPermission p:c.getContentResolver().getPersistedUriPermissions())if(root.equals(p.getUri())&&p.isReadPermission())return true;return false;}
    private static Scope decode(JSONObject j)throws Exception{
        Set<String> ops=new HashSet<>();JSONArray a=j.getJSONArray("ops");for(int i=0;i<a.length();i++)ops.add(a.getString(i));
        MediaBrowseProtocol.Grant g=new MediaBrowseProtocol.Grant(j.getString("scope"),j.getString("from"),j.getString("to"),j.getString("label"),j.getLong("issued_ms"),j.getLong("expires_ms"),ops);
        byte[] secret=RelayCrypto.unb64(j.getString("secret"));Uri tree=Uri.parse(j.getString("tree"));if(secret.length!=32||!allowedTree(tree))throw new SecurityException("Invalid local scope");return new Scope(g,tree,secret);
    }
    static Scope load(Context c)throws Exception{
        if(revoking)return null;String sealed=pref(c).getString("scope",null);if(sealed==null)return null;
        Scope s=decode(new JSONObject(Store.get(c).open(sealed)));if(s.grant.expires<=System.currentTimeMillis()||!readGranted(c,s.tree))return null;
        RelayRegistry r=RelayLocal.registry(c);RelayCrypto.Identity i=RelayLocal.identity(c);
        if(r==null||i==null||!s.grant.from.equals(i.peer.id))return null;RelayRegistry.Device self=r.own(i),d=r.devices.get(s.grant.to);
        if(!self.send||!self.receive||d==null||d.revoked||!d.send||!d.receive||!"desktop".equals(d.kind))return null;
        return revoking?null:s;
    }
    /** User confirmation must precede invocation; only read grant is retained. One scope at a time. */
    static synchronized Scope create(Context c,Intent approved,String desktop,boolean thumbnail,boolean range)throws Exception{return create(c,approved,desktop,thumbnail,range,false);}
    static synchronized Scope create(Context c,Intent approved,String desktop,boolean thumbnail,boolean range,boolean navigate)throws Exception{
        if(revoking)throw new SecurityException("Revocation in progress");
        if(approved==null||(approved.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0||!allowedTree(approved.getData()))throw new SecurityException("Choose a local read-only folder");
        if(pref(c).contains("scope"))throw new SecurityException("Revoke the previous scope first");
        RelayRegistry r=RelayLocal.registry(c);RelayCrypto.Identity i=RelayLocal.identity(c);if(r==null||i==null)throw new SecurityException("Pair owner device first");
        RelayRegistry.Device self=r.own(i),d=r.devices.get(desktop);if(!self.send||!self.receive||d==null||d.revoked||!d.send||!d.receive||!"desktop".equals(d.kind)||d.peer.id.equals(i.peer.id))throw new SecurityException("Approved desktop required");
        Uri tree=approved.getData();c.getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(!readGranted(c,tree))throw new SecurityException("Read grant unavailable");
        long now=System.currentTimeMillis();Set<String> ops=new TreeSet<>();ops.add("list");if(thumbnail)ops.add("thumbnail");if(range)ops.add("range");if(navigate)ops.add("navigate");
        MediaBrowseProtocol.Grant g=new MediaBrowseProtocol.Grant(RelayCrypto.newId(),i.peer.id,desktop,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,ops);
        byte[] secret=RelayCrypto.random(32);JSONObject j=new JSONObject().put("scope",g.id).put("from",g.from).put("to",g.to).put("label",g.label).put("issued_ms",g.issued).put("expires_ms",g.expires).put("ops",new JSONArray(ops)).put("tree",tree.toString()).put("secret",RelayCrypto.b64(secret));
        try{if(!pref(c).edit().putString("scope",Store.get(c).seal(j.toString())).remove("requests").commit())throw new IOException("Could not save local grant");return new Scope(g,tree,secret);}
        catch(Exception e){try{c.getContentResolver().releasePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}throw e;}
    }
    static boolean hasStored(Context c){return pref(c).contains("scope");}
    static void revoke(Context c)throws Exception{
        revoking=true; // Fail closed before waiting for a provider query already in progress.
        synchronized(MediaBrowseStore.class){
        String saved=pref(c).getString("scope",null);Uri tree=null;if(saved!=null)try{tree=decode(new JSONObject(Store.get(c).open(saved))).tree;}catch(Exception ignored){}
        if(!pref(c).edit().remove("scope").remove("requests").commit())throw new IOException("Could not revoke");reset();
        if(tree!=null)try{c.getContentResolver().releasePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
        revoking=false;
        }
    }
    static Scope current(Context c,Scope expected)throws Exception{
        Scope s=load(c);if(s==null||!s.grant.id.equals(expected.grant.id)||!s.grant.to.equals(expected.grant.to))throw new SecurityException("Media grant expired or revoked");return s;
    }
    /** Durable idempotency: record before reading private content. A failed request requires new ID; never re-read on replay. */
    static synchronized boolean claim(Context c,Scope scope,JSONObject request)throws Exception{
        current(c,scope);String sealed=pref(c).getString("requests",null);
        JSONObject rows=sealed==null?new JSONObject():new JSONObject(Store.get(c).open(sealed));if(!MediaBrowseProtocol.claim(rows,request))return false;
        if(!pref(c).edit().putString("requests",Store.get(c).seal(rows.toString())).commit())throw new IOException("Could not record request");return true;
    }
    private static final String[] PROJECTION={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED};
    private static MediaBrowseProtocol.Entry row(Cursor cur,Scope s,Uri u)throws Exception{
        String mime=cur.getString(2);boolean nav=s.grant.ops.contains("navigate"),folder=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
        if(folder?!nav:mime==null||!mime.matches("(image|video)/[A-Za-z0-9.+_-]+"))return null;
        Long bytes=cur.isNull(3)||cur.getLong(3)<0?null:cur.getLong(3),modified=cur.isNull(4)||cur.getLong(4)<=0?null:cur.getLong(4);
        return new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(s.secret,u.toString()),RelayFileQueue.name(cur.getString(1)),folder?"inode/directory":mime,folder?null:bytes,modified,!folder&&s.grant.ops.contains("thumbnail"),nav?(folder?"folder":"media"):null);
    }
    static synchronized Snapshot snapshot(Context c,Scope scope,boolean refresh)throws Exception{return snapshot(c,scope,null,refresh);}
    static synchronized Snapshot snapshot(Context c,Scope scope,String folder,boolean refresh)throws Exception{
        current(c,scope);activate(scope);boolean navigate=scope.grant.ops.contains("navigate");
        if(folder!=null&&!navigate)throw new SecurityException("Folder navigation not granted");
        Node parent=folder==null?null:checked(c,scope,folder,true);int depth=parent==null?0:parent.depth;
        if(depth>=MAX_DEPTH)throw new SecurityException("Maximum folder depth");
        Uri dir=parent==null?root(scope):parent.uri;
        if(parent!=null){MediaBrowseProtocol.Entry row=actual(c,scope,dir);if(!"folder".equals(row.kind)||!folder.equals(row.id))throw new SecurityException("Folder unavailable");}
        long now=System.currentTimeMillis();String k=cacheKey(folder);Snapshot cached=caches.get(k);
        if(!refresh&&cached!=null&&now-cached.at>=0&&now-cached.at<CACHE_MS)return cached;
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(scope.tree,DocumentsContract.getDocumentId(dir));
        List<MediaBrowseProtocol.Entry> entries=new ArrayList<>();Map<String,Uri> handles=new HashMap<>();Map<String,Node> newNodes=new HashMap<>();
        try(Cursor cur=c.getContentResolver().query(children,PROJECTION,(android.os.Bundle)null,null)){
            if(cur==null)throw new IOException("Folder unavailable");int n=0;while(cur.moveToNext()){
                if(++n>MediaBrowseProtocol.MAX_SCAN_ROWS)throw new IOException("Choose a smaller folder");
                String local=cur.getString(0);if(local==null)continue;Uri u=DocumentsContract.buildDocumentUriUsingTree(scope.tree,local);
                if(u.equals(dir)||u.equals(root(scope)))throw new SecurityException("Folder cycle");
                MediaBrowseProtocol.Entry e=row(cur,scope,u);if(e==null)continue;
                if(entries.size()>=MediaBrowseProtocol.MAX_ITEMS)throw new IOException("Choose a smaller folder");
                Node next=new Node(u,folder,"folder".equals(e.kind),depth+1),old=discovered.get(e.id);
                if(old!=null&&(!Objects.equals(old.parent,folder)||!old.uri.equals(u)||old.folder!=next.folder))throw new SecurityException("Folder alias or moved handle; reopen sharing");
                if(newNodes.put(e.id,next)!=null)throw new SecurityException("Duplicate handle");
                entries.add(e);handles.put(e.id,u);
            }
        }
        int additional=0;for(String id:newNodes.keySet())if(!discovered.containsKey(id))additional++;
        if(discovered.size()+additional>MAX_HANDLES)throw new IOException("Scope handle limit; reopen sharing");
        current(c,scope);if(folder!=null)checked(c,scope,folder,true);
        // Catalog construction validates duplicates before installing new graph nodes.
        Snapshot next=new Snapshot(scope.grant.id,now,new MediaBrowseProtocol.Catalog(entries,scope.secret,navigate,folder),handles);
        discovered.putAll(newNodes);caches.put(k,next);
        while(caches.size()>MAX_CACHED_FOLDERS){Iterator<String> it=caches.keySet().iterator();it.next();it.remove();}
        return next;
    }
    static synchronized Snapshot snapshotForItem(Context c,Scope scope,String id)throws Exception{
        current(c,scope);activate(scope);
        if(!scope.grant.ops.contains("navigate"))return snapshot(c,scope,null,false);
        Node n=checked(c,scope,id,false);return snapshot(c,scope,n.parent,false);
    }
    private static MediaBrowseProtocol.Entry actual(Context c,Scope s,Uri u)throws Exception{
        current(c,s);try(Cursor cur=c.getContentResolver().query(u,PROJECTION,(android.os.Bundle)null,null)){if(cur==null||!cur.moveToFirst())throw new FileNotFoundException("Media unavailable");MediaBrowseProtocol.Entry e=row(cur,s,u);if(e==null)throw new FileNotFoundException("Not scoped media");return e;}
    }
    private static Uri selected(Context c,Scope s,Snapshot ss,String id,String rev)throws Exception{
        ss.catalog.item(id,rev);Uri u=ss.handles.get(id);if(u==null)throw new FileNotFoundException("Unknown media");synchronized(MediaBrowseStore.class){current(c,s);activate(s);Node n=checked(c,s,id,false);if(!n.uri.equals(u))throw new SecurityException("Stale handle");}if(!actual(c,s,u).revision.equals(rev))throw new SecurityException("Media revision changed");return u;
    }
    static JSONObject thumbnail(Context c,Scope s,Snapshot ss,String id,String rev)throws Exception{
        if(!s.grant.ops.contains("thumbnail"))throw new SecurityException("Thumbnail disabled");Uri u=selected(c,s,ss,id,rev);
        Bitmap b=c.getContentResolver().loadThumbnail(u,new Size(256,256),null);if(b==null)throw new IOException("Thumbnail unavailable");
        Bitmap scaled=b;
        try{if(b.getByteCount()>4*1024*1024)throw new IOException("Oversized provider thumbnail");if(b.getWidth()>256||b.getHeight()>256){double ratio=Math.min(256d/b.getWidth(),256d/b.getHeight());scaled=Bitmap.createScaledBitmap(b,Math.max(1,(int)(b.getWidth()*ratio)),Math.max(1,(int)(b.getHeight()*ratio)),true);}
            ByteArrayOutputStream out=new ByteArrayOutputStream();scaled.compress(Bitmap.CompressFormat.JPEG,75,out);if(out.size()>MediaBrowseProtocol.MAX_THUMB){out.reset();scaled.compress(Bitmap.CompressFormat.JPEG,45,out);}
            byte[] data=out.toByteArray();if(data.length==0||data.length>MediaBrowseProtocol.MAX_THUMB)throw new IOException("Thumbnail limit");
            if(!actual(c,s,u).revision.equals(rev))throw new SecurityException("Media revision changed");return new JSONObject().put("item_id",id).put("revision",rev).put("mime","image/jpeg").put("payload_b64",RelayCrypto.b64(data)).put("sha256",RelayCrypto.hash(data));
        }finally{if(scaled!=b)scaled.recycle();b.recycle();}
    }
    static JSONObject range(Context c,Scope s,Snapshot ss,String id,String rev,long offset,int length)throws Exception{
        if(!s.grant.ops.contains("range"))throw new SecurityException("File ranges disabled");MediaBrowseProtocol.Entry e=ss.catalog.item(id,rev);MediaBrowseProtocol.rangeBounds(e,offset,length);Uri u=selected(c,s,ss,id,rev);byte[] data=new byte[length];
        ParcelFileDescriptor fd=c.getContentResolver().openFileDescriptor(u,"r");if(fd==null)throw new IOException("Read unavailable");
        try(ParcelFileDescriptor.AutoCloseInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)){FileChannel ch=in.getChannel();if(ch.size()!=e.bytes)throw new IOException("Nonseekable or changed file");ch.position(offset);ByteBuffer dest=ByteBuffer.wrap(data);while(dest.hasRemaining()){int n=ch.read(dest);if(n<=0)throw new IOException("Incomplete range");}}
        if(!actual(c,s,u).revision.equals(rev))throw new SecurityException("Media revision changed");
        return new JSONObject().put("item_id",id).put("revision",rev).put("offset",offset).put("length",length).put("total",e.bytes).put("payload_b64",RelayCrypto.b64(data)).put("sha256",RelayCrypto.hash(data));
    }
    static void allowQueued(Context c,RelayFileQueue.Transfer t)throws Exception{
        JSONObject marker=t.mediaPurpose();if(marker==null)return;Scope scope=load(c);
        if(!MediaBrowseProtocol.queuedAllowed(scope==null?null:scope.grant,marker.getString("scope"),t.to(),marker.getLong("expires_ms"),System.currentTimeMillis()))throw new SecurityException("Queued media grant revoked or expired");
    }
}
