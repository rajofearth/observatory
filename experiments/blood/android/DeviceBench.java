package dev.observatory.experiment;
import java.util.Arrays;
import java.util.Locale;
public final class DeviceBench {
    private static volatile long sink;
    private static long checksum(long[] a){long x=0;for(int i=0;i<a.length;i++)x+=(i+1L)*a[i];return x;}
    static void sample(boolean nativeCode,int[]s,int[]d,long[]b){
        if(nativeCode){if(!BloodHistogram.tryNativeAggregate(s,d,b))throw new AssertionError("Native refused");}
        else BloodHistogram.javaAggregate(s,d,b);
        sink=checksum(b);
    }
    static void measure(boolean nativeCode,int[]s,int[]d,long[]b,long[]r,int reps){
        for(int i=0;i<5*reps;i++)sample(nativeCode,s,d,b);
        long[] ns=new long[9];
        for(int j=0;j<9;j++){long start=System.nanoTime();
            for(int i=0;i<reps;i++)sample(nativeCode,s,d,b);
            ns[j]=System.nanoTime()-start;
            if(!Arrays.equals(b,r))throw new AssertionError("Incorrect bins");
        }
        Arrays.sort(ns);
        System.out.printf(Locale.ROOT,"engine=%s records=%d median_ns_per_pass=%.1f p90_ns_per_pass=%.1f checksum=%d%n",nativeCode?"jni-blood":"java",s.length,ns[4]/(double)reps,ns[8]/(double)reps,sink);
    }
    public static void main(String[]args){
        BloodHistogram.verifyNative();
        int n=Integer.parseInt(args[0]),reps=Integer.parseInt(args[1]);
        if(n<=0||n>1000000||reps<=0||reps>10000)throw new IllegalArgumentException();
        int[]s=new int[n],d=new int[n];long[]b=new long[24],r=new long[24];long state=1;
        for(int i=0;i<n;i++){state=state*48271L%2147483647L;s[i]=(int)(state%86400);state=state*48271L%2147483647L;d[i]=(int)(state%60000);r[s[i]/3600]+=d[i];}
        boolean nativeFirst=args.length>2&&"--native-first".equals(args[2]);
        measure(nativeFirst,s,d,b,r,reps);measure(!nativeFirst,s,d,b,r,reps);
        System.out.println("All 24 bins matched; architecture="+System.getProperty("os.arch"));
    }
}
