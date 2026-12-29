import json,re,pathlib
source=pathlib.Path('../run-01/desktop/app/map-data.mjs')
s=source.read_text(encoding='utf-8').split('=',1)[1].strip().rstrip(';')
obj=json.loads(s)
out=['// Generated from existing public OSM extract; no user locations.','struct MapShape { int kind; const char* path; };','static const MapShape mapShapes[]={']
for k,p in obj['paths']:
 assert re.fullmatch(r'[MLZmlz0-9., -]+',p),p[:80]
 out.append('{'+str(k)+','+json.dumps(p)+'},')
out+=['};','static const char* routePath='+json.dumps(obj['route'])+';']
pathlib.Path('map_fixture.h').write_text('\n'.join(out),encoding='utf-8')
print('Map features:',len(obj['paths']))
