package dev.observatory.probe;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;

/** Shared native Observatory surface tokens for device tools. */
final class DeviceUi {
    final Activity a;final int bg,paper,ink,muted,green,soft,line;final boolean dark;
    DeviceUi(Activity a){this.a=a;int mode=Store.pref(a).getInt("ui_theme",0);dark=mode==2||(mode==0&&(a.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES);
        bg=dark?0xff111614:0xfff5f6f4;paper=dark?0xff1d2521:0xffffffff;ink=dark?0xffe9f0eb:0xff202723;muted=dark?0xffa6b4aa:0xff5c6961;green=dark?0xff8cdbb4:0xff12604c;soft=dark?0xff2b4035:0xffe4efe8;line=dark?0xff35413a:0xffe4e9e5;}
    int dp(float v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    LinearLayout col(){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView text(String value,int sp,int color,boolean bold){TextView t=new TextView(a);t.setText(value);t.setTextColor(color);t.setTextSize(sp);t.setIncludeFontPadding(false);t.setLineSpacing(dp(3),1);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    void add(LinearLayout root,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);root.addView(v,p);}
    LinearLayout card(LinearLayout root,int gap){LinearLayout c=col();c.setPadding(dp(16),dp(14),dp(16),dp(14));c.setBackground(rounded(paper,16));add(root,c,gap);return c;}
    Button button(String label,boolean primary,Runnable run){Button b=new Button(a);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(dp(48));b.setTextColor(primary?(dark?0xff11251b:0xffffffff):green);b.setBackground(rounded(primary?green:soft,12));b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setStateListAnimator(null);b.setOnClickListener(v->run.run());return b;}
    void bars(){a.getWindow().setStatusBarColor(bg);a.getWindow().setNavigationBarColor(bg);a.getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
    static String size(long bytes){if(bytes<1024)return bytes+" B";if(bytes<1024L*1024)return String.format(java.util.Locale.ROOT,"%.0f KB",bytes/1024.0);return String.format(java.util.Locale.ROOT,"%.1f MB",bytes/(1024.0*1024));}
}
