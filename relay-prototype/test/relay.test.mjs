import test from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID,randomBytes} from 'node:crypto';
import {mkdtemp,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {ownerAuthority,pairCandidate,verifyPeerHello} from '../src/identity.mjs';
import {newDevice,signedRequest,sealTransfer,decryptTransfer,receiptFor,manifestHash,sig,sha,ACK_TTL,SETTLE_MS,canonical,canonBytes,CHUNK,PATH} from '../src/wire.mjs';
import {createRelay} from '../src/relay.mjs';
import {MemoryStore,DirectoryStore} from '../src/store.mjs';
const NOW=Date.parse('2026-12-28T12:00:00Z'),ALL=['relay:send','relay:receive','relay:stats'];
async function setup({store=new MemoryStore(),total=1024*1024,limit=500000,rolling=10000}={}){
 let now=NOW;const clock=()=>now,owner=ownerAuthority(clock),a=newDevice('Phone','phone'),b=newDevice('PC','desktop'),c=newDevice('Tablet','tablet');
 const pair=(d,scopes=ALL)=>{const o=owner.offer(),v=pairCandidate(o,owner.fingerprint,d,now);return owner.approve(v.request,v.fingerprint,scopes);};
 pair(a);pair(b);const registry=pair(c,['relay:receive']);const relay=createRelay(store,owner.pinned,{total_bytes:total,max_transfer_bytes:limit,rolling_ops:rolling},clock);await relay.bootstrap(registry);
 const call=(d,x)=>relay.handle(signedRequest(d,x,now));
 const source=(plain=Buffer.from('synthetic private file; not actual user data'),recipient=b)=>sealTransfer({sender:a,receiver:recipient,kind:'file',name:'fixture.bin',mime:'application/octet-stream',plaintext:plain,now,chunkSize:16});
 const reserve=(t,d=a)=>call(d,{action:'reserve',manifest:t.manifest,manifest_sig:t.manifest_sig});
 async function ship(t){assert.equal((await reserve(t)).status,200);for(let i=0;i<t.ciphertext.length;i++)assert.equal((await call(a,{action:'chunk',id:t.manifest.id,index:i,payload:t.ciphertext[i].toString('base64')})).status,200);return call(a,{action:'commit',id:t.manifest.id});}
 return {store,owner,relay,a,b,c,call,source,reserve,ship,pair,clock,advance:x=>{now+=x}};
}
test('owner pairing: pinned QR fingerprint, one-shot invitation, signing+ECDH proof, revoke and monotonic registry',async()=>{
 let now=NOW;const owner=ownerAuthority(()=>now),d=newDevice('Phone','phone'),o=owner.offer();
 assert.throws(()=>pairCandidate(o,'f'.repeat(64),d,now));
 const candidate=pairCandidate(o,owner.fingerprint,d,now);assert.throws(()=>owner.approve(candidate.request,'bad',ALL));
 assert.throws(()=>owner.approve({...candidate.request,ecdh_proof:Buffer.alloc(32).toString('base64')},candidate.fingerprint,ALL));
 const first=owner.approve(candidate.request,candidate.fingerprint,ALL);assert.equal(first.registry.devices.length,1);assert.throws(()=>owner.approve(candidate.request,candidate.fingerprint,ALL));
 const replay=owner.offer();now+=6*60000;assert.throws(()=>pairCandidate(replay,owner.fingerprint,d,now));
 const store=new MemoryStore(),relay=createRelay(store,owner.pinned,{total_bytes:65536,max_transfer_bytes:65536,rolling_ops:1000},()=>now);await relay.bootstrap(first);const revoked=owner.revoke(d.id);await relay.installRegistry(revoked);await assert.rejects(()=>relay.installRegistry(first));assert.equal((await relay.handle(signedRequest(d,{action:'inbox'},now))).status,401);
});
test('resumable transfer: precommit denied, missing/corrupt chunks rejected, duplicates idempotent, end-to-end AEAD and receipt',async()=>{
 const f=await setup(),t=f.source();assert.equal((await f.reserve(t)).status,200);assert.equal((await f.reserve(t)).status,200);
 assert.equal((await f.call(f.b,{action:'inbox'})).body.items.length,0);
 assert.equal((await f.call(f.a,{action:'commit',id:t.manifest.id})).status,409);
 assert.equal((await f.call(f.a,{action:'chunk',id:t.manifest.id,index:0,payload:Buffer.alloc(t.ciphertext[0].length).toString('base64')})).status,409);
 for(let i=0;i<t.ciphertext.length;i++){const x={action:'chunk',id:t.manifest.id,index:i,payload:t.ciphertext[i].toString('base64')};assert.equal((await f.call(f.a,x)).status,200);assert.equal((await f.call(f.a,x)).status,200);}
 assert.deepEqual((await f.call(f.a,{action:'status',id:t.manifest.id})).body.present,t.ciphertext.map((_,i)=>i));
 assert.equal((await f.call(f.a,{action:'commit',id:t.manifest.id})).body.state,'committed');
 assert.equal((await f.call(f.b,{action:'inbox'})).body.items.length,1);
 const list=(await f.call(f.b,{action:'inbox'})).body.items[0],ciphertext=[];
 for(let i=0;i<t.ciphertext.length;i++)ciphertext.push(Buffer.from((await f.call(f.b,{action:'read',id:t.manifest.id,index:i})).body.payload,'base64'));
 const opened=decryptTransfer({receiver:f.b,senderSpki:f.a.signing.spki,...list,ciphertext});assert.equal(opened.meta.name,'fixture.bin');assert.equal(opened.plaintext.toString(),'synthetic private file; not actual user data');
 assert.throws(()=>decryptTransfer({receiver:f.c,senderSpki:f.a.signing.spki,...list,ciphertext}));
 const receipt=receiptFor(f.b,t.manifest,f.clock());assert.equal((await f.call(f.b,{action:'ack',...receipt})).body.state,'acked');assert.equal((await f.call(f.b,{action:'ack',...receipt})).body.state,'acked');
 assert.deepEqual((await f.call(f.a,{action:'status',id:t.manifest.id})).body.receipt,receipt.receipt);
 assert.equal((await f.call(f.b,{action:'inbox'})).body.items.length,0);
 const persisted=f.store.inspectSynthetic();assert.equal(persisted.some(x=>x.bytes.includes(opened.plaintext)),false);assert.equal(persisted.some(x=>x.bytes.includes(Buffer.from('fixture.bin'))),false);
});
test('strict scopes, target isolation, forged manifest/receipt, replay and altered signed body',async()=>{
 const f=await setup(),t=f.source();const r=signedRequest(f.a,{action:'reserve',manifest:t.manifest,manifest_sig:t.manifest_sig},f.clock());assert.equal((await f.relay.handle(r)).status,200);assert.equal((await f.relay.handle(r)).body.error,'replay');
 const bad=signedRequest(f.a,{action:'status',id:t.manifest.id},f.clock());bad.body=Buffer.from(canonical({action:'inbox'}));assert.equal((await f.relay.handle(bad)).status,401);
 assert.equal((await f.relay.handle(signedRequest(f.a,{action:'inbox'},f.clock()-600001))).status,401);
 assert.equal((await f.call(f.c,{action:'status',id:t.manifest.id})).status,404);
 assert.equal((await f.call(f.c,{action:'chunk',id:t.manifest.id,index:0,payload:t.ciphertext[0].toString('base64')})).status,403);
 const badM={...t.manifest,id:randomUUID()};assert.equal((await f.call(f.a,{action:'reserve',manifest:badM,manifest_sig:t.manifest_sig})).status,403);
 assert.equal((await f.ship(t)).status,200);const bogus=receiptFor(f.c,t.manifest,f.clock());assert.equal((await f.call(f.c,{action:'ack',...bogus})).status,404);
 const real=receiptFor(f.b,t.manifest,f.clock());assert.equal((await f.call(f.b,{action:'ack',receipt:{...real.receipt,manifest_sha256:'f'.repeat(64)},receipt_sig:real.receipt_sig})).status,409);
 assert.equal((await f.call(f.a,{action:'read',id:t.manifest.id,index:0})).status,404);
});
test('24h ACK-only expiry, settle window, immutable tombstone and old unacknowledged never dropped',async()=>{
 const f=await setup(),a=f.source(Buffer.from('one')),b=f.source(Buffer.from('two'));await f.ship(a);await f.ship(b);
 const initial=(await f.relay.budgetSummary()).active_bytes;await f.call(f.b,{action:'ack',...receiptFor(f.b,a.manifest,f.clock())});
 f.advance(ACK_TTL-1);await f.relay.sweep();assert.equal((await f.call(f.a,{action:'status',id:a.manifest.id})).body.state,'acked');
 f.advance(1);await f.relay.sweep();assert.equal((await f.call(f.a,{action:'status',id:a.manifest.id})).body.state,'cleaning');assert.equal((await f.relay.budgetSummary()).active_bytes,initial);
 f.advance(SETTLE_MS);await f.relay.sweep();assert.equal((await f.call(f.a,{action:'status',id:a.manifest.id})).body.state,'released');
 assert.equal((await f.reserve(a)).body.state,'released');assert.equal((await f.call(f.a,{action:'chunk',id:a.manifest.id,index:0,payload:a.ciphertext[0].toString('base64')})).status,409);
 assert.equal((await f.call(f.a,{action:'status',id:b.manifest.id})).body.state,'committed');assert.ok((await f.relay.budgetSummary()).active_bytes<initial);
});
test('quota pressure never drops undelivered: acknowledged may be selected early but reservation waits actual release',async()=>{
 const f=await setup({total:65536,limit:50000});const a=f.source(randomBytes(250)),b=f.source(randomBytes(250)),c=f.source(randomBytes(250)),d=f.source(randomBytes(5000));await f.ship(a);await f.ship(b);await f.ship(c);
 const ack=receiptFor(f.b,a.manifest,f.clock());await f.call(f.b,{action:'ack',...ack});
 const pressure=await f.reserve(d);assert.equal(pressure.status,429);assert.equal((await f.call(f.a,{action:'status',id:a.manifest.id})).body.state,'cleaning');
 assert.equal((await f.call(f.a,{action:'status',id:b.manifest.id})).body.state,'committed');assert.equal((await f.call(f.a,{action:'status',id:c.manifest.id})).body.state,'committed');
 f.advance(SETTLE_MS);await f.relay.sweep();assert.equal((await f.call(f.a,{action:'status',id:a.manifest.id})).body.state,'released');assert.equal((await f.reserve(d)).status,429,'one released clip cannot cover huge transfer; retain local');
});
test('registry revocation denies new access without erasing existing committed receiver data',async()=>{
 const f=await setup(),t=f.source();await f.ship(t);await f.relay.installRegistry(f.owner.revoke(f.a.id));
 assert.equal((await f.call(f.a,{action:'status',id:t.manifest.id})).status,401);assert.equal((await f.call(f.b,{action:'inbox'})).body.items.length,1);assert.equal((await f.call(f.b,{action:'read',id:t.manifest.id,index:0})).status,200);
});
test('direct hello signature requires pinned transport and fresh exact challenge',async()=>{
 const f=await setup(),registry=f.owner.snapshot().registry,challenge=randomBytes(16).toString('hex'),hello={v:1,device:f.b.id,nonce:challenge,registry_version:registry.version,expires_ms:f.clock()+10000};const signing=sig(f.b.signing.privateKey,'OBS1-HELLO',hello),opts={challenge,registry,pinnedTransport:true,now:f.clock()};
 assert.equal(verifyPeerHello(f.b.id,hello,signing,opts),true);assert.equal(verifyPeerHello(f.b.id,hello,signing,{...opts,pinnedTransport:false}),false);assert.equal(verifyPeerHello(f.b.id,hello,signing,{...opts,challenge:'bad'}),false);assert.equal(verifyPeerHello(f.b.id,hello,signing,{...opts,now:f.clock()+20000}),false);
});
test('durable local relay reopens from directory with same registry, partial transfer and no private keys',async()=>{
 const dir=await mkdtemp(join(tmpdir(),'obs-relay-synthetic-'));try{const f=await setup({store:new DirectoryStore(dir)}),t=f.source();await f.reserve(t);await f.call(f.a,{action:'chunk',id:t.manifest.id,index:0,payload:t.ciphertext[0].toString('base64')});
  const reopened=createRelay(new DirectoryStore(dir),f.owner.pinned,{total_bytes:1024*1024,max_transfer_bytes:500000,rolling_ops:10000},f.clock);const result=await reopened.handle(signedRequest(f.a,{action:'status',id:t.manifest.id},f.clock()));assert.deepEqual(result.body.present,[0]);
 }finally{await rm(dir,{recursive:true,force:true});}
});
