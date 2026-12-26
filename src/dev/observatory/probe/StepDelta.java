package dev.observatory.probe;
/** Conservative cumulative-counter deltas within one registered service session. */
final class StepDelta {
    static long delta(long old,long previousElapsedMs,long value,long elapsedMs){
        if(old<0||value<old||elapsedMs<=previousElapsedMs)return 0;
        long diff=value-old;
        // Broad plausibility guard: tolerate batching and brief bursts, reject counter leaps.
        long seconds=(elapsedMs-previousElapsedMs)/1000L;
        long cap=seconds>=12500?100000:Math.min(100000,seconds*8+32);
        return diff<=cap?diff:0;
    }
}
