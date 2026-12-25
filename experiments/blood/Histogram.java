import java.util.Arrays;
import java.util.Locale;
public final class Histogram {
    private static volatile long sink;
    static void aggregate(int[] seconds, int[] duration, long[] totals) {
        Arrays.fill(totals, 0L);
        for (int i=0;i<seconds.length;i++) {
            int hour=seconds[i]/3600;
            if(hour<0||hour>=24) throw new IllegalArgumentException();
            totals[hour]+=duration[i];
        }
    }
    static long checksum(long[] totals) {
        long sum=0;
        for(int i=0;i<totals.length;i++) sum+=(i+1L)*totals[i];
        return sum;
    }
    public static void main(String[] args) {
        int n=Integer.parseInt(args[0]), reps=Integer.parseInt(args[1]);
        int[] seconds=new int[n],duration=new int[n];
        long[] totals=new long[24],reference=new long[24];
        long state=1;
        for(int i=0;i<n;i++) {
            state=state*48271L%2147483647L;seconds[i]=(int)(state%86400);
            state=state*48271L%2147483647L;duration[i]=(int)(state%60000);
            reference[seconds[i]/3600]+=duration[i];
        }
        aggregate(seconds,duration,totals);
        if(!Arrays.equals(totals,reference)) throw new AssertionError();
        for(int i=0;i<reps*2;i++){aggregate(seconds,duration,totals);sink=checksum(totals);}
        long[] timings=new long[9];
        for(int s=0;s<9;s++){long start=System.nanoTime();
            for(int i=0;i<reps;i++){aggregate(seconds,duration,totals);sink=checksum(totals);}
            timings[s]=System.nanoTime()-start;
        }
        Arrays.sort(timings);
        System.out.printf(Locale.ROOT,"records=%d repetitions=%d median_ns_per_pass=%.1f p90_ns_per_pass=%.1f checksum=%d%n",n,reps,timings[4]/(double)reps,timings[8]/(double)reps,sink);
        System.out.println("totals="+Arrays.toString(totals));
    }
}
