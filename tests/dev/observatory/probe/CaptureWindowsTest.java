package dev.observatory.probe;

import java.util.*;
final class CaptureWindowsTest {
    static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        CaptureWindows w=new CaptureWindows(0,100,true,Arrays.asList(new CaptureWindows.Marker(20,false),new CaptureWindows.Marker(40,true),new CaptureWindows.Marker(70,false)));
        eq(w.duration(0,100),50);eq(w.duration(10,50),20);eq(w.duration(25,35),0);
        assert w.continuous(0,20);assert !w.continuous(19,41);assert w.continuous(40,70);assert !w.continuous(70,71);
        CaptureWindows resumed=new CaptureWindows(0,100,false,Arrays.asList(new CaptureWindows.Marker(0,true)));
        eq(resumed.duration(0,100),100);assert resumed.continuous(0,100);
        CaptureWindows paused=new CaptureWindows(0,100,false,Collections.emptyList());eq(paused.duration(0,100),0);
        System.out.println("10 capture window duration/intersection checks passed");
    }
}
