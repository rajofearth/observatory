package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Generated silence only, no mic/real audio. Exact signed OJR1 frame and protected relay queue. */
final class AudioJournalProtocolTest {
    static int checks;
    static void ok(boolean pass,String msg){checks++;if(!pass)throw new AssertionError(msg);}
    static void reject(RelayMobileTest.Throwing r)throws Exception{try{r.run();throw new AssertionError("Invalid journal accepted");}catch(SecurityException|IOException|java.security.GeneralSecurityException|JSONException expected){checks++;}}
    static final String CLIP="1798432200000-0123456789abcdef0123456789abcdef",SESSION="1798432199000-1234567890abcdef1234567890abcdef";
    public static void main(String[] args)throws Exception{
        JSONObject fixture=StatsExportProtocolTest.fixture(),sr=fixture.getJSONObject("registry");String owner=sr.getJSONObject("registry").getString("owner_id");
        RelayRegistry registry=RelayRegistry.parse(sr,fixture.getString("owner_fingerprint"),0);
        RelayCrypto.Identity phone=RelayMobileTest.identity(fixture.getJSONObject("sender"),"Synthetic phone",owner),desktop=RelayMobileTest.identity(fixture.getJSONObject("receiver"),"Synthetic desktop",owner);
        byte[] audio=Files.readAllBytes(Paths.get("tests/fixtures/journal-silence-synthetic.m4a"));
        String name=AudioJournalProtocol.filename(CLIP);
        JSONObject doc=AudioJournalProtocol.doc(phone,desktop.peer,CLIP,SESSION,1,1000,"Asia/Kolkata",audio);
        byte[] frame=AudioJournalProtocol.frame(doc,audio,phone,desktop.peer);
        JSONObject verified=AudioJournalProtocol.verified(frame,phone.peer,desktop.peer,name);
        ok(RelayCrypto.canonical(doc).equals(RelayCrypto.canonical(verified)),"exact signed header");
        ok(doc.getInt("sample_rate_hz")==24000&&doc.getInt("channels")==1&&doc.getLong("duration_ms")==1000,"typed segment");
        ok(AudioJournalProtocol.destination(registry,phone,desktop.peer.id)!=null,"approved desktop");
        reject(()->AudioJournalProtocol.destination(registry,phone,phone.peer.id));
        reject(()->AudioJournalProtocol.verified(frame,desktop.peer,phone.peer,name));
        reject(()->AudioJournalProtocol.verified(frame,phone.peer,desktop.peer,"bad.ojr"));
        byte[] corrupted=frame.clone();corrupted[corrupted.length-1]^=1;reject(()->AudioJournalProtocol.verified(corrupted,phone.peer,desktop.peer,name));
        reject(()->AudioJournalProtocol.verified(Arrays.copyOf(frame,frame.length-10),phone.peer,desktop.peer,name));
        JSONObject bad=AudioJournalProtocol.doc(phone,desktop.peer,CLIP,SESSION,1,1000,"Asia/Kolkata",audio);bad.put("day","2026-01-01");
        reject(()->AudioJournalProtocol.frame(bad,audio,phone,desktop.peer));
        reject(()->AudioJournalProtocol.doc(phone,desktop.peer,CLIP,SESSION,1,120001,"Asia/Kolkata",audio));
        reject(()->AudioJournalProtocol.doc(phone,desktop.peer,CLIP,SESSION,4096,1000,"Asia/Kolkata",audio));
        reject(()->AudioJournalProtocol.doc(phone,desktop.peer,CLIP,SESSION,1,1000,"Asia/Kolkata",new byte[AudioJournalProtocol.MAX_AUDIO+1]));
        File root=Files.createTempDirectory("paired-journal-test").toFile();
        try{
            RelayFileQueue.Transfer t=RelayFileQueue.stageAudio(root,frame,CLIP,phone,desktop.peer);
            ok("audio".equals(t.manifest.getString("kind"))&&CLIP.equals(t.audioClip())&&!RelayCrypto.canonical(t.manifest).contains(SESSION),"ciphertext metadata and purpose");
            RelayFileQueue.Transfer same=RelayFileQueue.stageAudio(root,frame,CLIP,phone,desktop.peer);
            ok(same.id().equals(t.id())&&RelayFileQueue.list(root).size()==1,"retry reuses transfer ID");
            RelayFileQueue.cancelAudio(t);ok(t.audioCancelled(),"pause");RelayFileQueue.resumeAudio(t);ok(!t.audioCancelled(),"explicit resume");
            reject(()->RelayFileQueue.stage(root,new ByteArrayInputStream(frame),name,AudioJournalProtocol.MIME,"file",phone,desktop.peer,null));
            reject(()->RelayFileQueue.stage(root,new ByteArrayInputStream(frame),name,AudioJournalProtocol.MIME,"audio",phone,desktop.peer,null));
            File target=new File(root,"out");JSONObject receipt=RelayFileQueue.receiveSynthetic(t,phone.peer,desktop,target);
            byte[] recovered=Files.readAllBytes(target.toPath());ok(Arrays.equals(frame,recovered),"exact encrypted relay frame");
            ok(AudioJournalProtocol.verified(recovered,phone.peer,desktop.peer,name).getString("clip_id").equals(CLIP),"reverify recipient");
            RelayFileQueue.acceptReceipt(t,desktop.peer,receipt.getJSONObject("receipt"),receipt.getString("receipt_sig"));ok(RelayFileQueue.verifiedReceipt(t,desktop.peer),"signed receipt");
            ok(new File(t.dir,"0.bin").isFile(),"no automatic payload purge");
            reject(()->RelayFileQueue.cancelAudio(t));
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
        // Exercise existing local journal authenticated chunks against generated audio, not a real recording.
        byte[] wrap=new byte[32];Arrays.fill(wrap,(byte)7);JournalCipher.KeyEnvelope k=new JournalCipher.KeyEnvelope(){public byte[] wrap(byte[] key){byte[] b=key.clone();for(int i=0;i<b.length;i++)b[i]^=wrap[i];return b;}public byte[] unwrap(byte[] b){return wrap(b);}};
        ByteArrayOutputStream sealed=new ByteArrayOutputStream();JournalCipher.encrypt(new ByteArrayInputStream(audio),sealed,k);
        ByteArrayOutputStream opened=new ByteArrayOutputStream();ok(JournalCipher.decrypt(new ByteArrayInputStream(sealed.toByteArray()),opened,k)==audio.length&&Arrays.equals(audio,opened.toByteArray()),"local protected archive roundtrip");
        if(args.length==1){JSONObject vector=new JSONObject().put("warning","SYNTHETIC AAC SILENCE ONLY").put("mime",AudioJournalProtocol.MIME).put("filename",name).put("owner_id",owner).put("phone_id",phone.peer.id).put("desktop_id",desktop.peer.id).put("phone_sign_spki",RelayCrypto.b64(phone.peer.signing.getEncoded())).put("desktop_sign_spki",RelayCrypto.b64(desktop.peer.signing.getEncoded())).put("frame_b64",RelayCrypto.b64(frame)).put("content_sha256",RelayCrypto.hash(audio)).put("doc",doc);Files.write(Paths.get(args[0]),RelayCrypto.bytes(RelayCrypto.canonical(vector)));}
        System.out.println("Paired journal framing, signed recipient, scopes, queue, pause/resume, archive: "+checks+" checks PASS");
    }
}
