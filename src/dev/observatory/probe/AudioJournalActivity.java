package dev.observatory.probe;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Native, explicit manual journal. No legacy cloud pairing or recording-on-trigger. */
public final class AudioJournalActivity extends Activity {
    private static final int MIC_REQUEST=611,EXPORT_REQUEST=612;
    private final Handler h=new Handler(Looper.getMainLooper());private final ExecutorService io=Executors.newSingleThreadExecutor();
    private DeviceUi ui;private LinearLayout root,list,peerCard,peerRows;private TextView status,timer,transfer,autoStatus;
    private CheckBox captureConsent,shareConsent,autoConsent;private Button primary,autoStop;private boolean autoActive=false;
    private boolean alive=true,visible=false,loading=false,operation=false,lastBusy=false;
    private final int DANGER=0xffb54d40;
    private String selectedExport,selectedPeer="",state="",notice="";
    private List<Session> sessions=Collections.emptyList();private List<RelayRegistry.Device> peers=Collections.emptyList();private Set<String> expanded=new HashSet<>();private int sessionLimit=8;
    private static final class Row{final AudioJournalStore.Clip clip;final JSONObject meta;Row(AudioJournalStore.Clip c,JSONObject m){clip=c;meta=m;}}
    private static final class Session{final String id;final List<Row> rows=new ArrayList<>();long duration,bytes;int eligible;Session(String i){id=i;}}
    private final Runnable ticker=new Runnable(){public void run(){if(!alive||!visible)return;refresh();h.postDelayed(this,AudioJournalService.busy?1000:2500);}};
    @Override protected void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();if(b!=null)selectedExport=b.getString("selected_export");
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(ui.bg);
        root=ui.col();root.setPadding(ui.dp(18),ui.dp(10),ui.dp(18),ui.dp(26));scroll.addView(root);setContentView(scroll);
        ui.add(root,ui.button("‹  Observatory",false,this::finish),0);ui.add(root,ui.text("Audio journal",28,ui.ink,true),10);
        LinearLayout card=ui.card(root,14);status=ui.text("Microphone off",14,ui.muted,true);ui.add(card,status,0);
        timer=ui.text("00:00:00",46,ui.ink,false);timer.setFontFeatureSettings("tnum");ui.add(card,timer,9);
        ui.add(card,ui.text("Manual recording · up to 2 hours · protected one-minute clips",13,ui.muted,false),7);
        captureConsent=check("Everyone being recorded has agreed, including lecturers.");ui.add(card,captureConsent,10);
        autoConsent=check("Automatically deliver this session’s finalized clips to the selected desktop.");ui.add(card,autoConsent,4);
        ui.add(card,ui.text("Optional · off by default. Delivery can continue after recording stops, for up to 24 hours. Stop delivery separately at any time.",12,ui.muted,false),4);
        autoConsent.setOnCheckedChangeListener((v,x)->controls());
        primary=ui.button("Start recording",true,this::toggle);ui.add(card,primary,10);
        ui.add(card,ui.text("A visible microphone notification always provides Stop. Recording stops during calls or when permissions are withdrawn.",12,ui.muted,false),6);
        captureConsent.setOnCheckedChangeListener((v,x)->controls());
        peerCard=ui.card(root,16);ui.add(peerCard,ui.text("Paired delivery",18,ui.ink,true),0);
        ui.add(peerCard,ui.text("Choose one approved desktop. Sharing is manual unless you explicitly opt in before starting a recording session.",13,ui.muted,false),6);
        peerRows=ui.col();ui.add(peerCard,peerRows,8);
        shareConsent=check("I have permission to share this recording session with the selected desktop.");
        ui.add(peerCard,shareConsent,7);shareConsent.setOnCheckedChangeListener((v,x)->{controls();renderSessions();});
        transfer=ui.text("Opening approved devices…",13,ui.muted,false);ui.add(peerCard,transfer,9);
        autoStatus=ui.text("Automatic delivery off",13,ui.ink,true);ui.add(peerCard,autoStatus,8);
        autoStop=ui.button("Stop automatic delivery",false,()->{AudioAutoJob.stop(this);autoActive=false;autoConsent.setChecked(false);shareConsent.setChecked(false);refresh();load();});ui.add(peerCard,autoStop,5);autoStop.setVisibility(View.GONE);
        ui.add(peerCard,ui.button("Manage paired devices",false,()->startActivity(new Intent(this,RelayPairActivity.class))),8);
        ui.add(peerCard,ui.button("Open transfers",false,()->startActivity(new Intent(this,RelayTransferActivity.class).putExtra("direction",1))),6);
        ui.add(root,ui.text("Recording sessions",20,ui.ink,true),20);
        ui.add(root,ui.text("Durations are the sum of finalized segments, not proof of gapless or complete recordings.",12,ui.muted,false),5);
        list=ui.col();ui.add(root,list,3);refresh();load();
    }
    private CheckBox check(String s){CheckBox b=new CheckBox(this);b.setText(s);b.setTextColor(ui.ink);b.setTextSize(14);b.setButtonTintList(ColorStateList.valueOf(ui.green));b.setMinHeight(ui.dp(48));return b;}
    private void controls(){if(primary==null)return;boolean busy=AudioJournalService.busy;captureConsent.setEnabled(!busy&&!operation);shareConsent.setEnabled(!busy&&!operation);autoConsent.setEnabled(!busy&&!operation&&!autoActive);primary.setEnabled(!operation&&(busy||captureConsent.isChecked()&&(!autoConsent.isChecked()||!autoActive&&!selectedPeer.isEmpty()&&shareConsent.isChecked())));if(autoStop!=null)autoStop.setVisibility(autoActive?View.VISIBLE:View.GONE);primary.setAlpha(primary.isEnabled()?1f:.48f);primary.setText(busy?"Stop recording":"Start recording");primary.setBackground(ui.rounded(busy?DANGER:ui.green,12));for(int i=0;i<peerRows.getChildCount();i++)peerRows.getChildAt(i).setEnabled(!busy&&!operation);}
    private void refresh(){boolean busy=AudioJournalService.busy;status.setText(AudioJournalService.status);status.setTextColor(busy?DANGER:ui.muted);long t=AudioJournalService.startedElapsed==0?AudioJournalService.lastSessionElapsed/1000:Math.max(0,SystemClock.elapsedRealtime()-AudioJournalService.startedElapsed)/1000;
        timer.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",t/3600,t/60%60,t%60));controls();
        if(autoStatus!=null)autoStatus.setText(AudioAutoJob.status);
        String next=AudioJournalService.activeId+"|"+AudioJournalService.status+"|"+busy+"|"+AudioAutoJob.status;
        if(!next.equals(state)){state=next;if(lastBusy&&!busy){captureConsent.setChecked(false);shareConsent.setChecked(false);autoConsent.setChecked(false);}lastBusy=busy;load();}
    }
    private void toggle(){
        if(AudioJournalService.busy){startService(new Intent(this,AudioJournalService.class).setAction(AudioJournalService.STOP));return;}
        if(!captureConsent.isChecked()||operation||!visible||!hasWindowFocus())return;
        if(autoConsent.isChecked()&&(autoActive||selectedPeer.isEmpty()||!shareConsent.isChecked())){toast("Select an approved desktop and sharing consent first.");return;}
        if(!AudioJournalService.permission(this,Manifest.permission.RECORD_AUDIO)||!AudioJournalService.permission(this,Manifest.permission.READ_PHONE_STATE)){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.READ_PHONE_STATE},MIC_REQUEST);return;}
        if(!AudioJournalService.visibleNotification(this)){toast("Enable Audio journal notifications before recording.");return;}
        if(AudioJournalService.inCall(this)){toast("Recording is unavailable during calls.");return;}
        try{String permit=AudioJournalService.approveStart(autoConsent.isChecked()?selectedPeer:"");startForegroundService(new Intent(this,AudioJournalService.class).setAction(AudioJournalService.START).putExtra(AudioJournalService.PERMIT,permit));primary.setEnabled(false);h.postDelayed(this::refresh,250);}
        catch(Exception e){toast("Could not start the microphone.");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){super.onRequestPermissionsResult(code,names,grants);if(code==MIC_REQUEST)toast("Tap Start recording again when ready. No recording started automatically.");}
    private void load(){if(loading||!alive)return;loading=true;String active=AudioJournalService.activeId;
        io.submit(()->{List<Session> rows=new ArrayList<>();List<RelayRegistry.Device> devices=new ArrayList<>();String failure="";boolean activeDelivery=false;
            try{Map<String,Session> groups=new LinkedHashMap<>();for(AudioJournalStore.Clip clip:AudioJournalStore.clips(this,active)){JSONObject m=AudioJournalStore.readMeta(this,clip.id);String id=AudioJournalRelay.session(clip,m);Session s=groups.computeIfAbsent(id,Session::new);s.rows.add(new Row(clip,m));s.duration+=clip.durationMs;s.bytes+=clip.size;if(clip.protectedClip&&!clip.queued&&clip.durationMs>0&&clip.durationMs<=120000)s.eligible++;}rows.addAll(groups.values());}
            catch(Exception e){failure="Could not read protected local clips.";}
            try{RelayRegistry reg=RelayLocal.registry(this);RelayCrypto.Identity local=RelayLocal.identity(this);if(reg!=null&&local!=null)for(RelayRegistry.Device d:reg.devices.values())try{devices.add(AudioJournalProtocol.destination(reg,local,d.peer.id));}catch(SecurityException ignored){}}
            catch(Exception ignored){}
            try{activeDelivery=AudioAutoState.current(this)!=null;}catch(Exception ignored){}final boolean delivery=activeDelivery;final String fail=failure;runOnUiThread(()->{loading=false;if(!alive)return;sessions=rows;peers=devices;autoActive=delivery;renderPeers();if(!fail.isEmpty())notice=fail;transfer.setText(notice.isEmpty()?(peers.isEmpty()?"No approved desktop yet. Recordings remain local.":"Ready to select a session and desktop."):notice);renderSessions();controls();if(!active.equals(AudioJournalService.activeId))load();});
        });
    }
    private void renderPeers(){peerRows.removeAllViews();boolean found=false;
        for(RelayRegistry.Device d:peers){Button b=ui.button(d.peer.name+" · desktop",d.peer.id.equals(selectedPeer),()->{if(!operation&&!AudioJournalService.busy){if(!d.peer.id.equals(selectedPeer))shareConsent.setChecked(false);selectedPeer=d.peer.id;renderPeers();renderSessions();}});ui.add(peerRows,b,5);if(d.peer.id.equals(selectedPeer))found=true;}
        if(!found){selectedPeer="";shareConsent.setChecked(false);}controls();
    }
    private void renderSessions(){if(list==null)return;list.removeAllViews();if(sessions.isEmpty()){ui.add(list,ui.text("No saved recordings.",14,ui.muted,false),12);return;}
        for(Session s:sessions.subList(0,Math.min(sessionLimit,sessions.size()))){LinearLayout card=ui.card(list,10);String date=new SimpleDateFormat("EEE, d MMM · HH:mm",Locale.getDefault()).format(new Date(Long.parseLong(s.id.substring(0,13))));ui.add(card,ui.text(date,16,ui.ink,true),0);
            ui.add(card,ui.text(s.rows.size()+" segment"+(s.rows.size()==1?"":"s")+" · "+duration(s.duration)+" recorded · "+DeviceUi.size(s.bytes),13,ui.muted,false),5);
            if(s.eligible>0){Button send=ui.button("Send / retry this session",true,()->send(s.id));send.setEnabled(!operation&&!AudioJournalService.busy&&!selectedPeer.isEmpty()&&shareConsent.isChecked());ui.add(card,send,9);}
            if(s.eligible<s.rows.size())ui.add(card,ui.text((s.rows.size()-s.eligible)+" segment(s) need recovery, legacy queue review or exceed paired limits.",12,ui.muted,false),5);
            ui.add(card,ui.button(expanded.contains(s.id)?"Hide segments":"Show segments",false,()->{if(!expanded.add(s.id))expanded.remove(s.id);renderSessions();}),6);
            if(expanded.contains(s.id))for(Row row:s.rows){AudioJournalStore.Clip clip=row.clip;ui.add(card,ui.text("Segment "+(row.meta.optInt("segment_index",0)+1)+" · "+duration(clip.durationMs)+" · "+(clip.protectedClip?"Protected":"Interrupted, private"),13,ui.muted,true),10);
                if(clip.protectedClip)ui.add(card,ui.button("Export audio copy",false,()->export(clip.id)),5);else ui.add(card,ui.button("Recover & retain locally",false,()->recover(clip.id)),5);
                if(clip.queued)ui.add(card,ui.button("Cancel legacy private queue",false,()->legacyCancel(clip.id)),5);
                ui.add(card,ui.button("Delete local segment",false,()->delete(clip.id)),5);
            }
        }
        if(sessions.size()>sessionLimit)ui.add(list,ui.button("Show more sessions",false,()->{sessionLimit+=12;renderSessions();}),10);
    }
    private static String duration(long ms){long s=ms/1000;return ms<=0?"—":String.format(Locale.ROOT,"%dm %02ds",s/60,s%60);}
    private void send(String session){if(operation||AudioJournalService.busy||selectedPeer.isEmpty()||!shareConsent.isChecked())return;String peer=selectedPeer;shareConsent.setChecked(false);
        run(()->{AudioJournalRelay.Result r=AudioJournalRelay.stageAndSend(this,session,peer);return r.queued+" newly queued · "+r.delivered+" verified receipts · "+r.pending+" pending"+(r.cancelled>0?" · "+r.cancelled+" cancelled":"")+(r.skipped>0?" · "+r.skipped+" skipped":"")+(r.offline?". Connection unavailable; encrypted queue retained.":". Send/retry the session again for remaining segments.");});}
    private void legacyCancel(String id){if(operation||AudioJournalService.busy)return;new AlertDialog.Builder(this).setTitle("Keep recording local?").setMessage("Cancels the old private-storage queue on this phone. It cannot recall previously uploaded data.").setNegativeButton("Keep",null).setPositiveButton("Cancel legacy queue",(d,w)->run(()->{AudioJournalStore.cancelQueue(this,id);return "Recording kept locally.";})).show();}
    private void delete(String id){if(operation||AudioJournalService.busy)return;new AlertDialog.Builder(this).setTitle("Delete local segment?").setMessage("This removes the recording on this phone. It does not recall a separately queued or delivered copy. Manage queued copies in Transfers.").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->run(()->{AudioJournalStore.delete(this,id);return "Local recording removed.";})).show();}
    private void recover(String id){if(operation||AudioJournalService.busy)return;run(()->{File raw=AudioJournalStore.file(this,id,".capture");long duration=AudioJournalStore.validDuration(raw);if(duration<=0)return "Recording incomplete; retained privately.";JSONObject m=AudioJournalStore.readMeta(this,id);String session=m.optString("session_id",id);if(!AudioJournalProtocol.id(session))session=id;AudioJournalStore.protect(this,id,duration,false,false,session,m.optInt("segment_index",0));return "Recovered and protected locally.";});}
    private void export(String id){if(operation||AudioJournalService.busy)return;new AlertDialog.Builder(this).setTitle("Export unencrypted audio?").setMessage("The chosen destination receives an ordinary M4A. Share only with permission.").setNegativeButton("Cancel",null).setPositiveButton("Choose destination",(d,w)->{selectedExport=id;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/mp4").putExtra(Intent.EXTRA_TITLE,"Observatory-"+id.substring(0,13)+".m4a"),EXPORT_REQUEST);}).show();}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req!=EXPORT_REQUEST||result!=RESULT_OK||data==null||selectedExport==null)return;final String id=selectedExport;selectedExport=null;Uri uri=data.getData();if(uri==null)return;run(()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Destination unavailable");AudioJournalStore.export(this,id,out);}return "Audio copy exported.";});}
    private interface Op{String run()throws Exception;}
    private void run(Op action){operation=true;notice="Working with protected recordings…";transfer.setText(notice);controls();renderSessions();io.submit(()->{String s;try{s=action.run();}catch(Exception e){s="Operation interrupted. Protected recordings and encrypted queue retained.";}final String result=s;runOnUiThread(()->{if(!alive)return;operation=false;notice=result;transfer.setText(result);controls();load();});});}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onResume(){super.onResume();visible=true;AudioAutoJob.recoverOnOpen(this);h.removeCallbacks(ticker);h.post(ticker);load();}
    @Override protected void onPause(){visible=false;h.removeCallbacks(ticker);super.onPause();}
    @Override protected void onSaveInstanceState(Bundle s){super.onSaveInstanceState(s);s.putString("selected_export",selectedExport);}
    @Override protected void onDestroy(){alive=false;h.removeCallbacksAndMessages(null);io.shutdown();super.onDestroy();}
}
