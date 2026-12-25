package dev.observatory.probe;
import java.util.*;
public final class IntervalMathTest {
 static long[] r(long a,long b){return new long[]{a,b};}
 static List<long[]> rs(long[]... spans){return Arrays.asList(spans);}
 public static void main(String[] args){
   List<long[]> merged=IntervalMath.merge(rs(r(5,15),r(10,20),r(20,21),r(-2,2),r(23,27),r(22,22)),0,25);
   assert merged.size()==3;assert merged.get(0)[0]==0&&merged.get(0)[1]==2;
   assert merged.get(1)[0]==5&&merged.get(1)[1]==21;assert merged.get(2)[0]==23&&merged.get(2)[1]==25;
   assert IntervalMath.length(merged)==20;
   List<long[]> screen=IntervalMath.merge(rs(r(0,8),r(9,18),r(21,24)),0,25);
   assert IntervalMath.intersect(merged,screen)==15;
   assert IntervalMath.intersect(merged,Collections.<long[]>emptyList())==0;
   assert IntervalMath.length(IntervalMath.merge(merged,10,19))==9;
   assert IntervalMath.merge(rs(r(50,60)),0,25).isEmpty();
   // Concurrent media sessions over a known screen interval: 16m observed,
   // 6m overlapping screen-on, 10m screen-off, no concurrent double-counting.
   List<long[]> audio=IntervalMath.merge(rs(r(0,12),r(5,16)),0,16), on=IntervalMath.merge(rs(r(1,4),r(6,9)),0,16);
   assert IntervalMath.length(audio)==16;assert IntervalMath.intersect(audio,on)==6;
   assert IntervalMath.length(audio)-IntervalMath.intersect(audio,on)==10;
   System.out.println("12 interval clipping, merging and intersection checks passed");
 }
}
