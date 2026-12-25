package dev.observatory.probe;
import android.content.*;
import android.provider.Telephony;
import android.content.pm.*;
import java.util.*;
final class Privacy {
  private Privacy(){}
  static boolean allowed(Context c,String pkg){
    if(pkg==null||pkg.equals(c.getPackageName()))return false;
    String sms=Telephony.Sms.getDefaultSmsPackage(c);if(pkg.equals(sms))return false;
    String label="";try{PackageManager p=c.getPackageManager();label=p.getApplicationLabel(p.getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){}
    return allowedName(pkg,label,Store.pref(c).getString("exclusions",""));
  }
  static boolean allowedName(String pkg,String label,String excluded){
    if(pkg==null)return false;String p=(pkg+" "+label).toLowerCase(Locale.ROOT);
    String[] deny={"messaging","com.android.mms","com.google.android.apps.messaging","authenticator","password","bitwarden","1password","keepass","otp","bank","bhim","upi","phonepe","paytm","gpay","wallet","finance","protonmail","signal","telegram","private","secure folder"};
    if(!"com.whatsapp".equals(pkg)){for(String s:deny)if(p.contains(s))return false;}
    for(String s:excluded.split("[,\\n]")){if(!s.trim().isEmpty()&&(pkg.equalsIgnoreCase(s.trim())||label.equalsIgnoreCase(s.trim())))return false;}return true;
  }
  static String label(Context c,String pkg){try{PackageManager p=c.getPackageManager();return p.getApplicationLabel(p.getApplicationInfo(pkg,0)).toString();}catch(Exception ex){return pkg;}}
}
