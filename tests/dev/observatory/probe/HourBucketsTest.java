package dev.observatory.probe;
import java.time.*;
import java.util.*;
final class HourBucketsTest {
    static final long H=3600000L;
    static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
    static long[] day(String zone,String date){
        ZoneId z=ZoneId.of(zone);LocalDate d=LocalDate.parse(date);
        long[] a=new long[24]; new HourBuckets(z).add(a,d.atStartOfDay(z).toInstant().toEpochMilli(),d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli());return a;
    }
    public static void main(String[] args){
        long[] a=day("America/New_York","2026-11-01");eq(a[0],H);eq(a[1],2*H);eq(Arrays.stream(a).sum(),25*H);
        a=day("America/New_York","2026-03-08");eq(a[2],0);eq(Arrays.stream(a).sum(),23*H);
        a=day("Australia/Lord_Howe","2026-04-05");eq(Arrays.stream(a).sum(),24*H+H/2);eq(a[1],H+H/2);
        a=day("Australia/Lord_Howe","2026-10-04");eq(Arrays.stream(a).sum(),23*H+H/2);eq(a[2],H/2);
        a=day("Asia/Kolkata","2026-12-25");for(long b:a)eq(b,H);
        a=day("America/Santiago","2026-09-06");eq(a[0],0);eq(Arrays.stream(a).sum(),23*H);
        HourBuckets c=new HourBuckets(ZoneId.of("Asia/Kolkata"));eq(c.hour(Instant.parse("2026-12-25T00:00:00Z").toEpochMilli()),5);
        long t=Instant.parse("2026-12-25T00:00:00Z").toEpochMilli();a=new long[24];c.add(a,t,t+H);eq(a[5],H/2);eq(a[6],H/2);
        System.out.println("Clock-hour regressions passed");
    }
}
