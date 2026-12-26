package dev.observatory.probe;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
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
    private SecretKey dataKey;
    private static final ExecutorService EVENTS=Executors.newSingleThreadExecutor();
    private long lastFreeCheck;private boolean enoughFree=true;
    static synchronized Store get(Context c){if(singleton==null)singleton=new Store(c.getApplicationContext());return singleton;}
    private Store(Context c){super(c,"observatory.db",null,1);ctx=c;setWriteAheadLoggingEnabled(true);}
    static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static boolean active(Context c){return pref(c).getBoolean("active",false);}
    static long generation(Context c){return pref(c).getLong("capture_generation",0);}
    static boolean capturing(Context c,long gen){return active(c)&&generation(c)==gen;}
    private static final CaptureEpoch CAPTURE=new CaptureEpoch();
    static void endCapture(long gen,long now){CAPTURE.end(gen,now);}
    static long captureCutoff(Context c,long gen,long now){return CAPTURE.cutoff(gen,generation(c),active(c),now);}
    static boolean capturedBeforeEnd(Context c,long gen,long timestamp){return timestamp<=captureCutoff(c,gen,timestamp);}

    static long resumeFloor(Context c){return pref(c).getLong("resume_floor_ms",0);}

    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE events(id TEXT PRIMARY KEY,kind TEXT NOT NULL,ts INTEGER NOT NULL,payload TEXT NOT NULL)");d.execSQL("CREATE INDEX event_kind_time ON events(kind,ts)");d.execSQL("CREATE TABLE outbox(id TEXT PRIMARY KEY,kind TEXT NOT NULL,day TEXT NOT NULL,payload TEXT NOT NULL,created INTEGER NOT NULL,acked INTEGER NOT NULL DEFAULT 0,attempts INTEGER NOT NULL DEFAULT 0)");}
    @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV){throw new IllegalStateException("Unsupported migration");}
    private synchronized SecretKey key() throws Exception {if(key!=null)return key;KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(KEY)){KeyGenerator k=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");k.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());k.generateKey();}key=(SecretKey)ks.getKey(KEY,null);return key;}
    private static String encrypt(String text,SecretKey k)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,k);return Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+"."+Base64.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);}
    private static String decrypt(String b,SecretKey k)throws Exception{String[] a=b.split("\\.",2);if(a.length!=2)throw new GeneralSecurityException("bad encrypted record");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,Base64.decode(a[0],Base64.NO_WRAP)));return new String(c.doFinal(Base64.decode(a[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);}
    /** Hardware-backed master key unwraps a random software AES data key once per process, not once per row. No clear key is stored. */
    private synchronized SecretKey dataKey()throws Exception{if(dataKey!=null)return dataKey;SharedPreferences p=pref(ctx);String wrapped=p.getString("wrapped_data_key_v2",null);byte[] raw;if(wrapped==null){raw=new byte[32];new SecureRandom().nextBytes(raw);String encoded=Base64.encodeToString(raw,Base64.NO_WRAP);String sealed=encrypt(encoded,key());if(!p.edit().putString("wrapped_data_key_v2",sealed).commit())throw new GeneralSecurityException("could not persist wrapped key");}else{raw=Base64.decode(decrypt(wrapped,key()),Base64.NO_WRAP);if(raw.length!=32)throw new GeneralSecurityException("invalid wrapped key");}dataKey=new SecretKeySpec(raw,"AES");Arrays.fill(raw,(byte)0);return dataKey;}
    synchronized String seal(String text)throws Exception{return "v2."+encrypt(text,dataKey());}
    synchronized String open(String b)throws Exception{return b.startsWith("v2.")?decrypt(b.substring(3),dataKey()):decrypt(b,key());}
    static void put(JSONObject o,String k,Object v){try{o.put(k,v==null?JSONObject.NULL:v);}catch(JSONException ignored){}}
    static JSONObject obj(Object... pairs){JSONObject o=new JSONObject();for(int i=0;i+1<pairs.length;i+=2)put(o,(String)pairs[i],pairs[i+1]);return o;}
    static String hash(String s){try{byte[] a=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));char[] x=new char[a.length*2];final char[] hex="0123456789abcdef".toCharArray();for(int i=0;i<a.length;i++){int v=a[i]&255;x[i*2]=hex[v>>>4];x[i*2+1]=hex[v&15];}return new String(x);}catch(Exception e){throw new IllegalStateException(e);}}
    void addAsync(String kind,long ts,JSONObject data){long gen=generation(ctx);addAsyncCaptured(kind,ts,gen,data);}
    void addAsyncCaptured(String kind,long ts,long gen,JSONObject data){EVENTS.submit(()->{if(capturedBeforeEnd(ctx,gen,ts)||"diagnostic".equals(kind)||"collection_state".equals(kind))add(kind,ts,data);});}
    void addAsync(String kind,long ts,String id,JSONObject data){long gen=generation(ctx);EVENTS.submit(()->{if(capturedBeforeEnd(ctx,gen,ts))add(kind,ts,id,data);});}
    synchronized void add(String kind,long ts,JSONObject data){add(kind,ts,UUID.randomUUID().toString(),data);}
    synchronized void add(String kind,long ts,String id,JSONObject data){addChecked(kind,ts,id,data,null);}
    synchronized boolean addCaptured(String kind,long ts,JSONObject data,long gen){return addChecked(kind,ts,UUID.randomUUID().toString(),data,gen);}
    synchronized boolean addCaptured(String kind,long ts,String id,JSONObject data,long gen){return addChecked(kind,ts,id,data,gen);}
    private boolean addChecked(String kind,long ts,String id,JSONObject data,Long gen){
        if(gen!=null&&!capturing(ctx,gen))return false;
        try{
            long now=System.currentTimeMillis();
            if(now-lastFreeCheck>60000){enoughFree=new StatFs(ctx.getFilesDir().getAbsolutePath()).getAvailableBytes()>268435456L;lastFreeCheck=now;}
            if(!enoughFree&&!"diagnostic".equals(kind)){pref(ctx).edit().putString("last_error","Storage critically low; sampling paused").apply();return false;}
            ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("ts",ts);v.put("payload",seal(data.toString()));
            if(gen!=null&&!capturing(ctx,gen))return false;
            return getWritableDatabase().insertWithOnConflict("events",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
        }catch(Exception e){pref(ctx).edit().putString("last_error","store:"+e.getClass().getSimpleName()).apply();return false;}
    }
    static final class Event {final String kind,id;final long ts;final JSONObject data;Event(String k,long t,String i,JSONObject d){kind=k;ts=t;id=i;data=d;}}
    synchronized boolean addBatch(List<Event> batch){
        if(batch.isEmpty())return true;
        SQLiteDatabase db=getWritableDatabase();
        if(new StatFs(ctx.getFilesDir().getAbsolutePath()).getAvailableBytes()<268435456L){pref(ctx).edit().putString("last_error","Storage critically low; batch deferred").apply();return false;}
        db.beginTransaction();try{
            Set<String> existing=new HashSet<>();
            for(int offset=0;offset<batch.size();offset+=300){
                int n=Math.min(300,batch.size()-offset);
                String[] args=new String[n];for(int i=0;i<n;i++)args[i]=batch.get(offset+i).id;
                String placeholders=String.join(",",Collections.nCopies(n,"?"));
                try(Cursor c=db.rawQuery("SELECT id FROM events WHERE id IN ("+placeholders+")",args)){while(c.moveToNext())existing.add(c.getString(0));}
            }
            try(SQLiteStatement insert=db.compileStatement("INSERT INTO events(id,kind,ts,payload) VALUES (?,?,?,?)")){
                for(Event e:batch){if(!existing.add(e.id))continue;insert.clearBindings();insert.bindString(1,e.id);insert.bindString(2,e.kind);insert.bindLong(3,e.ts);insert.bindString(4,seal(e.data.toString()));insert.executeInsert();}
            }
            db.setTransactionSuccessful();return true;
        }catch(Exception ex){pref(ctx).edit().putString("last_error","batch:"+ex.getClass().getSimpleName()).apply();return false;}finally{db.endTransaction();}
    }
    /** A strict local UI read distinguishes absent data from a storage/decryption failure.
     * The message is intentionally generic; private payloads/keys never become error text. */
    /** Scoped collector report quality ledger; not persisted as raw exceptions. */
    static final class ReadAudit implements AutoCloseable {
        private final ReadAudit previous;
        private final Set<String> sources=new TreeSet<>();
        private int failures;
        private ReadAudit(){previous=READ_AUDIT.get();READ_AUDIT.set(this);}
        void failed(String source){sources.add(source);failures++;}
        void annotate(JSONObject report){
            if(failures==0)return;
            JSONObject coverage=report.optJSONObject("coverage");
            if(coverage==null){coverage=new JSONObject();put(report,"coverage",coverage);}
            JSONArray unreadable=new JSONArray();for(String source:sources)unreadable.put(source);
            put(coverage,"local_read_incomplete",true);put(coverage,"local_unreadable_sources",unreadable);
            put(coverage,"local_read_failure_count",failures);
            put(coverage,"local_read_note","Some stored data could not be read. Affected totals and lists may be incomplete.");
        }
        @Override public void close(){if(previous==null)READ_AUDIT.remove();else READ_AUDIT.set(previous);}
    }
    private static final ThreadLocal<ReadAudit> READ_AUDIT=new ThreadLocal<>();
    static ReadAudit auditReads(){return new ReadAudit();}
    private static void auditFailure(String source){ReadAudit a=READ_AUDIT.get();if(a!=null)a.failed(source);}
    static final class LocalReadException extends java.io.IOException {
        private static final long serialVersionUID=1L;
        LocalReadException(){super("Saved data could not be read.");}
    }
    List<JSONObject> read(String kind,long start,long end){try{return readBound(kind,start,end,0,false);}catch(LocalReadException impossible){return Collections.emptyList();}}
    List<JSONObject> readStrict(String kind,long start,long end)throws LocalReadException{return readBound(kind,start,end,0,true);}
    synchronized String latestInventoryKey(long start,long end){
        StringBuilder key=new StringBuilder();
        try(Cursor c=getReadableDatabase().query("events",new String[]{"id","ts"},"kind=? AND ts>=? AND ts<?",new String[]{"inventory",""+start,""+end},null,null,"ts DESC,id DESC","2")){
            while(c.moveToNext())key.append(c.getString(0)).append('@').append(c.getLong(1)).append(';');
        }catch(Exception e){auditFailure("inventory");return null;}
        return key.toString();
    }
    List<JSONObject> latest(String kind,long start,long end,int max){checkReadBound(max);try{return readBound(kind,start,end,max,false);}catch(LocalReadException impossible){return Collections.emptyList();}}
    List<JSONObject> latestStrict(String kind,long start,long end,int max)throws LocalReadException{checkReadBound(max);return readBound(kind,start,end,max,true);}
    private static void checkReadBound(int max){if(max<1||max>1000)throw new IllegalArgumentException("invalid read bound");}
    private synchronized List<JSONObject> readBound(String kind,long start,long end,int max,boolean strict)throws LocalReadException{List<JSONObject> result=new ArrayList<>();List<String[]> migration=new ArrayList<>();try(Cursor c=getReadableDatabase().query("events",new String[]{"id","ts","payload"},"kind=? AND ts>=? AND ts<?",new String[]{kind,""+start,""+end},null,null,max>0?"ts DESC,id DESC":"ts ASC,id ASC",max>0?String.valueOf(max):null)){while(c.moveToNext()){try{String encrypted=c.getString(2);String clear=open(encrypted);JSONObject x=new JSONObject(clear);put(x,"ts",c.getLong(1));result.add(x);if(!strict&&!encrypted.startsWith("v2.")&&migration.size()<24){try{migration.add(new String[]{c.getString(0),encrypted,seal(clear)});}catch(Exception ignored){}}}catch(Exception e){pref(ctx).edit().putString("last_error","decrypt:"+e.getClass().getSimpleName()).apply();auditFailure(kind);if(strict)throw new LocalReadException();}}}catch(LocalReadException e){throw e;}catch(Exception e){pref(ctx).edit().putString("last_error","read:"+e.getClass().getSimpleName()).apply();auditFailure(kind);if(strict)throw new LocalReadException();}if(!migration.isEmpty()){SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{for(String[] row:migration)db.execSQL("UPDATE events SET payload=? WHERE id=? AND payload=?",new Object[]{row[2],row[0],row[1]});db.setTransactionSuccessful();}catch(Exception e){pref(ctx).edit().putString("last_error","legacy_rewrap:"+e.getClass().getSimpleName()).apply();}finally{db.endTransaction();}}if(max>0)Collections.reverse(result);return result;}
    /** Coverage metadata needs timestamps/counts only, never encrypted payloads. */
    static final class RangeStats {
        final long count,first,last;
        RangeStats(long count,long first,long last){this.count=count;this.first=first;this.last=last;}
    }
    synchronized RangeStats stats(String kind,long start,long end){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*),MIN(ts),MAX(ts) FROM events WHERE kind=? AND ts>=? AND ts<?",new String[]{kind,""+start,""+end})){
            if(c.moveToFirst())return new RangeStats(c.getLong(0),c.isNull(1)?0:c.getLong(1),c.isNull(2)?0:c.getLong(2));
        }catch(Exception e){pref(ctx).edit().putString("last_error","stats:"+e.getClass().getSimpleName()).apply();auditFailure(kind);}
        return new RangeStats(0,0,0);
    }
    synchronized long count(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM events",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized long pending(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM outbox WHERE acked=0",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized long failed(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM outbox WHERE acked=-1",null)){return c.moveToFirst()?c.getLong(0):0;}catch(Exception e){return 0;}}
    synchronized void reject(String id){getWritableDatabase().execSQL("UPDATE outbox SET acked=-1,attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized boolean queued(String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM outbox WHERE id=?",new String[]{id})){return c.moveToFirst();}}
    void enqueue(String kind,String day,String id,JSONObject data){enqueue(kind,day,id,data,generation(ctx));}
    synchronized void enqueue(String kind,String day,String id,JSONObject data,long gen){if(!capturing(ctx,gen))return;try{JSONObject row=obj("schema",1,"id",id,"kind",kind,"date",day,"data",data);ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("day",day);v.put("payload",seal(row.toString()));v.put("created",System.currentTimeMillis());v.put("acked",0);if(!capturing(ctx,gen))return;getWritableDatabase().insertWithOnConflict("outbox",null,v,SQLiteDatabase.CONFLICT_IGNORE);}catch(Exception e){pref(ctx).edit().putString("last_error","queue:"+e.getClass().getSimpleName()).apply();}}
    /** One encrypted, replaceable derived report per day. Raw history is never removed.
     *  Read older queued reports as a migration-free fallback for existing installations. */
    void cacheDashboard(long dayStart,JSONObject report){cacheDashboard(dayStart,report,generation(ctx));}
    synchronized void cacheDashboard(long dayStart,JSONObject report,long gen){if(!capturing(ctx,gen))return;
        if(report==null||!report.has("period_end_ms"))return;
        JSONObject quality=report.optJSONObject("coverage");
        if(quality!=null&&quality.optBoolean("local_read_incomplete")){
            // A previously readable finalized report is better than a newly damaged
            // reconstruction. Keep it available; do not delete raw history.
            JSONObject prior=dashboard(dayStart);
            JSONObject priorQuality=prior==null?null:prior.optJSONObject("coverage");
            if(validDashboard(prior)&&!prior.optBoolean("partial",true)
                 &&(priorQuality==null||!priorQuality.optBoolean("local_read_incomplete"))){
                pref(ctx).edit().putString("last_error","incomplete_report_kept_prior_final").apply();
                return;
            }
        }
        try {
            if(new StatFs(ctx.getFilesDir().getAbsolutePath()).getAvailableBytes()<268435456L)return;
            ContentValues v=new ContentValues();
            v.put("id","dashboard-"+day(dayStart));v.put("kind","dashboard");
            v.put("ts",report.optLong("period_end_ms"));v.put("payload",seal(report.toString()));
            if(!capturing(ctx,gen))return;
            if(getWritableDatabase().insertWithOnConflict("events",null,v,SQLiteDatabase.CONFLICT_REPLACE)!=-1)pref(ctx).edit().putLong("dashboard_updated_ms",System.currentTimeMillis()).putString("dashboard_updated_day",day(dayStart)).apply();
        }catch(Exception e){pref(ctx).edit().putString("last_error","dashboard_cache:"+e.getClass().getSimpleName()).apply();}
    }
    JSONObject dashboard(long dayStart){try{return dashboardRead(dayStart,false);}catch(LocalReadException impossible){return null;}}
    JSONObject dashboardStrict(long dayStart)throws LocalReadException{return dashboardRead(dayStart,true);}
    private static boolean validDashboard(JSONObject data){
        return data!=null&&data.has("period_start_ms")&&data.has("period_end_ms")&&data.optJSONObject("usage")!=null
            &&data.optLong("period_end_ms",-1)>=data.optLong("period_start_ms",0);
    }
    private synchronized JSONObject dashboardRead(long dayStart,boolean strict)throws LocalReadException{
        String date=day(dayStart);JSONObject best=null;boolean unreadable=false;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT payload FROM events WHERE id=?",new String[]{"dashboard-"+date})){
            if(c.moveToFirst()){
                best=new JSONObject(open(c.getString(0)));
                if(strict&&!validDashboard(best)){unreadable=true;best=null;}
            }
        }catch(Exception e){unreadable=true;pref(ctx).edit().putString("last_error","dashboard_read:"+e.getClass().getSimpleName()).apply();}
        // Old APKs persisted all report envelopes, including acknowledged ones. Read a bounded
        // set only if a current cache does not already supply this day's reports.
        if(best!=null)return best;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,payload FROM outbox WHERE day=? AND kind IN ('daily','snapshot') AND id NOT LIKE 'handshake-%' ORDER BY CASE WHEN id=? THEN 0 ELSE 1 END,created DESC,id DESC LIMIT 12",new String[]{date,"daily-"+date})){
            while(c.moveToNext()){
                String id=c.getString(0);
                // Connection receipts have never represented a dashboard.
                if(id.startsWith("handshake-"))continue;
                try{
                    JSONObject data=new JSONObject(open(c.getString(1))).optJSONObject("data");
                    if(strict&&!validDashboard(data)){unreadable=true;continue;}
                    if(data==null||!data.has("period_start_ms")||!data.has("period_end_ms")||!data.has("usage"))continue;
                    if(best==null||data.optLong("period_end_ms")>best.optLong("period_end_ms"))best=data;
                }catch(Exception e){unreadable=true;pref(ctx).edit().putString("last_error","dashboard_history:"+e.getClass().getSimpleName()).apply();}
            }
        }catch(Exception e){unreadable=true;pref(ctx).edit().putString("last_error","dashboard_history:"+e.getClass().getSimpleName()).apply();}
        if(unreadable)auditFailure("dashboard");
        if(strict&&best==null&&unreadable)throw new LocalReadException();
        return best;
    }

    // Portable history backup intentionally excludes every preference, Keystore key,
    // authentication token and the outbox table. Only recognized local event data is
    // decrypted in-memory, then immediately authenticated and encrypted by BackupFormat.
    private static final Set<String> BACKUP_KINDS=new HashSet<>(Arrays.asList(
        "usage","call","notification","battery","health","inventory","package_change",
        "playback","gps","steps","significant_motion","motion_window","audio",
        "diagnostic","dashboard","collection_state"));
    private static void validateBackupData(String id,String kind,long ts,String clear)throws Exception{
        if(!BACKUP_KINDS.contains(kind))throw new java.io.IOException("Unknown history record type.");
        JSONObject data=new JSONObject(clear); // import only valid object payloads
        if("dashboard".equals(kind)){
            if(!id.matches("dashboard-20[0-9]{2}-[0-9]{2}-[0-9]{2}")||!data.has("period_start_ms")||!data.has("period_end_ms")||!data.has("usage")||data.optLong("period_end_ms",-1)!=ts)
                throw new java.io.IOException("Invalid dashboard history record.");
        }
    }
    private static void backupRow(BackupFormat.Writer writer,String id,String kind,long ts,String clear)throws Exception{
        validateBackupData(id,kind,ts,clear);
        byte[] bytes=clear.getBytes(StandardCharsets.UTF_8);
        BackupFormat.Record record=new BackupFormat.Record(id,kind,ts,bytes);
        try{writer.write(record);}finally{record.clear();}
    }
    synchronized long exportBackup(BackupFormat.Writer writer)throws Exception{
        SQLiteDatabase db=getReadableDatabase();long count=0,checkBytes=0;
        // Store methods share this monitor; collector writes wait only while the
        // encrypted local archive is built, not while SAF is reading or writing it.
        try(Cursor cur=db.rawQuery("SELECT id,kind,ts,payload FROM events ORDER BY ts,id",null)){
            while(cur.moveToNext()){
                String id=cur.getString(0),kind=cur.getString(1);long ts=cur.getLong(2);
                String clear=open(cur.getString(3));backupRow(writer,id,kind,ts,clear);count++;
                checkBytes+=clear.length();
                if(checkBytes>=1024*1024||count%128==0){Backup.checkSpace(ctx.getCacheDir());checkBytes=0;}
            }
        }
        // v0.2.x did not have an events-table dashboard cache. Recover the best
        // older day summary as a local derived record, but never export the queue,
        // upload status, signal traffic, credentials or handshake envelopes.
        List<String> days=new ArrayList<>();
        try(Cursor cur=db.rawQuery("SELECT DISTINCT day FROM outbox WHERE kind IN ('daily','snapshot') AND NOT EXISTS (SELECT 1 FROM events WHERE id='dashboard-'||outbox.day)",null)){
            while(cur.moveToNext()){String day=cur.getString(0);if(day!=null&&day.matches("20[0-9]{2}-[0-9]{2}-[0-9]{2}"))days.add(day);}
        }
        for(String date:days){
            long day=java.time.LocalDate.parse(date).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
            JSONObject report=dashboard(day);
            if(report!=null){backupRow(writer,"dashboard-"+date,"dashboard",report.optLong("period_end_ms"),report.toString());count++;}
        }
        return count;
    }
    synchronized Backup.Result restoreBackup(BackupFormat.Reader reader)throws Exception{
        SQLiteDatabase db=getWritableDatabase();long inserted=0,duplicates=0,checkBytes=0;
        // Any failed authentication, malformed JSON, unsupported record, truncated
        // file, full disk or SQL error aborts the entire transaction. Existing IDs
        // (including newer cached reports) are never overwritten.
        Backup.checkSpace(ctx.getFilesDir());db.beginTransactionNonExclusive();
        try{
            BackupFormat.Record record;
            while((record=reader.next())!=null){
                try{
                    String clear=new String(record.payload,StandardCharsets.UTF_8);
                    validateBackupData(record.id,record.kind,record.ts,clear);
                    boolean exists;
                    try(Cursor cur=db.rawQuery("SELECT 1 FROM events WHERE id=?",new String[]{record.id})){exists=cur.moveToFirst();}
                    if(exists)duplicates++;
                    else{
                        ContentValues v=new ContentValues();v.put("id",record.id);v.put("kind",record.kind);
                        v.put("ts",record.ts);v.put("payload",seal(clear));db.insertOrThrow("events",null,v);inserted++;
                    }
                    checkBytes+=record.payload.length;
                    if(checkBytes>=1024*1024||(inserted+duplicates)%128==0){Backup.checkSpace(ctx.getFilesDir());checkBytes=0;}
                }finally{record.clear();}
            }
            if(!reader.complete()||reader.count()!=inserted+duplicates)throw new java.io.IOException("Backup verification did not complete.");
            Backup.checkSpace(ctx.getFilesDir());db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        pref(ctx).edit().putLong("local_count_cache",count()).putLong("dashboard_updated_ms",System.currentTimeMillis()).apply();
        return new Backup.Result(inserted+duplicates,inserted,duplicates);
    }

    static final class Pending{final String id,kind,payload;Pending(String i,String k,String p){id=i;kind=k;payload=p;}}
    synchronized List<Pending> next(){
        List<Pending> ready=new ArrayList<>();List<String> quarantine=new ArrayList<>();
        // The encrypted row stays intact. Do not classify key acquisition/legacy provider
        // errors as corrupt; only confirmed software-key authentication/format failures.
        try(Cursor c=getReadableDatabase().query("outbox",new String[]{"id","kind","day","payload"},"acked=0",null,null,null,"CASE WHEN kind='signal' THEN 0 ELSE 1 END, created ASC,id ASC","32")){
            while(ready.size()<10&&c.moveToNext()){
                String id=c.getString(0),kind=c.getString(1),day=c.getString(2),sealed=c.getString(3);boolean software=sealed.startsWith("v2.");
                SecretKey decryptKey;
                try{decryptKey=software?dataKey():key();}catch(Exception unavailable){pref(ctx).edit().putString("last_error","outbox_key_unavailable").apply();break;}
                String clear;
                try{
                    String ciphertext=software?sealed.substring(3):sealed;
                    if(software&&ciphertext.indexOf('.')<0){quarantine.add(id);continue;}
                    clear=decrypt(ciphertext,decryptKey);
                }catch(Exception failure){
                    if(OutboxRecovery.permanentCipherFailure(software,failure))quarantine.add(id);
                    else pref(ctx).edit().putString("last_error","outbox_decrypt_pending:"+failure.getClass().getSimpleName()).apply();
                    continue;
                }
                try{
                    JSONObject row=new JSONObject(clear);
                    if(!OutboxRecovery.validEnvelopeIdentity(id,kind,day,row.optInt("schema"),row.optString("id"),row.optString("kind"),row.optString("date"),row.optJSONObject("data")!=null)){quarantine.add(id);continue;}
                    ready.add(new Pending(id,kind,clear));
                }catch(JSONException malformed){quarantine.add(id);}
            }
        }catch(Exception e){pref(ctx).edit().putString("last_error","outbox:"+e.getClass().getSimpleName()).apply();}
        // Outside cursor iteration, mark failed (already shown in retained-report count).
        for(String id:quarantine)try{reject(id);}catch(Exception ignored){}
        if(!quarantine.isEmpty())pref(ctx).edit().putString("last_sync_status","Unreadable report retained locally").apply();
        return ready;
    }
    synchronized void ack(String id){getWritableDatabase().execSQL("UPDATE outbox SET acked=1,attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized void attempt(String id){getWritableDatabase().execSQL("UPDATE outbox SET attempts=attempts+1 WHERE id=?",new Object[]{id});}
    synchronized void configToken(String token)throws Exception{pref(ctx).edit().putString("write_token_sealed",seal(token)).commit();}
    synchronized String token(){try{String s=pref(ctx).getString("write_token_sealed",null);return s==null?null:open(s);}catch(Exception e){return null;}}
    static String day(long t){return new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date(t));}
    static long startOfDay(long t){java.time.ZoneId z=java.time.ZoneId.systemDefault();return java.time.Instant.ofEpochMilli(t).atZone(z).toLocalDate().atStartOfDay(z).toInstant().toEpochMilli();}
    static long plusDays(long t,int n){java.time.ZoneId z=java.time.ZoneId.systemDefault();return java.time.Instant.ofEpochMilli(t).atZone(z).toLocalDate().plusDays(n).atStartOfDay(z).toInstant().toEpochMilli();}

    synchronized int migrateOldRows(int limit){SQLiteDatabase db=getWritableDatabase();List<String[]> old=new ArrayList<>();try(Cursor c=db.rawQuery("SELECT id,payload FROM events WHERE payload NOT LIKE 'v2.%' LIMIT ?",new String[]{""+limit})){while(c.moveToNext())old.add(new String[]{c.getString(0),c.getString(1)});}catch(Exception e){return 0;}if(old.isEmpty())return 0;db.beginTransaction();int migrated=0;try{for(String[] row:old){try{String next=seal(open(row[1]));db.execSQL("UPDATE events SET payload=? WHERE id=? AND payload=?",new Object[]{next,row[0],row[1]});migrated++;}catch(Exception unreadable){pref(ctx).edit().putString("last_error","legacy_record:"+unreadable.getClass().getSimpleName()).apply();}}db.setTransactionSuccessful();return migrated;}catch(Exception e){pref(ctx).edit().putString("last_error","legacy_migration:"+e.getClass().getSimpleName()).apply();return 0;}finally{db.endTransaction();}}
    synchronized void diagnostic(String tag,Object value){add("diagnostic",System.currentTimeMillis(),obj("event",tag,"value",value));}
}
