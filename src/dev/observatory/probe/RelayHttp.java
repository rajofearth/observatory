package dev.observatory.probe;
import java.io.*;
import org.json.*;
/** Only local bounded byte and canonical hash helpers; no HTTP transport. */
final class RelayHttp {
    static byte[] bounded(InputStream source,int max)throws IOException{
        if(source==null)throw new IOException("Missing stream");
        try(InputStream in=source;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){if(n==0)continue;total+=n;if(total>max)throw new IOException("Wire size");out.write(b,0,n);}return out.toByteArray();}
    }
    static String hash(JSONObject m)throws Exception{return RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(m)));}
}
