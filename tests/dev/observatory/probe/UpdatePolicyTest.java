package dev.observatory.probe;
import org.json.*;
final class UpdatePolicyTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    static JSONObject manifest()throws Exception{
        return new JSONObject().put("schema",1).put("package",UpdatePolicy.PACKAGE).put("versionCode",7).put("versionName","0.5.1")
            .put("apkUrl","https://observatory-updates.vercel.app/releases/observatory-0.5.1.apk")
            .put("sha256","0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef").put("sizeBytes",20480).put("releasedAt","2026-12-26T12:00:00Z");
    }
    static void reject(JSONObject o)throws Exception{try{UpdatePolicy.parse(o.toString(),UpdatePolicy.PACKAGE,6);throw new AssertionError("invalid release accepted");}catch(IllegalArgumentException|JSONException expected){}}
    public static void main(String[] args)throws Exception{
        UpdatePolicy.Release r=UpdatePolicy.parse(manifest().toString(),UpdatePolicy.PACKAGE,6);check(r!=null&&r.versionCode==7&&r.sizeBytes==20480);
        check(UpdatePolicy.parse("{\"available\":false}",UpdatePolicy.PACKAGE,6)==null);
        check(UpdatePolicy.parse(manifest().toString(),UpdatePolicy.PACKAGE,7)==null);
        reject(manifest().put("package","dev.observatory.probe"));
        reject(manifest().put("versionCode",7.5));reject(manifest().put("sizeBytes","20480"));reject(manifest().put("sizeBytes",UpdatePolicy.MAX_APK+1));
        reject(manifest().put("sha256","notsha"));reject(manifest().put("schema",2));
        for(String url:new String[]{"http://observatory-updates.vercel.app/releases/a.apk","https://observatory-updates.vercel.app.evil.test/releases/a.apk","https://observatory-updates.vercel.app@evil.test/releases/a.apk","https://observatory-updates.vercel.app/releases/../a.apk","https://observatory-updates.vercel.app/releases/%2e%2e.apk","https://observatory-updates.vercel.app/releases/a.apk?x=1","https://observatory-updates.vercel.app/releases/a.apk#x","https://observatory-updates.vercel.app:443/releases/a.apk"})reject(manifest().put("apkUrl",url));
        check(UpdatePolicy.identityMatches(UpdatePolicy.PACKAGE,6,r,UpdatePolicy.PACKAGE,7,"0.5.1"));
        check(!UpdatePolicy.identityMatches(UpdatePolicy.PACKAGE,6,r,"dev.observatory.probe",7,"0.5.1"));
        check(!UpdatePolicy.identityMatches(UpdatePolicy.PACKAGE,7,r,UpdatePolicy.PACKAGE,7,"0.5.1"));
        check(!UpdatePolicy.identityMatches(UpdatePolicy.PACKAGE,6,r,UpdatePolicy.PACKAGE,8,"0.5.1"));
        check(!UpdatePolicy.identityMatches(UpdatePolicy.PACKAGE,6,r,UpdatePolicy.PACKAGE,7,"wrong"));
        check(UpdatePolicy.certificateMatches(new byte[][]{{1,2}},new byte[][]{{1,2}}));
        check(!UpdatePolicy.certificateMatches(new byte[][]{{1,2}},new byte[][]{{1,3}}));
        check(!UpdatePolicy.certificateMatches(new byte[][]{{1,2}},new byte[][]{{1,2},{3}}));
        check(!UpdatePolicy.certificateMatches(null,new byte[][]{{1,2}}));
        check(UpdatePolicy.due(100,101)&&UpdatePolicy.due(UpdatePolicy.DAY+1,1)&&!UpdatePolicy.due(100,99));
        System.out.println("Update manifest, allowlisted URL, no-release, downgrade, size, identity, certificate and cadence checks passed");
    }
}
