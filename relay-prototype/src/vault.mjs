import {open,mkdir,unlink,link,lstat} from 'node:fs/promises';
import {resolve,join} from 'node:path';
import {createHash,randomBytes,hkdfSync,createCipheriv,createDecipheriv} from 'node:crypto';
import {UUID,HEX,CHUNK,MAX_META,MAX_CHUNKS,MAX_TRANSFER,sha,b64,canonical,canonBytes,exact,safeInt,safeName,validateManifest,manifestHash,verifySig,createOpenContext,receiptFor,validReceipt,fail} from './wire.mjs';
const MAGIC=Buffer.from([0x4f,0x56,0x31,0]);
function keyFor(master,id,kind){if(!Buffer.isBuffer(master)||master.length!==32||!UUID.test(id)||!['audio','stats','transcript'].includes(kind))fail(400,'invalid_vault_key');return Buffer.from(hkdfSync('sha256',master,Buffer.from(id),Buffer.from('Observatory-local-vault-v1/'+kind),32));}
function iv(p,i){const n=Buffer.alloc(12);p.copy(n);n.writeUInt32BE(i,8);return n;}
const aad=(h,i)=>Buffer.from('OV1\n'+h.id+'\n'+h.kind+'\n'+h.manifest_sha256+'\n'+h.frames+'\n'+i),size=n=>{const b=Buffer.alloc(4);b.writeUInt32BE(n);return b;};
function seal(k,p,h,i,b){const c=createCipheriv('aes-256-gcm',k,iv(p,i));c.setAAD(aad(h,i));return Buffer.concat([c.update(b),c.final(),c.getAuthTag()]);}
function unseal(k,p,h,i,b){try{if(b.length<16)fail(409,'vault_integrity');const d=createDecipheriv('aes-256-gcm',k,iv(p,i));d.setAAD(aad(h,i));d.setAuthTag(b.subarray(-16));return Buffer.concat([d.update(b.subarray(0,-16)),d.final()]);}catch{fail(409,'vault_integrity');}}
async function readExact(fd,n){let o=0;const b=Buffer.alloc(n);while(o<n){const r=await fd.read(b,o,n-o,null);if(!r.bytesRead)fail(409,'vault_integrity');o+=r.bytesRead;}return b;}
async function safeDir(p){await mkdir(p,{recursive:true,mode:0o700});const s=await lstat(p);if(!s.isDirectory()||s.isSymbolicLink())fail(400,'invalid_vault_directory');}
async function safeRead(p){const s=await lstat(p);if(!s.isFile()||s.isSymbolicLink())fail(400,'invalid_vault_file');return open(p,'r');}
async function privateWrite(p,b){const fd=await open(p,'wx',0o600);try{await fd.writeFile(b);await fd.sync();}finally{await fd.close();}}
async function syncDir(p){try{const fd=await open(p,'r');try{await fd.sync();}finally{await fd.close();}}catch(e){if(!['EINVAL','EPERM','EISDIR'].includes(e.code))throw e;}}
function validMeta(m){if(!exact(m,['name','mime','plaintext_bytes','plaintext_sha256'])||!safeName(m.name)||typeof m.mime!=='string'||m.mime.length>200||!/^[\w.+-]+\/[\w.+-]+$/i.test(m.mime)||!safeInt(m.plaintext_bytes,0,MAX_TRANSFER)||!HEX.test(m.plaintext_sha256))fail(400,'invalid_metadata');return m;}
export async function withVault({path,masterKey,expectedId,expectedManifestSha,kind},consumer){
 const fd=await safeRead(path);let key;
 try{if(!(await readExact(fd,4)).equals(MAGIC))fail(409,'vault_integrity');const n=(await readExact(fd,4)).readUInt32BE();if(!safeInt(n,1,32768))fail(409,'vault_integrity');
  const h=JSON.parse((await readExact(fd,n)).toString('utf8'));if(!exact(h,['v','id','kind','manifest_sha256','nonce_prefix','frames','meta'])||h.v!==1||h.id!==expectedId||h.kind!==kind||h.manifest_sha256!==expectedManifestSha||!HEX.test(h.manifest_sha256)||!safeInt(h.frames,1,MAX_CHUNKS))fail(409,'vault_integrity');
  const p=b64(h.nonce_prefix,8,8);key=keyFor(masterKey,h.id,h.kind);const meta=validMeta(JSON.parse(unseal(key,p,h,0xffffffff,b64(h.meta,MAX_META,16)).toString('utf8')));let completed=false;
  async function* frames(){const whole=createHash('sha256');let total=0;for(let i=0;i<h.frames;i++){const n=(await readExact(fd,4)).readUInt32BE();if(!safeInt(n,16,CHUNK))fail(409,'vault_integrity');const b=unseal(key,p,h,i,await readExact(fd,n));try{total+=b.length;if(total>meta.plaintext_bytes)fail(409,'vault_integrity');whole.update(b);yield b;}finally{b.fill(0);}}if((await fd.read(Buffer.alloc(1),0,1,null)).bytesRead||total!==meta.plaintext_bytes||whole.digest('hex')!==meta.plaintext_sha256)fail(409,'vault_integrity');completed=true;}
  const result=await consumer(meta,frames());if(!completed)fail(409,'vault_read_incomplete');return result;
 }finally{key?.fill(0);await fd.close();}
}
const verifyExisting=(path,masterKey,m)=>withVault({path,masterKey,expectedId:m.id,expectedManifestSha:manifestHash(m),kind:m.kind},async(meta,frames)=>{for await(const _ of frames){}return meta;});
export async function receiveVaultDurably({root,masterKey,receiver,senderSpki,manifest:m,manifest_sig,fetchChunk,now=Date.now()}){
 validateManifest(m);if(!['audio','stats'].includes(m.kind)||m.to!==receiver.id||!verifySig(senderSpki,'OBS1-MANIFEST',m,manifest_sig))fail(403,'manifest_signature');
 const remote=createOpenContext({recipientPrivateKey:receiver.encryption.privateKey,manifest:m}),base=resolve(root),dir=join(base,m.id),path=join(dir,'archive.ov1'),receiptPath=join(dir,'receipt.json'),lockPath=join(dir,'.receive.lock');let fd,tmp,lock,key;
 try{await safeDir(base);await safeDir(dir);try{lock=await open(lockPath,'wx',0o600);}catch(e){if(e.code==='EEXIST')fail(409,'receive_in_progress_or_recovery_required');throw e;}
  const meta=validMeta(JSON.parse(remote.decrypt(0xffffffff,b64(m.meta,MAX_META,16)).toString('utf8')));let prior=null,existing=false;
  try{const r=await safeRead(receiptPath);try{prior=JSON.parse(await r.readFile('utf8'));}finally{await r.close();}}catch(e){if(e.code!=='ENOENT')throw e;}
  try{const priorMeta=await verifyExisting(path,masterKey,m);if(canonical(priorMeta)!==canonical(meta))fail(409,'vault_integrity');existing=true;}catch(e){if(e.code!=='ENOENT')throw e;}
  if(prior){if(!existing||!validReceipt(prior.receipt,m,receiver.signing.spki,prior.receipt_sig,now))fail(409,'receipt_conflict');return {...prior,path,replayed:true};}
  if(!existing){const p=randomBytes(8);key=keyFor(masterKey,m.id,m.kind);const h={v:1,id:m.id,kind:m.kind,manifest_sha256:manifestHash(m),nonce_prefix:p.toString('base64'),frames:m.chunks.length,meta:''};h.meta=seal(key,p,h,0xffffffff,canonBytes(meta)).toString('base64');const header=canonBytes(h);tmp=join(dir,'.incoming-'+randomBytes(8).toString('hex'));fd=await open(tmp,'wx',0o600);await fd.writeFile(Buffer.concat([MAGIC,size(header.length),header]));
   const whole=createHash('sha256');let total=0;for(const d of m.chunks){const plain=remote.decrypt(d.index,await fetchChunk(d.index));try{total+=plain.length;if(total>meta.plaintext_bytes)fail(409,'plaintext_integrity');whole.update(plain);const encrypted=seal(key,p,h,d.index,plain);await fd.writeFile(Buffer.concat([size(encrypted.length),encrypted]));}finally{plain.fill(0);}}
   if(total!==meta.plaintext_bytes||whole.digest('hex')!==meta.plaintext_sha256)fail(409,'plaintext_integrity');await fd.sync();await fd.close();fd=null;await link(tmp,path);await syncDir(dir);await unlink(tmp);tmp=null;}
  const receipt=receiptFor(receiver,m,now);await privateWrite(receiptPath,canonBytes(receipt));await syncDir(dir);await syncDir(base);return {...receipt,path,replayed:false};
 }finally{key?.fill(0);remote.destroy();if(fd)await fd.close().catch(()=>{});if(tmp)await unlink(tmp).catch(()=>{});if(lock){await lock.close();await unlink(lockPath).catch(()=>{});}}
}
export async function saveTranscript({root,clipId,manifestSha,masterKey,transcript}){
 if(!UUID.test(clipId)||!HEX.test(manifestSha)||typeof transcript!=='string'||Buffer.byteLength(transcript)>CHUNK-16)fail(400,'invalid_transcript');
 const bytes=Buffer.from(transcript),base=resolve(root),dir=join(base,clipId),path=join(dir,'transcript.ov1'),p=randomBytes(8),key=keyFor(masterKey,clipId,'transcript');
 try{await safeDir(base);await safeDir(dir);const h={v:1,id:clipId,kind:'transcript',manifest_sha256:manifestSha,nonce_prefix:p.toString('base64'),frames:1,meta:''};h.meta=seal(key,p,h,0xffffffff,canonBytes({name:'transcript.txt',mime:'text/plain',plaintext_bytes:bytes.length,plaintext_sha256:sha(bytes)})).toString('base64');const header=canonBytes(h),sealed=seal(key,p,h,0,bytes),tmp=join(dir,'.transcript-'+randomBytes(8).toString('hex'));try{await privateWrite(tmp,Buffer.concat([MAGIC,size(header.length),header,size(sealed.length),sealed]));await link(tmp,path);await syncDir(dir);return path;}finally{await unlink(tmp).catch(()=>{});}}finally{bytes.fill(0);key.fill(0);}
}
export async function transcribeLocal({root,path,clipId,manifestSha,masterKey,offlineAdapter,offlineIsolationVerified}){
 if(offlineIsolationVerified!==true||typeof offlineAdapter!=='function')fail(403,'offline_asr_required');
 const transcript=await withVault({path,masterKey,expectedId:clipId,expectedManifestSha:manifestSha,kind:'audio'},(metadata,frames)=>offlineAdapter({metadata,frames}));
 return saveTranscript({root,clipId,manifestSha,masterKey,transcript});
}
