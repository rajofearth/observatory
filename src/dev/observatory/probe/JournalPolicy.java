package dev.observatory.probe;

/** Deliberately small limits, usable without Android dependencies. */
final class JournalPolicy {
    static final int MAX_DURATION_MS=120*60*1000, BITRATE=32000, SAMPLE_RATE=24000;
    static final long MIN_START_SPACE=256L*1024*1024, MIN_ACTIVE_SPACE=128L*1024*1024, MAX_JOURNAL_SPACE=512L*1024*1024;
    static int segmentMs(int seconds){return Math.max(30,Math.min(120,seconds))*1000;}
    static boolean mayStart(boolean consent,boolean mic,boolean callGuard,boolean notification,boolean call,long free,long used){
        return consent&&mic&&callGuard&&notification&&!call&&free>=MIN_START_SPACE&&used<MAX_JOURNAL_SPACE-JournalCipher.MAX_AUDIO;
    }
    static boolean shouldStop(boolean mic,boolean callGuard,boolean call,boolean silenced,long elapsed,long free){
        return !mic||!callGuard||call||silenced||elapsed>=MAX_DURATION_MS||free<MIN_ACTIVE_SPACE;
    }
    static boolean mayUpload(boolean optedIn,boolean completed,boolean configured,boolean unmetered,boolean notLowBattery){
        return optedIn&&completed&&configured&&unmetered&&notLowBattery;
    }
}
