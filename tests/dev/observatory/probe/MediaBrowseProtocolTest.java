package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class MediaBrowseProtocolTest {
    static int checks=0;
    static void require(boolean ok,String what){checks++;if(!ok)throw new AssertionError(what);}
    interface Step{void run()throws Exception;}
    static void reject(Step s)throws Exception{try{s.run();throw new AssertionError("Accepted invalid media input");}catch(SecurityException|IOException expected){checks++;}}
    public static void main(String[] args)throws Exception{
        long now=System.currentTimeMillis();String owner=RelayCrypto.newId();RelayCrypto.Identity phone=RelayCrypto.identity(owner,"Synthetic phone"),desktop=RelayCrypto.identity(owner,"Synthetic desktop"),other=RelayCrypto.identity(owner,"Unapproved desktop");
        String scope=RelayCrypto.newId();MediaBrowseProtocol.Grant grant=new MediaBrowseProtocol.Grant(scope,phone.peer.id,desktop.peer.id,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","thumbnail","range")));
        JSONObject signed=MediaBrowseProtocol.sign(grant.document(),phone);
        require("grant".equals(MediaBrowseProtocol.verify(signed,phone.peer,desktop,now).getString("type")),"Signed grant");
        reject(()->MediaBrowseProtocol.verify(signed,phone.peer,other,now));reject(()->MediaBrowseProtocol.verify(signed,phone.peer,desktop,grant.expires));
        require(grant.permits(desktop.peer.id,scope,"list",now)&&!grant.permits(other.peer.id,scope,"list",now)&&!grant.permits(desktop.peer.id,scope,"delete",now),"Exact scope and peer");
        require(MediaBrowseProtocol.localTree("content","com.android.externalstorage.documents",true)&&!MediaBrowseProtocol.localTree("file","com.android.externalstorage.documents",true)&&!MediaBrowseProtocol.localTree("content","cloud.example",true)&&!MediaBrowseProtocol.localTree("content","com.android.externalstorage.documents",false),"Only local SAF tree");
        require(MediaBrowseProtocol.queuedAllowed(grant,scope,desktop.peer.id,now+60000,now)&&!MediaBrowseProtocol.queuedAllowed(null,scope,desktop.peer.id,now+60000,now)&&!MediaBrowseProtocol.queuedAllowed(grant,scope,desktop.peer.id,now,now),"Revocation and expiry block queued media");
        JSONObject request=MediaBrowseProtocol.base("request",RelayCrypto.newId(),scope,desktop.peer.id,phone.peer.id,now,now+MediaBrowseProtocol.REQUEST_MS).put("op","list").put("args",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50));JSONObject envelope=MediaBrowseProtocol.sign(request,desktop);
        require(MediaBrowseProtocol.verify(envelope,desktop.peer,phone,now).getString("id").equals(request.getString("id")),"Signed request");
        reject(()->MediaBrowseProtocol.verify(envelope,desktop.peer,phone,now+MediaBrowseProtocol.REQUEST_MS+1));
        JSONObject claims=new JSONObject();require(MediaBrowseProtocol.claim(claims,request)&&!MediaBrowseProtocol.claim(claims,request),"Replay claim");JSONObject conflict=new JSONObject(request.toString());conflict.getJSONObject("args").put("limit",49);reject(()->MediaBrowseProtocol.claim(claims,conflict));
        JSONObject wrongType=new JSONObject(request.toString());wrongType.getJSONObject("args").put("limit","50");reject(()->MediaBrowseProtocol.verify(MediaBrowseProtocol.sign(wrongType,desktop),desktop.peer,phone,now));
        JSONObject changed=new JSONObject(envelope.toString());changed.getJSONObject("doc").getJSONObject("args").put("limit",51);reject(()->MediaBrowseProtocol.verify(changed,desktop.peer,phone,now));
        JSONObject invalid=new JSONObject(request.toString());invalid.getJSONObject("args").put("path","/sdcard/DCIM");reject(()->MediaBrowseProtocol.verify(MediaBrowseProtocol.sign(invalid,desktop),desktop.peer,phone,now));
        reject(()->MediaBrowseProtocol.requestArgs("range",new JSONObject().put("item_id","/sdcard/DCIM").put("revision","00").put("offset",0).put("length",1)));
        byte[] secret=RelayCrypto.random(32);String raw="content://com.android.externalstorage.documents/tree/primary%3Aprivate/document/primary%3Aprivate%2Ffixture.jpg";
        String id=MediaBrowseProtocol.opaqueId(secret,raw);require(RelayCrypto.uuid(id)&&id.equals(MediaBrowseProtocol.opaqueId(secret,raw))&&!id.equals(MediaBrowseProtocol.opaqueId(RelayCrypto.random(32),raw)),"Opaque scope-specific ID");
        List<MediaBrowseProtocol.Entry> entries=new ArrayList<>();for(int i=999;i>=0;i--)entries.add(new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,raw+i),String.format(Locale.ROOT,"Fixture-%04d.jpg",i),"image/jpeg",10000L+i,now-1000,true));
        long start=System.nanoTime();MediaBrowseProtocol.Catalog cat=new MediaBrowseProtocol.Catalog(entries,secret);long built=System.nanoTime()-start;Set<String> ids=new HashSet<>();String cursor=null;int pages=0;long pageTime=System.nanoTime();
        do{JSONObject page=cat.page(cursor,50);require(!page.toString().contains("content://")&&!page.toString().contains("/sdcard"),"No local paths");JSONArray a=page.getJSONArray("entries");require(a.length()<=50,"Bounded page");for(int i=0;i<a.length();i++)require(ids.add(a.getJSONObject(i).getString("id")),"No duplicated handle");cursor=page.isNull("next_cursor")?null:page.getString("next_cursor");pages++;}while(cursor!=null);
        long pageNs=System.nanoTime()-pageTime;require(ids.size()==1000&&pages==20,"Exact pagination");String firstCursor=cat.page(null,50).getString("next_cursor");
        reject(()->cat.page(firstCursor.substring(0,firstCursor.length()-1)+"x",50));reject(()->cat.page(null,51));List<MediaBrowseProtocol.Entry> changedRows=new ArrayList<>(entries);changedRows.remove(0);MediaBrowseProtocol.Catalog newCat=new MediaBrowseProtocol.Catalog(changedRows,secret);reject(()->newCat.page(firstCursor,50));
        List<MediaBrowseProtocol.Entry> overflow=new ArrayList<>(entries);overflow.add(entries.get(0));reject(()->new MediaBrowseProtocol.Catalog(overflow,secret));
        MediaBrowseProtocol.Entry row=cat.entries.get(0);require(cat.item(row.id,row.revision)==row,"Revision-bound handle");reject(()->cat.item(row.id,String.join("",Collections.nCopies(64,"0"))));reject(()->cat.item(RelayCrypto.newId(),row.revision));
        MediaBrowseProtocol.rangeBounds(row,0,1);MediaBrowseProtocol.rangeBounds(row,row.bytes-1,1);reject(()->MediaBrowseProtocol.rangeBounds(row,row.bytes,1));reject(()->MediaBrowseProtocol.rangeBounds(row,0,MediaBrowseProtocol.MAX_RANGE+1L));
        MediaBrowseProtocol.Entry unknown=new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Unknown.jpg","image/jpeg",null,null,false);reject(()->MediaBrowseProtocol.rangeBounds(unknown,0,1));
        JSONObject reply=MediaBrowseProtocol.response(request,grant,"ok",cat.page(null,50),now);JSONObject replySigned=MediaBrowseProtocol.sign(reply,phone);
        require(MediaBrowseProtocol.verify(replySigned,phone.peer,desktop,now).getString("id").equals(request.getString("id")),"Correlation");
        MediaBrowseProtocol.Grant nav=new MediaBrowseProtocol.Grant(scope,phone.peer.id,desktop.peer.id,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","thumbnail","range","navigate")));
        MediaBrowseProtocol.Entry directory=new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Folder","inode/directory",null,now,false,"folder");
        MediaBrowseProtocol.Entry image=new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Photo.jpg","image/jpeg",4096L,now,true,"media");
        MediaBrowseProtocol.Catalog root=new MediaBrowseProtocol.Catalog(Arrays.asList(directory,image),secret,true,null);
        MediaBrowseProtocol.Catalog child=new MediaBrowseProtocol.Catalog(Collections.singletonList(image),secret,true,directory.id);
        require(root.page(null,50).has("folder_id")&&root.page(null,50).isNull("folder_id"),"Root folder explicitly null");
        require(child.page(null,50).getString("folder_id").equals(directory.id),"Nested response bound to folder");
        require(!cat.page(null,50).has("folder_id")&&!cat.page(null,50).getJSONArray("entries").getJSONObject(0).has("kind"),"Legacy flat shape unchanged");
        reject(()->child.page(root.page(null,1).getString("next_cursor"),50));reject(()->root.item(directory.id,directory.revision));
        reject(()->new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Folder","inode/directory",1L,now,false,"folder"));
        reject(()->new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Folder","inode/directory",null,now,true,"folder"));
        JSONObject nreq=new JSONObject(request.toString());nreq.getJSONObject("args").put("folder_id",directory.id);
        require(MediaBrowseProtocol.verify(MediaBrowseProtocol.sign(nreq,desktop),desktop.peer,phone,now).getJSONObject("args").getString("folder_id").equals(directory.id),"Signed folder handle");
        reject(()->MediaBrowseProtocol.response(nreq,grant,"ok",cat.page(null,50),now));
        reject(()->MediaBrowseProtocol.response(nreq,nav,"ok",root.page(null,50),now));
        require(MediaBrowseProtocol.verify(MediaBrowseProtocol.sign(MediaBrowseProtocol.response(nreq,nav,"ok",child.page(null,50),now),phone),phone.peer,desktop,now).getJSONObject("data").getString("folder_id").equals(directory.id),"Signed child response");
        JSONObject pathReq=new JSONObject(request.toString());pathReq.getJSONObject("args").put("folder_id","../private");reject(()->MediaBrowseProtocol.verify(MediaBrowseProtocol.sign(pathReq,desktop),desktop.peer,phone,now));
        File temp=Files.createTempDirectory("media-protocol-synthetic").toFile();
        try{byte[] data=RelayCrypto.bytes(RelayCrypto.canonical(replySigned));RelayFileQueue.Transfer t=RelayFileQueue.stageMedia(temp,new ByteArrayInputStream(data),MediaBrowseProtocol.name(reply),phone,desktop.peer,scope,now+60000);
            require(t.mediaPurpose().getString("scope").equals(scope)&&!RelayCrypto.canonical(t.manifest).contains("Fixture-"),"Atomic media purpose and no plaintext names");
            File output=new File(temp,"synthetic-control.json");RelayFileQueue.receiveSynthetic(t,phone.peer,desktop,output);JSONObject received=new JSONObject(new String(Files.readAllBytes(output.toPath()),java.nio.charset.StandardCharsets.UTF_8));require(MediaBrowseProtocol.verify(received,phone.peer,desktop,now).getString("id").equals(request.getString("id")),"Actual E2EE control transfer");
            reject(()->RelayFileQueue.stageMedia(temp,new ByteArrayInputStream(data),MediaBrowseProtocol.name(reply),phone,desktop.peer,scope,now-1));
        }finally{Files.walk(temp.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
        System.out.printf(Locale.ROOT,"%d scoped media checks passed; 1000-entry catalogue host %.1f ms, %d cached pages %.1f ms; no handset claim%n",checks,built/1e6,pages,pageNs/1e6);
    }
}
