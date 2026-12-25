package dev.observatory.probe;

import java.util.*;
/** Small pure-Java interval utilities: merge overlapping media sessions before counting. */
final class IntervalMath {
 static List<long[]> merge(List<long[]> intervals,long lo,long hi){
   List<long[]> clipped=new ArrayList<>();
   for(long[] i:intervals){if(i==null||i.length<2)continue;long a=Math.max(lo,i[0]),b=Math.min(hi,i[1]);if(b>a)clipped.add(new long[]{a,b});}
   clipped.sort((a,b)->Long.compare(a[0],b[0]));List<long[]> result=new ArrayList<>();
   for(long[] i:clipped){if(result.isEmpty()||i[0]>result.get(result.size()-1)[1])result.add(i);else {long[] p=result.get(result.size()-1);p[1]=Math.max(p[1],i[1]);}}
   return result;
 }
 static long length(List<long[]> intervals){long total=0;for(long[] i:intervals)total+=Math.max(0,i[1]-i[0]);return total;}
 /** Inputs must be merged (sorted and not overlapping). */
 static long intersect(List<long[]> a,List<long[]> b){
   int i=0,j=0;long n=0;while(i<a.size()&&j<b.size()){
     long[] x=a.get(i),y=b.get(j);n+=Math.max(0,Math.min(x[1],y[1])-Math.max(x[0],y[0]));if(x[1]<y[1])i++;else j++;
   }return n;
 }
}
