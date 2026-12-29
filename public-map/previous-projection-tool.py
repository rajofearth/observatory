"""Generate a public London offline vector preview and a wholly fictional walk on public OSM paths."""
from pathlib import Path
import gzip,json,math
base=Path(__file__).resolve().parents[1]
d=json.load(gzip.open(base/'public-map/london-map.json.gz','rt'))
assert d['license']=='ODbL-1.0' and d['source']=='OpenStreetMap'
features=d['features']
def coords(items):
    return [(items[i],items[i+1]) for i in range(0,len(items),2)]
def dist(points):
    return sum(math.hypot((b[0]-a[0])*111120,(b[1]-a[1])*111120*math.cos(math.radians((a[0]+b[0])/2))) for a,b in zip(points,points[1:]))
paths=[coords(f[2]) for f in features if f[0]==3 and f[1]=='New Ride']
points=max(paths,key=dist)
lat=sum(x[0] for x in points)/len(points);lon=sum(x[1] for x in points)/len(points)
k=math.cos(math.radians(lat))
def project(p):return ((p[1]-lon)*111120*k,(lat-p[0])*111120)
pr=[project(p) for p in points]
x0=min(p[0] for p in pr)-170;x1=max(p[0] for p in pr)+170
y0=min(p[1] for p in pr)-170;y1=max(p[1] for p in pr)+170
# Fixed screen aspect; dimensions in local projected metres.
ratio=800/420
if (x1-x0)/(y1-y0)>ratio:
    extra=((x1-x0)/ratio-(y1-y0))/2;y0-=extra;y1+=extra
else:
    extra=((y1-y0)*ratio-(x1-x0))/2;x0-=extra;x1+=extra
def point(p):
    q=project(p)
    return (round((q[0]-x0)*800/(x1-x0),1),round((q[1]-y0)*420/(y1-y0),1))
def pathstr(ps,close=False):
    return 'M'+'L'.join(f'{x},{y}' for x,y in ps)+('Z' if close else '')
shapes=[]
for kind,label,raw in features:
    ps=[point(p) for p in coords(raw)]
    if not ps or max(x for x,y in ps)<0 or min(x for x,y in ps)>800 or max(y for x,y in ps)<0 or min(y for x,y in ps)>420:continue
    shapes.append([kind,pathstr(ps,kind<2)])
# Fills before roads, local projection of same OSM data as Android offline map.
shapes.sort(key=lambda x:1-x[0] if x[0]<2 else x[0])
route=[point(p) for p in points]
data={'source':'© OpenStreetMap contributors · ODbL','region':'London · Hyde Park','name':'New Ride • fictional walk','distance_m':round(dist(points)),'paths':shapes,'route':pathstr(route),'start':route[0],'end':route[-1],'scale_px':round(100*800/(x1-x0),1),'feature_count':len(shapes)}
(base/'app/map-data.mjs').write_text('export const mapData='+json.dumps(data,separators=(',',':'),ensure_ascii=False)+';\n')
print(data['distance_m'],len(shapes),data['scale_px'])
