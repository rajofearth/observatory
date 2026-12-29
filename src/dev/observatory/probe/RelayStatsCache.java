package dev.observatory.probe;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Encrypted, bounded, independently reverified peer summary cache. Old unsigned cache is not trusted. */
final class RelayStatsCache {
    private static final int MAX_ROWS=128,MAX_SEALED=270000;
    private static final long MAX_DISK=24L*1024*1024;
    private static final String DIR="paired-stats-v2";
    private static RelayRegistry.Device allowed(RelayRegistry registry,RelayCrypto.Identity local,RelayRegistry.Device sender)throws Exception{
        if(registry==null||local==null||sender==null)throw new SecurityException("No approved registry");RelayRegistry.Device own=registry.own(local);
        RelayRegistry.Device current=registry.devices.get(sender.peer.id);
        if(!own.receive||!own.stats||current==null||current.revoked||!current.send||!current.stats||!"desktop".equals(current.kind)||current.peer.id.equals(local.peer.id)||!java.security.MessageDigest.isEqual(current.peer.signing.getEncoded(),sender.peer.signing.getEncoded()))throw new SecurityException("Summary recipient/sender scope");
        return current;
    }
    private static File path(Context c,RelayRegistry r,RelayRegistry.Device sender,String day)throws Exception{
        if(!RelayCrypto.uuid(r.ownerId)||!RelayCrypto.uuid(sender.peer.id)||!day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")||!java.time.LocalDate.parse(day).toString().equals(day))throw new SecurityException("Summary cache key");
        return new File(new File(c.getFilesDir(),DIR),r.ownerId+"-"+sender.peer.id+"-"+day+".enc");
    }
    private static SignedStats load(Context c,RelayRegistry r,RelayRegistry.Device sender,File f)throws Exception{
        if(!f.exists())return null;if(!f.isFile()||f.length()>MAX_SEALED)throw new IOException("Summary cache bound");
        String sealed=new String(RelayHttp.bounded(new FileInputStream(f),MAX_SEALED),java.nio.charset.StandardCharsets.UTF_8);
        SignedStats x=SignedStats.parse(new JSONObject(Store.get(c).open(sealed)),r.ownerId,sender.peer,sender.kind);
        if(!path(c,r,sender,x.base.day).equals(f))throw new SecurityException("Cached summary date mismatch");return x;
    }
    static synchronized void accept(Context c,RelayRegistry registry,RelayCrypto.Identity local,RelayRegistry.Device sender,SignedStats incoming)throws Exception{
        RelayRegistry currentRegistry=RelayLocal.registry(c);RelayCrypto.Identity currentIdentity=RelayLocal.identity(c);
        if(currentRegistry==null||currentIdentity==null||!RelayCrypto.canonical(currentRegistry.signed).equals(RelayCrypto.canonical(registry.signed))||!currentIdentity.peer.id.equals(local.peer.id))throw new SecurityException("Summary registry changed");
        RelayRegistry.Device current=allowed(currentRegistry,currentIdentity,sender);
        // Verify signature and exact typed schema again at durable storage boundary.
        SignedStats next=SignedStats.parse(incoming.envelope,registry.ownerId,current.peer,current.kind);
        File f=path(c,registry,current,next.base.day),dir=f.getParentFile();
        SignedStats previous=load(c,registry,current,f);if(!SignedStats.advance(previous,next)){syncDirectory(dir);syncDirectory(dir.getParentFile());return;}
        if(!dir.isDirectory()){
            if(!dir.mkdirs())throw new IOException("Summary cache unavailable");
            java.io.FileDescriptor parent=android.system.Os.open(dir.getParentFile().getAbsolutePath(),android.system.OsConstants.O_RDONLY|android.system.OsConstants.O_DIRECTORY,0);
            try{android.system.Os.fsync(parent);}finally{android.system.Os.close(parent);}
        }
        File[] rows=dir.listFiles();if(rows==null)throw new IOException("Summary cache unavailable");
        long size=0;int count=0;for(File row:rows)if(row.isFile()){size+=row.length();count++;}
        byte[] bytes=RelayCrypto.bytes(Store.get(c).seal(RelayCrypto.canonical(next.envelope)));
        if(bytes.length>MAX_SEALED||!f.exists()&&count>=MAX_ROWS||size-(f.exists()?f.length():0)+bytes.length>MAX_DISK)throw new IOException("Summary cache full; existing data retained");
        File tmp=File.createTempFile("summary-",".partial",dir);
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            // File data and directory-entry durability are distinct. Fail closed on sync failure.
            syncDirectory(dir);syncDirectory(dir.getParentFile());
            // Prove durable encrypted record can be decrypted, authenticated and compared.
            SignedStats saved=load(c,registry,current,f);
            if(saved==null||!RelayCrypto.canonical(saved.envelope).equals(RelayCrypto.canonical(next.envelope)))throw new IOException("Summary readback mismatch");
        }finally{tmp.delete();}
    }
    private static void syncDirectory(File dir)throws Exception{
        java.io.FileDescriptor fd=android.system.Os.open(dir.getAbsolutePath(),android.system.OsConstants.O_RDONLY|android.system.OsConstants.O_DIRECTORY,0);
        try{android.system.Os.fsync(fd);}finally{android.system.Os.close(fd);}
    }
    static synchronized SignedStats read(Context c,RelayRegistry registry,RelayCrypto.Identity local,RelayRegistry.Device sender,String day)throws Exception{
        if(registry==null||local==null||sender==null)return null;RelayRegistry.Device current;
        try{RelayRegistry now=RelayLocal.registry(c);RelayCrypto.Identity id=RelayLocal.identity(c);if(now==null||id==null||!RelayCrypto.canonical(now.signed).equals(RelayCrypto.canonical(registry.signed))||!local.peer.id.equals(id.peer.id))return null;current=allowed(now,id,sender);}catch(SecurityException revoked){return null;}
        return load(c,registry,current,path(c,registry,current,day));
    }
}
