package dev.observatory.probe;
public class ProbePolicyTest {
  static void check(boolean b, String message) { if (!b) throw new AssertionError(message); }
  public static void main(String[] args) {
    check(ProbePolicy.isActiveSignal("com.whatsapp",true,100,200),"WhatsApp signal accepted");
    check(!ProbePolicy.isActiveSignal("com.google.android.apps.messaging",true,100,200),"SMS rejected");
    check(!ProbePolicy.isActiveSignal("com.whatsapp.w4b",true,100,200),"Other account type rejected");
    check(!ProbePolicy.isActiveSignal("com.whatsapp.clone",true,100,200),"Mimicking package rejected");
    check(!ProbePolicy.isActiveSignal(null,true,100,200),"Null rejected");
    check(!ProbePolicy.isActiveSignal("com.whatsapp",false,100,200),"Disabled rejected");
    check(!ProbePolicy.isActiveSignal("com.whatsapp",true,201,200),"Expired rejected");
    check(!ProbePolicy.isActiveSignal("com.whatsapp",true,0,0),"Uninitialized rejected");
    System.out.println("8 notification scope tests passed.");
  }
}
