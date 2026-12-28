package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Size;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** Unified device tools. Real local records, explicit pairing and SAF permissions; no sample devices. */
public final class DeviceHubActivity extends Activity {
    private static final int EXPORT=7510,IMPORT=7511,MEDIA=7512,TRASH=7513;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private DeviceUi ui;private LinearLayout root,content,nav;private int tab,generation;private boolean alive=true,working=false;private String selectedDevice="",notice="";private Uri pendingTrash;
    private RelayCrypto.Identity self;private RelayRegistry registry;
    @Override public void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();if(b!=null){tab=b.getInt("tab");selectedDevice=b.getString("selected","");pendingTrash=b.getParcelable("trash");}else tab=Math.max(0,Math.min(2,getIntent().getIntExtra("tab",0)));
        root=ui.col();root.setPadding(ui.dp(18),ui.dp(8),ui.dp(18),ui.dp(12));root.setBackgroundColor(ui.bg);
        TextView back=ui.text("‹  Observatory",14,ui.green,true);back.setMinHeight(ui.dp(48));back.setGravity(Gravity.CENTER_VERTICAL);back.setOnClickListener(v->finish());back.setFocusable(true);ui.add(root,back,0);
        ui.add(root,ui.text("Devices",28,ui.ink,true),3);nav=new LinearLayout(this);String[] labels={"Devices","Media","Transfers"};for(int i=0;i<3;i++){final int k=i;Button btn=ui.button(labels[i],tab==i,()->{tab=k;render();});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);if(i>0)p.leftMargin=ui.dp(5);nav.addView(btn,p);}ui.add(root,nav,12);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);content=ui.col();content.setPadding(0,ui.dp(8),0,ui.dp(20));scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);render();
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putString("selected",selectedDevice);b.putParcelable("trash",pendingTrash);}
    @Override protected void onDestroy(){alive=false;generation++;worker.shutdown();super.onDestroy();}
    private void showNotice(String s){notice=s;render();}
    private void render(){
        if(!alive)return;for(int i=0;i<nav.getChildCount();i++){Button b=(Button)nav.getChildAt(i);b.setBackground(ui.rounded(i==tab?ui.green:ui.soft,12));b.setTextColor(i==tab?(ui.dark?0xff11251b:0xffffffff):ui.green);}final int ticket=++generation;content.removeAllViews();if(!notice.isEmpty())ui.add(content,ui.text(notice,13,ui.green,true),4);
        ui.add(content,ui.text("Opening local data…",13,ui.muted,false),8);
        final int target=tab;worker.submit(()->{RelayCrypto.Identity local=null;RelayRegistry reg=null;List<MediaShelf.Item> items=Collections.emptyList();List<RelayFileQueue.Transfer> transfers=Collections.emptyList();JSONObject phone=null;UnifiedStats remote=null;String error="";
            try{local=RelayLocal.identity(this);reg=RelayLocal.registry(this);if(target==1)items=MediaShelf.items(this);if(target==2)transfers=RelayFileQueue.list(new File(getFilesDir(),"device-transfers"));
                if(target==0&&local!=null){long now=System.currentTimeMillis();phone=Store.get(this).dashboardStrict(Store.startOfDay(now));if(reg!=null&&!selectedDevice.isEmpty()&&local!=null&&!selectedDevice.equals(local.peer.id)&&approved(reg,local))remote=RelayStatsCache.read(this,reg,reg.devices.get(selectedDevice),LocalDate.now().toString());}}
            catch(Exception e){error="Some local data could not be read. Existing records remain intact.";}
            final RelayCrypto.Identity id=local;final RelayRegistry rr=reg;final List<MediaShelf.Item> media=items;final List<RelayFileQueue.Transfer> queue=transfers;final JSONObject report=phone;final UnifiedStats stat=remote;final String fail=error;runOnUiThread(()->{if(!alive||ticket!=generation)return;self=id;registry=rr;content.removeAllViews();if(!notice.isEmpty())ui.add(content,ui.text(notice,13,ui.green,true),4);if(!fail.isEmpty())ui.add(content,ui.text(fail,13,ui.muted,false),4);if(target==0)devices(report,stat);else if(target==1)media(media);else transfers(queue);});
        });
    }
    private static boolean approved(RelayRegistry r,RelayCrypto.Identity i){try{return r!=null&&i!=null&&r.own(i)!=null;}catch(Exception e){return false;}}
    private void devices(JSONObject phone,UnifiedStats remote){
        LinearLayout summary=ui.card(content,6);ui.add(summary,ui.text("Your devices",18,ui.ink,true),0);
        if(self==null){ui.add(summary,ui.text("Create a local device identity before pairing. The private keys stay encrypted on this phone.",13,ui.muted,false),7);ui.add(summary,ui.button("Create phone identity",true,()->{if(working)return;working=true;worker.submit(()->{String message;try{RelayLocal.create(this);message="Phone identity created.";}catch(Exception e){message="Could not create device identity.";}final String msg=message;runOnUiThread(()->{working=false;showNotice(msg);});});}),12);return;}
        ui.add(summary,ui.text(registry==null?"Phone identity created · not paired":approved(registry,self)?"Owner registry verified · version "+registry.version:"Owner registry verified · this phone is no longer approved",13,ui.muted,false),7);
        ui.add(summary,ui.button("Export public device profile",false,()->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"observatory-device-profile.json").putExtra(Intent.EXTRA_LOCAL_ONLY,true),EXPORT)),12);
        ui.add(summary,ui.button("Import signed device registry",false,()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_LOCAL_ONLY,true),IMPORT)),7);
        ui.add(summary,ui.text("Confirm the owner fingerprint independently. No device is trusted from an unsigned file.",12,ui.muted,false),7);
        LinearLayout stats=ui.card(content,14);ui.add(stats,ui.text("Today · device stats",18,ui.ink,true),0);
        if(selectedDevice.isEmpty()||!approved(registry,self))selectedDevice=self.peer.id;
        ui.add(stats,ui.button("This phone",self.peer.id.equals(selectedDevice),()->{selectedDevice=self.peer.id;render();}),10);
        if(approved(registry,self))for(RelayRegistry.Device d:registry.devices.values())if(!d.revoked&&d.stats&&!d.peer.id.equals(self.peer.id))ui.add(stats,ui.button(d.peer.name+" · "+d.kind,d.peer.id.equals(selectedDevice),()->{selectedDevice=d.peer.id;render();}),6);
        if(selectedDevice.equals(self.peer.id)){JSONObject usage=phone==null?null:phone.optJSONObject("usage");Long ms=usage==null||!usage.optBoolean("usage_access")||usage.optLong("observed_events")<=0?null:usage.optLong("screen_on_ms_estimate");
            ui.add(stats,ui.text(duration(ms),32,ui.ink,true),18);ui.add(stats,ui.text("Observed Android screen time today",13,ui.muted,false),5);if(ms==null)ui.add(stats,ui.text("No usable local report yet.",13,ui.muted,false),4);
        }else if(remote==null)ui.add(stats,ui.text("No verified report received from this device for today.",14,ui.muted,false),14);
        else{ui.add(stats,ui.text(duration(remote.used),32,ui.ink,true),16);ui.add(stats,ui.text(remote.metric.equals("windows_foreground")?"Observed foreground activity":"Observed Android screen time",13,ui.muted,false),5);ui.add(stats,ui.text("Observed coverage "+duration(remote.observed)+" · unknown "+duration(remote.unknown),12,ui.muted,false),5);}
        ui.add(stats,ui.text("Device durations stay separate; overlapping usage is not added as unique time.",12,ui.muted,false),10);
        ui.add(content,ui.text("Live mesh / relay connection is not configured in this lab.",13,ui.muted,false),12);
    }
    private static String duration(Long ms){if(ms==null)return "—";long min=ms/60000;return min/60+"h "+min%60+"m";}
    private void media(List<MediaShelf.Item> list){
        LinearLayout access=ui.card(content,6);ui.add(access,ui.text("Media you choose",18,ui.ink,true),0);ui.add(access,ui.text("Only files selected in the Android picker are visible here. No background gallery scan.",13,ui.muted,false),6);ui.add(access,ui.button("Choose photos or videos",true,()->startActivityForResult(MediaShelf.picker(),MEDIA)),10);
        if(list.isEmpty()){ui.add(content,ui.text("No media handles granted yet.",14,ui.muted,false),16);return;}
        for(MediaShelf.Item item:list){LinearLayout card=ui.card(content,9);LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView thumb=new ImageView(this);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);thumb.setBackground(ui.rounded(ui.soft,8));row.addView(thumb,new LinearLayout.LayoutParams(ui.dp(64),ui.dp(64)));
            LinearLayout info=ui.col();LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=ui.dp(12);row.addView(info,ip);ui.add(info,ui.text(item.name,15,ui.ink,true),0);ui.add(info,ui.text((item.mime==null?"Access unavailable":item.mime)+(item.bytes==null?"":" · "+DeviceUi.size(item.bytes)),12,ui.muted,false),5);ui.add(card,row,0);
            if(item.mime!=null){worker.submit(()->{try{Bitmap bitmap=getContentResolver().loadThumbnail(item.uri,new Size(ui.dp(72),ui.dp(72)),null);runOnUiThread(()->{if(alive&&thumb.isAttachedToWindow())thumb.setImageBitmap(bitmap);});}catch(Exception ignored){}});ui.add(card,ui.button("Send to devices",false,()->{Intent send=new Intent(this,DeviceShareActivity.class).setAction(Intent.ACTION_SEND).setType(item.mime).putExtra(Intent.EXTRA_STREAM,item.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(send);}),8);}
            ui.add(card,ui.button("Remove from shelf (keep file)",false,()->worker.submit(()->{try{MediaShelf.remove(this,item.uri);runOnUiThread(()->showNotice("Media removed from shelf, original kept."));}catch(Exception e){runOnUiThread(()->showNotice("Could not remove media handle."));}})),6);
            if(Build.VERSION.SDK_INT>=30&&item.mime!=null)ui.add(card,ui.button("Move original to trash",false,()->trash(item.uri)),6);
        }
    }
    private void trash(Uri uri){
        Uri media=MediaShelf.mediaUri(this,uri);if(media==null){showNotice("Android cannot request trash for this provider. Original file unchanged.");return;}
        new AlertDialog.Builder(this).setTitle("Move original to trash?").setMessage("Android will ask you to confirm this change. The file is not silently removed.").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->{try{PendingIntent p=MediaStore.createTrashRequest(getContentResolver(),Collections.singletonList(media),true);pendingTrash=uri;startIntentSenderForResult(p.getIntentSender(),TRASH,null,0,0,0);}catch(Exception e){pendingTrash=null;showNotice("Could not open Android trash confirmation.");}}).show();
    }
    private void transfers(List<RelayFileQueue.Transfer> list){
        LinearLayout c=ui.card(content,6);ui.add(c,ui.text("Pending transfers",18,ui.ink,true),0);ui.add(c,ui.text("Encrypted queue persists on this phone. Live relay is not configured; no delivery is claimed.",13,ui.muted,false),6);
        if(list.isEmpty())ui.add(c,ui.text("No queued files.",14,ui.muted,false),12);
        for(RelayFileQueue.Transfer t:list){LinearLayout row=ui.card(content,8);String label=registry!=null&&registry.devices.containsKey(t.to())?registry.devices.get(t.to()).peer.name:"Approved device";ui.add(row,ui.text(label,15,ui.ink,true),0);ui.add(row,ui.text(DeviceUi.size(t.ciphertextBytes())+" · "+(t.accepted()?"Receipt verified":t.committed()?"Awaiting receipt":"Queued locally"),13,ui.muted,false),5);if(!t.accepted())ui.add(row,ui.button("Retry (connection required)",false,()->showNotice("No live relay is connected. Encrypted queue retained.")),8);}
        ui.add(content,ui.text("Incoming",17,ui.ink,true),16);ui.add(content,ui.text("No authenticated incoming transfer. A receiver will verify the sender, ciphertext and durable receipt before presenting a file.",13,ui.muted,false),6);
    }
    private static String readSmall(InputStream in,int max)throws IOException{if(in==null)throw new IOException("Cannot read file");try(InputStream source=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n,total=0;while((n=source.read(b))!=-1){if(n==0)continue;total+=n;if(total>max)throw new IOException("File too large");out.write(b,0,n);}return out.toString("UTF-8");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(request==TRASH){Uri selected=pendingTrash;pendingTrash=null;if(result==RESULT_OK&&selected!=null)worker.submit(()->{try{MediaShelf.remove(this,selected);}catch(Exception ignored){}runOnUiThread(()->showNotice("Android confirmed the trash action."));});return;}
        if(result!=RESULT_OK||data==null)return;
        if(request==MEDIA){worker.submit(()->{String s;try{s=MediaShelf.add(this,data)+" media handle(s) added.";}catch(Exception e){s="Could not retain the selected permissions.";}final String m=s;runOnUiThread(()->showNotice(m));});return;}
        Uri uri=data.getData();if(uri==null||!"content".equals(uri.getScheme()))return;
        if(request==EXPORT){worker.submit(()->{String s;try{RelayCrypto.Identity i=RelayLocal.identity(this);if(i==null)throw new IOException();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();JSONObject p=RelayCrypto.peerJson(i.peer);p.remove("identity_id");out.write(RelayCrypto.bytes(p.toString()));}s="Public device profile saved. No private keys exported.";}catch(Exception e){s="Could not export public profile.";}final String m=s;runOnUiThread(()->showNotice(m));});}
        if(request==IMPORT){worker.submit(()->{try{JSONObject envelope=new JSONObject(readSmall(getContentResolver().openInputStream(uri),128*1024));runOnUiThread(()->confirmRegistry(envelope));}catch(Exception e){runOnUiThread(()->showNotice("Invalid signed registry file."));}});}
    }
    private void confirmRegistry(JSONObject envelope){
        if(!alive)return;EditText input=new EditText(this);input.setSingleLine(true);input.setHint("Owner SHA-256 fingerprint");input.setText(registry==null?"":registry.fingerprint);input.setEnabled(registry==null);
        LinearLayout panel=ui.col();panel.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),0);ui.add(panel,ui.text("Compare this fingerprint with the owner's verified pairing screen, not the file itself.",13,ui.muted,false),0);ui.add(panel,input,8);
        new AlertDialog.Builder(this).setTitle("Verify device registry").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Verify",(d,w)->{String fp=input.getText().toString().trim();worker.submit(()->{String s;try{RelayLocal.importRegistry(this,envelope,fp);s="Signed registry verified.";}catch(Exception e){s="Registry rejected. Your existing pairing was not changed.";}final String m=s;runOnUiThread(()->showNotice(m));});}).show();
    }
}
