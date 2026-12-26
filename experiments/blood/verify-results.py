import ast, re, statistics, sys
from collections import defaultdict
rows=open(sys.argv[1]).read().splitlines(); d=defaultdict(list); h=defaultdict(list)
for i in range(0,len(rows),3):
 tag=re.fullmatch(r'trial=(\d+) engine=(java|blood)',rows[i]); assert tag
 row=re.fullmatch(r'records=(\d+) repetitions=(\d+) median_ns_per_pass=([\d.]+) p90_ns_per_pass=([\d.]+) checksum=(\d+)',rows[i+1]);assert row
 n=int(row[1]);bins=ast.literal_eval(rows[i+2].removeprefix('totals=')); assert len(bins)==24
 assert sum((i+1)*x for i,x in enumerate(bins))==int(row[5])
 d[(n,tag[2])].append(float(row[3]));h[n].append(bins)
for n in sorted(h):
 assert len(h[n])==6 and all(x==h[n][0] for x in h[n])
 j,b=(statistics.median(d[(n,k)]) for k in ('java','blood'))
 print(n,j/1e6,b/1e6,j/b)
print('All 24 bins matched')
