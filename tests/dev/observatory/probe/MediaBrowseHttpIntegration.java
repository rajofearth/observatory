package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Actual isolated Node relay, synthetic Android/desktop media control request and receiver copy. */
public final class MediaBrowseHttpIntegration {
    static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
    static RelayFileQueue.Transfer send(File root,RelayHttp http,JSONObject d,RelayCrypto.Identity from,RelayCrypto.Identity to,String scope,boolean media)throws Exception{
        JSONObject wire=MediaBrowseProtocol.sign(d,from);byte[] data=RelayCrypto.bytes(RelayCrypto.canonical(wire));
        RelayFileQueue.Transfer t=media?RelayFileQueue.stageMedia(root,new ByteArrayInputStream(data),MediaBrowseProtocol.name(d),from,to.peer,scope,d.getLong("expires_ms")):RelayFileQueue.stage(root,new ByteArrayInputStream(data),MediaBrowseProtocol.name(d),MediaBrowseProtocol.MIME,"file",from,to.peer,null);
        require(!http.sendOrPoll(t,null),"Wait for receipt");return t;
    }
    static JSONObject receive(File root,File receipts,RelayHttp http,RelayRegistry registry,RelayCrypto.Identity local,RelayCrypto.Identity remote,String transferId)throws Exception{
        RelayIncoming.Item item=null;for(RelayIncoming.Item i:http.inbox())if(i.id().equals(transferId))item=i;if(item==null)throw new AssertionError("Missing incoming message");
        require(MediaBrowseProtocol.MIME.equals(httpMeta(item,local).mime),"Dedicated control MIME");
        RelayHttpIntegration.LocalDestination dest=new RelayHttpIntegration.LocalDestination(root);
        RelayIncoming.receive(item,local,registry,receipts,dest,http::read,http::acknowledge,null);
        JSONObject signed=new JSONObject(new String(Files.readAllBytes(dest.file.toPath()),java.nio.charset.StandardCharsets.UTF_8));JSONObject doc=MediaBrowseProtocol.verify(signed,remote.peer,local,System.currentTimeMillis());
        require(doc.getString("from").equals(remote.peer.id),"Actual signed control");return doc;
    }
    static RelayIncoming.Meta httpMeta(RelayIncoming.Item i,RelayCrypto.Identity local)throws Exception{return RelayIncoming.metadata(i,local);}
    public static void main(String[] args)throws Exception{
        JSONObject f=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8));JSONObject signed=f.getJSONObject("registry");
        String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
        RelayCrypto.Identity phone=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        int port=Integer.parseInt(args[0]);RelayHttp mobile=RelayHttp.loopbackForTests(port,phone,registry,()->{}),desktop=RelayHttp.loopbackForTests(port,pc,registry,()->{});
        File root=Files.createTempDirectory("media-http-fixture").toFile(),mo=new File(root,"mobile"),po=new File(root,"desktop"),out=new File(root,"out"),receipts=new File(root,"receipts");require(out.mkdir(),"Synthetic output");
        try{
            long now=System.currentTimeMillis();String scope=RelayCrypto.newId();MediaBrowseProtocol.Grant g=new MediaBrowseProtocol.Grant(scope,phone.peer.id,pc.peer.id,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","thumbnail","range")));
            RelayFileQueue.Transfer grant=send(mo,mobile,g.document(),phone,pc,scope,true);require("grant".equals(receive(out,receipts,desktop,registry,pc,phone,grant.id()).getString("type"))&&mobile.sendOrPoll(grant,null),"Grant delivered to desktop");
            byte[] secret=RelayCrypto.random(32);List<MediaBrowseProtocol.Entry> entries=new ArrayList<>();for(int n=0;n<51;n++)entries.add(new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,"synthetic-"+n),String.format(Locale.ROOT,"fixture-%02d.jpg",n),"image/jpeg",4096L,now,true));
            MediaBrowseProtocol.Catalog cat=new MediaBrowseProtocol.Catalog(entries,secret);
            JSONObject request=MediaBrowseProtocol.base("request",RelayCrypto.newId(),scope,pc.peer.id,phone.peer.id,now,now+MediaBrowseProtocol.REQUEST_MS).put("op","list").put("args",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50));
            RelayFileQueue.Transfer req=send(po,desktop,request,pc,phone,scope,false);JSONObject verified=receive(out,receipts,mobile,registry,phone,pc,req.id());require(desktop.sendOrPoll(req,null)&&g.permits(verified.getString("from"),verified.getString("scope"),verified.getString("op"),now),"Authorized list request");
            JSONObject claims=new JSONObject();require(MediaBrowseProtocol.claim(claims,verified)&&!MediaBrowseProtocol.claim(claims,verified),"Duplicate prevented");
            JSONObject page=cat.page(null,50);RelayFileQueue.Transfer res=send(mo,mobile,MediaBrowseProtocol.response(verified,g,"ok",page,System.currentTimeMillis()),phone,pc,scope,true);
            JSONObject got=receive(out,receipts,desktop,registry,pc,phone,res.id());require(got.getJSONObject("data").getJSONArray("entries").length()==50&&mobile.sendOrPoll(res,null),"Page 50 received");
            String cursor=got.getJSONObject("data").getString("next_cursor");JSONObject next=cat.page(cursor,50);require(next.getJSONArray("entries").length()==1&&next.isNull("next_cursor"),"Exact remaining page");
            MediaBrowseProtocol.Entry first=cat.entries.get(0);byte[] file=new byte[4096];new Random(18).nextBytes(file);
            JSONObject rangeRequest=MediaBrowseProtocol.base("request",RelayCrypto.newId(),scope,pc.peer.id,phone.peer.id,now,now+MediaBrowseProtocol.REQUEST_MS).put("op","range").put("args",new JSONObject().put("item_id",first.id).put("revision",first.revision).put("offset",0).put("length",4096));
            RelayFileQueue.Transfer rangeReq=send(po,desktop,rangeRequest,pc,phone,scope,false);JSONObject rr=receive(out,receipts,mobile,registry,phone,pc,rangeReq.id());require(desktop.sendOrPoll(rangeReq,null)&&g.permits(rr.getString("from"),scope,"range",now),"Explicit range");
            MediaBrowseProtocol.rangeBounds(first,0,4096);
            JSONObject payload=new JSONObject().put("item_id",first.id).put("revision",first.revision).put("offset",0).put("length",4096).put("total",4096).put("payload_b64",RelayCrypto.b64(file)).put("sha256",RelayCrypto.hash(file));
            RelayFileQueue.Transfer rangeRes=send(mo,mobile,MediaBrowseProtocol.response(rr,g,"ok",payload,System.currentTimeMillis()),phone,pc,scope,true);JSONObject response=receive(out,receipts,desktop,registry,pc,phone,rangeRes.id());require(mobile.sendOrPoll(rangeRes,null),"Range delivery");
            byte[] actual=RelayCrypto.unb64(response.getJSONObject("data").getString("payload_b64"));File copy=new File(root,"synthetic-copy.jpg");Files.write(copy.toPath(),actual,StandardOpenOption.CREATE_NEW);require(Arrays.equals(Files.readAllBytes(copy.toPath()),file),"Byte exact selected copy");
            try{Files.write(copy.toPath(),new byte[]{1},StandardOpenOption.CREATE_NEW);throw new AssertionError("Overwrite");}catch(FileAlreadyExistsException expected){}
            require(Arrays.equals(Files.readAllBytes(copy.toPath()),file),"Existing copy untouched");
            JSONObject blocked=MediaBrowseProtocol.sign(MediaBrowseProtocol.response(rr,g,"ok",payload,System.currentTimeMillis()),phone);
            RelayFileQueue.Transfer queued=RelayFileQueue.stageMedia(mo,new ByteArrayInputStream(RelayCrypto.bytes(RelayCrypto.canonical(blocked))),MediaBrowseProtocol.name(rr),phone,pc.peer,scope,now+60000);
            try{mobile.sendOrPoll(queued,null,()->{if(!MediaBrowseProtocol.queuedAllowed(null,scope,pc.peer.id,now+60000,System.currentTimeMillis()))throw new SecurityException("Revoked");});throw new AssertionError("Revoked upload");}catch(SecurityException expected){}
            require(!queued.committed()&&desktop.inbox().isEmpty()&&new File(queued.dir,"0.bin").isFile(),"Revoked response retained, no upload");
            // Navigation uses the same actual encrypted relay contract, never a new raw-file endpoint.
            String navScope=RelayCrypto.newId();long nn=System.currentTimeMillis();
            MediaBrowseProtocol.Grant nav=new MediaBrowseProtocol.Grant(navScope,phone.peer.id,pc.peer.id,"Shared media folder",nn,nn+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","navigate")));
            RelayFileQueue.Transfer ng=send(mo,mobile,nav.document(),phone,pc,navScope,true);
            require("grant".equals(receive(out,receipts,desktop,registry,pc,phone,ng.id()).getString("type"))&&mobile.sendOrPoll(ng,null),"Navigation grant receipt");
            MediaBrowseProtocol.Entry folder=new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Folder","inode/directory",null,null,false,"folder");
            MediaBrowseProtocol.Entry nestedImage=new MediaBrowseProtocol.Entry(RelayCrypto.newId(),"Nested.jpg","image/jpeg",4096L,nn,false,"media");
            MediaBrowseProtocol.Catalog navRoot=new MediaBrowseProtocol.Catalog(Collections.singletonList(folder),secret,true,null),navChild=new MediaBrowseProtocol.Catalog(Collections.singletonList(nestedImage),secret,true,folder.id);
            for(MediaBrowseProtocol.Catalog view:Arrays.asList(navRoot,navChild)){
                JSONObject lr=MediaBrowseProtocol.base("request",RelayCrypto.newId(),navScope,pc.peer.id,phone.peer.id,nn,nn+MediaBrowseProtocol.REQUEST_MS).put("op","list").put("args",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50).put("folder_id",view.folder==null?JSONObject.NULL:view.folder));
                RelayFileQueue.Transfer lreq=send(po,desktop,lr,pc,phone,navScope,false);
                JSONObject verifiedList=receive(out,receipts,mobile,registry,phone,pc,lreq.id());require(desktop.sendOrPoll(lreq,null),"Folder request receipt");
                RelayFileQueue.Transfer lres=send(mo,mobile,MediaBrowseProtocol.response(verifiedList,nav,"ok",view.page(null,50),System.currentTimeMillis()),phone,pc,navScope,true);
                JSONObject ld=receive(out,receipts,desktop,registry,pc,phone,lres.id()).getJSONObject("data");
                require(mobile.sendOrPoll(lres,null)&&Objects.equals(view.folder,ld.isNull("folder_id")?null:ld.getString("folder_id")),"Bound folder response receipt");
                require(ld.getJSONArray("entries").getJSONObject(0).getString("kind").equals(view.folder==null?"folder":"media"),"Folder kind");
            }
            System.out.println("Actual isolated Node E2EE navigation grant and root/nested signed folder response receipts: PASS");
            System.out.println("Actual Node loopback E2EE media grant, signed request, 50+1 catalog pages, explicit range, exact no-overwrite copy, durable receipts and revoked pending response: PASS");
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
    }
}
