package dev.observatory.probe;

import java.io.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Bounded, independently authenticated chunks. Each clip gets a new key and nonce prefix.
 * The terminal record authenticates the end; a truncated clip is never a successful export. */
final class JournalCipher {
    static final int CHUNK=128*1024, TAG=16, MAX_WRAPPED=8192, MAX_AUDIO=48*1024*1024;
    private static final int MAGIC=0x4f414a31;
    interface KeyEnvelope {
        byte[] wrap(byte[] key) throws Exception;
        byte[] unwrap(byte[] envelope) throws Exception;
    }
    static void encrypt(InputStream in,OutputStream out,KeyEnvelope envelope)throws Exception{
        byte[] key=new byte[32],prefix=new byte[8];SecureRandom r=new SecureRandom();r.nextBytes(key);r.nextBytes(prefix);
        try{
            DataOutputStream d=new DataOutputStream(out);
            writeHeader(d,prefix,envelope.wrap(key));
            byte[] block=new byte[CHUNK];int index=0,total=0;
            try{
                while(true){
                    int n=readBlock(in,block);if(n==0)break;
                    total=Math.addExact(total,n);if(total>MAX_AUDIO)throw new IOException("Clip too large");
                    d.writeInt(n);d.write(crypt(Cipher.ENCRYPT_MODE,key,prefix,index++,n,block,n));
                }
                d.writeInt(0);d.write(crypt(Cipher.ENCRYPT_MODE,key,prefix,index,0,new byte[0],0));d.flush();
            }finally{Arrays.fill(block,(byte)0);}
        }finally{Arrays.fill(key,(byte)0);}
    }
    static long decrypt(InputStream in,OutputStream out,KeyEnvelope envelope)throws Exception{
        DataInputStream d=new DataInputStream(in);Header h=readHeader(d);byte[] key=envelope.unwrap(h.wrapped);
        try{
            if(key.length!=32)throw new GeneralSecurityException("Invalid key");
            long total=0;int index=0;boolean shortChunk=false;
            while(true){
                int n=d.readInt();if(n<0||n>CHUNK||total+n>MAX_AUDIO||shortChunk&&n>0||index>MAX_AUDIO/CHUNK+1)throw new IOException("Invalid chunk");
                if(n>0&&n<CHUNK)shortChunk=true;
                byte[] cipher=new byte[n+TAG];d.readFully(cipher);
                byte[] plain=crypt(Cipher.DECRYPT_MODE,key,h.prefix,index++,n,cipher,cipher.length);
                try{if(plain.length!=n)throw new IOException("Invalid chunk");
                    if(n==0){if(d.read()!=-1)throw new IOException("Trailing data");out.flush();return total;}
                    out.write(plain);total+=n;
                }finally{Arrays.fill(plain,(byte)0);}
            }
        }finally{Arrays.fill(key,(byte)0);}
    }
    /** Rewrap a local key for the owner's private reader without sending plaintext audio. */
    static void rewrap(InputStream in,OutputStream out,KeyEnvelope local,KeyEnvelope remote)throws Exception{
        DataInputStream d=new DataInputStream(in);Header h=readHeader(d);byte[] key=local.unwrap(h.wrapped);
        try{
            if(key.length!=32)throw new GeneralSecurityException("Invalid key");
            DataOutputStream target=new DataOutputStream(out);writeHeader(target,h.prefix,remote.wrap(key));
            long total=0;int index=0;boolean shortChunk=false;
            while(true){
                int n=d.readInt();if(n<0||n>CHUNK||total+n>MAX_AUDIO||shortChunk&&n>0||index>MAX_AUDIO/CHUNK+1)throw new IOException("Invalid chunk");
                if(n>0&&n<CHUNK)shortChunk=true;
                byte[] encrypted=new byte[n+TAG];d.readFully(encrypted);
                byte[] plain=crypt(Cipher.DECRYPT_MODE,key,h.prefix,index++,n,encrypted,encrypted.length);
                Arrays.fill(plain,(byte)0); // authenticate locally before queuing ciphertext
                target.writeInt(n);target.write(encrypted);total+=n;
                if(n==0){if(d.read()!=-1)throw new IOException("Trailing data");target.flush();return;}
            }
        }finally{Arrays.fill(key,(byte)0);}
    }
    private static final class Header{final byte[] prefix,wrapped;Header(byte[] p,byte[] w){prefix=p;wrapped=w;}}
    private static Header readHeader(DataInputStream in)throws IOException{
        if(in.readInt()!=MAGIC)throw new IOException("Invalid journal format");byte[] prefix=new byte[8];in.readFully(prefix);
        int length=in.readUnsignedShort();if(length<1||length>MAX_WRAPPED)throw new IOException("Invalid envelope");
        byte[] wrapped=new byte[length];in.readFully(wrapped);return new Header(prefix,wrapped);
    }
    private static void writeHeader(DataOutputStream out,byte[] prefix,byte[] wrapped)throws IOException{
        if(wrapped.length<1||wrapped.length>MAX_WRAPPED)throw new IOException("Invalid envelope");
        out.writeInt(MAGIC);out.write(prefix);out.writeShort(wrapped.length);out.write(wrapped);
    }
    private static byte[] crypt(int mode,byte[] key,byte[] prefix,int index,int plainLength,byte[] bytes,int length)throws Exception{
        byte[] nonce=java.nio.ByteBuffer.allocate(12).put(prefix).putInt(index).array();
        byte[] aad=java.nio.ByteBuffer.allocate(12).putInt(MAGIC).putInt(index).putInt(plainLength).array();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        cipher.updateAAD(aad);return cipher.doFinal(bytes,0,length);
    }
    private static int readBlock(InputStream in,byte[] block)throws IOException{
        int at=0;while(at<block.length){int n=in.read(block,at,block.length-at);if(n<0)break;if(n==0){int b=in.read();if(b<0)break;block[at++]=(byte)b;}else at+=n;}return at;
    }
}
