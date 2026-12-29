from pathlib import Path
import struct,hashlib,json
root=Path(__file__).resolve().parents[1]/"build"
def inspect(p):
 b=p.read_bytes()
 def u16(i):return struct.unpack_from("<H",b,i)[0]
 def u32(i):return struct.unpack_from("<I",b,i)[0]
 assert b[:2]==b"MZ"
 off=u32(60);assert b[off:off+4]==b"PE\0\0"
 machine=u16(off+4);count=u16(off+6);opt=off+24;assert u16(opt)==0x20b
 subsystem=u16(opt+68);sections=[]
 sec=opt+u16(off+20)
 for i in range(count):
  j=sec+i*40;name=b[j:j+8].rstrip(b"\0").decode()
  vs,va,rs,rp=struct.unpack_from("<IIII",b,j+8);sections.append((name,va,vs,rs,rp))
 def at(rva):
  for _,va,vs,rs,rp in sections:
   if va<=rva<va+max(vs,rs):return rp+rva-va
  raise ValueError("Invalid RVA")
 imports=[];d=u32(opt+120)
 if d:
  for i in range(1024):
   j=at(d)+20*i;v=struct.unpack_from("<IIIII",b,j)
   if not any(v):break
   n=at(v[3]);e=b.index(0,n,min(n+1024,len(b)));imports.append(b[n:e].decode())
 assert machine==0xaa64
 assert subsystem==(2 if p.name=="Observatory-Native.exe" else 3),p
 assert not any("webview" in i.lower() or "node" in i.lower() or "chrome" in i.lower() for i in imports),imports
 if p.name=="Observatory-Native.exe":
  assert ".rsrc" in [v[0] for v in sections]
  assert "Microsoft.Windows.Common-Controls".encode("utf-8") in b or "Microsoft.Windows.Common-Controls".encode("utf-16le") in b
  assert any(i.lower()=="dwrite.dll" for i in imports)
  assert any(i.lower()=="uxtheme.dll" for i in imports)
 return {"file":p.name,"bytes":len(b),"sha256":hashlib.sha256(b).hexdigest(),"machine":"ARM64","subsystem":"GUI" if subsystem==2 else "console","imports":imports,"sections":[v[0] for v in sections]}
r=[inspect(p) for p in sorted(root.glob("*.exe"))]
assert len(r)>=4
print(json.dumps(r,indent=2))
