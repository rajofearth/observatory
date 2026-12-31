package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Real device queue and explicit incoming document destination. All I/O on one worker. */
public final class RelayTransferActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private DeviceUi ui;private LinearLayout body;private TextView message;private ProgressBar transferProgress;private LinearLayout tabs;private int activeTab=0;private boolean alive=true,busy=false,connected=false;
    private List<RelayFileQueue.Transfer> queue=Collections.emptyList();private List<Incoming> inbox=Collections.emptyList();private RelayRegistry registry;private boolean inboxChecked=false;
    private String notice="";private RelayDownloadsDestination.SavedFile lastSaved;
    static final class Incoming {
        final RelayIncoming.Item item;final RelayIncoming.Meta meta;
        Incoming(RelayIncoming.Item i,RelayIncoming.Meta m){item=i;meta=m;}
    }
    interface Connection {
        List<RelayIncoming.Item> inbox()throws Exception;
        RelayIncoming.Meta metadata(RelayIncoming.Item i)throws Exception;
        boolean retry(RelayFileQueue.Transfer t,RelayFileQueue.Progress p)throws Exception;
        RelayDownloadsDestination.SavedFile saveFile(RelayIncoming.Item i,RelayFileQueue.Progress p)throws Exception;
    }
    private Connection connection()throws Exception{return RelayMobileSession.connected(this);}
    @Override public void onCreate(Bundle b){super.onCreate(b);activeTab=b==null?Math.max(0,Math.min(1,getIntent().getIntExtra("direction",0))):b.getInt("direction",0);ui=new DeviceUi(this);ui.bars();
        LinearLayout all=ui.col();all.setPadding(ui.dp(18),ui.dp(10),ui.dp(18),ui.dp(20));all.setBackgroundColor(ui.bg);
        ui.add(all,ui.back("‹  Observatory",this::finish),0);ui.add(all,ui.text("Transfers",28,ui.ink,true),4);
        ui.add(all,ui.text("Files between your trusted devices.",13,ui.muted,false),4);
        LinearLayout status=ui.card(all,16);message=ui.text("Opening transfers…",14,ui.ink,true);message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);ui.add(status,message,0);
        transferProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);transferProgress.setMax(1000);transferProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.green));ui.add(status,transferProgress,8);transferProgress.setVisibility(View.GONE);
        tabs=new LinearLayout(this);String[] labels={"Receive","Send"};for(int i=0;i<2;i++){final int k=i;Button tabButton=ui.button(labels[i],i==0,()->{if(activeTab==k)return;int dir=k-activeTab;activeTab=k;render();ui.enter(body,dir);});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);if(i>0)p.leftMargin=-ui.dp(1);tabs.addView(tabButton,p);}ui.add(all,tabs,14);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);body=ui.col();body.setPadding(0,ui.dp(4),0,ui.dp(16));scroll.addView(body);all.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(all);reload();
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("direction",activeTab);}
    @Override protected void onResume(){super.onResume();if(body!=null&&!busy)reload();}
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
    private void show(String m){notice=m;message.setText(m);}
    private void reload(){
        if(!alive)return;worker.submit(()->{
            List<RelayFileQueue.Transfer> list=Collections.emptyList();RelayRegistry r=null;boolean ready=false;String error="";
            try{list=RelayFileQueue.list(new File(getFilesDir(),"device-transfers"));r=RelayLocal.registry(this);ready=RelayLocal.endpoint(this)!=null;}catch(Exception e){error="Owner-approved connection unavailable. Queue retained.";}
            final List<RelayFileQueue.Transfer> rows=list;final RelayRegistry rr=r;final boolean ok=ready;final String fail=error;
            runOnUiThread(()->{if(!alive)return;queue=rows;registry=rr;connected=ok;if(!fail.isEmpty()&&notice.isEmpty())notice=fail;render();});
        });
    }
    private void render(){
        if(!alive)return;body.removeAllViews();message.setText(notice.isEmpty()?(connected?"Secure relay configured":"Not connected"):notice);
        for(int i=0;i<tabs.getChildCount();i++){Button tab=(Button)tabs.getChildAt(i);ui.styleSegment(tab,i==activeTab,i,tabs.getChildCount());tab.setEnabled(!busy);}
        if(!busy)transferProgress.setVisibility(View.GONE);
        if(!connected){LinearLayout setup=ui.card(body,8);ui.add(setup,ui.text("Connect your devices",18,ui.ink,true),0);ui.add(setup,ui.text("Pair with your trusted owner device to send and receive files.",13,ui.muted,false),5);Button pair=ui.button("Connect device",true,()->startActivity(new Intent(this,RelayPairActivity.class)));pair.setEnabled(!busy);ui.add(setup,pair,12);}
        if(activeTab==0){
            ui.section(body,"Save to",16);LinearLayout location=ui.card(body,8);ui.add(location,ui.text(RelayDownloadsDestination.LABEL,16,ui.ink,true),0);ui.add(location,ui.text("Files are saved here automatically. Existing files are kept.",13,ui.muted,false),5);
            if(lastSaved!=null){ui.section(body,"Last saved",16);LinearLayout saved=ui.card(body,8);ui.add(saved,ui.text(lastSaved.name,16,ui.ink,true),0);ui.add(saved,ui.badge("Saved on this phone",true),7);Button open=ui.button("Open saved file",false,()->openSaved(lastSaved));open.setEnabled(!busy);ui.add(saved,open,10);}
            ui.section(body,"Incoming files",16);
            Button check=ui.button("Check incoming files",true,this::refreshInbox);check.setEnabled(connected&&!busy);ui.add(body,check,8);
            if(inbox.isEmpty()){LinearLayout empty=ui.card(body,10);ui.add(empty,ui.text(!connected?"Connect to receive":inboxChecked?"No files waiting":"Ready to receive",17,ui.ink,true),0);ui.add(empty,ui.text(!connected?"Once connected, files from a trusted device will appear here.":inboxChecked?"New files from trusted devices will appear when you check again.":"Send a file from another paired device, then check here.",13,ui.muted,false),5);}
            for(Incoming x:inbox){LinearLayout row=ui.card(body,10);ui.add(row,ui.text(x.meta.name,16,ui.ink,true),0);ui.add(row,ui.text(x.item.sender.peer.name+" · "+DeviceUi.size(x.meta.length),13,ui.muted,false),5);
                boolean hasReceipt=new File(new File(getFilesDir(),"device-incoming-receipts"),x.item.id()+".json").isFile();ui.add(row,ui.badge(hasReceipt?"Receipt pending":"Ready to save",false),8);Button save=ui.button(hasReceipt?"Retry receipt":"Save file",true,()->receive(x));save.setEnabled(connected&&!busy);ui.add(row,save,10);}
        }else{
            ui.section(body,"Outgoing files",16);
            if(queue.isEmpty()){LinearLayout empty=ui.card(body,8);ui.add(empty,ui.text("Nothing to send yet",17,ui.ink,true),0);ui.add(empty,ui.text("Use Share in any app and choose Observatory, or select media here.",13,ui.muted,false),5);ui.add(empty,ui.button("Choose media",false,()->startActivity(new Intent(this,DeviceHubActivity.class).putExtra("tab",1))),10);}
            for(RelayFileQueue.Transfer t:queue){LinearLayout card=ui.card(body,8);RelayRegistry.Device peer=registry==null?null:registry.devices.get(t.to());
                String kind="stats".equals(t.manifest.optString("kind"))?"Day summary":"audio".equals(t.manifest.optString("kind"))?"Journal segment":"Shared file";
                ui.add(card,ui.text(kind,16,ui.ink,true),0);ui.add(card,ui.text("To "+(peer==null?"paired device":peer.peer.name)+" · "+DeviceUi.size(t.ciphertextBytes()),13,ui.muted,false),5);
                boolean accepted=peer!=null&&RelayFileQueue.verifiedReceipt(t,peer.peer);
                ui.add(card,ui.badge(accepted?(t.payloadRemoved()?"Delivered · copy removed":"Delivered · receipt verified"):t.audioCancelled()?"Paused":t.committed()?"Awaiting receipt":"Queued on this phone",accepted),8);
                if(accepted&&!t.payloadRemoved()){Button remove=ui.button("Remove encrypted copy",false,()->removeCopy(t));remove.setEnabled(!busy);ui.add(card,remove,8);}
                if(!accepted){if("audio".equals(t.manifest.optString("kind"))){Button pause=ui.button(t.audioCancelled()?"Resume journal delivery":"Pause journal delivery",false,()->toggleAudio(t));pause.setEnabled(!busy);ui.add(card,pause,6);}
                    Button go=ui.button(t.committed()?"Check receipt":"Retry transfer",true,()->retry(t));go.setEnabled(connected&&!busy&&!t.audioCancelled());ui.add(card,go,8);}
            }
            ui.add(body,ui.text("Delivered means the recipient's signed receipt was verified. Encrypted copies remain until removed.",12,ui.muted,false),14);
        }
    }
    private void toggleAudio(RelayFileQueue.Transfer t){
        if(busy)return;boolean paused=t.audioCancelled();new AlertDialog.Builder(this).setTitle(paused?"Resume journal delivery?":"Pause journal delivery?")
          .setMessage(paused?"Allows this encrypted copy to be retried explicitly. It does not start a background upload.":"Stops future retries on this phone. It cannot recall a copy already uploaded or delivered.")
          .setNegativeButton("Cancel",null).setPositiveButton(paused?"Resume":"Pause",(d,w)->{busy=true;worker.submit(()->{String result;try{if(paused)RelayFileQueue.resumeAudio(t);else RelayFileQueue.cancelAudio(t);result=paused?"Journal transfer can be retried.":"Journal transfer paused.";}catch(Exception e){result="Could not change journal transfer state.";}final String m=result;runOnUiThread(()->{if(alive){busy=false;show(m);reload();}});});}).show();
    }
    private void removeCopy(RelayFileQueue.Transfer t){
        if(busy)return;new AlertDialog.Builder(this).setTitle("Remove encrypted copy?").setMessage("The recipient's signed receipt is verified. Remove this phone's encrypted transfer copy only; keep the original file, recipient copy and signed receipt.")
            .setNegativeButton("Keep copy",null).setPositiveButton("Remove copy",(d,w)->{busy=true;show("Removing acknowledged encrypted copy…");render();worker.submit(()->{
                String msg;try{RelayRegistry r=RelayLocal.registry(this);RelayRegistry.Device peer=r==null?null:r.devices.get(t.to());if(peer==null)throw new SecurityException("Receipt peer unavailable");RelayFileQueue.removeAcknowledgedPayload(t,peer.peer);msg="Encrypted copy removed. Signed receipt retained.";}catch(Exception e){msg="Could not remove all encrypted chunks. Original file and signed receipt were not changed.";}
                final String m=msg;runOnUiThread(()->{if(alive){busy=false;show(m);reload();}});});}).show();
    }
    private void retry(RelayFileQueue.Transfer t){
        if(busy||!connected)return;busy=true;show("Preparing encrypted transfer…");render();beginProgress();
        worker.submit(()->{String outcome;try{boolean delivered=connection().retry(t,n->progress("Uploading",n,t.ciphertextBytes()));outcome=delivered?"Recipient’s signed receipt verified.":"Uploaded. Waiting for a verified recipient receipt.";}catch(Exception e){outcome="Transfer interrupted. Encrypted queue retained. Retry when connected.";}
            final String m=outcome;runOnUiThread(()->{if(!alive)return;busy=false;show(m);reload();});});
    }
    private void refreshInbox(){
        if(busy||!connected)return;busy=true;show("Checking authenticated inbox…");render();
        worker.submit(()->{List<Incoming> rows=new ArrayList<>();String status;try{Connection c=connection();for(RelayIncoming.Item i:c.inbox())if("file".equals(i.manifest.getString("kind"))){RelayIncoming.Meta m=c.metadata(i);if(!MediaBrowseProtocol.MIME.equals(m.mime)&&!StatsExportProtocol.MIME.equals(m.mime)&&!AudioJournalProtocol.MIME.equals(m.mime))rows.add(new Incoming(i,m));}status=rows.isEmpty()?"No incoming files.":rows.size()+" verified incoming file(s).";}
            catch(Exception e){status="Inbox unavailable. No files downloaded.";rows.clear();}
            final List<Incoming> data=rows;final String m=status;runOnUiThread(()->{if(!alive)return;inbox=data;inboxChecked=true;busy=false;show(m);render();});});
    }
    private void receive(Incoming x){if(busy||!connected)return;
        busy=true;show("Receiving and verifying file…");render();beginProgress();worker.submit(()->{String outcome;boolean done=false;RelayDownloadsDestination.SavedFile saved=null;
            try{saved=connection().saveFile(x.item,n->progress("Receiving",n,x.meta.length));outcome=saved==null?"Previous receipt confirmed.":"Saved on this phone · receipt confirmed";done=true;}
            catch(RelayDownloadsDestination.ReceiptPending e){saved=e.file;outcome="File saved. Receipt pending. Retry to confirm delivery.";}
            catch(Exception e){outcome="Could not verify the file. Delivery not confirmed. Retry.";}
            final String m=outcome;final boolean ok=done;final RelayDownloadsDestination.SavedFile file=saved;runOnUiThread(()->{if(!alive)return;busy=false;if(file!=null)lastSaved=file;if(ok){List<Incoming> next=new ArrayList<>(inbox);next.remove(x);inbox=next;}show(m);render();});});
    }
    private void openSaved(RelayDownloadsDestination.SavedFile saved){if(saved==null||busy)return;try{Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(saved.uri,saved.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(view,"Open saved file"));}catch(ActivityNotFoundException|SecurityException e){show("Open the file in Downloads / Observatory-saves.");}}
    private void beginProgress(){transferProgress.setIndeterminate(true);transferProgress.setVisibility(View.VISIBLE);}
    private void progress(String label,long n,long total){runOnUiThread(()->{if(alive&&busy){message.setText(label+" · "+DeviceUi.size(n)+" / "+DeviceUi.size(total));transferProgress.setIndeterminate(total<=0);transferProgress.setProgress(total<=0?0:(int)Math.min(1000,1000.0*n/total),android.animation.ValueAnimator.areAnimatorsEnabled());transferProgress.setVisibility(View.VISIBLE);}});}
}
