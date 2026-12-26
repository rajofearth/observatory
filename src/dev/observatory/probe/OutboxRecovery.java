package dev.observatory.probe;

import javax.crypto.AEADBadTagException;

/** Only deterministic software-key authentication/format failures can quarantine a row.
 * Key acquisition and legacy AndroidKeyStore exceptions remain retryable. */
final class OutboxRecovery {
    static boolean permanentCipherFailure(boolean softwareKeyReady,Throwable cause){
        return softwareKeyReady&&(cause instanceof AEADBadTagException||cause instanceof IllegalArgumentException);
    }
    static boolean validEnvelopeIdentity(String id,String kind,String day,int schema,String payloadId,String payloadKind,String payloadDay,boolean hasData){
        return schema==1&&hasData&&id.equals(payloadId)&&kind.equals(payloadKind)&&day.equals(payloadDay);
    }
}
