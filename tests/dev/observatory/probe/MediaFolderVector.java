package dev.observatory.probe;
import org.json.*;
import java.nio.file.*;
import java.util.*;
/** Explicit synthetic folder catalog signed with public fixture identities. */
final class MediaFolderVector {
 static JSONObject request(String scope,String from,String to,String op,JSONObject args,long now)throws Exception{
   return MediaBrowseProtocol.base("request",RelayCrypto.newId(),scope,from,to,now,now+200000).put("op",op).put("args",args);
 }
 public static void main(String[] args)throws Exception{
   JSONObject f=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8));
   String owner=f.getJSONObject("registry").getJSONObject("registry").getString("owner_id");
   RelayCrypto.Identity phone=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
   long now=1798524000000L;String scope=RelayCrypto.newId();byte[] secret=new byte[32];Arrays.fill(secret,(byte)22);
   MediaBrowseProtocol.Grant g=new MediaBrowseProtocol.Grant(scope,phone.peer.id,pc.peer.id,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","thumbnail","range","navigate")));
   MediaBrowseProtocol.Entry folder=new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,"synthetic-folder"),"00 Nested","inode/directory",null,now,false,"folder");
   List<MediaBrowseProtocol.Entry> rows=new ArrayList<>();rows.add(folder);
   for(int n=0;n<50;n++)rows.add(new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,"fixture-"+n),String.format(Locale.ROOT,"fixture-%02d.jpg",n),"image/jpeg",4096L,now,true,"media"));
   MediaBrowseProtocol.Catalog root=new MediaBrowseProtocol.Catalog(rows,secret,true,null);
   MediaBrowseProtocol.Entry file=new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,"nested-media"),"nested.jpg","image/jpeg",4096L,now,true,"media");
   MediaBrowseProtocol.Catalog nested=new MediaBrowseProtocol.Catalog(Collections.singletonList(file),secret,true,folder.id);
   JSONObject rootReq=request(scope,pc.peer.id,phone.peer.id,"list",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50).put("folder_id",JSONObject.NULL),now);
   JSONObject nestReq=request(scope,pc.peer.id,phone.peer.id,"list",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50).put("folder_id",folder.id),now);
   JSONObject rootPage=root.page(null,50),nestPage=nested.page(null,50);
   JSONObject rangeReq=request(scope,pc.peer.id,phone.peer.id,"range",new JSONObject().put("item_id",file.id).put("revision",file.revision).put("offset",0).put("length",4096),now);
   byte[] bytes=new byte[4096];new Random(18).nextBytes(bytes);
   JSONObject data=new JSONObject().put("item_id",file.id).put("revision",file.revision).put("offset",0).put("length",4096).put("total",4096).put("payload_b64",RelayCrypto.b64(bytes)).put("sha256",RelayCrypto.hash(bytes));
   JSONObject revoke=MediaBrowseProtocol.base("revoke",RelayCrypto.newId(),scope,phone.peer.id,pc.peer.id,now+3000,now+200000);
   JSONObject out=new JSONObject().put("warning","SYNTHETIC FOLDER TEST VECTOR ONLY").put("now_ms",now+4000).put("mime",MediaBrowseProtocol.MIME).put("phone_id",phone.peer.id).put("desktop_id",pc.peer.id).put("phone_sign_spki",RelayCrypto.b64(phone.peer.signing.getEncoded())).put("desktop_sign_spki",RelayCrypto.b64(pc.peer.signing.getEncoded())).put("grant",MediaBrowseProtocol.sign(g.document(),phone)).put("folder_id",folder.id)
    .put("root_request",MediaBrowseProtocol.sign(rootReq,pc)).put("root_response",MediaBrowseProtocol.sign(MediaBrowseProtocol.response(rootReq,g,"ok",rootPage,now+1000),phone))
    .put("nested_request",MediaBrowseProtocol.sign(nestReq,pc)).put("nested_response",MediaBrowseProtocol.sign(MediaBrowseProtocol.response(nestReq,g,"ok",nestPage,now+1000),phone))
    .put("range_request",MediaBrowseProtocol.sign(rangeReq,pc)).put("range_response",MediaBrowseProtocol.sign(MediaBrowseProtocol.response(rangeReq,g,"ok",data,now+2000),phone)).put("revoke",MediaBrowseProtocol.sign(revoke,phone)).put("expected_range_sha256",RelayCrypto.hash(bytes));
   Files.write(Paths.get(args[0]),RelayCrypto.bytes(RelayCrypto.canonical(out)));
 }
}
