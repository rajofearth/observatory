package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;

/** Private ciphertext-only resume cache. Indexed chunks must match the freshly verified
 * signed manifest. No plaintext partials are kept; commit ACK remains gated by readback. */
final class NearbyChunkCache {
    private final File root,dir;private final RelayIncoming.Item item;
    NearbyChunkCache(File root,RelayIncoming.Item item)throws Exception{
        this.root=root;this.item=item;if(!RelayCrypto.uuid(item.id())||!item.hash.matches("[a-f0-9]{64}"))throw new SecurityException("Transfer cache id");
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cache unavailable");dir=new File(root,item.id()+"-"+item.hash);if(!dir.isDirectory()&&!dir.mkdir())throw new IOException("Cache unavailable");
    }
    private JSONObject desc(int index)throws Exception{return item.manifest.getJSONArray("chunks").getJSONObject(index);}
    private File path(int index)throws Exception{desc(index);return new File(dir,index+".bin");}
    synchronized byte[] read(int index)throws Exception{
        File f=path(index);if(!f.isFile())return null;JSONObject d=desc(index);
        if(f.length()!=d.getInt("size")){if(!f.delete())throw new IOException("Bad cached chunk");return null;}
        byte[] bytes=RelayHttp.bounded(new FileInputStream(f),RelayIncoming.MAX_CHUNK);
        if(!RelayCrypto.hash(bytes).equals(d.getString("sha256"))){if(!f.delete())throw new IOException("Bad cached chunk");return null;}return bytes;
    }
    private long use(){long n=0;File[] dirs=root.listFiles();if(dirs!=null)for(File d:dirs){File[] files=d.listFiles();if(files!=null)for(File f:files)n+=f.length();}return n;}
    synchronized void store(int index,byte[] bytes)throws Exception{
        JSONObject d=desc(index);if(bytes.length!=d.getInt("size")||!RelayCrypto.hash(bytes).equals(d.getString("sha256")))throw new SecurityException("Chunk integrity");
        File target=path(index);if(read(index)!=null)return;if(use()>RelayFileQueue.NEARBY_MAX_SPOOL-bytes.length)throw new IOException("Receive cache full");
        File partial=File.createTempFile("chunk-",".partial",dir);try{try(FileOutputStream f=new FileOutputStream(partial)){f.write(bytes);f.getFD().sync();}Files.move(partial.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);}finally{partial.delete();}
    }
    synchronized void clear()throws Exception{for(int i=0;i<item.manifest.getJSONArray("chunks").length();i++){File f=path(i);if(f.exists()&&!f.delete())throw new IOException("Cache cleanup failed");}dir.delete();}
}
