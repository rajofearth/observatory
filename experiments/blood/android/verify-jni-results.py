import collections,re,statistics,sys
raw=open(sys.argv[1]).read();d=collections.defaultdict(list);checks=collections.defaultdict(set)
for engine,n,t,c in re.findall(r'engine=(\S+) records=(\d+) median_ns_per_pass=([\d.]+).*checksum=(\d+)',raw):
 d[(int(n),engine)].append(float(t));checks[int(n)].add(c)
assert raw.count('All 24 bins matched;')==9
for n in (1000,100000,1000000):
 j,b=d[(n,'java')],d[(n,'jni-blood')];assert len(j)==len(b)==3 and len(checks[n])==1
 jm,bm=statistics.median(j),statistics.median(b)
 print(n,jm/1e6,bm/1e6,bm/jm)
