package dev.observatory.probe;
import org.json.*;
import java.nio.file.*;
import java.util.*;

/** Generate interoperable synthetic Java-signed vector; no real keys or content. */
final class MediaBrowseVector {
    public static void main(String[] args)throws Exception{
        JSONObject f=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8));JSONObject r=f.getJSONObject("registry").getJSONObject("registry");String owner=r.getString("owner_id");
        RelayCrypto.Identity phone=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),pc=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        long now=1798524000000L;String scope="fd2b355a-586a-47f5-a2fd-271dc3004269";MediaBrowseProtocol.Grant g=new MediaBrowseProtocol.Grant(scope,phone.peer.id,pc.peer.id,"Shared media folder",now,now+MediaBrowseProtocol.GRANT_MS,new HashSet<>(Arrays.asList("list","thumbnail","range")));
        byte[] secret=new byte[32];Arrays.fill(secret,(byte)19);List<MediaBrowseProtocol.Entry> rows=new ArrayList<>();for(int n=0;n<51;n++)rows.add(new MediaBrowseProtocol.Entry(MediaBrowseProtocol.opaqueId(secret,"fixture-"+n),String.format(Locale.ROOT,"fixture-%02d.jpg",n),"image/jpeg",4096L,now,true));
        MediaBrowseProtocol.Catalog cat=new MediaBrowseProtocol.Catalog(rows,secret);
        JSONObject list=MediaBrowseProtocol.base("request","03eba49b-d465-450d-a47a-dd179d94612d",scope,pc.peer.id,phone.peer.id,now,now+200000).put("op","list").put("args",new JSONObject().put("cursor",JSONObject.NULL).put("limit",50));
        MediaBrowseProtocol.Entry e=cat.entries.get(0);JSONObject range=MediaBrowseProtocol.base("request","ef693569-d229-4a3f-acee-564fcf631c39",scope,pc.peer.id,phone.peer.id,now,now+200000).put("op","range").put("args",new JSONObject().put("item_id",e.id).put("revision",e.revision).put("offset",0).put("length",4096));
        byte[] b=new byte[4096];new Random(18).nextBytes(b);JSONObject data=new JSONObject().put("item_id",e.id).put("revision",e.revision).put("offset",0).put("length",4096).put("total",4096).put("payload_b64",RelayCrypto.b64(b)).put("sha256",RelayCrypto.hash(b));
        JSONObject revoke=MediaBrowseProtocol.base("revoke","153e98a2-e2ff-4d36-8ef9-aa38ddc87233",scope,phone.peer.id,pc.peer.id,now+3000,now+200000);
        JSONObject out=new JSONObject().put("warning","SYNTHETIC TEST VECTOR ONLY").put("now_ms",now+4000).put("mime",MediaBrowseProtocol.MIME).put("phone_id",phone.peer.id).put("desktop_id",pc.peer.id).put("phone_sign_spki",RelayCrypto.b64(phone.peer.signing.getEncoded())).put("desktop_sign_spki",RelayCrypto.b64(pc.peer.signing.getEncoded())).put("grant",MediaBrowseProtocol.sign(g.document(),phone))
          .put("list_request",MediaBrowseProtocol.sign(list,pc)).put("list_response",MediaBrowseProtocol.sign(MediaBrowseProtocol.response(list,g,"ok",cat.page(null,50),now+1000),phone))
          .put("range_request",MediaBrowseProtocol.sign(range,pc)).put("range_response",MediaBrowseProtocol.sign(MediaBrowseProtocol.response(range,g,"ok",data,now+2000),phone))
          .put("revoke",MediaBrowseProtocol.sign(revoke,phone)).put("expected_range_sha256",RelayCrypto.hash(b));
        Files.write(Paths.get(args[0]),RelayCrypto.bytes(RelayCrypto.canonical(out)));
    }
}
