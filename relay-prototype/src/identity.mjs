import {randomUUID,randomBytes,diffieHellman,createHmac,timingSafeEqual,createPublicKey} from 'node:crypto';
import {UUID,HEX,SKEW,scopes,exact,safeInt,canonical,sha,pubKey,b64,newKey,newDevice,sig,verifySig,fail} from './wire.mjs';
const MAX_DEVICES=32,INVITE_MS=5*60000;
const keyHash=spki=>sha(b64(spki,1024));
const labelOk=s=>typeof s==='string'&&s.trim()===s&&s.length>0&&s.length<=80&&!/[\x00-\x1f]/.test(s);
export function validateDevice(d,now=Date.now()){
 if(!exact(d,['id','label','kind','sign_spki','enc_spki','scopes','paired_ms','revoked_ms'])||!UUID.test(d.id)||!labelOk(d.label)||!['phone','desktop','tablet','server'].includes(d.kind)||!Array.isArray(d.scopes)||d.scopes.length<1||d.scopes.length>scopes.length||d.scopes.some(s=>!scopes.includes(s))||new Set(d.scopes).size!==d.scopes.length||!safeInt(d.paired_ms,1,now+SKEW)||!(d.revoked_ms===0||safeInt(d.revoked_ms,d.paired_ms,now+SKEW)))fail(400,'invalid_device');
 pubKey(d.sign_spki);pubKey(d.enc_spki);if(d.sign_spki===d.enc_spki)fail(400,'key_reuse');return d;
}
export function validateRegistry(signed,pinnedOwner,now=Date.now()){
 if(!exact(signed,['registry','registry_sig']))fail(400,'invalid_registry');const r=signed.registry;
 if(!exact(r,['v','owner_id','owner_spki','version','issued_ms','devices'])||r.v!==1||r.owner_id!==pinnedOwner.id||r.owner_spki!==pinnedOwner.spki||!safeInt(r.version,1,Number.MAX_SAFE_INTEGER)||!safeInt(r.issued_ms,1,now+SKEW)||!Array.isArray(r.devices)||r.devices.length>MAX_DEVICES||!verifySig(pinnedOwner.spki,'OBS1-REGISTRY',r,signed.registry_sig))fail(403,'registry_signature');
 const ids=new Set(),keys=new Set([pinnedOwner.spki]);for(const d of r.devices){validateDevice(d,now);if(ids.has(d.id)||keys.has(d.sign_spki)||keys.has(d.enc_spki))fail(400,'duplicate_device_key');ids.add(d.id);keys.add(d.sign_spki);keys.add(d.enc_spki);}
 return r;
}
export function ownerAuthority(clock=Date.now,restored=null){
 let owner,devices=[],version=1;const pending=new Map();
 if(restored){const key=restored.ownerPrivateKey;if(!key||key.type!=='private'||key.asymmetricKeyType!=='ec'||key.asymmetricKeyDetails.namedCurve!=='prime256v1')fail(400,'invalid_owner_key');const spki=createPublicKey(key).export({format:'der',type:'spki'}).toString('base64');
  if(restored.signedRegistry){const pin=restored.pinnedOwner;if(!pin||pin.spki!==spki)fail(403,'owner_key_mismatch');const r=validateRegistry(restored.signedRegistry,pin,clock());owner={id:r.owner_id,spki,privateKey:key};devices=r.devices.map(x=>({...x,scopes:[...x.scopes]}));version=r.version;}
  else{if(restored.ownerId!==undefined&&!UUID.test(restored.ownerId))fail(400,'invalid_owner_id');owner={id:restored.ownerId??randomUUID(),spki,privateKey:key};}
 }else owner={id:randomUUID(),...newKey()};
 const pinned={id:owner.id,spki:owner.spki},fingerprint=keyHash(owner.spki);
 const snapshot=()=>{const registry={v:1,owner_id:owner.id,owner_spki:owner.spki,version,issued_ms:clock(),devices:devices.map(x=>({...x,scopes:[...x.scopes]}))};return {registry,registry_sig:sig(owner.privateKey,'OBS1-REGISTRY',registry)}};
 return {pinned,fingerprint,snapshot,
   offer(){const now=clock();for(const [id,o] of pending)if(o.offer.expires_ms<now)pending.delete(id);if(pending.size>=8)fail(429,'too_many_invites');
     const invitationKey=newKey(),offer={v:1,owner_id:owner.id,owner_spki:owner.spki,invite_id:randomUUID(),challenge:randomBytes(32).toString('base64'),ecdh_spki:invitationKey.spki,expires_ms:now+INVITE_MS};
     pending.set(offer.invite_id,{offer,invitationKey});return {offer,offer_sig:sig(owner.privateKey,'OBS1-PAIR-OFFER',offer)};},
   approve(request,approvedFingerprint,allowedScopes){
     if(!exact(request,['candidate','candidate_sig','ecdh_proof']))fail(400,'invalid_pair');const c=request.candidate,p=pending.get(c?.invite_id),now=clock();
     if(!p||p.offer.expires_ms<now)fail(403,'invite_expired');if(!exact(c,['v','invite_id','owner_id','challenge','device'])||c.v!==1||c.owner_id!==owner.id||c.challenge!==p.offer.challenge)fail(403,'invalid_pair');
     const d=c.device;if(!exact(d,['id','label','kind','sign_spki','enc_spki']))fail(400,'invalid_device');
     if(typeof approvedFingerprint!=='string'||approvedFingerprint!==sha(Buffer.from(canonical(c))))fail(403,'fingerprint_not_approved');
     if(!verifySig(d.sign_spki,'OBS1-PAIR-CANDIDATE',c,request.candidate_sig))fail(403,'pair_proof');
     const shared=diffieHellman({privateKey:p.invitationKey.privateKey,publicKey:pubKey(d.enc_spki)});let proof;
     try{proof=createHmac('sha256',shared).update('OBS1-PAIR-ECDH\n'+canonical(c)).digest();}finally{shared.fill(0);}
     if(!timingSafeEqual(proof,b64(request.ecdh_proof,32,32)))fail(403,'pair_proof');
     if(devices.length>=MAX_DEVICES||devices.some(x=>x.id===d.id||[x.sign_spki,x.enc_spki].includes(d.sign_spki)||[x.sign_spki,x.enc_spki].includes(d.enc_spki))||[d.sign_spki,d.enc_spki].includes(owner.spki))fail(409,'duplicate_device_key');
     const row=validateDevice({...d,scopes:[...allowedScopes].sort(),paired_ms:now,revoked_ms:0},now);
     pending.delete(c.invite_id);devices.push(row);version++;return snapshot();},
   refresh(){version++;return snapshot();},
   setScopes(id,allowed){const d=devices.find(x=>x.id===id&&!x.revoked_ms);if(!d)fail(404,'device_not_found');d.scopes=validateDevice({...d,scopes:[...allowed].sort()},clock()).scopes;version++;return snapshot();},
   revoke(id){const d=devices.find(x=>x.id===id);if(!d)fail(404,'device_not_found');if(!d.revoked_ms){d.revoked_ms=clock();version++;}return snapshot();}
 };
}
export function pairCandidate(offerSigned,pinnedFingerprint,device,now=Date.now()){
 const {offer:o,offer_sig:s}=offerSigned;
 if(!exact(o,['v','owner_id','owner_spki','invite_id','challenge','ecdh_spki','expires_ms'])||o.v!==1||!UUID.test(o.owner_id)||!UUID.test(o.invite_id)||keyHash(o.owner_spki)!==pinnedFingerprint||!safeInt(o.expires_ms,now,now+INVITE_MS+SKEW)||!verifySig(o.owner_spki,'OBS1-PAIR-OFFER',o,s))fail(403,'invalid_offer');
 b64(o.challenge,32,32);pubKey(o.ecdh_spki);
 const candidate={v:1,invite_id:o.invite_id,owner_id:o.owner_id,challenge:o.challenge,device:{id:device.id,label:device.label,kind:device.kind,sign_spki:device.signing.spki,enc_spki:device.encryption.spki}};
 const shared=diffieHellman({privateKey:device.encryption.privateKey,publicKey:pubKey(o.ecdh_spki)});let ecdh_proof;try{ecdh_proof=createHmac('sha256',shared).update('OBS1-PAIR-ECDH\n'+canonical(candidate)).digest('base64');}finally{shared.fill(0);}
 return {request:{candidate,candidate_sig:sig(device.signing.privateKey,'OBS1-PAIR-CANDIDATE',candidate),ecdh_proof},fingerprint:sha(Buffer.from(canonical(candidate)))};
}
export function verifyPeerHello(device,hello,signature,{challenge,registry,pinnedTransport,now=Date.now()}){
 // Transport verifier must independently bind the peer TLS pinned cert or verified tailnet endpoint.
 if(!pinnedTransport||!exact(hello,['v','device','nonce','registry_version','expires_ms'])||hello.v!==1||hello.device!==device||hello.nonce!==challenge||hello.registry_version!==registry.version||!safeInt(hello.expires_ms,now,now+30000))return false;
 const row=registry.devices.find(d=>d.id===device&&!d.revoked_ms);return !!row&&verifySig(row.sign_spki,'OBS1-HELLO',hello,signature);
}
