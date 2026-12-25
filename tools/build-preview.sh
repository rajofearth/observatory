#!/usr/bin/env bash
# Create an isolated, offline visual test APK; never overwrites the user's installed Observatory.
set -euo pipefail
: "${ANDROID_JAR:?API30 SDK android.jar}"
: "${BUILD_TOOLS:?official Android build tools}"
: "${ECJ_JAR:?Eclipse compiler jar}"
: "${SIGNING_KEY:?new test-only keystore (NOT production)}"
: "${SIGNING_ALIAS:?test key alias}"
: "${KS_PASS:?test keystore password}"
fixture="$(realpath "$1")"
out="$(realpath -m "$2")"
root="$(git rev-parse --show-toplevel)"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
git -C "$root" archive HEAD | tar -x -C "$stage"
mkdir -p "$stage/assets"
cp "$fixture" "$stage/assets/synthetic-lab.json"
python - "$stage" <<'PY'
from pathlib import Path
import sys,xml.etree.ElementTree as ET
root=Path(sys.argv[1]); ns='http://schemas.android.com/apk/res/android'; ET.register_namespace('android',ns)
m=root/'AndroidManifest.xml'; tree=ET.parse(m); r=tree.getroot(); r.set('package','dev.observatory.probe.lab');r.set('{'+ns+'}versionCode','6');r.set('{'+ns+'}versionName','0.5.0-preview')
for x in list(r):
    if x.tag=='uses-permission':r.remove(x)
app=r.find('application');app.set('{'+ns+'}label','Observatory Lab')
for x in list(app):
    if x.tag in ('service','receiver'):app.remove(x)
    if x.tag=='activity':x.set('{'+ns+'}name','dev.observatory.probe.ProbeActivity')
tree.write(m,encoding='unicode')
p=root/'src/dev/observatory/probe/ProbeActivity.java';s=p.read_text()
start=s.index('loading=true;renderShell();load();if(tab==2)loadTrends();')
end=s.index('\n',start)
s=s[:start]+'''loading=true;renderShell();seedDemo();}
 private void seedDemo(){worker.submit(()->{try{Store st=Store.get(this);if(!Store.pref(this).getBoolean("demo_seeded",false)){try(java.io.InputStream in=getAssets().open("synthetic-lab.json");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){byte[] buf=new byte[8192];int len;while((len=in.read(buf))!=-1)out.write(buf,0,len);JSONArray rows=new JSONArray(out.toString("UTF-8"));java.util.List<Store.Event> batch=new ArrayList<>();for(int i=0;i<rows.length();i++){JSONObject x=rows.getJSONObject(i);batch.add(new Store.Event(x.getString("kind"),x.getLong("ts"),x.getString("id"),x.getJSONObject("data")));if(batch.size()==300){if(!st.addBatch(batch))throw new IllegalStateException("Could not seed demo");batch.clear();}}if(!st.addBatch(batch))throw new IllegalStateException("Could not seed demo");Store.pref(this).edit().putBoolean("demo_seeded",true).putLong("local_count_cache",st.count()).putLong("dashboard_updated_ms",System.currentTimeMillis()).apply();}}runOnUiThread(()->{if(alive){load();if(tab==2)loadTrends();}});}catch(Exception ex){runOnUiThread(()->{if(alive){loading=false;loadError="Could not load fictional demo";renderPage(false);}});}});}
'''+s[end:]
s=s.replace('String state=!active?"Paused":MotionService.running||!p.getBoolean("motion_enabled",true)?"Collecting":"Limited";','String state="Sample data";')
s=s.replace('section("Collection");LinearLayout s=card();','section("Offline visual preview");LinearLayout s=card();caption(s,"Fictional fourteen-day dataset. No device collection, permissions, background services, or cloud sync. Your installed Observatory remains untouched.",0);')
for name,end_marker in [('sync()',' private boolean startingCollection'),('start(boolean local)',' private void startMotion()')]:
    a=s.index(' private void '+name)
    b=s.index(end_marker,a)
    s=s[:a]+' private void '+name+'{message("Collection and sync are disabled in this offline preview.");}\n'+s[b:]
s=s.replace('section("Data backup");backupControls();','section("Demo data");caption(body,"This preview is deliberately separate from your personal records.",4);')
s=s.replace('Observatory 0.4.0 · Local-first','Observatory Lab · Fictional data')
p.write_text(s)
b=root/'build.sh';s=b.read_text().replace(' --manifest AndroidManifest.xml',' -A assets --manifest AndroidManifest.xml');b.write_text(s)
PY
(cd "$stage" && ./build.sh)
mkdir -p "$(dirname "$out")"
cp "$stage/build/Observatory-v0.4.0.apk" "$out"
"$BUILD_TOOLS/aapt2" dump badging "$out" | head -8
"$BUILD_TOOLS/apksigner" verify --verbose "$out"
