import {createHash,createPublicKey,createPrivateKey,generateKeyPairSync,sign,verify,randomBytes,randomUUID,diffieHellman,hkdfSync,createCipheriv,createDecipheriv,timingSafeEqual} from 'node:crypto';
export const VERSION=1,PATH='/api/relay',CHUNK=3*1024*1024,MAX_BODY=4300000,MAX_META=16384,MAX_CHUNKS=1024,MAX_TRANSFER=1024*1024*1024,ACK_TTL=24*3600000,SETTLE_MS=10*60000,SKEW=5*60000;
export const UUID=/^[a-f0-9]{8}-[a-f0-9]{4}-[1-8][a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/,HEX=/^[a-f0-9]{64}$/;
export const kinds=['file','audio','stats'], scopes=['relay:send','relay:receive','relay:stats'];
export class ProtocolError extends Error{constructor(status,code){super(code);this.status=status;this.code=code;}}
export const fail=(status,code)=>{throw new ProtocolError(status,code)};
export function exact(v,keys){return v!==null&&typeof v==='object'&&!Array.isArray(v)&&Object.getPrototypeOf(v)===Object.prototype&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));}
export const sha=v=>createHash('sha256').update(v).digest('hex');
export const safeInt=(x,min,max)=>Number.isSafeInteger(x)&&x>=min&&x<=max;
export function canonical(v,depth=0){
 if(depth>20)fail(400,'invalid_json');
 if(v===null||typeof v==='boolean'||typeof v==='string')return JSON.stringify(v);
 if(typeof v==='number'&&Number.isSafeInteger(v))return String(v);
 if(Array.isArray(v))return '['+v.map(x=>canonical(x,depth+1)).join(',')+']';
 if(v&&typeof v==='object'&&Object.getPrototypeOf(v)===Object.prototype)return '{'+Object.keys(v).sort().map(k=>JSON.stringify(k)+':'+canonical(v[k],depth+1)).join(',')+'}';
 fail(400,'invalid_json');
}
export const canonBytes=v=>Buffer.from(canonical(v),'utf8');
export function b64(value,max=CHUNK,min=1){if(typeof value!=='string'||value.length>Math.ceil(max/3)*4||value.length%4!==0||!(/^[A-Za-z0-9+/]+={0,2}$/).test(value))fail(400,'invalid_base64');const b=Buffer.from(value,'base64');if(b.length<min||b.length>max||b.toString('base64')!==value)fail(400,'invalid_base64');return b;}
export function pubKey(spki){try{const der=b64(spki,1024),key=createPublicKey({key:der,type:'spki',format:'der'});if(key.asymmetricKeyType!=='ec'||key.asymmetricKeyDetails.namedCurve!=='prime256v1'||!key.export({type:'spki',format:'der'}).equals(der))fail(400,'invalid_key');return key;}catch(e){if(e instanceof ProtocolError)throw e;fail(400,'invalid_key');}}
export function newKey(){const p=generateKeyPairSync('ec',{namedCurve:'prime256v1'});return {privateKey:p.privateKey,spki:p.publicKey.export({format:'der',type:'spki'}).toString('base64')};}
export function newDevice(label,kind){return {id:randomUUID(),label,kind,signing:newKey(),encryption:newKey()};}
export function sig(key,kind,doc){return sign('sha256',Buffer.from(kind+'\n'+canonical(doc)),key).toString('base64');}
export function verifySig(spki,kind,doc,signature){try{return verify('sha256',Buffer.from(kind+'\n'+canonical(doc)),pubKey(spki),b64(signature,128));}catch{return false;}}
export const manifestHash=m=>sha(canonBytes(m));
export function validateManifest(m){
 if(!exact(m,['v','id','from','to','kind','created_ms','expires_ms','ephemeral_spki','nonce_prefix','meta','chunks'])||m.v!==1||!UUID.test(m.id)||!UUID.test(m.from)||!UUID.test(m.to)||m.from===m.to||!kinds.includes(m.kind)||!safeInt(m.created_ms,1,9999999999999)||m.expires_ms!==0)fail(400,'invalid_manifest');
 pubKey(m.ephemeral_spki);b64(m.nonce_prefix,8,8);b64(m.meta,MAX_META,16);
 if(!Array.isArray(m.chunks)||m.chunks.length<1||m.chunks.length>MAX_CHUNKS)fail(400,'invalid_manifest');
 let bytes=0;for(let i=0;i<m.chunks.length;i++){const c=m.chunks[i];if(!exact(c,['index','size','sha256'])||c.index!==i||!safeInt(c.size,16,CHUNK)||!HEX.test(c.sha256))fail(400,'invalid_chunk_descriptor');bytes+=c.size;}
 if(bytes>MAX_TRANSFER)fail(413,'transfer_too_large');return {bytes,hash:manifestHash(m)};
}
function keyFor(privateKey,publicSpki,id){const shared=diffieHellman({privateKey,publicKey:pubKey(publicSpki)});try{return Buffer.from(hkdfSync('sha256',shared,Buffer.from(id),Buffer.from('Observatory-relay-v1'),32));}finally{shared.fill(0);}}
function nonce(prefix,index){const iv=Buffer.alloc(12);prefix.copy(iv);iv.writeUInt32BE(index,8);return iv;}
const aad=(id,i)=>Buffer.from('OBS1\n'+id+'\n'+String(i));
function encrypt(key,prefix,id,i,plain){const c=createCipheriv('aes-256-gcm',key,nonce(prefix,i));c.setAAD(aad(id,i));return Buffer.concat([c.update(plain),c.final(),c.getAuthTag()]);}
function decrypt(key,prefix,id,i,payload){const d=createDecipheriv('aes-256-gcm',key,nonce(prefix,i));d.setAAD(aad(id,i));d.setAuthTag(payload.subarray(-16));return Buffer.concat([d.update(payload.subarray(0,-16)),d.final()]);}
export function safeName(name){return typeof name==='string'&&name.length>=1&&name.length<=240&&Buffer.byteLength(name,"utf8")<=240&&!/[\\/\x00-\x1f\u202a-\u202e\u2066-\u2069<>:"|?*]/u.test(name)&&!['.','..','.receive.lock'].includes(name)&&!name.startsWith('.observatory-')&&!name.startsWith('.incoming-')&&!/^[ ]|[. ]$/.test(name)&&!/^(?:con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(name);}
export function sealTransfer({sender,receiver,kind,name,mime,plaintext,id=randomUUID(),now=Date.now(),chunkSize=1024*1024}){
 if(!UUID.test(id)||!UUID.test(sender.id)||!UUID.test(receiver.id)||!safeName(name)||typeof mime!=='string'||mime.length>200||!/^[\w.+-]+\/[\w.+-]+$/i.test(mime)||!Buffer.isBuffer(plaintext)||!safeInt(chunkSize,1,CHUNK-16)||plaintext.length>MAX_TRANSFER-16)fail(400,'invalid_source');
 const ephemeral=newKey(),prefix=randomBytes(8),key=keyFor(ephemeral.privateKey,receiver.enc_spki??receiver.encryption.spki,id);const ciphertext=[];
 try{
  const encryptedMeta=encrypt(key,prefix,id,0xffffffff,canonBytes({name,mime,plaintext_bytes:plaintext.length,plaintext_sha256:sha(plaintext)}));
  for(let pos=0,i=0;pos<plaintext.length||i===0;pos+=chunkSize,i++){if(i>=MAX_CHUNKS)fail(413,'transfer_too_large');ciphertext.push(encrypt(key,prefix,id,i,plaintext.subarray(pos,pos+chunkSize)));}
  const manifest={v:1,id,from:sender.id,to:receiver.id,kind,created_ms:now,expires_ms:0,ephemeral_spki:ephemeral.spki,nonce_prefix:prefix.toString('base64'),meta:encryptedMeta.toString('base64'),chunks:ciphertext.map((b,index)=>({index,size:b.length,sha256:sha(b)}))};validateManifest(manifest);
  return {manifest,manifest_sig:sig(sender.signing.privateKey,'OBS1-MANIFEST',manifest),ciphertext};
 }finally{key.fill(0);}
}
export function decryptTransfer({receiver,senderSpki,manifest:m,manifest_sig,ciphertext}){
 validateManifest(m);if(m.to!==receiver.id||!verifySig(senderSpki,'OBS1-MANIFEST',m,manifest_sig))fail(403,'manifest_signature');
 if(!Array.isArray(ciphertext)||ciphertext.length!==m.chunks.length)fail(409,'incomplete');
 const key=keyFor(receiver.encryption.privateKey,m.ephemeral_spki,m.id),prefix=b64(m.nonce_prefix,8,8);
 try{
  const meta=JSON.parse(decrypt(key,prefix,m.id,0xffffffff,b64(m.meta,MAX_META,16)).toString('utf8'));
  if(!exact(meta,['name','mime','plaintext_bytes','plaintext_sha256'])||!safeName(meta.name)||typeof meta.mime!=='string'||!/^[\w.+-]+\/[\w.+-]+$/i.test(meta.mime)||!safeInt(meta.plaintext_bytes,0,MAX_TRANSFER)||!HEX.test(meta.plaintext_sha256))fail(400,'invalid_metadata');
  const parts=[];for(let i=0;i<ciphertext.length;i++){const p=ciphertext[i],desc=m.chunks[i];if(!Buffer.isBuffer(p)||p.length!==desc.size||sha(p)!==desc.sha256)fail(409,'ciphertext_integrity');parts.push(decrypt(key,prefix,m.id,i,p));}
  const plain=Buffer.concat(parts);if(plain.length!==meta.plaintext_bytes||sha(plain)!==meta.plaintext_sha256)fail(409,'plaintext_integrity');return {meta,plaintext:plain};
 }catch(e){if(e instanceof ProtocolError)throw e;fail(409,'decrypt_failed');}finally{key.fill(0);}
}
export function receiptFor(receiver,m,now=Date.now()){const receipt={v:1,id:m.id,manifest_sha256:manifestHash(m),to:receiver.id,received_ms:now};return {receipt,receipt_sig:sig(receiver.signing.privateKey,'OBS1-RECEIPT',receipt)};}
export function validReceipt(r,m,spki,signature,now){return exact(r,['v','id','manifest_sha256','to','received_ms'])&&r.v===1&&r.id===m.id&&r.manifest_sha256===manifestHash(m)&&r.to===m.to&&safeInt(r.received_ms,m.created_ms-SKEW,now+SKEW)&&verifySig(spki,'OBS1-RECEIPT',r,signature);}
function requestText(method,path,time,nonce,body){return Buffer.from('OBS1\n'+method+'\n'+path+'\n'+time+'\n'+nonce+'\n'+sha(body));}
export function signedRequest(device,doc,now=Date.now(),nonce=randomBytes(16).toString('hex')){const body=canonBytes(doc),time=String(now);return {method:'POST',path:PATH,headers:{'x-obs-device':device.id,'x-obs-time':time,'x-obs-nonce':nonce,'x-obs-signature':sign('sha256',requestText('POST',PATH,time,nonce,body),device.signing.privateKey).toString('base64')},body};}
export function requestAuth(req,registry,now){
 if(req.method!=='POST'||req.path!==PATH)fail(405,'method');
 if(!Buffer.isBuffer(req.body)||req.body.length>MAX_BODY)fail(413,'body_size');
 const h=req.headers??{},d=h['x-obs-device'],time=h['x-obs-time'],n=h['x-obs-nonce'],s=h['x-obs-signature'];
 if(!UUID.test(d??'')||typeof time!=='string'||!/^\d{13}$/.test(time)||!safeInt(Number(time),now-SKEW,now+SKEW)||!(/^[a-f0-9]{32}$/).test(n??'')||typeof s!=='string')fail(401,'unauthorized');
 const device=registry?.devices.find(x=>x.id===d);if(!device||device.revoked_ms!==0)fail(401,'unauthorized');
 let ok=false;try{ok=verify('sha256',requestText('POST',PATH,time,n,req.body),pubKey(device.sign_spki),b64(s,128));}catch{}
 if(!ok)fail(401,'unauthorized');return {device,nonce:n,expires:Number(time)+SKEW};
}
export function createSealContext({recipientSpki,id}){
 if(!UUID.test(id))fail(400,'invalid_id');const ephemeral=newKey(),prefix=randomBytes(8),key=keyFor(ephemeral.privateKey,recipientSpki,id);let destroyed=false;const used=new Set();
 return {ephemeral_spki:ephemeral.spki,nonce_prefix:prefix.toString('base64'),encrypt(index,plain){if(destroyed||used.has(index)||!(safeInt(index,0,MAX_CHUNKS-1)||index===0xffffffff)||!Buffer.isBuffer(plain)||plain.length>(index===0xffffffff?MAX_META-16:CHUNK-16))fail(400,'invalid_frame');used.add(index);return encrypt(key,prefix,id,index,plain);},destroy(){if(!destroyed){key.fill(0);destroyed=true;}}};
}
export function createOpenContext({recipientPrivateKey,manifest:m}){
 validateManifest(m);const prefix=b64(m.nonce_prefix,8,8),key=keyFor(recipientPrivateKey,m.ephemeral_spki,m.id);let closed=false;
 return {decrypt(index,data){if(closed||!(safeInt(index,0,m.chunks.length-1)||index===0xffffffff)||!Buffer.isBuffer(data))fail(400,'invalid_frame');try{if(index!==0xffffffff){const c=m.chunks[index];if(data.length!==c.size||sha(data)!==c.sha256)fail(409,'ciphertext_integrity');}return decrypt(key,prefix,m.id,index,data);}catch(e){if(e instanceof ProtocolError)throw e;fail(409,'decrypt_failed');}},destroy(){if(!closed){key.fill(0);closed=true;}}};
}
