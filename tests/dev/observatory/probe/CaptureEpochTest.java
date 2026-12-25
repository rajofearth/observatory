package dev.observatory.probe;

final class CaptureEpochTest {
    static void check(long expected,long actual){if(expected!=actual)throw new AssertionError(expected+" != "+actual);}
    public static void main(String[] args){
        CaptureEpoch e=new CaptureEpoch();check(100,e.cutoff(1,1,true,100));
        check(Long.MIN_VALUE,e.cutoff(0,1,true,100));
        e.end(1,110);check(110,e.cutoff(1,2,false,120));
        check(105,e.cutoff(1,3,true,105));check(110,e.cutoff(1,3,true,150));
        e.end(1,200);check(110,e.cutoff(1,3,true,150));
        for(int i=2;i<20;i++)e.end(i,1000+i);
        check(Long.MIN_VALUE,e.cutoff(1,20,true,5000));
        check(1019,e.cutoff(19,20,true,5000));
        System.out.println("8 capture epoch cutoff checks passed");
    }
}
