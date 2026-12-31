import {canonical,canonBytes,sha,VERSION,UUID,HEX,CHUNK,MAX_BODY,MAX_TRANSFER,ACK_TTL,SETTLE_MS,SKEW,exact,safeInt,b64,validateManifest,manifestHash,verifySig,sig,validReceipt,requestAuth,ProtocolError,fail} from './wire.mjs';
import {validateRegistry} from './identity.mjs';
const LEDGER='observatory-relay/v1/ledger.json',MAX_LEDGER=8*1024*1024,MAX_ROWS=4096,MAX_NONCES=16384,MAX_DEVICE_NONCES=2048;
const chunkPath=(id,c)=>'observatory-relay/v1/objects/'+id+'/'+c.index+'-'+c.sha256+'.bin';
const tombstonePath=id=>'observatory-relay/v1/receipts/'+id+'.json';
const response=(status,body)=>({status,body});
const activeBytes=s=>Object.values(s.rows).reduce((n,r)=>n+(r.state==='released'?0:r.reserved_bytes),0);
const sumOps=s=>Object.values(s.ops).reduce((n,x)=>n+x,0);
const day=ms=>new Date(ms).toISOString().slice(0,10);
const isPlain=o=>o!==null&&typeof o==='object'&&!Array.isArray(o)&&Object.getPrototypeOf(o)===Object.prototype;
function config(c){if(!exact(c,['total_bytes','max_transfer_bytes','rolling_ops'])||!safeInt(c.total_bytes,65536,4*1024*1024*1024)||!safeInt(c.max_transfer_bytes,16,MAX_TRANSFER)||c.max_transfer_bytes>c.total_bytes||!safeInt(c.rolling_ops,100,750000))throw Error('explicit_relay_budget_required');return c;}
function validateLedger(s,now){
 const index=new Map(s.registry.registry.devices.map(d=>[d.id,d]));
 for(const [id,r] of Object.entries(s.rows)){
  if(!UUID.test(id)||!isPlain(r)||r.id!==id||!UUID.test(r.from)||!UUID.test(r.to)||r.from===r.to||!index.has(r.from)||!index.has(r.to)||!HEX.test(r.hash)||!['file','audio','stats'].includes(r.kind)||!['reserved','committed','acked','cleaning','released'].includes(r.state))fail(503,'ledger_invalid');
  if(r.state==='released'){if(!exact(r,['id','from','to','kind','hash','state','reserved_bytes','receipt','receipt_sig','acked_ms','released_ms'])||r.reserved_bytes!==0||!safeInt(r.acked_ms,1,now+SKEW)||!safeInt(r.released_ms,r.acked_ms,now+SKEW))fail(503,'ledger_invalid');}
  else try{const v=validateManifest(r.manifest);if(r.manifest.id!==id||r.manifest.from!==r.from||r.manifest.to!==r.to||r.manifest.kind!==r.kind||v.hash!==r.hash||r.reserved_bytes!==v.bytes+Buffer.byteLength(canonical(r.manifest))+8192||!safeInt(r.created_server_ms,1,now+SKEW))fail(503,'ledger_invalid');if(r.state!=='reserved'&&!safeInt(r.committed_ms,r.created_server_ms,now+SKEW))fail(503,'ledger_invalid');if(r.state==='cleaning'&&!safeInt(r.settle_until,r.acked_ms,now+SETTLE_MS+SKEW))fail(503,'ledger_invalid');}catch{fail(503,'ledger_invalid');}
  if(['acked','cleaning','released'].includes(r.state)){if(!exact(r.receipt,['v','id','manifest_sha256','to','received_ms'])||r.receipt.v!==1||r.receipt.id!==id||r.receipt.to!==r.to||r.receipt.manifest_sha256!==r.hash||!safeInt(r.receipt.received_ms,1,now+SKEW)||!safeInt(r.acked_ms,1,now+SKEW)||!verifySig(index.get(r.to).sign_spki,'OBS1-RECEIPT',r.receipt,r.receipt_sig))fail(503,'ledger_invalid');}else if(r.receipt||r.receipt_sig||r.acked_ms)fail(503,'ledger_invalid');
 }
 for(const [n,e] of Object.entries(s.nonces)){const [id,nonce,...other]=n.split(':');if(other.length||!UUID.test(id)||!index.has(id)||!(/^[a-f0-9]{32}$/).test(nonce??'')||!safeInt(e,1,now+2*SKEW))fail(503,'ledger_invalid');}
 for(const [k,x] of Object.entries(s.ops))if(!/^20\d\d-\d\d-\d\d$/.test(k)||Number.isNaN(Date.parse(k))||!safeInt(x,0,100000000))fail(503,'ledger_invalid');
}
export function createRelay(store,pinnedOwner,budget,clock=Date.now,{directDevice=null}={}){
 const cfg=config(budget);
 async function snapshot(){
   const tagged=await store.getTagged(LEDGER);if(!tagged)fail(503,'registry_not_initialized');if(tagged.body.length>MAX_LEDGER)fail(503,'ledger_full');
   const s=JSON.parse(tagged.body.toString('utf8'));if(!exact(s,['v','registry','nonces','rows','ops'])||s.v!==1||!isPlain(s.nonces)||!isPlain(s.rows)||!isPlain(s.ops)||Object.keys(s.rows).length>MAX_ROWS||Object.keys(s.nonces).length>MAX_NONCES)fail(503,'ledger_invalid');
   validateRegistry(s.registry,pinnedOwner,clock());validateLedger(s,clock());return {s,etag:tagged.etag};
 }
 async function transact(fn){for(let i=0;i<12;i++){const {s,etag}=await snapshot(),r=await fn(s);const bytes=canonBytes(s);if(bytes.length>MAX_LEDGER)fail(507,'ledger_full');if(await store.cas(LEDGER,etag,bytes))return r;}fail(503,'retry_later');}
 function current(s,actor,scope){const d=s.registry.registry.devices.find(d=>d.id===actor.id&&!d.revoked_ms);if(!d||d.sign_spki!==actor.sign_spki)fail(403,'revoked');if(scope&&!d.scopes.includes(scope))fail(403,'scope_denied');return d;}
 function rowRole(s,id,actor,role,scope){if(typeof id!=='string'||!UUID.test(id))fail(400,'invalid_id');current(s,actor,scope);const r=s.rows[id];if(!r||((role==='sender'&&r.from!==actor.id)||(role==='receiver'&&r.to!==actor.id)||(role==='either'&&r.from!==actor.id&&r.to!==actor.id)))fail(404,'not_found');return r;}
 function meter(s,n,now){const k=day(now),old=day(now-31*86400000);for(const k of Object.keys(s.ops))if(k<old)delete s.ops[k];s.ops[k]=(s.ops[k]??0)+n;}
 async function bootstrap(signed){
   validateRegistry(signed,pinnedOwner,clock());if(await store.hasData())fail(503,"existing_objects_require_recovery");const s={v:1,registry:signed,nonces:{},rows:{},ops:{}};
   if(!await store.cas(LEDGER,null,canonBytes(s)))fail(409,'already_initialized');
 }
 async function installRegistry(signed){
   const next=validateRegistry(signed,pinnedOwner,clock());
   return transact(s=>{const old=s.registry.registry;if(next.version<=old.version)fail(409,'registry_rollback');
     // Existing IDs and keys immutable; revocation sticky. Never remove records because pending transfers need past signature verification.
     for(const d of old.devices){const n=next.devices.find(x=>x.id===d.id);if(!n||n.sign_spki!==d.sign_spki||n.enc_spki!==d.enc_spki||n.paired_ms!==d.paired_ms||n.kind!==d.kind||(d.revoked_ms!==0&&n.revoked_ms!==d.revoked_ms))fail(409,'registry_identity_changed');}
     s.registry=signed;return next.version;});
 }
 async function tombstone(s,id){const b=await store.get(tombstonePath(id));if(!b)return null;if(b.length>16384)fail(503,'receipt_invalid');const row=JSON.parse(b);if(row.id!==id||row.state!=='released')fail(503,'receipt_invalid');validateLedger({...s,rows:{[id]:row}},clock());return row;}
 async function lookupRole(s,id,actor,role,scope){if(typeof id!=='string'||!UUID.test(id))fail(400,'invalid_id');if(!s.rows[id]){const t=await tombstone(s,id);if(t)return rowRole({...s,rows:{[id]:t}},id,actor,role,scope);}return rowRole(s,id,actor,role,scope);}
 async function authenticate(req){
   const now=clock();return transact(s=>{const {device,nonce,expires}=requestAuth(req,s.registry.registry,now);
     for(const [n,e] of Object.entries(s.nonces))if(e<now)delete s.nonces[n];
     const key=device.id+':'+nonce;if(Object.hasOwn(s.nonces,key))fail(409,'replay');
     if(Object.keys(s.nonces).length>=MAX_NONCES||Object.keys(s.nonces).filter(x=>x.startsWith(device.id+':')).length>=MAX_DEVICE_NONCES)fail(429,'request_rate');
     s.nonces[key]=Math.max(expires,now+SKEW);meter(s,1,now);return device;});
 }
 async function present(r){if(!r.manifest)return [];const a=[];for(const c of r.manifest.chunks){const h=await store.head(chunkPath(r.id,c));if(h?.size===c.size)a.push(c.index);}return a;}
 function publicStatus(r,indices){return {ok:true,id:r.id,state:r.state,manifest_sha256:r.hash,present:indices,...(r.receipt?{receipt:r.receipt,receipt_sig:r.receipt_sig}:{}),...(r.state==='released'?{released_ms:r.released_ms}:{})};}
 async function reserve(actor,x){
   if(!exact(x,['action','manifest','manifest_sig']))fail(400,'invalid_request');const m=x.manifest,v=validateManifest(m),now=clock();
   if(m.from!==actor.id||m.created_ms>now+SKEW||!verifySig(actor.sign_spki,'OBS1-MANIFEST',m,x.manifest_sig))fail(403,'manifest_signature');
   if(v.bytes>cfg.max_transfer_bytes)fail(413,'transfer_too_large');
   const reserved=v.bytes+Buffer.byteLength(canonical(m))+8192,estimated=3*m.chunks.length+8;
   const result=await transact(async s=>{current(s,actor,'relay:send');if(m.kind==='stats')current(s,actor,'relay:stats');const to=s.registry.registry.devices.find(d=>d.id===m.to&&!d.revoked_ms&&d.scopes.includes('relay:receive'));if(!to||m.kind==='stats'&&!to.scopes.includes('relay:stats'))fail(403,'recipient_unavailable');
     const old=s.rows[m.id]??await tombstone(s,m.id);if(old){if(old.hash!==v.hash||old.from!==actor.id)fail(409,'transfer_conflict');return publicStatus(old,[]);}
     if(Object.keys(s.rows).length>=MAX_ROWS||sumOps(s)+estimated>cfg.rolling_ops)fail(507,'relay_budget');
     if(activeBytes(s)+reserved>cfg.total_bytes){return {pressure:true};}
     s.rows[m.id]={id:m.id,from:m.from,to:m.to,kind:m.kind,hash:v.hash,manifest:m,manifest_sig:x.manifest_sig,state:'reserved',reserved_bytes:reserved,created_server_ms:now};meter(s,estimated,now);return publicStatus(s.rows[m.id],[]);
   });
   if(result?.pressure){await sweep({pressure:true,needed_bytes:reserved});fail(429,'relay_full_keep_local');}
   if(result&&result.state!=='released'){const {s}=await snapshot();const row=s.rows[m.id];if(row)result.present=await present(row);else return publicStatus(await tombstone(s,m.id),[]);}return result;
 }
 async function putChunk(actor,x){
   if(!exact(x,['action','id','index','payload'])||!safeInt(x.index,0,1023))fail(400,'invalid_chunk');const {s}=await snapshot(),r=await lookupRole(s,x.id,actor,'sender','relay:send');
   if(!r.manifest||!['reserved','committed','acked'].includes(r.state))fail(409,'transfer_closed');
   const c=r.manifest.chunks[x.index];if(!c)fail(400,'invalid_chunk');const data=b64(x.payload,CHUNK,16);if(data.length!==c.size||sha(data)!==c.sha256)fail(409,'ciphertext_integrity');
   const p=chunkPath(r.id,c);
   if(r.state==='reserved'){if(!await store.putIfAbsent(p,data)){const old=await store.get(p);if(!old||old.length!==c.size||sha(old)!==c.sha256)fail(409,'chunk_conflict');}}
   else {const old=await store.get(p);if(!old||old.length!==c.size||sha(old)!==c.sha256)fail(409,'transfer_closed');}
   return {ok:true,id:r.id,index:c.index,sha256:c.sha256};
 }
 async function commit(actor,x){
   if(!exact(x,['action','id']))fail(400,'invalid_request');const {s}=await snapshot(),r=await lookupRole(s,x.id,actor,'sender','relay:send');
   if(r.state!=='reserved')return publicStatus(r,[]);
   for(const c of r.manifest.chunks){const data=await store.get(chunkPath(r.id,c));if(!data||data.length!==c.size||sha(data)!==c.sha256)fail(409,'incomplete');}
   return transact(async s=>{const cur=await lookupRole(s,x.id,actor,'sender','relay:send');if(cur.hash!==r.hash)fail(409,'transfer_conflict');
     if(cur.state==='reserved'){cur.state='committed';cur.committed_ms=clock();}return publicStatus(cur,cur.manifest?.chunks.map(c=>c.index)??[]);});
 }
 async function status(actor,x){
   if(!exact(x,['action','id']))fail(400,'invalid_request');const {s}=await snapshot(),r=await lookupRole(s,x.id,actor,'either');
   current(s,actor,r.from===actor.id?'relay:send':'relay:receive');if(r.kind==='stats')current(s,actor,'relay:stats');
   return {...publicStatus(r,['cleaning','released'].includes(r.state)?[]:await present(r)),...(['committed','acked'].includes(r.state)&&r.to===actor.id?{manifest:r.manifest,manifest_sig:r.manifest_sig}:{})};
 }
 async function inbox(actor,x){
   if(!exact(x,['action'])&&!exact(x,['action','after']))fail(400,'invalid_request');if(x.after!==undefined&&!UUID.test(x.after))fail(400,'invalid_cursor');const {s}=await snapshot(),d=current(s,actor,'relay:receive');
   const all=Object.values(s.rows).filter(r=>r.to===actor.id&&r.state==='committed'&&(r.kind!=='stats'||d.scopes.includes('relay:stats'))&&(!x.after||r.id>x.after)).sort((a,b)=>a.id.localeCompare(b.id)),page=all.slice(0,50);
   return {ok:true,items:page.map(r=>({manifest:r.manifest,manifest_sig:r.manifest_sig,manifest_sha256:r.hash})),next_cursor:all.length>50?page.at(-1).id:null};
 }
 async function read(actor,x){
   if(!exact(x,['action','id','index'])||!safeInt(x.index,0,1023))fail(400,'invalid_request');const {s}=await snapshot(),r=await lookupRole(s,x.id,actor,'receiver','relay:receive');if(r.kind==='stats')current(s,actor,'relay:stats');
   if(!['committed','acked'].includes(r.state))fail(409,'not_available');const c=r.manifest.chunks[x.index];if(!c)fail(404,'not_found');const b=await store.get(chunkPath(r.id,c));if(!b||b.length!==c.size||sha(b)!==c.sha256)fail(503,'ciphertext_integrity');
   return {ok:true,id:r.id,index:c.index,sha256:c.sha256,payload:b.toString('base64')};
 }
 async function ack(actor,x){
   if(!exact(x,['action','receipt','receipt_sig'])||!x.receipt||typeof x.receipt.id!=='string')fail(400,'invalid_receipt');
   return transact(async s=>{const r=await lookupRole(s,x.receipt.id,actor,'receiver','relay:receive');if(r.kind==='stats')current(s,actor,'relay:stats');
     if(r.receipt){if(canonical(r.receipt)!==canonical(x.receipt)||!verifySig(actor.sign_spki,'OBS1-RECEIPT',x.receipt,x.receipt_sig))fail(409,'receipt_conflict');return publicStatus(r,[]);}
     if(r.state!=='committed'||!validReceipt(x.receipt,r.manifest,actor.sign_spki,x.receipt_sig,clock()))fail(409,'invalid_receipt');
     r.receipt=x.receipt;r.receipt_sig=x.receipt_sig;r.acked_ms=clock();r.state='acked';return publicStatus(r,[]);});
 }
 async function sweep({pressure=false,needed_bytes=0}={}){
   const now=clock();
   const ids=await transact(s=>{
     const acked=Object.values(s.rows).filter(r=>r.state==='acked'&&r.receipt&&verifySig(s.registry.registry.devices.find(d=>d.id===r.to).sign_spki,'OBS1-RECEIPT',r.receipt,r.receipt_sig)).sort((a,b)=>a.acked_ms-b.acked_ms);
     let projected=activeBytes(s)-Object.values(s.rows).filter(r=>r.state==='cleaning').reduce((n,r)=>n+r.reserved_bytes,0);
     for(const r of acked){if(now-r.acked_ms>=ACK_TTL||(pressure&&projected+needed_bytes>cfg.total_bytes)){r.state='cleaning';r.settle_until=now+SETTLE_MS;projected-=r.reserved_bytes;}}
     return Object.values(s.rows).filter(r=>r.state==='cleaning'&&r.receipt&&r.settle_until<=now).map(r=>r.id);
   });
   for(const id of ids){const {s}=await snapshot(),r=s.rows[id];if(!r||r.state!=='cleaning'||!r.receipt||!verifySig(s.registry.registry.devices.find(d=>d.id===r.to).sign_spki,'OBS1-RECEIPT',r.receipt,r.receipt_sig)||r.receipt.manifest_sha256!==r.hash||r.receipt.id!==r.id||r.receipt.to!==r.to)continue;
     for(const c of r.manifest.chunks)await store.remove(chunkPath(id,c));
     let allGone=true;for(const c of r.manifest.chunks)if(await store.head(chunkPath(id,c)))allGone=false;if(!allGone)continue;
     const archived={id,from:r.from,to:r.to,kind:r.kind,hash:r.hash,state:'released',reserved_bytes:0,receipt:r.receipt,receipt_sig:r.receipt_sig,acked_ms:r.acked_ms,released_ms:clock()};
     if(!await store.putIfAbsent(tombstonePath(id),canonBytes(archived))){const old=await tombstone(s,id);if(!old||old.hash!==r.hash||canonical(old.receipt)!==canonical(r.receipt))fail(503,'receipt_conflict');}
     await transact(t=>{const x=t.rows[id];if(x?.state==='cleaning'&&x.receipt&&x.settle_until<=clock()){if(x.hash!==r.hash)fail(503,'receipt_conflict');delete t.rows[id];}return true;});
   }
   const {s}=await snapshot();return {active_bytes:activeBytes(s),cleaning:Object.values(s.rows).filter(r=>r.state==='cleaning').length,released:ids.length};
 }
 async function hello(actor,x){
   if(!directDevice||!exact(x,['action','challenge','registry_version'])||!(/^[a-f0-9]{32}$/).test(x.challenge??''))fail(400,'invalid_hello');
   const {s}=await snapshot();current(s,actor);const registry=s.registry.registry,d=registry.devices.find(x=>x.id===directDevice.id&&!x.revoked_ms);
   if(!d||d.sign_spki!==directDevice.signing.spki||x.registry_version!==registry.version)fail(409,'registry_refresh_required');
   const hello={v:1,device:d.id,nonce:x.challenge,registry_version:registry.version,expires_ms:clock()+20000};
   return {ok:true,hello,hello_sig:sig(directDevice.signing.privateKey,'OBS1-HELLO',hello)};
 }
 async function handle(req){
   try{
    const actor=await authenticate(req);let x;try{x=JSON.parse(req.body.toString('utf8'));}catch{fail(400,'invalid_json');}
    // Require canonical encoding to reject duplicate keys, ambiguous numeric spellings and malformed JSON.
    if(!isPlain(x)||!canonBytes(x).equals(req.body))fail(400,'noncanonical_request');
    const fn={reserve,chunk:putChunk,status,commit,inbox,read,ack,hello}[x.action];if(!Object.hasOwn({reserve,chunk:putChunk,status,commit,inbox,read,ack,hello},x.action))fail(400,'invalid_action');
    return response(200,await fn(actor,x));
   }catch(e){return e instanceof ProtocolError?response(e.status,{ok:false,error:e.code}):response(503,{ok:false,error:'relay_unavailable'});}
 }
 return {bootstrap,installRegistry,handle,sweep,budgetSummary:async()=>{const {s}=await snapshot();return {total_bytes:cfg.total_bytes,active_bytes:activeBytes(s),rolling_estimated_ops:sumOps(s),rows:Object.keys(s.rows).length};}};
}
