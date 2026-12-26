"""Synthetic SQLite shape/complexity regression. No Android or user data."""
import sqlite3
import statistics
import time

db=sqlite3.connect(":memory:")
db.executescript("CREATE TABLE events(id TEXT PRIMARY KEY,kind TEXT,ts INTEGER,payload TEXT); CREATE INDEX event_kind_time ON events(kind,ts);")
counts={"audio":4000,"health":500,"diagnostic":1000}
for kind,n in counts.items():
    db.executemany("INSERT INTO events VALUES (?,?,?,?)",((f"{kind}-{i}",kind,i,"x"*1024) for i in range(n)))
def old():
    records={k:db.execute("SELECT id,ts,payload FROM events WHERE kind=? AND ts>=? AND ts<? ORDER BY ts ASC,id ASC",(k,0,10000)).fetchall() for k in counts}
    return records["audio"][-120:],records["health"][-120:],len(records["health"]),records["health"][0][1],records["health"][-1][1],len(records["diagnostic"])
def new():
    payloads={}
    for k in ("audio","health"):
        payloads[k]=db.execute("SELECT id,ts,payload FROM events WHERE kind=? AND ts>=? AND ts<? ORDER BY ts DESC,id DESC LIMIT 120",(k,0,10000)).fetchall()[::-1]
    health=db.execute("SELECT COUNT(*),MIN(ts),MAX(ts) FROM events WHERE kind=? AND ts>=? AND ts<?",("health",0,10000)).fetchone()
    diag=db.execute("SELECT COUNT(*),MIN(ts),MAX(ts) FROM events WHERE kind=? AND ts>=? AND ts<?",("diagnostic",0,10000)).fetchone()[0]
    return payloads["audio"],payloads["health"],*health,diag
assert old()==new()
def bench(fn):
    result=[]
    for i in range(36):
        t=time.perf_counter(); fn(); elapsed=(time.perf_counter()-t)*1000
        if i>4: result.append(elapsed)
    return statistics.median(result)
print(f"Payload rows: {sum(counts.values())} -> 240 ({100*(1-240/sum(counts.values())):.1f}% fewer)")
print(f"SQLite host median 31 runs: {bench(old):.3f}ms -> {bench(new):.3f}ms")
print("Exact coverage/count/window outputs match; no AES cost or handset claim")
