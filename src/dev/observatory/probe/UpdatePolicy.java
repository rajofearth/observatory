package dev.observatory.probe;

import org.json.*;
import java.net.URI;

/** Pure validation for the public code-only update manifest. */
final class UpdatePolicy {
    static final String PACKAGE="dev.observatory.probe.release";
    static final String HOST="observatory-updates.vercel.app";
    static final String MANIFEST_URL="https://"+HOST+"/latest.json";
    static final int MAX_MANIFEST=16384;
    static final long MAX_APK=25L*1024L*1024L, DAY=86400000L;
    static final class Release {
        final long versionCode,sizeBytes;final String versionName,apkUrl,sha256,releasedAt;
        Release(long code,String name,String url,String hash,long bytes,String date){versionCode=code;versionName=name;apkUrl=url;sha256=hash;sizeBytes=bytes;releasedAt=date;}
    }
    static Release parse(String text,String packageName,long installed)throws Exception{
        JSONObject j=new JSONObject(text);
        if(j.has("available")&&!j.getBoolean("available"))return null;
        if(j.getInt("schema")!=1||!PACKAGE.equals(packageName)||!packageName.equals(j.getString("package")))throw new IllegalArgumentException("Unexpected update package");
        long code=exactInteger(j,"versionCode"),size=exactInteger(j,"sizeBytes");
        if(code<=0||code>Integer.MAX_VALUE||size<=0||size>MAX_APK)throw new IllegalArgumentException("Invalid release size or version");
        String name=j.getString("versionName"),url=j.getString("apkUrl"),hash=j.getString("sha256"),date=j.getString("releasedAt");
        if(!name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,47}")||!hash.matches("[0-9a-f]{64}")||date.length()>40||!allowedArtifact(url))throw new IllegalArgumentException("Invalid release metadata");
        java.time.Instant.parse(date);
        if(code<=installed)return null;
        return new Release(code,name,url,hash,size,date);
    }
    private static long exactInteger(JSONObject j,String key)throws Exception{
        Object value=j.get(key);if(!(value instanceof Number))throw new IllegalArgumentException("Expected integer");
        Number n=(Number)value;long result=n.longValue();if(!Double.isFinite(n.doubleValue())||n.doubleValue()!=result)throw new IllegalArgumentException("Expected integer");return result;
    }
    static boolean allowedArtifact(String value){
        try{
            URI u=new URI(value);String path=u.getRawPath();
            return "https".equals(u.getScheme())&&HOST.equals(u.getHost())&&u.getPort()==-1&&u.getUserInfo()==null&&u.getRawFragment()==null&&u.getRawQuery()==null
                &&path!=null&&path.matches("/releases/[A-Za-z0-9][A-Za-z0-9._-]{0,100}\\.apk");
        }catch(Exception e){return false;}
    }
    static boolean due(long now,long prior){return prior<=0||now<prior||now-prior>=DAY;}
    static boolean identityMatches(String packageName,long installed,Release expected,String actualPackage,long actualCode,String actualName){
        return PACKAGE.equals(packageName)&&expected!=null&&packageName.equals(actualPackage)&&expected.versionCode==actualCode&&actualCode>installed&&expected.versionName.equals(actualName);
    }
    static boolean certificateMatches(byte[][] current,byte[][] update){
        if(current==null||update==null||current.length!=1||update.length!=1||current[0]==null||update[0]==null||current[0].length==0||update[0].length==0)return false;
        return java.security.MessageDigest.isEqual(current[0],update[0]);
    }
}
