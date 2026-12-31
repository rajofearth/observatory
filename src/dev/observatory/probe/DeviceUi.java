package dev.observatory.probe;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.animation.ValueAnimator;
import android.view.animation.PathInterpolator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Shared native Observatory surface tokens for device tools. */
final class DeviceUi {
    private static final Object BADGE=new Object();
    final Activity a;final int bg,paper,ink,muted,green,soft,line;final boolean dark;
    DeviceUi(Activity a){this.a=a;int mode=Store.pref(a).getInt("ui_theme",0);dark=mode==2||(mode==0&&(a.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES);
        bg=dark?0xff111614:0xfff5f6f4;paper=dark?0xff1d2521:0xffffffff;ink=dark?0xffe9f0eb:0xff202723;muted=dark?0xffa6b4aa:0xff5c6961;green=dark?0xff8cdbb4:0xff12604c;soft=dark?0xff2b4035:0xffe4efe8;line=dark?0xff35413a:0xffe4e9e5;}
    int dp(float v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    LinearLayout col(){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView text(String value,int sp,int color,boolean bold){TextView t=new TextView(a);t.setText(value);t.setTextColor(color);t.setTextSize(sp);t.setIncludeFontPadding(false);t.setLineSpacing(dp(3),1);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    void add(LinearLayout root,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(v.getTag()==BADGE?-2:-1,-2);p.topMargin=dp(gap);root.addView(v,p);}
    LinearLayout card(LinearLayout root,int gap){LinearLayout c=col();c.setPadding(dp(16),dp(14),dp(16),dp(14));c.setBackground(rounded(paper,16));add(root,c,gap);return c;}
    private RippleDrawable ripple(int fill,int radius,int ripple){
        return new RippleDrawable(ColorStateList.valueOf(ripple),rounded(fill,radius),rounded(Color.WHITE,radius));
    }
    void styleButton(Button b,boolean primary){
        int fg=primary?(dark?0xff11251b:0xffffffff):green;
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{muted,fg}));
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},rounded(line,24));
        states.addState(new int[]{},ripple(primary?green:soft,24,primary?(dark?0x2211251b:0x33ffffff):0x22647b6c));
        b.setBackground(states);
    }
    Button button(String label,boolean primary,Runnable run){Button b=new Button(a);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));styleButton(b,primary);b.setPadding(dp(16),dp(8),dp(16),dp(8));b.setStateListAnimator(null);b.setOnClickListener(v->run.run());return b;}
    void styleSegment(Button b,boolean selected,int index,int count){
        int fg=selected?ink:muted;int radius=dp(24);float l=index==0?radius:0,r=index==count-1?radius:0;
        GradientDrawable outer=new GradientDrawable();outer.setColor(selected?soft:paper);outer.setCornerRadii(new float[]{l,l,r,r,r,r,l,l});outer.setStroke(dp(1),line);
        b.setTextColor(fg);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22647b6c),outer,null));b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setSelected(selected);
    }
    TextView back(String label,Runnable run){String clean=label.startsWith("‹")?label.substring(1).trim():label;TextView t=text(clean,14,green,true);t.setCompoundDrawablesRelativeWithIntrinsicBounds(new UiGlyph(UiGlyph.LEFT,green,dp(24)),null,null,null);t.setCompoundDrawablePadding(dp(6));t.setMinHeight(dp(48));t.setGravity(Gravity.CENTER_VERTICAL);t.setFocusable(true);t.setBackground(ripple(bg,24,0x22647b6c));t.setOnClickListener(v->run.run());return t;}
    void enter(View v,int direction){
        v.animate().cancel();v.setAlpha(1f);v.setTranslationX(0);v.setTranslationY(0);
        if(!ValueAnimator.areAnimatorsEnabled())return;
        v.setAlpha(.84f);v.setTranslationX(dp(10)*Integer.signum(direction));
        v.animate().alpha(1f).translationX(0).setDuration(220).setInterpolator(new PathInterpolator(.05f,.7f,.1f,1f)).start();
    }
    TextView badge(String value,boolean positive){TextView t=text(value,12,positive?green:muted,true);t.setPadding(dp(10),dp(6),dp(10),dp(6));t.setTag(BADGE);t.setBackground(rounded(positive?soft:line,20));return t;}
    void section(LinearLayout root,String name,int gap){TextView t=text(name,15,ink,true);add(root,t,gap);}
    void divider(LinearLayout root){View v=new View(a);v.setBackgroundColor(line);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(1));p.topMargin=dp(12);p.bottomMargin=dp(12);root.addView(v,p);}
    void bars(){a.getWindow().setStatusBarColor(bg);a.getWindow().setNavigationBarColor(bg);a.getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
    static String size(long bytes){if(bytes<1024)return bytes+" B";if(bytes<1024L*1024)return String.format(java.util.Locale.ROOT,"%.0f KB",bytes/1024.0);return String.format(java.util.Locale.ROOT,"%.1f MB",bytes/(1024.0*1024));}
}
