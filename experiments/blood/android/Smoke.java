package dev.observatory.experiment;
import java.util.Arrays;
public final class Smoke {
    public static void main(String[]args) {
        int[] s={0,3599,3600,86399,3600},d={5,10,7,3,9};
        long[] e=new long[24],a=new long[24];e[0]=15;e[1]=16;e[23]=3;
        BloodHistogram.javaAggregate(s,d,a);
        if(!Arrays.equals(e,a))throw new AssertionError();
        if(args.length>0&&"--native".equals(args[0])){
            BloodHistogram.verifyNative();
            System.out.println("Native JNI smoke test passed (architecture="+System.getProperty("os.arch")+")");
        }else{
            if(BloodHistogram.isNativeAvailable())throw new AssertionError("Native loaded in fallback test");
            Arrays.fill(a,42);
            if(BloodHistogram.tryNativeAggregate(s,d,a))throw new AssertionError("False success");
            for(long x:a)if(x!=42)throw new AssertionError("Fallback changed output");
            System.out.println("Desktop unavailable-native fallback passed");
        }
        try{BloodHistogram.javaAggregate(new int[]{86400},new int[]{1},a);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        try{BloodHistogram.tryNativeAggregate(new int[]{0},new int[]{-1},a);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        System.out.println("Java input validation passed");
    }
}
