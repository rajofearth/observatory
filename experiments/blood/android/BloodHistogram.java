package dev.observatory.experiment;
import java.util.Arrays;
/** Test-only; no production Android services or data. */
public final class BloodHistogram {
    private static final int MAX_EVENTS=1000000;
    private static final boolean LOADED;
    static {
        boolean loaded;
        try {System.loadLibrary("observatory_blood");System.loadLibrary("observatory_blood_jni");loaded=true;}
        catch(LinkageError e){loaded=false;}
        LOADED=loaded;
    }
    private BloodHistogram(){}
    public static boolean isNativeAvailable(){return LOADED;}
    private static native int aggregateNative(int[] s,int[] d,long[] bins);
    private static void validate(int[] s,int[] d,long[] b) {
        if(s==null||d==null||b==null||s.length!=d.length||s.length>MAX_EVENTS||b.length!=24)throw new IllegalArgumentException("input shape");
        for(int i=0;i<s.length;i++)if(s[i]<0||s[i]>=86400||d[i]<0)throw new IllegalArgumentException("invalid event");
    }
    public static void javaAggregate(int[] s,int[] d,long[] b){validate(s,d,b);Arrays.fill(b,0L);for(int i=0;i<s.length;i++)b[s[i]/3600]+=d[i];}
    public static boolean tryNativeAggregate(int[] s,int[] d,long[] b){validate(s,d,b);return LOADED&&aggregateNative(s,d,b)==0;}
    public static void verifyNative() {
        if(!LOADED)throw new IllegalStateException("Native experiment unavailable");
        int[] s={0,3599,3600,86399,3600},d={5,10,7,3,9};
        long[] e=new long[24],a=new long[24];
        javaAggregate(s,d,e);
        if(!tryNativeAggregate(s,d,a)||!Arrays.equals(e,a))throw new AssertionError("Native mismatch");
        Arrays.fill(a,42);
        if(!tryNativeAggregate(new int[0],new int[0],a))throw new AssertionError("Empty input refused");
        for(long x:a)if(x!=0)throw new AssertionError("Empty result");
    }
}
