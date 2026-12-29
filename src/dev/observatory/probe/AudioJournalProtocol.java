package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.time.*;
import java.util.*;

/** Bounded signed private journal segment, encrypted by the existing audio relay kind. */
final class AudioJournalProtocol {
    static final String MIME="application/vnd.observatory.journal-v1",DOMAIN="OBS1-AUDIO-JOURNAL";
    static final int MAX_AUDIO=1024*1024,MAX_HEADER=4096,MAX_FRAME=MAX_AUDIO+MAX_HEADER+8;
    static boolean id(String s){return s!=null&&s.matches("[0-9]{13}-[0-9a-f]{32}");}
    static String filename(String clip)throws IOException{if(!id(clip))throw new IOException("Invalid clip ID");return "obs-journal-"+clip+".ojr";}
    static String day(long ms,String timezone)throws Exception{return Instant.ofEpochMilli(ms).atZone(ZoneId.of(timezone)).toLocalDate().toString();}
    static JSONObject doc(RelayCrypto.Identity sender,RelayCrypto.Peer recipient,String clip,String session,int index,long duration,String zone,byte[] audio)throws Exception{
        if(!id(clip)||!id(session)||audio==null)throw new IOException("Clip metadata");
        long started=Long.parseLong(clip.substring(0,13));
        JSONObject d=new JSONObject().put("v",1).put("owner_id",sender.peer.identity).put("device_id",sender.peer.id).put("recipient_id",recipient.id)
            .put("clip_id",clip).put("session_id",session).put("segment_index",index).put("started_ms",started).put("duration_ms",duration)
            .put("day",day(started,zone)).put("timezone",zone).put("codec","aac-m4a").put("sample_rate_hz",24000).put("channels",1)
            .put("content_bytes",audio.length).put("content_sha256",RelayCrypto.hash(audio));
        validate(d,sender.peer,recipient,audio.length);return d;
    }
    static void validate(JSONObject d,RelayCrypto.Peer sender,RelayCrypto.Peer recipient,int contentLength)throws Exception{
        SignedStats.exact(d,"v","owner_id","device_id","recipient_id","clip_id","session_id","segment_index","started_ms","duration_ms","day","timezone","codec","sample_rate_hz","channels","content_bytes","content_sha256");
        if(SignedStats.number(d,"v",1,1)!=1||!sender.identity.equals(recipient.identity)||sender.id.equals(recipient.id)||!sender.identity.equals(d.getString("owner_id"))||!sender.id.equals(d.getString("device_id"))||!recipient.id.equals(d.getString("recipient_id")))throw new SecurityException("Journal identity");
        String clip=d.getString("clip_id"),session=d.getString("session_id"),zone=d.getString("timezone");
        long started=SignedStats.number(d,"started_ms",1000000000000L,9999999999999L);
        if(!id(clip)||!id(session)||Long.parseLong(clip.substring(0,13))!=started||Long.parseLong(session.substring(0,13))>started||zone.length()>64||!ZoneId.getAvailableZoneIds().contains(zone)&&!"UTC".equals(zone)||!day(started,zone).equals(d.getString("day"))||!"aac-m4a".equals(d.getString("codec")))throw new IOException("Journal time or codec");
        SignedStats.number(d,"segment_index",0,4095);SignedStats.number(d,"duration_ms",1,120000);SignedStats.number(d,"sample_rate_hz",24000,24000);SignedStats.number(d,"channels",1,1);
        if(SignedStats.number(d,"content_bytes",1,MAX_AUDIO)!=contentLength||!d.getString("content_sha256").matches("[0-9a-f]{64}"))throw new IOException("Journal content");
    }
    static byte[] frame(JSONObject doc,byte[] audio,RelayCrypto.Identity sender,RelayCrypto.Peer recipient)throws Exception{
        validate(doc,sender.peer,recipient,audio.length);
        if(!RelayCrypto.hash(audio).equals(doc.getString("content_sha256")))throw new SecurityException("Journal content hash");
        JSONObject signed=new JSONObject().put("doc",doc).put("signature",RelayCrypto.sign(sender.signing.getPrivate(),DOMAIN,doc));
        byte[] header=RelayCrypto.bytes(RelayCrypto.canonical(signed));
        if(header.length<1||header.length>MAX_HEADER)throw new IOException("Journal header bound");
        ByteArrayOutputStream out=new ByteArrayOutputStream(8+header.length+audio.length);
        DataOutputStream data=new DataOutputStream(out);data.writeInt(0x4f4a5231);data.writeInt(header.length);data.write(header);data.write(audio);data.flush();
        return out.toByteArray();
    }
    static JSONObject verified(byte[] frame,RelayCrypto.Peer sender,RelayCrypto.Peer recipient,String name)throws Exception{
        if(frame==null||frame.length<9||frame.length>MAX_FRAME)throw new IOException("Journal frame bound");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(frame));if(in.readInt()!=0x4f4a5231)throw new IOException("Journal magic");
        int n=in.readInt();if(n<1||n>MAX_HEADER||n>=in.available())throw new IOException("Journal header length");
        byte[] bytes=new byte[n];in.readFully(bytes);String text=java.nio.charset.StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        JSONObject signed=new JSONObject(text);SignedStats.exact(signed,"doc","signature");if(!RelayCrypto.canonical(signed).equals(text))throw new SecurityException("Journal canonical header");
        JSONObject d=signed.getJSONObject("doc");String sig=signed.getString("signature");if(sig.length()>256||!RelayCrypto.verify(sender.signing,DOMAIN,d,sig))throw new SecurityException("Journal signature");
        validate(d,sender,recipient,in.available());if(!filename(d.getString("clip_id")).equals(name))throw new SecurityException("Journal filename");
        byte[] content=new byte[in.available()];in.readFully(content);try{if(!RelayCrypto.hash(content).equals(d.getString("content_sha256")))throw new SecurityException("Journal content hash");}finally{Arrays.fill(content,(byte)0);}
        return d;
    }
    static RelayRegistry.Device destination(RelayRegistry registry,RelayCrypto.Identity self,String desktop)throws Exception{
        if(registry==null||self==null)throw new SecurityException("Pair first");RelayRegistry.Device own=registry.own(self),peer=registry.devices.get(desktop);
        if(!own.send||peer==null||peer.revoked||!peer.receive||!"desktop".equals(peer.kind)||self.peer.id.equals(peer.peer.id)||!registry.ownerId.equals(self.peer.identity))throw new SecurityException("Desktop not approved");
        return peer;
    }
}
