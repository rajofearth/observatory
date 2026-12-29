package dev.observatory.probe;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Owner grants exactly one read-only local folder to one enrolled desktop, with explicit ops. */
public final class MediaShareActivity extends Activity {
    private static final int FOLDER=7811;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private DeviceUi ui;private LinearLayout body;private TextView status;
    private boolean alive=true,busy=false,thumb=false,range=false,navigate=false;private String peer="",notice="";
    private MediaBrowseStore.Scope scope;private boolean stored=false;private List<RelayRegistry.Device> desktops=Collections.emptyList();
    @Override public void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();if(b!=null){peer=b.getString("peer","");thumb=b.getBoolean("thumb");range=b.getBoolean("range");navigate=b.getBoolean("navigate");}
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(ui.bg);scroll.setFillViewport(true);LinearLayout all=ui.col();all.setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(20));all.setBackgroundColor(ui.bg);scroll.addView(all);
        ui.add(all,ui.button("‹  Media",false,this::finish),0);ui.add(all,ui.text("Share gallery",28,ui.ink,true),12);
        status=ui.text("Opening local sharing settings…",14,ui.muted,false);ui.add(all,status,8);body=ui.col();ui.add(all,body,10);setContentView(scroll);reload();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("peer",peer);b.putBoolean("thumb",thumb);b.putBoolean("range",range);b.putBoolean("navigate",navigate);}
    @Override protected void onResume(){super.onResume();if(body!=null)reload();}
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
    private void show(String text){notice=text;status.setText(text);}
    private void reload(){if(!alive)return;worker.submit(()->{MediaBrowseStore.Scope s=null;boolean exists=MediaBrowseStore.hasStored(this);List<RelayRegistry.Device> peers=new ArrayList<>();
        try{s=MediaBrowseStore.load(this);RelayRegistry r=RelayLocal.registry(this);RelayCrypto.Identity i=RelayLocal.identity(this);if(r!=null&&i!=null){RelayRegistry.Device own=r.own(i);if(own.send&&own.receive)for(RelayRegistry.Device d:r.destinations(i))if("desktop".equals(d.kind)&&d.send)peers.add(d);}}catch(Exception ignored){}
        final MediaBrowseStore.Scope g=s;final boolean e=exists;final List<RelayRegistry.Device> list=peers;runOnUiThread(()->{if(alive){scope=g;stored=e;desktops=list;busy=false;render();}});});}
    private void render(){if(!alive)return;body.removeAllViews();status.setText(notice.isEmpty()?(scope!=null?"Sharing enabled for one desktop.":stored?"Previous grant expired or unavailable.":"Nothing shared with your desktop."):notice);
        if(scope!=null){
            LinearLayout c=ui.card(body,0);ui.add(c,ui.text("Active read-only access",18,ui.ink,true),0);
            String label="Approved desktop";for(RelayRegistry.Device d:desktops)if(d.peer.id.equals(scope.grant.to))label=d.peer.name;
            ui.add(c,ui.text(label,20,ui.green,true),8);String folder=android.provider.DocumentsContract.getTreeDocumentId(scope.tree);int cut=Math.max(folder.lastIndexOf('/'),folder.lastIndexOf(':'));ui.add(c,ui.text("Folder: "+RelayFileQueue.name(folder.substring(cut+1)),14,ui.ink,false),6);
            long left=Math.max(0,(scope.grant.expires-System.currentTimeMillis())/60000);ui.add(c,ui.text("Expires in "+left/60+"h "+left%60+"m · one selected folder",13,ui.muted,false),6);
            ui.add(c,ui.text("Catalog"+(scope.grant.ops.contains("navigate")?" · nested folders":"")+(scope.grant.ops.contains("thumbnail")?" · thumbnails":"")+(scope.grant.ops.contains("range")?" · file ranges":""),14,ui.ink,false),10);
            Button publish=ui.button("Publish grant to desktop",true,()->work("Publishing encrypted grant…",()->{boolean delivered=new MediaBrowseController(this).publish();return delivered?"Grant receipt verified.":"Grant sent or queued. Desktop must acknowledge it.";}));publish.setEnabled(!busy);ui.add(c,publish,12);
            Button serve=ui.button("Respond to media requests",false,()->work("Checking signed media requests…",()->{int n=new MediaBrowseController(this).process();return n==0?"No approved new requests.":n+" response(s) encrypted; open Transfers for delivery status.";}));serve.setEnabled(!busy);ui.add(c,serve,8);
            ui.add(c,ui.text("Manual response or visible sharing session. Only signed requests from the approved desktop can read the folder. File bytes require download permission.",13,ui.muted,false),8);
            Button auto=ui.button(MediaBrowseService.running?"Stop sharing session":"Start 1-hour sharing session",false,()->{
                if(MediaBrowseService.running){stopService(new Intent(this,MediaBrowseService.class));show("Sharing session stopped.");body.postDelayed(this::reload,300);}
                else{try{startForegroundService(new Intent(this,MediaBrowseService.class).setAction("START"));show("Starting visible session. Stop from the notification at any time.");body.postDelayed(this::reload,300);}catch(RuntimeException e){show("Could not start the session.");}}
            });auto.setEnabled(!busy);ui.add(c,auto,8);
            ui.add(body,ui.button("Revoke folder access",false,()->work("Revoking locally…",()->{stopService(new Intent(this,MediaBrowseService.class));return MediaBrowseController.revoke(this)+" Unsent media responses blocked; received files cannot be recalled.";})),16);
        }else if(stored){
            ui.add(body,ui.text("The old grant is expired, revoked by the owner, or no longer readable. No new data can be served.",14,ui.muted,false),4);
            ui.add(body,ui.button("Clear expired grant",true,()->work("Clearing grant…",()->{MediaBrowseStore.revoke(this);return "Previous grant cleared.";})),12);
        }else{
            LinearLayout c=ui.card(body,0);ui.add(c,ui.text("Choose a desktop",18,ui.ink,true),0);
            if(desktops.isEmpty()){ui.add(c,ui.text("Pair a desktop with send and receive permission first.",14,ui.muted,false),8);ui.add(c,ui.button("Connect devices",true,()->startActivity(new Intent(this,RelayPairActivity.class))),12);return;}
            for(RelayRegistry.Device d:desktops){Button b=ui.button(d.peer.name,d.peer.id.equals(peer),()->{peer=d.peer.id;render();});b.setEnabled(!busy);ui.add(c,b,8);}
            LinearLayout opts=ui.card(body,12);ui.add(opts,ui.text("Allow for 24 hours",18,ui.ink,true),0);ui.add(opts,ui.text("Read-only catalog of photos and videos within one selected local folder. Subfolders are excluded unless you explicitly allow navigation.",13,ui.muted,false),6);
            CheckBox n=new CheckBox(this);n.setText("Allow browsing subfolders");n.setTextColor(ui.ink);n.setChecked(navigate);n.setMinHeight(ui.dp(48));n.setOnCheckedChangeListener((v,x)->navigate=x);ui.add(opts,n,8);
            CheckBox t=new CheckBox(this);t.setText("Allow small thumbnails");t.setTextColor(ui.ink);t.setChecked(thumb);t.setMinHeight(ui.dp(48));t.setOnCheckedChangeListener((v,x)->thumb=x);ui.add(opts,t,8);
            CheckBox r=new CheckBox(this);r.setText("Allow file download ranges");r.setTextColor(ui.ink);r.setChecked(range);r.setMinHeight(ui.dp(48));r.setOnCheckedChangeListener((v,x)->range=x);ui.add(opts,r,4);
            ui.add(opts,ui.text("File downloads are off by default. No delete, rename or trash access.",12,ui.muted,false),8);
            Button choose=ui.button("Choose read-only media folder",true,()->{if(!busy&&!peer.isEmpty())startActivityForResult(MediaBrowseStore.picker(),FOLDER);});choose.setEnabled(!busy&&!peer.isEmpty());ui.add(body,choose,16);
        }
    }
    interface Task {String run()throws Exception;}
    private void work(String progress,Task task){if(busy)return;busy=true;show(progress);render();worker.submit(()->{String result;try{result=task.run();}catch(Exception e){result="Could not complete the action. Existing local files remain unchanged.";}final String m=result;runOnUiThread(()->{if(alive){show(m);reload();}});});}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=FOLDER||result!=RESULT_OK||data==null||busy||peer.isEmpty())return;
        String selected=peer;boolean allowThumb=thumb,allowRange=range,allowNavigate=navigate;
        work("Saving read-only grant…",()->{MediaBrowseStore.create(this,data,selected,allowThumb,allowRange,allowNavigate);return "Folder access granted locally. Publish it to your chosen desktop.";});}
}
