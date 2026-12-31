package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Android Sharesheet target. Only reads granted content after explicit recipient selection. */
public final class DeviceShareActivity extends Activity {
    private DeviceUi ui;private Dialog sheet;private LinearLayout body;private TextView state;private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final List<Uri> files=new ArrayList<>();private final List<String> selectedNames=new ArrayList<>();private String sharedText;private boolean staging=false,alive=true;
    private RelayCrypto.Identity identity;private RelayRegistry registry;private boolean connected;
    @Override public void onCreate(Bundle b){super.onCreate(b);String incoming=getIntent().getAction();if(!Intent.ACTION_SEND.equals(incoming)&&!Intent.ACTION_SEND_MULTIPLE.equals(incoming)){finish();return;}if(!getIntent().getBooleanExtra("advanced_relay",false)){Intent nearby=new Intent(getIntent()).setClass(this,NearbyTransferActivity.class);startActivity(nearby);finish();return;}ui=new DeviceUi(this);ui.bars();getWindow().setBackgroundDrawable(ui.rounded(ui.bg,0));
        Intent i=getIntent();String action=i.getAction();if(!Intent.ACTION_SEND.equals(action)&&!Intent.ACTION_SEND_MULTIPLE.equals(action)){finish();return;}
        try{if(Intent.ACTION_SEND.equals(action)){Uri x=i.getParcelableExtra(Intent.EXTRA_STREAM);addUri(x);if(files.isEmpty()){CharSequence text=i.getCharSequenceExtra(Intent.EXTRA_TEXT);if(text!=null&&text.length()<=65536)sharedText=text.toString();}}
        else{ArrayList<Uri> all=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(all!=null&&all.size()<=16)for(Uri u:all)addUri(u);}
        ClipData clips=i.getClipData();if(files.isEmpty()&&clips!=null&&clips.getItemCount()<=16)for(int n=0;n<clips.getItemCount();n++)addUri(clips.getItemAt(n).getUri());}catch(Exception invalid){files.clear();sharedText=null;}
        sheet=new Dialog(this);sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);body=ui.col();body.setPadding(ui.dp(20),ui.dp(18),ui.dp(20),ui.dp(20));body.setBackground(ui.rounded(ui.bg,20));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.addView(body);sheet.setContentView(scroll);sheet.setOnDismissListener(d->{if(!staging)finish();});sheet.setCancelable(true);
        sheet.show();Window w=sheet.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);}
        if(files.isEmpty()&&(sharedText==null||sharedText.isEmpty())){ui.add(body,ui.text("Nothing to send",22,ui.ink,true),0);ui.add(body,ui.text("Choose up to 16 files or a text share in another app.",13,ui.muted,false),6);ui.add(body,ui.button("Close",false,this::finish),12);return;}
        ui.add(body,ui.text("Send to devices",22,ui.ink,true),0);state=ui.text("Finding approved devices…",14,ui.muted,false);ui.add(body,state,8);
        worker.submit(()->{for(Uri uri:files)selectedNames.add(label(uri));List<RelayRegistry.Device> dest=Collections.emptyList();String error="";try{identity=RelayLocal.identity(this);registry=RelayLocal.registry(this);if(identity!=null&&registry!=null){dest=registry.destinations(identity);try{connected=RelayLocal.endpoint(this)!=null;}catch(Exception ignored){connected=false;}}}catch(Exception e){error="Device registry unavailable.";}final List<RelayRegistry.Device> choices=dest;final String fail=error;runOnUiThread(()->{if(!alive)return;renderChoices(choices,fail);});});
    }
    private void addUri(Uri uri){if(uri!=null&&"content".equals(uri.getScheme())&&!files.contains(uri)&&files.size()<16)files.add(uri);}
    private String label(Uri uri){try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return RelayFileQueue.name(c.getString(0));}catch(Exception ignored){}return "Shared file";}
    private void renderChoices(List<RelayRegistry.Device> choices,String error){
        state.setText(error.isEmpty()?(files.isEmpty()?"Shared text":files.size()+" selected "+(files.size()==1?"file":"files")):error);
        for(String name:selectedNames)ui.add(body,ui.text(name,12,ui.muted,false),4);
        if(choices.isEmpty()){ui.add(body,ui.text("No approved receiving devices",16,ui.ink,true),18);ui.add(body,ui.text("Pair a device in Observatory first. Nothing has been read or sent.",13,ui.muted,false),6);
            ui.add(body,ui.button("Open device setup",true,()->{startActivity(new Intent(this,DeviceHubActivity.class));finish();}),12);
        }else{ui.add(body,ui.text("Choose a destination",16,ui.ink,true),18);for(RelayRegistry.Device d:choices){ui.add(body,ui.button(d.peer.name+" · "+d.kind,false,()->confirm(d)),8);}
            ui.add(body,ui.text("Encrypted files are sent only over an owner-approved connection; otherwise they stay queued.",13,ui.muted,false),10);}
        ui.add(body,ui.button("Cancel",false,this::finish),10);
    }
    private void confirm(RelayRegistry.Device d){
        new AlertDialog.Builder(this).setTitle("Send to "+d.peer.name+"?").setMessage("Encrypt the selected content for this approved device and send it if connected. Keep the encrypted queue until a trusted receipt is verified.")
            .setNegativeButton("Cancel",null).setPositiveButton(connected?"Encrypt & send":"Encrypt & queue",(a,b)->stage(d)).show();
    }
    private void stage(RelayRegistry.Device d){
        if(staging)return;staging=true;sheet.setCancelable(false);body.removeAllViews();ui.add(body,ui.text("Encrypting selected content",22,ui.ink,true),0);state=ui.text("Starting…",14,ui.muted,false);ui.add(body,state,12);
        worker.submit(()->{int count=0,uploaded=0,delivered=0;String err="";List<RelayFileQueue.Transfer> staged=new ArrayList<>();try{
            // Re-read owner registry immediately before opening selected content.
            RelayRegistry current=RelayLocal.registry(this);RelayCrypto.Identity self=RelayLocal.identity(this);RelayRegistry.Device target=null;
            for(RelayRegistry.Device x:current.destinations(self))if(x.peer.id.equals(d.peer.id)&&Arrays.equals(x.peer.exchange.getEncoded(),d.peer.exchange.getEncoded()))target=x;
            if(target==null)throw new SecurityException("Destination no longer approved.");
            File root=new File(getFilesDir(),"device-transfers");if(files.isEmpty()){try(InputStream in=new ByteArrayInputStream(RelayCrypto.bytes(sharedText))){staged.add(RelayFileQueue.stage(root,in,"Shared text.txt","text/plain","file",self,target.peer,this::progress));}count++;}
            else for(Uri u:files){try(InputStream in=getContentResolver().openInputStream(u)){if(in==null)throw new IOException("File access unavailable.");staged.add(RelayFileQueue.stage(root,in,label(u),getContentResolver().getType(u),"file",self,target.peer,this::progress));}count++;}
        }catch(Exception e){err="Some selected content could not be queued. Existing encrypted transfers remain intact.";}
        if(connected&&!staged.isEmpty()){try{RelayMobileSession relay=RelayMobileSession.connected(this);for(RelayFileQueue.Transfer t:staged){boolean ok=relay.retry(t,n->runOnUiThread(()->{if(alive&&staging&&state!=null)state.setText("Uploading · "+DeviceUi.size(n));}));uploaded++;if(ok)delivered++;}}catch(Exception e){err+=" Connection interrupted. Encrypted files retained for retry.";}}
        final int queued=count,committed=uploaded,receipts=delivered;final String failure=err;runOnUiThread(()->{if(!alive)return;staging=false;sheet.setCancelable(true);body.removeAllViews();ui.add(body,ui.text(queued==0?"Nothing queued":receipts==queued?"Verified delivery":committed>0?"Transfers submitted":"Encrypted and queued",22,ui.ink,true),0);ui.add(body,ui.text((queued-committed)+" queued · "+(committed-receipts)+" awaiting receipt · "+receipts+" verified"+(failure.isEmpty()?". Open Transfers for details.":". "+failure),14,ui.muted,false),8);ui.add(body,ui.button("View transfers",true,()->{startActivity(new Intent(this,RelayTransferActivity.class).putExtra("direction",1));finish();}),14);ui.add(body,ui.button("Done",false,this::finish),8);if(queued>receipts)notifyQueued(queued-receipts);});});
    }
    private void progress(long bytes){runOnUiThread(()->{if(alive&&staging&&state!=null)state.setText(DeviceUi.size(bytes)+" encrypted · processing selected file");});}
    private void notifyQueued(int n){try{NotificationManager m=getSystemService(NotificationManager.class);NotificationChannel ch=new NotificationChannel("observatory_transfers","Device transfers",NotificationManager.IMPORTANCE_LOW);ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);m.createNotificationChannel(ch);
        Intent open=new Intent(this,RelayTransferActivity.class).putExtra("direction",1);PendingIntent p=PendingIntent.getActivity(this,7460,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        int icon=getResources().getIdentifier("ic_observatory_status","drawable",getPackageName());m.notify(7460,new Notification.Builder(this,ch.getId()).setSmallIcon(icon==0?android.R.drawable.stat_sys_upload:icon).setContentTitle("Device transfers").setContentText(n+" encrypted file(s) awaiting verified delivery").setContentIntent(p).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build());
        }catch(Exception ignored){}}
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
}
