package dev.observatory.probe;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** A separate, intentionally opt-in surface; no permission requests in existing collector flow. */
public final class AudioJournalActivity extends Activity {
    private static final int MIC_REQUEST=611,EXPORT_REQUEST=612;
    private int BG,PAPER,INK,MUTED,GREEN,SOFT,DANGER,LINE;private boolean dark;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout root,recordCard,list;private TextView status,timer,facts,transfer,buffer;private ProgressBar bufferBar;private LinearLayout pairing;private EditText writerCode;private Button primary;
    private CheckBox consent,queue;private String selectedExport,listedState="";
    private boolean isAlive=true,visible=false,listBusy=false,operation=false,lastRecordingBusy=false;
    private long listRevision=0,waitingBytes=0;private int listLimit=8;
    private final Runnable ticker=new Runnable(){@Override public void run(){if(!visible||!isAlive)return;refresh();h.postDelayed(this,AudioJournalService.busy?1000:2500);}};
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private void palette(){
        int mode=Store.pref(this).getInt("ui_theme",0);dark=mode==2||(mode==0&&(getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES);
        BG=dark?0xff111614:0xfff5f6f4;PAPER=dark?0xff1d2521:0xffffffff;INK=dark?0xffe9f0eb:0xff202723;MUTED=dark?0xffa6b4aa:0xff5c6961;
        GREEN=dark?0xff8cdbb4:0xff12604c;SOFT=dark?0xff2b4035:0xffe4efe8;DANGER=dark?0xffe79689:0xffa95245;LINE=dark?0xff35413a:0xffe4e9e5;
        int id=getResources().getIdentifier(dark?"AppThemeDark":"AppTheme","style",getPackageName());if(id!=0)setTheme(id);
    }
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String msg,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(msg);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);t.setLineSpacing(dp(4),1);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private void add(LinearLayout parent,View child,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);parent.addView(child,p);}
    private Button button(String name,boolean strong,Runnable click){
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(strong?PAPER:GREEN);b.setMinHeight(dp(48));b.setStateListAnimator(null);
        b.setBackground(round(strong?GREEN:SOFT,12));b.setPadding(dp(12),dp(10),dp(12),dp(10));b.setOnClickListener(v->click.run());return b;
    }
    private CheckBox check(String value){CheckBox b=new CheckBox(this);b.setText(value);b.setTextSize(14);b.setTextColor(INK);b.setButtonTintList(ColorStateList.valueOf(GREEN));b.setMinHeight(dp(48));return b;}
    @Override protected void onCreate(Bundle state){
        palette();super.onCreate(state);if(state!=null)selectedExport=state.getString("selected_export");getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        root=col();root.setFocusableInTouchMode(true);root.setPadding(dp(18),dp(12),dp(18),dp(26));scroll.addView(root);
        TextView back=label("‹  Observatory",14,GREEN,true);back.setMinHeight(dp(48));back.setGravity(Gravity.CENTER_VERTICAL);back.setOnClickListener(v->finish());back.setFocusable(true);add(root,back,0);
        add(root,label("Audio journal",28,INK,true),4);
        recordCard=col();recordCard.setPadding(dp(16),dp(16),dp(16),dp(16));recordCard.setBackground(round(PAPER,16));add(root,recordCard,18);
        status=label("Microphone off",14,MUTED,true);add(recordCard,status,0);
        timer=label("00:00:00",36,INK,true);timer.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));timer.setTextSize(48);timer.setFontFeatureSettings("tnum");add(recordCard,timer,8);
        facts=label("2-hour session limit · mono speech audio",13,MUTED,false);add(recordCard,facts,8);
        consent=check("Everyone being recorded has agreed, including lecturers.");add(recordCard,consent,12);
        queue=check("Send to my private journal");queue.setChecked(AudioSyncJob.pairingAvailable());add(recordCard,queue,0);
        add(recordCard,label("On Wi-Fi, encrypted segments transfer about every minute. Confirmed segments leave the phone. Phone-state access stops recording on calls.",13,MUTED,false),3);
        primary=button("Start recording",true,this::toggle);add(recordCard,primary,12);
        consent.setOnCheckedChangeListener((v,x)->refreshControls());queue.setOnCheckedChangeListener((v,x)->refreshControls());
        add(root,label("Private transfer",20,INK,true),22);
        pairing=col();pairing.setPadding(dp(14),dp(12),dp(14),dp(12));pairing.setBackground(round(PAPER,12));
        add(pairing,label("Connect private storage",16,INK,true),0);
        writerCode=new EditText(this);writerCode.setSingleLine(true);writerCode.setTextSize(14);writerCode.setTextColor(INK);writerCode.setHintTextColor(MUTED);writerCode.setHint("Audio writer pairing code");writerCode.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);writerCode.setTypeface(Typeface.DEFAULT);GradientDrawable inputOutline=round(BG,10);inputOutline.setStroke(dp(1),LINE);writerCode.setBackground(inputOutline);writerCode.setMinHeight(dp(48));writerCode.setPadding(dp(12),dp(8),dp(12),dp(8));writerCode.setSaveEnabled(false);writerCode.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);add(pairing,writerCode,8);
        add(pairing,button("Connect",true,this::pair),8);add(root,pairing,10);pairing.setVisibility(AudioSyncJob.pairingAvailable()&&!AudioSyncJob.configured(this)?View.VISIBLE:View.GONE);
        transfer=label("Not paired",14,MUTED,true);add(root,transfer,10);
        buffer=label("0 MB waiting",14,MUTED,false);add(root,buffer,6);
        bufferBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bufferBar.setMax(24*1024);bufferBar.setProgressTintList(ColorStateList.valueOf(GREEN));add(root,bufferBar,6);
        add(root,label("Pending & local recordings",20,INK,true),22);
        add(root,label("Unconfirmed segments remain in the protected buffer. Local-only recordings stay here.",13,MUTED,false),5);
        list=col();add(root,list,4);setContentView(scroll);root.requestFocus();refresh();loadList();
    }
    private void refreshControls(){
        boolean busy=AudioJournalService.busy;if(busy){if(!consent.isChecked())consent.setChecked(true);if(queue.isChecked()!=AudioJournalService.streamingActive)queue.setChecked(AudioJournalService.streamingActive);}primary.setEnabled(!operation&&(busy||consent.isChecked()&&(!queue.isChecked()||AudioSyncJob.configured(this)&&waitingBytes<AudioJournalService.SPOOL_LIMIT-1024*1024)));
        primary.setAlpha(primary.isEnabled()?1f:.48f);consent.setEnabled(!busy&&!operation);queue.setEnabled(!busy&&!operation&&AudioSyncJob.pairingAvailable());
        primary.setText(busy?"Stop recording":"Start recording");
        primary.setBackground(round(busy?DANGER:GREEN,12));
    }
    private void refresh(){
        boolean busy=AudioJournalService.busy;
        status.setText(AudioJournalService.status);status.setTextColor(busy||AudioJournalService.status.startsWith("Offline buffer full")||AudioJournalService.status.contains("failed")?DANGER:MUTED);
        long elapsed=AudioJournalService.startedElapsed==0?AudioJournalService.lastSessionElapsed/1000:Math.max(0,SystemClock.elapsedRealtime()-AudioJournalService.startedElapsed)/1000;
        timer.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",elapsed/3600,(elapsed/60)%60,elapsed%60));
        boolean paired=AudioSyncJob.configured(this);pairing.setVisibility(AudioSyncJob.pairingAvailable()&&!paired?View.VISIBLE:View.GONE);transfer.setText(paired?AudioSyncJob.syncStatus:"Private connection not paired · connect to transfer");
        refreshControls();String state=AudioJournalService.activeId+"|"+AudioJournalService.status+"|"+busy+"|"+AudioSyncJob.uploadingId+"|"+AudioJournalService.acknowledgedBytes+"|"+AudioSyncJob.syncStatus;
        if(!state.equals(listedState)){listedState=state;if(lastRecordingBusy&&!busy){consent.setChecked(false);queue.setChecked(AudioSyncJob.pairingAvailable());}lastRecordingBusy=busy;loadList();}
    }
    private void pair(){
        if(operation||AudioJournalService.busy)return;
        final String token=writerCode.getText().toString().trim();writerCode.setText("");
        if(!token.matches("[A-Za-z0-9_-]{32,128}")){toast("Check the audio pairing code.");return;}
        operation=true;refreshControls();io.submit(()->{boolean ok=false;try{AudioSyncJob.pair(this,token);ok=true;}catch(Exception ignored){}final boolean paired=ok;
            runOnUiThread(()->{if(!isAlive)return;operation=false;queue.setChecked(paired);toast(paired?"Pairing saved. Connection verified on first transfer.":"Couldn't save pairing.");refresh();});});
    }
    private void toggle(){
        if(AudioJournalService.busy){startService(new Intent(this,AudioJournalService.class).setAction(AudioJournalService.STOP));return;}
        if(!consent.isChecked()||operation||!visible||!hasWindowFocus())return;
        if(!AudioJournalService.permission(this,Manifest.permission.RECORD_AUDIO)||!AudioJournalService.permission(this,Manifest.permission.READ_PHONE_STATE)){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.READ_PHONE_STATE},MIC_REQUEST);return;
        }
        if(!AudioJournalService.visibleNotification(this)){toast("Enable Audio journal notifications before recording.");return;}
        if(AudioJournalService.inCall(this)){toast("Recording is unavailable during calls.");return;}
        try{startForegroundService(new Intent(this,AudioJournalService.class).setAction(AudioJournalService.START).putExtra(AudioJournalService.QUEUE,queue.isChecked()));primary.setEnabled(false);h.postDelayed(this::refresh,250);}
        catch(Exception e){toast("Could not start the microphone.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] grants){
        super.onRequestPermissionsResult(request,names,grants);if(request==MIC_REQUEST){toast("Permissions are used to record and stop on calls. Tap Start recording again when ready.");}
    }
    private void loadList(){
        if(listBusy||!isAlive)return;listBusy=true;long revision=++listRevision;String active=AudioJournalService.activeId;
        io.submit(()->{List<AudioJournalStore.Clip> clips;boolean error=false;try{AudioJournalStore.cleanupReceipts(this);clips=AudioJournalStore.clips(this,active);}catch(Exception e){clips=Collections.emptyList();error=true;}final List<AudioJournalStore.Clip> results=clips;final boolean failed=error;long pending=0;try{pending=AudioJournalStore.streamSpoolBytes(this);}catch(Exception ignored){} final long waiting=pending;
            runOnUiThread(()->{listBusy=false;if(!isAlive||revision!=listRevision)return;waitingBytes=waiting;refreshControls();showList(results,failed);buffer.setText(String.format(Locale.getDefault(),"%.1f MB waiting · %.1f MB confirmed this run",waiting/1e6,AudioJournalService.acknowledgedBytes/1e6));bufferBar.setProgress((int)Math.min(24*1024,waiting/1024));if(!active.equals(AudioJournalService.activeId))loadList();});
        });
    }
    private void showList(List<AudioJournalStore.Clip> clips,boolean error){
        list.removeAllViews();if(error){add(list,label("Could not read saved recordings.",14,DANGER,false),9);return;}
        if(clips.isEmpty()){add(list,label("No pending or local recordings.",14,MUTED,false),15);return;}
        for(AudioJournalStore.Clip clip:clips.subList(0,Math.min(clips.size(),listLimit))){
            LinearLayout card=col();card.setPadding(dp(14),dp(14),dp(14),dp(14));card.setBackground(round(PAPER,14));add(list,card,10);
            add(card,label(new SimpleDateFormat("EEE, d MMM · HH:mm",Locale.getDefault()).format(new Date(clip.timestamp)),15,INK,true),0);
            String details=String.format(Locale.getDefault(),"%.1f MB",clip.size/1e6)+(clip.durationMs>0?" · "+clip.durationMs/60000+" min":"");
            add(card,label(details+" · "+(!clip.protectedClip?"Interrupted, app-private":clip.queued?"Protected · queued":clip.uploaded?"Protected · synced":"Protected · local only"),13,MUTED,false),5);
            if(clip.protectedClip&&!clip.transientStream)add(card,button("Export audio copy",false,()->export(clip.id)),8);
            else if(!clip.protectedClip)add(card,button("Recover & retain locally",false,()->recover(clip.id)),8);
            if(clip.queued)add(card,button("Keep local only",false,()->cancelQueue(clip.id)),6);
            add(card,button("Delete recording",false,()->confirmDelete(clip.id)),6);
        }
        if(clips.size()>listLimit)add(list,button("Show more · "+(clips.size()-listLimit)+" remaining",false,()->{listLimit+=12;showList(clips,false);}),12);
    }
    private void cancelQueue(String id){
        if(operation||AudioJournalService.busy||id.equals(AudioSyncJob.uploadingId)){toast("Wait for the current operation to finish.");return;}
        new AlertDialog.Builder(this).setTitle("Cancel private sync?")
            .setMessage("This prevents future uploads from this queue. If a prior attempt already sent encrypted chunks, request separate backend deletion.")
            .setNegativeButton("Cancel",null).setPositiveButton("Keep local",(d,w)->runOperation(()->{AudioJournalStore.cancelQueue(this,id);return "Recording kept local.";})).show();
    }
    private void confirmDelete(String id){
        if(operation||AudioJournalService.busy||id.equals(AudioSyncJob.uploadingId))return;
        new AlertDialog.Builder(this).setTitle("Delete this recording?").setMessage("Removes the local recording and any local queued copy. If already synced, ask for separate backend deletion. This cannot be undone.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->runOperation(()->{AudioJournalStore.delete(this,id);return "Recording deleted."; })).show();
    }
    private void recover(String id){
        if(operation||AudioJournalService.busy)return;
        runOperation(()->{File raw=AudioJournalStore.file(this,id,".capture");long duration=AudioJournalStore.validDuration(raw);if(duration<=0)return "Recording is incomplete and cannot be recovered. You can delete it.";
            AudioJournalStore.protect(this,id,duration,false);return "Recovered and protected locally. Not queued.";});
    }
    private void export(String id){
        if(operation||AudioJournalService.busy)return;
        new AlertDialog.Builder(this).setTitle("Export unencrypted audio?")
            .setMessage("The destination you choose receives an ordinary M4A audio file. Only export audio you are allowed to share.")
            .setNegativeButton("Cancel",null).setPositiveButton("Choose destination",(d,w)->{selectedExport=id;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/mp4").putExtra(Intent.EXTRA_TITLE,"Observatory-"+id.substring(0,13)+".m4a");startActivityForResult(i,EXPORT_REQUEST);}).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT_REQUEST||result!=RESULT_OK||data==null||selectedExport==null)return;
        final Uri uri=data.getData();final String id=selectedExport;selectedExport=null;if(uri==null)return;
        runOperation(()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("Destination unavailable");AudioJournalStore.export(this,id,out);out.flush();return "Audio copy exported.";
            }});

    }
    private interface Op{String run()throws Exception;}
    private void runOperation(Op op){operation=true;refreshControls();io.submit(()->{String outcome;try{outcome=op.run();}catch(Exception e){outcome="Couldn't complete the operation. Local files were retained.";}final String msg=outcome;runOnUiThread(()->{if(!isAlive)return;operation=false;toast(msg);refresh();loadList();});});}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onResume(){super.onResume();AudioSyncJob.schedule(this);visible=true;h.removeCallbacks(ticker);h.post(ticker);}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("selected_export",selectedExport);}
    @Override protected void onPause(){visible=false;h.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){isAlive=false;h.removeCallbacksAndMessages(null);io.shutdown();super.onDestroy();}
}
