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
    private static final int MEDIA=7512,TRASH=7513;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private DeviceUi ui;private LinearLayout root,content,nav;private int tab,generation;private boolean alive=true,working=false;private String selectedDevice="",notice="";private LocalDate statsDay=LocalDate.now();private Uri pendingTrash;
    private RelayCrypto.Identity self;private RelayRegistry registry;
    @Override public void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();if(b!=null){tab=b.getInt("tab");selectedDevice=b.getString("selected","");pendingTrash=b.getParcelable("trash");statsDay=LocalDate.parse(b.getString("stats_day",LocalDate.now().toString()));}else tab=Math.max(0,Math.min(2,getIntent().getIntExtra("tab",0)));if(tab==2){startActivity(new Intent(this,RelayTransferActivity.class));finish();return;}
        root=ui.col();root.setPadding(ui.dp(18),ui.dp(8),ui.dp(18),ui.dp(12));root.setBackgroundColor(ui.bg);
        TextView back=ui.text("‹  Observatory",14,ui.green,true);back.setMinHeight(ui.dp(48));back.setGravity(Gravity.CENTER_VERTICAL);back.setOnClickListener(v->finish());back.setFocusable(true);ui.add(root,back,0);
        ui.add(root,ui.text("Devices",28,ui.ink,true),3);nav=new LinearLayout(this);String[] labels={"Devices","Media","Transfers"};for(int i=0;i<3;i++){final int k=i;Button btn=ui.button(labels[i],tab==i,()->{if(k==2){startActivity(new Intent(this,RelayTransferActivity.class));return;}tab=k;render();});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);if(i>0)p.leftMargin=ui.dp(5);nav.addView(btn,p);}ui.add(root,nav,12);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);content=ui.col();content.setPadding(0,ui.dp(8),0,ui.dp(20));scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);render();
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putString("selected",selectedDevice);b.putParcelable("trash",pendingTrash);b.putString("stats_day",statsDay.toString());}
    @Override protected void onResume(){super.onResume();if(nav!=null)render();}
    @Override protected void onDestroy(){alive=false;generation++;worker.shutdown();super.onDestroy();}
    private void showNotice(String s){notice=s;render();}
    private void render(){
        if(!alive)return;for(int i=0;i<nav.getChildCount();i++){Button b=(Button)nav.getChildAt(i);b.setBackground(ui.rounded(i==tab?ui.green:ui.soft,12));b.setTextColor(i==tab?(ui.dark?0xff11251b:0xffffffff):ui.green);}final int ticket=++generation;content.removeAllViews();if(!notice.isEmpty())ui.add(content,ui.text(notice,13,ui.green,true),4);
        ui.add(content,ui.text("Opening local data…",13,ui.muted,false),8);
        final int target=tab;final LocalDate selectedDay=statsDay;final String deviceId=selectedDevice;worker.submit(()->{RelayCrypto.Identity local=null;RelayRegistry reg=null;List<MediaShelf.Item> items=Collections.emptyList();List<RelayFileQueue.Transfer> transfers=Collections.emptyList();JSONObject phone=null;SignedStats remote=null;String error="";
            try{local=RelayLocal.identity(this);reg=RelayLocal.registry(this);if(target==1)items=MediaShelf.items(this);if(target==2)transfers=RelayFileQueue.list(new File(getFilesDir(),"device-transfers"));
                if(target==0&&local!=null){long start=selectedDay.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();if(deviceId.isEmpty()||deviceId.equals(local.peer.id))phone=Store.get(this).dashboardStrict(start);else if(reg!=null&&approved(reg,local))remote=RelayStatsCache.read(this,reg,local,reg.devices.get(deviceId),selectedDay.toString());}}
            catch(Exception e){error="Some local data could not be read. Existing records remain intact.";}
            final RelayCrypto.Identity id=local;final RelayRegistry rr=reg;final List<MediaShelf.Item> media=items;final List<RelayFileQueue.Transfer> queue=transfers;final JSONObject report=phone;final SignedStats stat=remote;final String fail=error;runOnUiThread(()->{if(!alive||ticket!=generation)return;self=id;registry=rr;content.removeAllViews();if(!notice.isEmpty())ui.add(content,ui.text(notice,13,ui.green,true),4);if(!fail.isEmpty())ui.add(content,ui.text(fail,13,ui.muted,false),4);if(target==0)devices(report,stat);else if(target==1)media(media);});
        });
    }
    private static boolean approved(RelayRegistry r,RelayCrypto.Identity i){try{return r!=null&&i!=null&&r.own(i)!=null;}catch(Exception e){return false;}}
    private void devices(JSONObject phone,SignedStats remote){
        LinearLayout summary=ui.card(content,6);ui.add(summary,ui.text("Your devices",18,ui.ink,true),0);
        if(self==null){ui.add(summary,ui.text("Pair using a short-lived owner-signed invitation. Keys stay encrypted on this phone.",13,ui.muted,false),7);ui.add(summary,ui.button("Connect device",true,()->startActivity(new Intent(this,RelayPairActivity.class))),10);ui.add(summary,ui.button("Create phone identity",true,()->{if(working)return;working=true;worker.submit(()->{String message;try{RelayLocal.create(this);message="Phone identity created.";}catch(Exception e){message="Could not create device identity.";}final String msg=message;runOnUiThread(()->{working=false;showNotice(msg);});});}),12);return;}
        ui.add(summary,ui.text(registry==null?"Phone identity created · not paired":approved(registry,self)?"Owner registry verified · version "+registry.version:"Owner registry verified · this phone is no longer approved",13,ui.muted,false),7);
        ui.add(summary,ui.button("Connect or manage relay",true,()->startActivity(new Intent(this,RelayPairActivity.class))),12);
        ui.add(summary,ui.button("Audio journal",false,()->startActivity(new Intent(this,AudioJournalActivity.class))),7);

        ui.add(summary,ui.text("Confirm the owner fingerprint independently. No device is trusted from an unsigned file.",12,ui.muted,false),7);
        LinearLayout stats=ui.card(content,14);ui.add(stats,ui.text("Device stats · "+statsDay,18,ui.ink,true),0);
        LinearLayout dates=new LinearLayout(this);Button prev=ui.button("Previous day",false,()->{if(!working){statsDay=statsDay.minusDays(1);render();}}),next=ui.button("Next day",false,()->{if(!working&&statsDay.isBefore(LocalDate.now())){statsDay=statsDay.plusDays(1);render();}});
        dates.addView(prev,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams nextParams=new LinearLayout.LayoutParams(0,-2,1);nextParams.leftMargin=ui.dp(6);dates.addView(next,nextParams);ui.add(stats,dates,8);prev.setEnabled(!working);next.setEnabled(!working&&statsDay.isBefore(LocalDate.now()));
        if(selectedDevice.isEmpty()||!approved(registry,self))selectedDevice=self.peer.id;
        ui.add(stats,ui.button("This phone",self.peer.id.equals(selectedDevice),()->{if(!working){selectedDevice=self.peer.id;render();}}),10);
        if(approved(registry,self))for(RelayRegistry.Device d:registry.devices.values())if(!d.revoked&&d.stats&&d.send&&"desktop".equals(d.kind)&&!d.peer.id.equals(self.peer.id))ui.add(stats,ui.button(d.peer.name+" · "+d.kind,d.peer.id.equals(selectedDevice),()->{if(!working){selectedDevice=d.peer.id;render();}}),6);
        if(selectedDevice.equals(self.peer.id)){JSONObject usage=phone==null?null:phone.optJSONObject("usage");Long ms=usage==null||!usage.optBoolean("usage_access")||usage.optLong("observed_events")<=0?null:usage.optLong("screen_on_ms_estimate");
            ui.add(stats,ui.text(duration(ms),32,ui.ink,true),18);ui.add(stats,ui.text("Observed Android screen time",13,ui.muted,false),5);if(ms==null)ui.add(stats,ui.text("No usable local report yet.",13,ui.muted,false),4);
        }else if(remote==null)ui.add(stats,ui.text("No verified report received from this device for this day.",14,ui.muted,false),14);
        else{UnifiedStats day=remote.base;
            ui.add(stats,ui.text(duration(day.used),32,ui.ink,true),16);ui.add(stats,ui.text("Observed Windows foreground activity",13,ui.muted,false),5);
            ui.add(stats,ui.text("Observed coverage "+duration(day.observed)+" · unknown "+duration(day.unknown),13,ui.muted,false),5);
            ui.add(stats,ui.text("Idle "+duration(day.idle)+" · locked "+duration(day.locked),13,ui.muted,false),5);
            ui.add(stats,ui.text("Verified report · "+day.timezone+" · rev "+day.revision,12,ui.muted,false),6);
            if(remote.apps!=null){ui.add(stats,ui.text("Shared app activity",16,ui.ink,true),13);for(SignedStats.App a:remote.apps)ui.add(stats,ui.text(a.label+" · "+duration(a.ms),13,ui.muted,false),5);if(remote.appsTruncated)ui.add(stats,ui.text("Some app rows omitted by the sender.",12,ui.muted,false),5);}
            else ui.add(stats,ui.text("App details not shared.",12,ui.muted,false),6);
            if(remote.health!=null){JSONObject h=remote.health;ui.add(stats,ui.text("Shared device health",16,ui.ink,true),13);
                if(!h.isNull("battery_percent"))ui.add(stats,ui.text("Battery "+h.optLong("battery_percent")+"%",13,ui.muted,false),5);
                if(!h.isNull("memory_available_bytes"))ui.add(stats,ui.text("Available memory "+DeviceUi.size(h.optLong("memory_available_bytes")),13,ui.muted,false),5);
                if(!h.isNull("storage_free_bytes"))ui.add(stats,ui.text("Free storage "+DeviceUi.size(h.optLong("storage_free_bytes")),13,ui.muted,false),5);}
        }
        if(approved(registry,self)&&!selectedDevice.equals(self.peer.id)){RelayRegistry.Device peer=registry.devices.get(selectedDevice);
            if(peer!=null&&!peer.revoked&&peer.stats&&peer.send&&"desktop".equals(peer.kind)){Button receive=ui.button("Check and receive selected day",true,this::receiveDay);receive.setEnabled(!working);ui.add(stats,receive,12);ui.add(stats,ui.text("Downloads signed summaries only for the selected desktop and date.",12,ui.muted,false),4);}}

        if(approved(registry,self))ui.add(stats,ui.button("Share day summary with desktop",false,()->startActivity(new Intent(this,StatsExportActivity.class))),10);
        ui.add(stats,ui.text("Device durations stay separate; overlapping usage is not added as unique time.",12,ui.muted,false),10);
        ui.add(content,ui.text("Relay connection is managed in Connect or manage relay.",13,ui.muted,false),12);
    }
    private void receiveDay(){if(working||selectedDevice.isEmpty())return;String id=selectedDevice,date=statsDay.toString();working=true;notice="Checking selected desktop and date…";render();worker.submit(()->{String status;try{int n=RelayMobileSession.connected(this).receiveStatsDay(id,date);status=n==0?"No matching summary waiting. Saved summaries remain available.":n+" signed summary transfer(s) verified and stored."; }catch(Exception e){status="Could not complete selected summary receive. Verified saved summaries remain intact; try again.";}final String message=status;runOnUiThread(()->{if(alive){working=false;showNotice(message);}});});}
    private static String duration(Long ms){if(ms==null)return "—";long min=ms/60000;return min/60+"h "+min%60+"m";}
    private void media(List<MediaShelf.Item> list){
        LinearLayout access=ui.card(content,6);ui.add(access,ui.text("Media you choose",18,ui.ink,true),0);ui.add(access,ui.text("Only files selected in the Android picker are visible here. No background gallery scan.",13,ui.muted,false),6);ui.add(access,ui.button("Choose photos or videos",true,()->startActivityForResult(MediaShelf.picker(),MEDIA)),10);ui.add(access,ui.button("Share folder with desktop",false,()->startActivity(new Intent(this,MediaShareActivity.class))),8);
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
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(request==TRASH){Uri selected=pendingTrash;pendingTrash=null;if(result==RESULT_OK&&selected!=null)worker.submit(()->{try{MediaShelf.remove(this,selected);}catch(Exception ignored){}runOnUiThread(()->showNotice("Android confirmed the trash action."));});return;}
        if(result!=RESULT_OK||data==null)return;
        if(request==MEDIA){worker.submit(()->{String s;try{s=MediaShelf.add(this,data)+" media handle(s) added.";}catch(Exception e){s="Could not retain the selected permissions.";}final String m=s;runOnUiThread(()->showNotice(m));});return;}
    }
}
