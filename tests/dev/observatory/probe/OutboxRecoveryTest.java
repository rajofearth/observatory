package dev.observatory.probe;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.security.*;
import java.util.Arrays;

final class OutboxRecoveryTest {
    static void require(boolean x){if(!x)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        KeyGenerator kg=KeyGenerator.getInstance("AES");kg.init(256);SecretKey key=kg.generateKey();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);
        byte[] iv=cipher.getIV(),sealed=cipher.doFinal(new byte[]{1,2,3});byte[] damaged=sealed.clone();damaged[0]^=1;
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));require(Arrays.equals(new byte[]{1,2,3},cipher.doFinal(sealed)));
        try{cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));cipher.doFinal(damaged);throw new AssertionError();}catch(AEADBadTagException expected){require(OutboxRecovery.permanentCipherFailure(true,expected));require(!OutboxRecovery.permanentCipherFailure(false,expected));}
        require(OutboxRecovery.permanentCipherFailure(true,new IllegalArgumentException()));
        require(!OutboxRecovery.permanentCipherFailure(true,new KeyStoreException()));
        require(!OutboxRecovery.permanentCipherFailure(false,new IllegalArgumentException()));
        require(OutboxRecovery.validEnvelopeIdentity("snapshot-1","snapshot","2026-12-26",1,"snapshot-1","snapshot","2026-12-26",true));
        require(!OutboxRecovery.validEnvelopeIdentity("snapshot-1","snapshot","2026-12-26",1,"snapshot-2","snapshot","2026-12-26",true));
        require(!OutboxRecovery.validEnvelopeIdentity("snapshot-1","snapshot","2026-12-26",1,"snapshot-1","signal","2026-12-26",true));
        require(!OutboxRecovery.validEnvelopeIdentity("snapshot-1","snapshot","2026-12-26",1,"snapshot-1","snapshot","2026-12-25",true));
        require(!OutboxRecovery.validEnvelopeIdentity("snapshot-1","snapshot","2026-12-26",1,"snapshot-1","snapshot","2026-12-26",false));
        System.out.println("11 authenticated outbox recovery checks passed");
    }
}
