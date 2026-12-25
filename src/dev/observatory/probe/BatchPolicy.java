package dev.observatory.probe;
final class BatchPolicy { static final long QUIET=180000L,MAX_HOLD=900000L,COOLDOWN=1800000L; static long due(long first,long last,long lastSent){return Math.max(Math.min(last+QUIET,first+MAX_HOLD),lastSent+COOLDOWN);} }
