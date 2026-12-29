import struct,json,sys,pathlib
results=[]
for name in sys.argv[1:]:
    p=pathlib.Path(name);b=p.read_bytes()
    def u16(i):return struct.unpack_from('<H',b,i)[0]
    def u32(i):return struct.unpack_from('<I',b,i)[0]
    pe=u32(0x3c);assert b[pe:pe+4]==b'PE\0\0' and u16(pe+4)==0xaa64
    count=u16(pe+6);opt=pe+24;assert u16(opt)==0x20b
    imports=u32(opt+120);sections=opt+u16(pe+20)
    regions=[]
    for i in range(count):
        x=sections+i*40;regions.append((u32(x+12),max(u32(x+8),u32(x+16)),u32(x+20)))
    def offset(rva):
        for va,size,raw in regions:
            if va<=rva<va+size:return raw+rva-va
        raise ValueError('RVA out of range')
    pos=offset(imports);dlls=[]
    for _ in range(100):
        d=struct.unpack_from('<5I',b,pos);pos+=20
        if not any(d):break
        n=offset(d[3]);dlls.append(b[n:b.index(0,n)].decode('ascii').lower())
    assert 'bcrypt.dll' in dlls and 'ncrypt.dll' in dlls and 'crypt32.dll' in dlls
    assert not any(any(s in d for s in ('node','webview','ssl','crypto','curl')) for d in dlls)
    if 'Loopback' in p.name or 'Worker' in p.name:assert 'winhttp.dll' in dlls
    results.append({'file':p.name,'bytes':len(b),'machine':'ARM64 0xAA64','format':'PE32+','imports':dlls,'windows_runtime_executed':False})
print(json.dumps(results,indent=2))
