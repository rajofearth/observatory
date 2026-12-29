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
    private static final int SAVE=7711;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private DeviceUi ui;private LinearLayout body;private TextView message;private boolean alive=true,busy=false,connected=false;
    private List<RelayFileQueue.Transfer> queue=Collections.emptyList();private List<Incoming> inbox=Collections.emptyList();private RelayRegistry registry;private boolean inboxChecked=false;
    private Incoming selected;private String notice="";
    static final class Incoming {
        final RelayIncoming.Item item;final RelayIncoming.Meta meta;
        Incoming(RelayIncoming.Item i,RelayIncoming.Meta m){item=i;meta=m;}
    }
    interface Connection {
        List<RelayIncoming.Item> inbox()throws Exception;
        RelayIncoming.Meta metadata(RelayIncoming.Item i)throws Exception;
        boolean retry(RelayFileQueue.Transfer t,RelayFileQueue.Progress p)throws Exception;
        void saveFile(RelayIncoming.Item i,Intent approved,RelayFileQueue.Progress p)throws Exception;
    }
    private Connection connection()throws Exception{return RelayMobileSession.connected(this);}
    @Override public void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();
        ScrollView scroll=new ScrollView(this);LinearLayout all=ui.col();all.setPadding(ui.dp(18),ui.dp(10),ui.dp(18),ui.dp(20));all.setBackgroundColor(ui.bg);
        ui.add(all,ui.button("‹  Observatory",false,this::finish),0);ui.add(all,ui.text("Transfers",28,ui.ink,true),8);message=ui.text("Opening encrypted queue…",13,ui.muted,false);ui.add(all,message,8);body=ui.col();ui.add(all,body,10);scroll.addView(all);setContentView(scroll);reload();
    }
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
        if(!alive)return;body.removeAllViews();message.setText(notice.isEmpty()?(connected?"Owner-approved relay configured.":"Offline · no approved relay connection."):notice);
        LinearLayout outgoing=ui.card(body,0);ui.add(outgoing,ui.text("Outgoing",18,ui.ink,true),0);
        ui.add(outgoing,ui.text("Encrypted copies stay here until you choose a retention policy. A server commit is not proof of delivery.",13,ui.muted,false),7);
        if(queue.isEmpty())ui.add(outgoing,ui.text("No queued transfers.",14,ui.muted,false),12);
        for(RelayFileQueue.Transfer t:queue){LinearLayout card=ui.card(body,8);RelayRegistry.Device peer=registry==null?null:registry.devices.get(t.to());
            ui.add(card,ui.text(peer==null?"Paired device":peer.peer.name,16,ui.ink,true),0);
            boolean accepted=peer!=null&&RelayFileQueue.verifiedReceipt(t,peer.peer);
            ui.add(card,ui.text(("stats".equals(t.manifest.optString("kind"))?"Day summary · ":"audio".equals(t.manifest.optString("kind"))?"Journal segment · ":"")+DeviceUi.size(t.ciphertextBytes())+" · "+(accepted?(t.payloadRemoved()?"Verified receipt · local copy removed":"Verified receipt"):t.audioCancelled()?"Journal delivery paused":t.committed()?"Awaiting recipient":"Queued locally"),13,ui.muted,false),6);
            if(accepted&&!t.payloadRemoved()){Button remove=ui.button("Remove encrypted copy",false,()->removeCopy(t));remove.setEnabled(!busy);ui.add(card,remove,8);}
            if(!accepted){
                if("audio".equals(t.manifest.optString("kind"))){Button pause=ui.button(t.audioCancelled()?"Resume journal delivery":"Pause journal delivery",false,()->toggleAudio(t));pause.setEnabled(!busy);ui.add(card,pause,6);}
                Button go=ui.button(t.committed()?"Check receipt":"Retry transfer",true,()->retry(t));go.setEnabled(connected&&!busy&&!t.audioCancelled());ui.add(card,go,8);}

        }
        LinearLayout incoming=ui.card(body,16);ui.add(incoming,ui.text("Incoming",18,ui.ink,true),0);
        Button check=ui.button("Check incoming files",connected,()->refreshInbox());check.setEnabled(connected&&!busy);ui.add(incoming,check,8);
        if(!connected){ui.add(incoming,ui.text("Pair with your owner device and import its signed relay descriptor first.",13,ui.muted,false),8);ui.add(incoming,ui.button("Open device pairing",false,()->startActivity(new Intent(this,RelayPairActivity.class))),10);}
        else if(inbox.isEmpty())ui.add(incoming,ui.text(inboxChecked?"No verified incoming files in current page.":"Check for files from approved devices.",13,ui.muted,false),8);
        for(Incoming x:inbox){LinearLayout row=ui.card(body,8);ui.add(row,ui.text(x.meta.name,16,ui.ink,true),0);ui.add(row,ui.text(x.item.sender.peer.name+" · "+DeviceUi.size(x.meta.length),13,ui.muted,false),6);
            boolean hasReceipt=new File(new File(getFilesDir(),"device-incoming-receipts"),x.item.id()+".json").isFile();Button save=ui.button(hasReceipt?"Retry signed receipt":"Save to folder",true,()->{if(hasReceipt)receive(x,null);else choose(x);});save.setEnabled(connected&&!busy);ui.add(row,save,8);}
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
        if(busy||!connected)return;busy=true;show("Preparing encrypted transfer…");render();
        worker.submit(()->{String outcome;try{boolean delivered=connection().retry(t,n->progress("Uploading",n));outcome=delivered?"Recipient’s signed receipt verified.":"Uploaded. Waiting for a verified recipient receipt.";}catch(Exception e){outcome="Transfer interrupted. Encrypted queue retained. Retry when connected.";}
            final String m=outcome;runOnUiThread(()->{if(!alive)return;busy=false;show(m);reload();});});
    }
    private void refreshInbox(){
        if(busy||!connected)return;busy=true;show("Checking authenticated inbox…");render();
        worker.submit(()->{List<Incoming> rows=new ArrayList<>();String status;try{Connection c=connection();for(RelayIncoming.Item i:c.inbox())if("file".equals(i.manifest.getString("kind"))){RelayIncoming.Meta m=c.metadata(i);if(!MediaBrowseProtocol.MIME.equals(m.mime)&&!StatsExportProtocol.MIME.equals(m.mime)&&!AudioJournalProtocol.MIME.equals(m.mime))rows.add(new Incoming(i,m));}status=rows.isEmpty()?"No incoming files.":rows.size()+" verified incoming file(s).";}
            catch(Exception e){status="Inbox unavailable. No files downloaded.";rows.clear();}
            final List<Incoming> data=rows;final String m=status;runOnUiThread(()->{if(!alive)return;inbox=data;inboxChecked=true;busy=false;show(m);render();});});
    }
    private void choose(Incoming item){
        if(busy||!connected)return;selected=item;
        new AlertDialog.Builder(this).setTitle("Save "+item.meta.name+"?").setMessage("Choose a local folder. A new unique filename is used; existing files are never overwritten. A receipt is sent only after the saved file is verified.")
            .setNegativeButton("Cancel",(d,w)->selected=null).setPositiveButton("Choose folder",(d,w)->startActivityForResult(RelaySafDestination.picker(),SAVE)).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=SAVE)return;Incoming x=selected;selected=null;
        if(result!=RESULT_OK||data==null||x==null||busy){show("No file saved.");return;}
        receive(x,data);
    }
    private void receive(Incoming x,Intent data){if(busy||!connected)return;
        busy=true;show(data==null?"Retrying signed receipt…":"Receiving and verifying file…");render();worker.submit(()->{String outcome;boolean done=false;
            try{connection().saveFile(x.item,data,n->progress("Receiving",n));outcome="File saved and signed receipt acknowledged.";done=true;}catch(Exception e){outcome="Could not confirm delivery. A finished file is never overwritten; retry receipt or choose another folder.";}
            final String m=outcome;final boolean ok=done;runOnUiThread(()->{if(!alive)return;busy=false;if(ok){List<Incoming> next=new ArrayList<>(inbox);next.remove(x);inbox=next;}show(m);render();});});
    }
    private void progress(String label,long n){runOnUiThread(()->{if(alive&&busy)message.setText(label+" · "+DeviceUi.size(n));});}
}
