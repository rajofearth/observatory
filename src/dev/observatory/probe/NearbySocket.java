package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Foreground-owned, bounded TCP framing. All file requests/responses are signed by
 * NearbyTrust; the ciphertext stays authenticated end-to-end. No HTTP redirects,
 * arbitrary URLs, internet endpoints, port scans or background listener. */
final class NearbySocket {
    static final int FRAME_MAX=NearbyTrust.MAX_WIRE, IDLE_MS=12_000, CONNECT_MS=3500;
    interface Handler {JSONObject handle(JSONObject request)throws Exception;default void sent(JSONObject request,JSONObject response){}}
    static boolean local(InetAddress a,boolean allowLoopback){if(a==null||a.isAnyLocalAddress()||a.isMulticastAddress())return false;if(a.isLoopbackAddress())return allowLoopback;if(a.isSiteLocalAddress()||a.isLinkLocalAddress())return true;byte[] b=a.getAddress();return b.length==16&&(b[0]&0xfe)==0xfc;}
    private static void write(DataOutputStream out,JSONObject value)throws Exception{
        byte[] chunk=null;JSONObject header=value;if(value.has("chunk_payload")){chunk=RelayCrypto.unb64(value.getString("chunk_payload"));header=new JSONObject().put("body",value.getJSONObject("body")).put("sig",value.getString("sig"));JSONObject d=header.getJSONObject("body").getJSONObject("data");if(chunk.length<16||chunk.length>RelayIncoming.MAX_CHUNK||d.getInt("payload_bytes")!=chunk.length)throw new IOException("Binary frame limit");}
        byte[] b=RelayCrypto.bytes(RelayCrypto.canonical(header));if(b.length<2||b.length>FRAME_MAX)throw new IOException("Frame limit");out.writeInt(b.length);out.write(b);if(chunk!=null)out.write(chunk);out.flush();
    }
    private static void exactRead(Socket socket,DataInputStream in,byte[] data,long deadline)throws IOException{
        for(int pos=0;pos<data.length;){long remaining=deadline-System.nanoTime();if(remaining<=0)throw new SocketTimeoutException("Frame deadline");socket.setSoTimeout((int)Math.min(IDLE_MS,Math.max(1,remaining/1_000_000)));int n=in.read(data,pos,data.length-pos);if(n<0)throw new EOFException();if(n>0)pos+=n;}
    }
    private static JSONObject read(Socket socket,DataInputStream in)throws Exception{
        long deadline=System.nanoTime()+IDLE_MS*1_000_000L;byte[] size=new byte[4];exactRead(socket,in,size,deadline);int n=java.nio.ByteBuffer.wrap(size).getInt();if(n<2||n>FRAME_MAX)throw new IOException("Frame limit");
        byte[] b=new byte[n];exactRead(socket,in,b,deadline);String text=java.nio.charset.StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();JSONObject parsed=new JSONObject(text);if(!RelayCrypto.canonical(parsed).equals(text))throw new SecurityException("Canonical frame");
        JSONObject body=parsed.optJSONObject("body"),data=body==null?null:body.optJSONObject("data");if(data!=null&&data.has("payload_bytes")){int k=data.getInt("payload_bytes");if(k<16||k>RelayIncoming.MAX_CHUNK||!data.has("payload_sha256")||parsed.has("chunk_payload"))throw new IOException("Binary frame limit");byte[] chunk=new byte[k];exactRead(socket,in,chunk,deadline);parsed.put("chunk_payload",RelayCrypto.b64(chunk));}
        return parsed;
    }
    static final class Client implements NearbyFileExchange.Channel,AutoCloseable {
        final InetAddress address;final int port;final boolean loopback;final javax.net.SocketFactory factory;final InetAddress source;volatile Socket socket;volatile boolean closed;DataInputStream in;DataOutputStream out;
        Client(InetAddress a,int port,boolean test)throws Exception{if(!local(a,test)||port<1||port>65535)throw new SecurityException("Local discovered peer required");address=a;this.port=port;loopback=test;factory=null;source=null;}
        Client(InetAddress remote,InetAddress own,javax.net.SocketFactory network,java.util.function.Predicate<InetAddress> admitted)throws Exception{NearbyRoute.address(remote.getHostAddress());NearbyRoute.address(own.getHostAddress());if(network==null||!admitted.test(remote)||remote.equals(own))throw new SecurityException("Exact authorized VPN route required");address=remote;port=NearbyRoute.PORT;loopback=false;factory=network;source=own;}
        private void connect()throws Exception{if(closed)throw new IOException("Connection closed");if(socket!=null)return;Socket s=factory==null?new Socket():factory.createSocket();socket=s;try{if(source!=null)s.bind(new InetSocketAddress(source,0));s.connect(new InetSocketAddress(address,port),CONNECT_MS);s.setKeepAlive(true);s.setTcpNoDelay(true);s.setSoTimeout(IDLE_MS);in=new DataInputStream(new BufferedInputStream(s.getInputStream()));out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));if(closed)throw new IOException("Connection closed");}catch(Exception e){s.close();socket=null;throw e;}}
        @Override public synchronized JSONObject call(JSONObject request)throws Exception{try{connect();write(out,request);return read(socket,in);}catch(Exception e){close();throw e;}}
        @Override public void close(){closed=true;Socket s=socket;if(s!=null)try{s.close();}catch(IOException ignored){}}
    }
    // Pairing waits for humans, not a TCP connection. Each signed request owns its socket.
    static JSONObject pairCall(Client client,JSONObject request)throws Exception{try(Client c=client){return c.call(request);}}
    static final class Server implements AutoCloseable {
        private final ServerSocket server;private final Thread accept;private final Set<Socket> active=Collections.synchronizedSet(new HashSet<>());private final ThreadPoolExecutor workers;private final boolean loopback;private final java.util.function.Predicate<InetAddress> admitted;private final Handler handler;private volatile boolean open=true;
        Server(InetAddress bind,boolean test,Handler h)throws Exception{this(bind,0,test,null,h);}
        Server(InetAddress bind,java.util.function.Predicate<InetAddress> allowed,Handler h)throws Exception{this(bind,NearbyRoute.PORT,false,allowed,h);}
        private Server(InetAddress bind,int port,boolean test,java.util.function.Predicate<InetAddress> allowed,Handler h)throws Exception{
            if(allowed==null){if(!local(bind,test))throw new SecurityException("Local interface required");}else NearbyRoute.address(bind.getHostAddress());loopback=test;admitted=allowed;handler=h;server=new ServerSocket();server.bind(new InetSocketAddress(bind,port),4);
            workers=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{Thread t=new Thread(r,"Nearby-file");t.setDaemon(true);return t;});
            accept=new Thread(this::listen,"Nearby-accept");accept.setDaemon(true);accept.start();
        }
        int port(){return server.getLocalPort();}
        private void listen(){while(open)try{Socket s=server.accept();if(!(admitted==null?local(s.getInetAddress(),loopback):admitted.test(s.getInetAddress()))){s.close();continue;}active.add(s);try{workers.execute(()->serve(s));}catch(RejectedExecutionException e){active.remove(s);s.close();}}catch(IOException e){if(open)close();}}
        private void serve(Socket s){try(Socket c=s){c.setTcpNoDelay(true);c.setKeepAlive(true);c.setSoTimeout(IDLE_MS);DataInputStream in=new DataInputStream(new BufferedInputStream(c.getInputStream()));DataOutputStream out=new DataOutputStream(new BufferedOutputStream(c.getOutputStream()));
                while(open){JSONObject request=read(c,in);JSONObject response=handler.handle(request);if(!open)break;write(out,response);handler.sent(request,response);}
            }catch(Exception ignored){/* Fail closed; reconnect and retry only on a fresh signed request. */}finally{active.remove(s);}}
        @Override public void close(){open=false;try{server.close();}catch(Exception ignored){}synchronized(active){for(Socket s:active)try{s.close();}catch(Exception ignored){}}workers.shutdownNow();}
    }
}
