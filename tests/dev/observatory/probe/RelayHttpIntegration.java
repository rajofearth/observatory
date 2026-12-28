package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class RelayHttpIntegration {
    static void require(boolean b,String s){if(!b)throw new AssertionError(s);}
    static final class LocalDestination implements RelayIncoming.Destination {
        final File root;File file;boolean complete;int opens;
        LocalDestination(File root){this.root=root;}
        public OutputStream openNew(RelayIncoming.Meta m,String id)throws Exception{
            file=new File(root,m.uniqueName(id));if(!file.createNewFile())throw new IOException("Already exists");opens++;
            return new FileOutputStream(file){@Override public void close()throws IOException{try{flush();getFD().sync();}finally{super.close();}}};}
        public void finish(RelayIncoming.Meta m)throws Exception{RelayIncoming.verifyReadback(new FileInputStream(file),m);complete=true;}
        public void abort(){if(file!=null&&!complete&&opens>0)file.delete();}
    }
    public static void main(String[] args)throws Exception{
        JSONObject f=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8)),signed=f.getJSONObject("registry");
        String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry reg=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
        RelayCrypto.Identity sender=RelayMobileTest.identity(f.getJSONObject("sender"),"Synthetic phone",owner),receiver=RelayMobileTest.identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        int port=Integer.parseInt(args[0]);RelayHttp send=RelayHttp.loopbackForTests(port,sender,reg,()->{}),recv=RelayHttp.loopbackForTests(port,receiver,reg,()->{});
        File root=Files.createTempDirectory("relay-http-fixture-").toFile(),out=new File(root,"out"),receipts=new File(root,"receipts");require(out.mkdir(),"out");
        try{
            byte[] data=new byte[RelayCrypto.CHUNK+97];new Random(51).nextBytes(data);
            RelayFileQueue.Transfer t=RelayFileQueue.stage(new File(root,"queue"),new ByteArrayInputStream(data),"Synthetic Unicode Δ.bin","application/octet-stream","file",sender,receiver.peer,null);
            try{RelayFileQueue.removeAcknowledgedPayload(t,receiver.peer);throw new AssertionError("Deleted before ACK");}catch(SecurityException expected){}
            send.reserve(t.manifest,t.signature);send.chunk(t.id(),0,t.chunk(0));require(send.present(t.id()).equals(Collections.singleton(0)),"partial status");require(recv.inbox().isEmpty(),"uncommitted invisible");
            require(!send.sendOrPoll(t,null)&&t.committed()&&!t.accepted(),"commit awaiting receipt");require(send.present(t.id()).size()==2,"resumed exact chunks");
            List<RelayIncoming.Item> inbox=recv.inbox();require(inbox.size()==1&&inbox.get(0).id().equals(t.id()),"actual inbox");RelayIncoming.Item item=inbox.get(0);
            RelayIncoming.Meta meta=RelayIncoming.metadata(item,receiver);require(meta.name.equals("Synthetic Unicode Δ.bin")&&meta.length==data.length,"encrypted metadata");
            File existing=new File(out,meta.uniqueName(item.id()));Files.write(existing.toPath(),new byte[]{7});
            try{RelayIncoming.receive(item,receiver,reg,receipts,new LocalDestination(out),recv::read,recv::acknowledge,null);throw new AssertionError("Overwrite");}catch(IOException expected){}
            require(Arrays.equals(Files.readAllBytes(existing.toPath()),new byte[]{7}),"Existing untouched");require(existing.delete(),"fixture cleanup");
            LocalDestination dest=new LocalDestination(out);
            try{RelayIncoming.receive(item,receiver,reg,receipts,dest,recv::read,(i,s)->{throw new IOException("lost ACK");},null);throw new AssertionError("ACK loss");}catch(IOException expected){}
            require(dest.complete&&Arrays.equals(data,Files.readAllBytes(dest.file.toPath())),"Exact durable plaintext");
            require(new File(receipts,item.id()+".json").isFile()&&!send.sendOrPoll(t,null),"Local receipt before ACK");
            long mtime=dest.file.lastModified();RelayIncoming.receive(item,receiver,reg,receipts,null,recv::read,recv::acknowledge,null);
            require(dest.file.lastModified()==mtime&&dest.opens==1,"ACK recovery without duplicate write");
            require(send.sendOrPoll(t,null)&&t.accepted()&&recv.inbox().isEmpty(),"Backend receipt verified, inbox empty");
            require(new File(t.dir,"0.bin").isFile(),"Encrypted spool retained");
            RelayFileQueue.removeAcknowledgedPayload(t,receiver.peer);require(t.payloadRemoved()&&!new File(t.dir,"0.bin").exists()&&RelayFileQueue.verifiedReceipt(t,receiver.peer)&&Arrays.equals(data,Files.readAllBytes(dest.file.toPath())),"Explicit retention removes only acknowledged encrypted copy");
            System.out.println("Actual Node loopback signed reserve/partial resume/commit/inbox/verified read/no overwrite/exact destination/lost ACK recovery/signed receipt: PASS");
        }finally{Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(Exception ignored){}});}
    }
}
