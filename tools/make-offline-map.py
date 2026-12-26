#!/usr/bin/env python3
"""Convert a user-selected public OpenStreetMap Overpass JSON extract to an offline map.
No network, route data, or location access. Output derivative database is ODbL-1.0."""
import argparse, gzip, json, math
from pathlib import Path
p=argparse.ArgumentParser(description=__doc__)
p.add_argument("source",type=Path,help="Overpass JSON with out geom")
p.add_argument("output",type=Path,help="offline .json.gz pack")
p.add_argument("--name",required=True)
p.add_argument("--bounds",required=True,nargs=4,type=float,metavar=("S","W","N","E"))
args=p.parse_args()
s,w,n,e=args.bounds
if not(-85<=s<n<=85 and -180<=w<e<=180) or n-s>3 or e-w>3:
    p.error("bounded region required (max 3° each direction, no antimeridian)")
if args.source.stat().st_size>40*1024*1024:p.error("source too large; choose a smaller region")
source=json.loads(args.source.read_text())
features=[]
for item in source.get("elements",[]):
    if item.get("type")!="way":continue
    tags=item.get("tags",{}); geometry=item.get("geometry",[]);hw=tags.get("highway","")
    if len(geometry)<2:continue
    closed=(geometry[0]==geometry[-1])
    kind=None
    if hw in ("motorway","trunk","primary","motorway_link","trunk_link","primary_link"):kind=7
    elif hw in ("secondary","tertiary","secondary_link","tertiary_link"):kind=6
    elif hw in ("residential","unclassified","living_street","pedestrian"):kind=5
    elif hw in ("service","track"):kind=4
    elif hw in ("footway","path","steps","cycleway","bridleway"):kind=3
    elif tags.get("waterway"):kind=2
    elif closed and tags.get("natural")=="water":kind=0
    elif closed and (tags.get("natural") in ("wood","grassland") or tags.get("landuse") in ("grass","forest","recreation_ground") or tags.get("leisure") in ("park","garden","recreation_ground")):kind=1
    if kind is None:continue
    coords=[]
    for q in geometry:
        lat,lon=q.get("lat"),q.get("lon")
        if not isinstance(lat,(int,float)) or not isinstance(lon,(int,float)) or not(-90<=lat<=90 and -180<=lon<=180):break
        # Six decimal places retains submeter geometry at midlatitudes.
        pair=[round(lat,6),round(lon,6)]
        if coords[-2:]!=pair:coords.extend(pair)
    else:
        if len(coords)>=4:
            name=str(tags.get("name",""))[:120]
            features.append([kind,name,coords])
features.sort(key=lambda f:f[0])
points=sum(len(f[2])//2 for f in features)
if not features or len(features)>10000 or points>200000:p.error("empty or over-limit map; use a smaller region")
pack={"schema":1,"name":args.name[:120],"source":"OpenStreetMap","license":"ODbL-1.0","timestamp":source.get("osm3s",{}).get("timestamp_osm_base","unknown"),"bounds":args.bounds,"features":features}
raw=json.dumps(pack,ensure_ascii=False,separators=(",",":")).encode()
if len(raw)>5*1024*1024:p.error("map exceeds 5MiB decoded limit")
args.output.parent.mkdir(parents=True,exist_ok=True)
args.output.write_bytes(gzip.compress(raw,compresslevel=9,mtime=0))
print(f"{len(features)} features, {points} points, {len(raw):,} decoded bytes, {args.output.stat().st_size:,} compressed bytes")
