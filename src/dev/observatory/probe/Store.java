package dev.observatory.probe;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import android.os.StatFs;

final class Store extends SQLiteOpenHelper {
    private static Store singleton;
    private final Context ctx;
    static final String PREF="observatory_state";
    static final String KEY="observatory-v1-local";
    private SecretKey key;
    private static final ExecutorService EVENTS=Executors.newSingleThreadExecutor();
    private long lastFreeCheck;private boolean enoughFree=true;
    static synchronized Store get(Context c){if(singleton==null)singleton=new Store(c.getApplicationContext());return singleton;}
    private Store(Context c){super(c,"observatory.db",null,1);ctx=c;setWriteAheadLoggingEnabled(true);}
    static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static boolean active(Context c){return pref(c).getBoolean("active",false);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE events(id TEXT PRIMARY KEY,kind TEXT NOT NULL,ts INTEGER NOT NULL,payload TEXT NOT NULL)");d.execSQL("CREATE INDEX event_kind_time ON events(kind,ts)");d.execSQL("CREATE TABLE outbox(id TEXT PRIMARY KEY,kind TEXT NOT NULL,day TEXT NOT NULL,payload TEXT NOT NULL,created INTEGER NOT NULL,acked INTEGER NOT NULL DEFAULT 0,attempts INTEGER NOT NULL DEFAULT 0)");}
    @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV){throw new IllegalStateException("Unsupported migration");}
    private synchronized SecretKey key() throws Exception {if(key!=null)return key;KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(KEY)){KeyGenerator k=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");k.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());k.generateKey();}key=(SecretKey)ks.getKey(KEY,null);return key;}
    synchronized String seal(String text) throws Exception {Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());return Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+"."+Base64.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);}
    synchronized String open(String b) throws Exception {String[] a=b.split("\\.",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(a[0],Base64.NO_WRAP)));return new String(c.doFinal(Base64.decode(a[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);}
    static void put(JSONObject o,String k,Object v){try{o.put(k,v==null?JSONObject.NULL:v);}catch(JSONException ignored){}}
    static JSONObject obj(Object... pairs){JSONObject o=new JSONObject();for(int i=0;i+1<pairs.length;i+=2)put(o,(String)pairs[i],pairs[i+1]);return o;}
    static String hash(String s){try{byte[] a=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));StringBuilder x=new StringBuilder();for(byte b:a)x.append(String.format(Locale.ROOT,"%02x",b&255));return x.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    void addAsync(String kind,long ts,JSONObject data){EVENTS.submit(()->{if(active(ctx)||"diagnostic".equals(kind))add(kind,ts,data);});}
    void addAsync(String kind,long ts,String id,JSONObject data){EVENTS.submit(()->{if(active(ctx))add(kind,ts,id,data);});}
    synchronized void add(String kind,long ts,JSONObject data){add(kind,ts,UUID.randomUUID().toString(),data);}
    synchronized void add(String kind,long ts,String id,JSONObject data){try{long now=System.currentTimeMillis();if(now-lastFreeCheck>60000){enoughFree=new StatFs(ctx.getFilesDir().getAbsolutePath()).getAvailableBytes()>268435456L;lastFreeCheck=now;}if(!enoughFree&&!"diagnostic".equals(kind)){pref(ctx).edit().putString("last_error","Storage critically low; sampling paused").apply();return;}ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("ts",ts);v.put("payload",seal(data.toString()));getWritableDatabase().insertWithOnConflict("events",null,v,SQLiteDatabase.CONFLICT_IGNORE);}catch(Exception e){pref(ctx).edit().putString("last_error","store:"+e.getClass().getSimpleName()).apply();}}
    static final class Event {final String kind,id;final long ts;final JSONObject data;Event(String k,long t,String i,JSONObject d){kind=k;ts=t;id=i;data=d;}}
    synchronized boolean addBatch(List<Event> batch){if(batch.isEmpty())return true;SQLiteDatabase db=getWritableDatabase();if(new StatFs(ctx.getFilesDir().getAbsolutePath()).getAvailableBytes()<268435456L){pref(ctx).edit().putString("last_error","Storage critically low; batch deferred").apply();return false;}db.beginTransaction();try{for(Event e:batch){try(Cursor existing=db.rawQuery("SELECT 1 FROM events WHERE id=?",new String[]{e.id})){if(existing.moveToFirst())continue;}ContentValues v=new ContentValues();v.put("id",e.id);v.put("kind",e.kind);v.put("ts",e.ts);v.put("payload",seal(e.data.toString()));db.insertOrThrow("events",null,v);}db.setTransactionSuccessful();return true;}catch(Exception ex){pref(ctx).edit().putString("last_error","batch:"+ex.getClass().getSimpleName()).apply();return false;}finally{db.endTransaction();}}
    synchronized List<JSONObject> read(String kind,long start,long end){List<JSONObject> result=new ArrayList<>();try(Cursor c=getReadableDatabase().query("events",new String[]{"ts","payload"},"kind=? AND ts>=? AND ts<?",new String[]{kind,""+start,""+end},null,null,"ts ASC")){while(c.moveToNext()){try{JSONObject x=new JSONObject(open(c.getString(1)));put(x,"ts",c.getLong(0));result.add(x);}catch(Exception e){pref(ctx).edit().putString("last_error","decrypt:"+e.getClass().getSimpleName()).apply();}}}catch(Exception e){pref(ctx).edit().putString("last_error","read:"+e.getClass().getSimpleName()).apply();}return result;}
    synchronized long count(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM events",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized long pending(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM outbox WHERE acked=0",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized long failed(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM outbox WHERE acked=-1",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized void reject(String id){getWritableDatabase().execSQL("UPDATE outbox SET acked=-1,attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized boolean queued(String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM outbox WHERE id=?",new String[]{id})){return c.moveToFirst();}}
    synchronized void enqueue(String kind,String day,String id,JSONObject data){try{JSONObject row=obj("schema",1,"id",id,"kind",kind,"date",day,"data",data);ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("day",day);v.put("payload",seal(row.toString()));v.put("created",System.currentTimeMillis());v.put("acked",0);getWritableDatabase().insertWithOnConflict("outbox",null,v,SQLiteDatabase.CONFLICT_IGNORE);}catch(Exception e){pref(ctx).edit().putString("last_error","queue:"+e.getClass().getSimpleName()).apply();}}
    static final class Pending{final String id,kind,payload;Pending(String i,String k,String p){id=i;kind=k;payload=p;}}
    synchronized List<Pending> next(){List<Pending> a=new ArrayList<>();try(Cursor c=getReadableDatabase().query("outbox",new String[]{"id","kind","payload"},"acked=0",null,null,null,"CASE WHEN kind='signal' THEN 0 ELSE 1 END, created ASC","10")){while(c.moveToNext())a.add(new Pending(c.getString(0),c.getString(1),open(c.getString(2))));}catch(Exception e){pref(ctx).edit().putString("last_error","outbox:"+e.getClass().getSimpleName()).apply();}return a;}
    synchronized void ack(String id){getWritableDatabase().execSQL("UPDATE outbox SET acked=1,attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized void attempt(String id){getWritableDatabase().execSQL("UPDATE outbox SET attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized void configToken(String token)throws Exception{pref(ctx).edit().putString("write_token_sealed",seal(token)).commit();}
    synchronized String token(){try{String s=pref(ctx).getString("write_token_sealed",null);return s==null?null:open(s);}catch(Exception e){return null;}}
    static String day(long t){return new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date(t));}
    static long startOfDay(long t){Calendar c=Calendar.getInstance();c.setTimeInMillis(t);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
    static long plusDays(long t,int n){Calendar c=Calendar.getInstance();c.setTimeInMillis(t);c.add(Calendar.DATE,n);return c.getTimeInMillis();}
    synchronized void diagnostic(String tag,Object value){add("diagnostic",System.currentTimeMillis(),obj("event",tag,"value",value));}
}
