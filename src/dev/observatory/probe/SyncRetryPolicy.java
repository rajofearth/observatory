package dev.observatory.probe;
final class SyncRetryPolicy {
    static final long INITIAL_BACKOFF_MS=60000L;
    static final int MAX_SCAN=32, MAX_SEND=10;
    static boolean rejectReport(int code){return code==400||code==413;}
    static boolean shouldRetry(int code){return code!=401&&code!=403&&code!=404&&code!=405;}
    static boolean shouldSchedule(boolean active,boolean linked,long pending){return active&&linked&&pending>0;}
}
