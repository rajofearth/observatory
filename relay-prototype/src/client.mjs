import https from 'node:https';
import {randomBytes,createHash} from 'node:crypto';
import {checkServerIdentity} from 'node:tls';
import {PATH,UUID,MAX_BODY,HEX,signedRequest,manifestHash,validReceipt,verifySig,validateManifest,fail,ProtocolError,b64} from './wire.mjs';
import {verifyPeerHello,validateRegistry} from './identity.mjs';
import {spoolChunk,pruneSpoolAfterReceipt,receiveDurably} from './spool.mjs';
import {receiveVaultDurably} from './vault.mjs';
export class TransportError extends Error{constructor(code,status=503){super(code);this.status=status;this.code=code;}}
export function httpsTransport({origin,kind='relay',caPem=null,certSha256=null,verifiedMeshIdentity=false,timeoutMs=12000}){
 const url=new URL(origin);if(url.protocol!=='https:'||url.username||url.password||url.pathname!=='/'||url.search||url.hash)throw Error('invalid_origin');
 if(kind==='lan'&&(!caPem||!HEX.test(certSha256??'')))throw Error('lan_requires_pinned_certificate');if(kind==='mesh'&&!verifiedMeshIdentity)throw Error('mesh_requires_verified_tailnet_peer');if(!['lan','mesh','relay'].includes(kind))throw Error('invalid_transport');
 return {kind,verifiedDirect:kind!=='relay',async request(request){return new Promise((resolve,reject)=>{
  let settled=false;const fail=e=>{if(!settled){settled=true;reject(e);}};
  const r=https.request(new URL(PATH,url),{method:'POST',headers:{...request.headers,'Content-Type':'application/json','Content-Length':request.body.length},rejectUnauthorized:true,...(caPem?{ca:caPem}:{}),...(certSha256?{checkServerIdentity:(host,cert)=>cert.raw&&createHash('sha256').update(cert.raw).digest('hex')===certSha256?undefined:Error('certificate_pin_mismatch')}:{checkServerIdentity}),timeout:timeoutMs},res=>{
   if(res.statusCode>=300&&res.statusCode<400){res.resume();return fail(new TransportError('redirect_denied'));}const parts=[];let total=0;res.on('data',b=>{total+=b.length;if(total>MAX_BODY){r.destroy();fail(new TransportError('response_too_large'));}else parts.push(b);});res.on('end',()=>{if(!settled)try{const body=JSON.parse(Buffer.concat(parts));settled=true;resolve({status:res.statusCode,body});}catch{fail(new TransportError('invalid_response'));}});res.on('error',()=>fail(new TransportError('transport_failed')));
  });r.on('timeout',()=>{r.destroy();fail(new TransportError('transport_timeout'));});r.on('error',()=>fail(new TransportError('transport_failed')));r.end(request.body);
 });}};
}
export function localFixtureTransport(relay,kind='relay',verifiedDirect=false){return {kind,verifiedDirect,request:req=>relay.handle(req)};}
async function rpc(t,d,b,clock){const r=await t.request(signedRequest(d,b,clock()));if(r.status!==200||r.body?.ok!==true)throw new TransportError(r.body?.error??'relay_unavailable',r.status);return r.body;}
export async function chooseTransports({lan=[],mesh=[],relay=null,device,target,registrySigned,pinnedOwner,clock=Date.now}){
 const registry=validateRegistry(registrySigned,pinnedOwner,clock()),transports=[];
 if(registry.issued_ms>=clock()-24*3600000)for(const t of [...lan,...mesh]){if(!['lan','mesh'].includes(t.kind)||t.verifiedDirect!==true)continue;try{const challenge=randomBytes(16).toString('hex'),r=await rpc(t,device,{action:'hello',challenge,registry_version:registry.version},clock);if(verifyPeerHello(target,r.hello,r.hello_sig,{challenge,registry,pinnedTransport:true,now:clock()}))transports.push(t);}catch{}}
 if(relay?.kind==='relay')transports.push(relay);return {registry,transports};
}
async function acceptReceipt(s,spool,spki,clock){if(!s.receipt)return false;if(!validReceipt(s.receipt,spool.manifest,spki,s.receipt_sig,clock()))fail(409,'invalid_receipt');await pruneSpoolAfterReceipt({spool,receipt:s.receipt,receipt_sig:s.receipt_sig,receiverSpki:spki,now:clock()});return true;}
export async function sendSpool({spool,sender,registrySigned,pinnedOwner,lan=[],mesh=[],relay=null,clock=Date.now}){
 const m=spool.manifest;validateManifest(m);if(m.from!==sender.id)fail(403,'sender_mismatch');const {registry,transports}=await chooseTransports({lan,mesh,relay,device:sender,target:m.to,registrySigned,pinnedOwner,clock});const receiver=registry.devices.find(d=>d.id===m.to&&!d.revoked_ms&&d.scopes.includes('relay:receive'));if(!receiver)fail(403,'recipient_unavailable');
 for(const t of transports){try{let s=await rpc(t,sender,{action:'reserve',manifest:m,manifest_sig:spool.manifest_sig},clock);if(s.manifest_sha256!==manifestHash(m))fail(409,'manifest_conflict');if(await acceptReceipt(s,spool,receiver.sign_spki,clock))return {state:'delivered',transport:t.kind,id:m.id};
  if(s.state==='reserved'){const present=new Set(s.present??[]);for(const d of m.chunks)if(!present.has(d.index)){const b=await spoolChunk(spool,d.index),r=await rpc(t,sender,{action:'chunk',id:m.id,index:d.index,payload:b.toString('base64')},clock);if(r.id!==m.id||r.index!==d.index||r.sha256!==d.sha256)fail(409,'chunk_receipt_mismatch');}s=await rpc(t,sender,{action:'commit',id:m.id},clock);if(s.manifest_sha256!==manifestHash(m))fail(409,'manifest_conflict');}
  if(await acceptReceipt(s,spool,receiver.sign_spki,clock))return {state:'delivered',transport:t.kind,id:m.id};if(s.state==='committed')return {state:'waiting_for_receiver',transport:t.kind,id:m.id};fail(409,'receipt_required');
 }catch(e){if(e instanceof ProtocolError||e instanceof TransportError&&[400,401,403,409].includes(e.status))throw e;if(e instanceof TransportError&&[429,507].includes(e.status))return {state:'deferred_keep_local',transport:t.kind,id:m.id,reason:e.code};}}
 return {state:'offline_keep_local',id:m.id};
}
export async function pullInbox({transport,receiver,registrySigned,pinnedOwner,fileInbox,vaultRoot,vaultKey,clock=Date.now}){
 const registry=validateRegistry(registrySigned,pinnedOwner,clock());let cursor=null;const items=[];
 for(let page=0;page<100;page++){const list=await rpc(transport,receiver,cursor?{action:'inbox',after:cursor}:{action:'inbox'},clock);if(!Array.isArray(list.items)||list.items.length>50)fail(503,'invalid_inbox');
  for(const item of list.items){const m=item.manifest;validateManifest(m);if(m.to!==receiver.id||item.manifest_sha256!==manifestHash(m))fail(409,'invalid_manifest');const sender=registry.devices.find(d=>d.id===m.from);if(!sender||!verifySig(sender.sign_spki,'OBS1-MANIFEST',m,item.manifest_sig))fail(403,'manifest_signature');
   const fetchChunk=async index=>{const r=await rpc(transport,receiver,{action:'read',id:m.id,index},clock);if(r.id!==m.id||r.index!==index||r.sha256!==m.chunks[index].sha256)fail(409,'ciphertext_integrity');return b64(r.payload,m.chunks[index].size,m.chunks[index].size);},args={receiver,senderSpki:sender.sign_spki,manifest:m,manifest_sig:item.manifest_sig,fetchChunk,now:clock()};
   const saved=m.kind==='file'?await receiveDurably({...args,root:fileInbox}):await receiveVaultDurably({...args,root:vaultRoot,masterKey:vaultKey});const ack=await rpc(transport,receiver,{action:'ack',receipt:saved.receipt,receipt_sig:saved.receipt_sig},clock);if(ack.manifest_sha256!==item.manifest_sha256||!ack.receipt)fail(409,'receipt_not_confirmed');items.push({id:m.id,kind:m.kind,replayed:saved.replayed});
  }if(!list.next_cursor)return items;if(!UUID.test(list.next_cursor)||cursor&&list.next_cursor<=cursor)fail(503,'invalid_cursor');cursor=list.next_cursor;
 }fail(503,'pagination_budget');
}
