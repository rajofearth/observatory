package dev.observatory.probe;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.view.Gravity;
import android.widget.*;
import android.content.res.ColorStateList;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** One-time explicit Android→paired desktop daily summary sharing. */
public final class StatsExportActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private DeviceUi ui;private LinearLayout body,devices;private TextView dayLabel,status;private Button send;private CheckBox apps;private RadioGroup choices;
    private LocalDate day;private boolean alive=true,busy=false;private String desktop="";
    @Override public void onCreate(Bundle state){super.onCreate(state);ui=new DeviceUi(this);ui.bars();
        day=state==null?LocalDate.now():LocalDate.parse(state.getString("day",LocalDate.now().toString()));
        ScrollView scroll=new ScrollView(this);body=ui.col();body.setPadding(ui.dp(18),ui.dp(8),ui.dp(18),ui.dp(24));body.setBackgroundColor(ui.bg);scroll.addView(body);setContentView(scroll);
        ui.add(body,ui.button("‹  Devices",false,this::finish),0);ui.add(body,ui.text("Share day summary",28,ui.ink,true),10);
        ui.add(body,ui.text("Send one encrypted, signed summary from this phone to one approved desktop. No continuous sharing is enabled.",14,ui.muted,false),8);
        LinearLayout dateCard=ui.card(body,16);ui.add(dateCard,ui.text("Report day",16,ui.ink,true),0);
        dayLabel=ui.text(day.toString(),22,ui.ink,true);dayLabel.setGravity(Gravity.CENTER);ui.add(dateCard,dayLabel,8);
        LinearLayout controls=new LinearLayout(this);Button prev=ui.button("Previous day",false,()->changeDay(-1)),next=ui.button("Next day",false,()->changeDay(1));
        controls.addView(prev,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);controls.addView(next,p);ui.add(dateCard,controls,8);
        LinearLayout scope=ui.card(body,12);ui.add(scope,ui.text("Included",16,ui.ink,true),0);
        ui.add(scope,ui.text("Observed screen time and coverage, steps and step-distance estimate, battery, memory, storage and total network use when available. Missing measurements remain unknown.",13,ui.muted,false),7);
        apps=new CheckBox(this);apps.setText("Include app names and observed usage");apps.setTextColor(ui.ink);apps.setButtonTintList(ColorStateList.valueOf(ui.green));apps.setChecked(false);ui.add(scope,apps,6);
        ui.add(scope,ui.text("Private coordinates, call names, phone numbers, notification contents, file paths and raw event histories are never included.",13,ui.muted,false),7);
        devices=ui.card(body,12);ui.add(devices,ui.text("Choose an approved desktop",16,ui.ink,true),0);
        status=ui.text("Opening paired device list…",13,ui.muted,false);ui.add(body,status,14);
        send=ui.button("Send selected summary",true,this::send);send.setEnabled(false);ui.add(body,send,10);
        ui.add(body,ui.button("Open transfers",false,()->startActivity(new Intent(this,RelayTransferActivity.class).putExtra("direction",1))),8);
        load();
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("day",day.toString());}
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
    private void changeDay(int delta){if(busy)return;LocalDate d=day.plusDays(delta);if(d.isAfter(LocalDate.now())||d.isBefore(LocalDate.of(2000,1,1)))return;day=d;dayLabel.setText(day.toString());}
    private void load(){worker.submit(()->{List<RelayRegistry.Device> peers=new ArrayList<>();String msg;try{RelayRegistry r=RelayLocal.registry(this);RelayCrypto.Identity i=RelayLocal.identity(this);if(r!=null&&i!=null)for(RelayRegistry.Device candidate:r.devices.values())try{peers.add(StatsExportProtocol.destination(r,i,candidate.peer.id));}catch(SecurityException ignored){}msg=peers.isEmpty()?"No approved summary recipient. Pair a desktop with stats access first.":"Select the desktop that should receive this day.";
        }catch(Exception e){msg="Could not verify paired devices. Nothing was shared.";}final String notice=msg;runOnUiThread(()->{if(!alive)return;status.setText(notice);RadioGroup group=new RadioGroup(this);choices=group;for(RelayRegistry.Device d:peers){RadioButton b=new RadioButton(this);b.setId(android.view.View.generateViewId());b.setText(d.peer.name);b.setTextColor(ui.ink);b.setTag(d.peer.id);b.setButtonTintList(ColorStateList.valueOf(ui.green));group.addView(b);}group.setOnCheckedChangeListener((g,id)->{if(busy)return;RadioButton b=g.findViewById(id);desktop=b==null?"":(String)b.getTag();send.setEnabled(!desktop.isEmpty());});ui.add(devices,group,8);});});}
    private void setChoicesEnabled(boolean enabled){if(choices!=null)for(int n=0;n<choices.getChildCount();n++)choices.getChildAt(n).setEnabled(enabled);}
    private void send(){if(busy||desktop.isEmpty())return;busy=true;send.setEnabled(false);apps.setEnabled(false);setChoicesEnabled(false);final String date=day.toString(),to=desktop;final boolean withApps=apps.isChecked();status.setText("Reading the saved report and encrypting…");
        worker.submit(()->{String msg;RelayFileQueue.Transfer t=null;try{t=StatsExport.stage(this,date,to,withApps);boolean delivered=RelayMobileSession.connected(this).retry(t,n->runOnUiThread(()->{if(alive)status.setText("Uploading encrypted summary · "+DeviceUi.size(n));}));msg=delivered?"Desktop receipt verified.":"Summary uploaded. Awaiting verified desktop receipt.";}catch(Exception e){msg=t==null?"Could not prepare that day. Check its local report and pairing; nothing queued.":"Encrypted summary queued. Open Transfers to retry or check its signed receipt.";}final String result=msg;runOnUiThread(()->{if(!alive)return;busy=false;apps.setEnabled(true);setChoicesEnabled(true);send.setEnabled(!desktop.isEmpty());status.setText(result);});});
    }
}
