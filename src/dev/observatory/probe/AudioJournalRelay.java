package dev.observatory.probe;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.util.*;

/** Explicit session selection or durable one-session opt-in; no mic acquisition or legacy credentials. */
final class AudioJournalRelay {
    static String session(AudioJournalStore.Clip clip,JSONObject m){String s=m.optString("session_id","");return AudioJournalProtocol.id(s)?s:clip.id;}
    static final class Result{int queued,uploaded,delivered,skipped,pending,cancelled;boolean offline;}
    static synchronized Result stageAndSend(Context c,String session,String desktop)throws Exception{return run(c,session,desktop,"",false,true,()->{});}
    static synchronized Result automatic(Context c,AudioAutoGrant grant,boolean send,RelayHttp.Gate gate)throws Exception{return run(c,grant.session,grant.desktop,grant.id,true,send,gate);}
    private static Result run(Context c,String session,String desktop,String grantId,boolean automatic,boolean send,RelayHttp.Gate gate)throws Exception{
        gate.verify();
        if(!automatic&&AudioJournalService.busy||!AudioJournalProtocol.id(session))throw new SecurityException("Stop recording before sharing");
        RelayRegistry r=RelayLocal.registry(c);RelayCrypto.Identity self=RelayLocal.identity(c);RelayRegistry.Device peer=AudioJournalProtocol.destination(r,self,desktop);
        File root=new File(c.getFilesDir(),"device-transfers");
        List<AudioJournalStore.Clip> clips=AudioJournalStore.clips(c,automatic?AudioJournalService.activeId:"");Collections.reverse(clips);
        Map<String,RelayFileQueue.Transfer> existing=new HashMap<>();for(RelayFileQueue.Transfer t:RelayFileQueue.list(root))if(desktop.equals(t.to())&&"audio".equals(t.manifest.optString("kind"))){String clip=t.audioClip();if(clip!=null)existing.put(clip,t);}
        List<RelayFileQueue.Transfer> transfers=new ArrayList<>();Result result=new Result();
        for(AudioJournalStore.Clip clip:clips){
            JSONObject m=AudioJournalStore.readMeta(c,clip.id);if(!session.equals(session(clip,m))||automatic&&!grantId.equals(m.optString("auto_delivery_grant_id","")))continue;
            gate.verify();if(!automatic&&AudioJournalService.busy)throw new SecurityException("Recording started");
            RelayFileQueue.Transfer prior=existing.get(clip.id);if(prior!=null){transfers.add(prior);continue;}
            if(!clip.protectedClip||clip.queued||clip.durationMs<=0||clip.durationMs>120000||transfers.size()>=240){result.skipped++;continue;}
            RelayRegistry current=RelayLocal.registry(c);RelayCrypto.Identity identity=RelayLocal.identity(c);RelayRegistry.Device now=AudioJournalProtocol.destination(current,identity,desktop);
            if(!RelayCrypto.canonical(current.signed).equals(RelayCrypto.canonical(r.signed))||!self.peer.id.equals(identity.peer.id))throw new SecurityException("Pairing changed");
            byte[] audio=null,frame=null;
            try{
                audio=AudioJournalStore.readForPaired(c,clip.id);String zone=m.optString("timezone","");if(zone.isEmpty())throw new IOException("Missing clip timezone");
                JSONObject d=AudioJournalProtocol.doc(self,now.peer,clip.id,session,m.optInt("segment_index",0),clip.durationMs,zone,audio);
                frame=AudioJournalProtocol.frame(d,audio,self,now.peer);
                gate.verify();transfers.add(RelayFileQueue.stageAudio(root,frame,clip.id,self,now.peer,gate));result.queued++;
            }catch(IOException invalid){result.skipped++;}
            finally{if(audio!=null)Arrays.fill(audio,(byte)0);if(frame!=null)Arrays.fill(frame,(byte)0);}
        }
        // Prefer unsent segments, then receipt checks. Every attempt is the same durable transfer ID.
        transfers.sort((a,b)->Boolean.compare(a.committed(),b.committed()));
        RelayMobileSession connection=null;
        if(send){gate.verify();try{connection=RelayMobileSession.connected(c,gate);}catch(Exception unavailable){gate.verify();result.offline=true;}}
        int attempts=0;long start=android.os.SystemClock.elapsedRealtime();
        for(RelayFileQueue.Transfer t:transfers){
            gate.verify();if(RelayFileQueue.verifiedReceipt(t,peer.peer)){result.delivered++;continue;}
            if(t.audioCancelled()){result.cancelled++;continue;}
            if(connection==null||attempts>=8||android.os.SystemClock.elapsedRealtime()-start>45000){result.pending++;continue;}
            attempts++;
            try{if(connection.retry(t,null,gate))result.delivered++;else{result.uploaded++;result.pending++;}}
            catch(SecurityException denied){gate.verify();if(t.audioCancelled()){result.cancelled++;continue;}throw denied;}catch(Exception failure){result.offline=true;result.pending++;connection=null;}
        }
        return result;
    }
}
