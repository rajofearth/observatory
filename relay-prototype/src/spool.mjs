import {open,mkdir,readdir,readFile,rename,link,unlink,rm,lstat,rmdir} from 'node:fs/promises';
import {createReadStream} from 'node:fs';
import {resolve,join,dirname} from 'node:path';
import {randomUUID,randomBytes,createHash} from 'node:crypto';
import {UUID,HEX,CHUNK,MAX_META,MAX_CHUNKS,MAX_TRANSFER,canonical,canonBytes,exact,safeInt,sha,b64,safeName,validateManifest,manifestHash,sig,verifySig,createSealContext,createOpenContext,receiptFor,validReceipt,fail} from './wire.mjs';
async function dir(path){await mkdir(path,{recursive:true,mode:0o700});const s=await lstat(path);if(!s.isDirectory()||s.isSymbolicLink())fail(400,'invalid_directory');}
async function regular(path){const s=await lstat(path);if(!s.isFile()||s.isSymbolicLink())fail(400,'invalid_file');return s;}
async function syncDir(path){try{const f=await open(path,'r');try{await f.sync();}finally{await f.close();}}catch(e){if(!['EINVAL','EPERM','EISDIR'].includes(e.code))throw e;}}
async function write(path,bytes){const fd=await open(path,'wx',0o600);try{await fd.writeFile(bytes);await fd.sync();}finally{await fd.close();}}
const mimeOk=m=>typeof m==='string'&&m.length<=200&&/^[\w.+-]+\/[\w.+-]+$/i.test(m);
function metaValid(m){if(!exact(m,['name','mime','plaintext_bytes','plaintext_sha256'])||!safeName(m.name)||!mimeOk(m.mime)||!safeInt(m.plaintext_bytes,0,MAX_TRANSFER)||!HEX.test(m.plaintext_sha256))fail(400,'invalid_metadata');return m;}
export async function sealToSpool({root,source,sender,recipient,kind,name,mime,chunkBytes=1024*1024,maxCipherBytes=MAX_TRANSFER,maxSpoolBytes=512*1024*1024,id=randomUUID(),now=Date.now()}){
 if(!UUID.test(id)||!safeName(name)||!mimeOk(mime)||!safeInt(chunkBytes,1,CHUNK-16)||!safeInt(maxCipherBytes,16,MAX_TRANSFER)||!safeInt(maxSpoolBytes,16,2*1024*1024*1024))fail(400,'invalid_source');
 root=resolve(root);await dir(root);const lockPath=join(root,'.budget.lock');let lock;try{lock=await open(lockPath,'wx',0o600);}catch(e){if(e.code==='EEXIST')fail(409,'spool_busy_or_recovery_required');throw e;}
 const dest=join(root,id),tmp=join(root,'.'+id+'-'+randomBytes(8).toString('hex')+'.tmp'),buf=Buffer.alloc(chunkBytes),hash=createHash('sha256'),chunks=[];let ctx,used=0,total=0,fill=0,done=false,created=false;
 try{
  let existing=0;for(const n of await readdir(root)){if(!UUID.test(n)&&!/^\.[a-f0-9-]{36}-[a-f0-9]{16}\.tmp$/.test(n))continue;const p=join(root,n),d=await lstat(p);if(!d.isDirectory()||d.isSymbolicLink())fail(400,'invalid_directory');for(const f of await readdir(p)){existing+=(await regular(join(p,f))).size;}}
  if(existing+65536>=maxSpoolBytes)fail(429,'spool_limit_keep_source');await mkdir(tmp,{mode:0o700});created=true;
  ctx=createSealContext({recipientSpki:recipient.enc_spki??recipient.encryption.spki,id});
  const frame=async bytes=>{const index=chunks.length;if(index>=MAX_CHUNKS)fail(413,'too_many_chunks');const sealed=ctx.encrypt(index,bytes);used+=sealed.length;if(used>maxCipherBytes||existing+used+65536>maxSpoolBytes)fail(413,'spool_limit_keep_source');await write(join(tmp,index+'.bin'),sealed);chunks.push({index,size:sealed.length,sha256:sha(sealed)});};
  for await(const part of source){if(!(part instanceof Uint8Array))fail(400,'invalid_source');const input=Buffer.from(part.buffer,part.byteOffset,part.byteLength);hash.update(input);total+=input.length;if(total>maxCipherBytes)fail(413,'spool_limit_keep_source');let pos=0;while(pos<input.length){const n=Math.min(buf.length-fill,input.length-pos);input.copy(buf,fill,pos,pos+n);pos+=n;fill+=n;if(fill===buf.length){await frame(buf);buf.fill(0);fill=0;}}}
  if(fill||!chunks.length)await frame(buf.subarray(0,fill));const meta=ctx.encrypt(0xffffffff,canonBytes({name,mime,plaintext_bytes:total,plaintext_sha256:hash.digest('hex')}));
  const manifest={v:1,id,from:sender.id,to:recipient.id,kind,created_ms:now,expires_ms:0,ephemeral_spki:ctx.ephemeral_spki,nonce_prefix:ctx.nonce_prefix,meta:meta.toString('base64'),chunks};validateManifest(manifest);const manifest_sig=sig(sender.signing.privateKey,'OBS1-MANIFEST',manifest);
  await write(join(tmp,'manifest.json'),canonBytes({manifest,manifest_sig}));await syncDir(tmp);try{await lstat(dest);fail(409,'spool_exists');}catch(e){if(e.code!=='ENOENT')throw e;}await rename(tmp,dest);await syncDir(root);done=true;
  return {id,root,dir:dest,manifest,manifest_sig,cipher_bytes:used};
 }finally{buf.fill(0);ctx?.destroy();if(created&&!done)await rm(tmp,{recursive:true,force:true});await lock.close();await unlink(lockPath).catch(()=>{});}
}
export async function readSpool(root,id){if(!UUID.test(id))fail(400,'invalid_id');root=resolve(root);const dest=join(root,id),d=await lstat(dest);if(!d.isDirectory()||d.isSymbolicLink())fail(400,'invalid_directory');const p=join(dest,'manifest.json');if((await regular(p)).size>2*1024*1024)fail(400,'invalid_spool');const x=JSON.parse(await readFile(p));if(!exact(x,['manifest','manifest_sig'])||x.manifest.id!==id)fail(400,'invalid_spool');validateManifest(x.manifest);return {...x,root,dir:dest};}
export async function spoolChunk(spool,index){const d=spool.manifest.chunks[index];if(!d)fail(404,'not_found');const p=join(spool.dir,index+'.bin');await regular(p);const b=await readFile(p);if(b.length!==d.size||sha(b)!==d.sha256)fail(409,'spool_integrity');return b;}
export async function pruneSpoolAfterReceipt({spool,receipt,receipt_sig,receiverSpki,now=Date.now()}){
 if(!validReceipt(receipt,spool.manifest,receiverSpki,receipt_sig,now))fail(409,'invalid_receipt');
 const root=resolve(spool.root);if(resolve(spool.dir)!==join(root,spool.manifest.id))fail(400,'invalid_directory');const stored=await readSpool(root,spool.manifest.id);if(manifestHash(stored.manifest)!==manifestHash(spool.manifest)||stored.manifest_sig!==spool.manifest_sig)fail(409,'spool_conflict');
 const receipts=join(root,'receipts');await dir(receipts);const path=join(receipts,spool.manifest.id+'.json');
 try{await write(path,canonBytes({receipt,receipt_sig}));await syncDir(receipts);}catch(e){if(e.code!=='EEXIST')throw e;await regular(path);const existing=JSON.parse(await readFile(path));if(canonical(existing.receipt)!==canonical(receipt)||!validReceipt(existing.receipt,spool.manifest,receiverSpki,existing.receipt_sig,now))fail(409,'receipt_conflict');}
 for(const d of stored.manifest.chunks){const p=join(stored.dir,d.index+'.bin');try{await regular(p);const b=await readFile(p);if(b.length!==d.size||sha(b)!==d.sha256)fail(409,'spool_integrity');await unlink(p);}catch(e){if(e.code!=='ENOENT')throw e;}}
 await unlink(join(stored.dir,'manifest.json'));try{await rmdir(stored.dir);}catch(e){if(e.code!=='ENOTEMPTY')throw e;}await syncDir(root);return true;
}
async function fileDigest(path,max){await regular(path);const h=createHash('sha256');let bytes=0;for await(const b of createReadStream(path,{highWaterMark:128*1024})){bytes+=b.length;if(bytes>max)fail(409,'destination_conflict');h.update(b);}return {bytes,sha256:h.digest('hex')};}
export async function receiveDurably({root,receiver,senderSpki,manifest:m,manifest_sig,fetchChunk,now=Date.now()}){
 validateManifest(m);if(m.kind!=='file')fail(400,'encrypted_vault_required');if(m.to!==receiver.id||!verifySig(senderSpki,'OBS1-MANIFEST',m,manifest_sig))fail(403,'manifest_signature');
 const ctx=createOpenContext({recipientPrivateKey:receiver.encryption.privateKey,manifest:m}),base=resolve(root),dest=join(base,m.id),lockPath=join(dest,'.receive.lock');let lock,fd,tmp;
 try{await dir(base);await dir(dest);try{lock=await open(lockPath,'wx',0o600);}catch(e){if(e.code==='EEXIST')fail(409,'receive_in_progress_or_recovery_required');throw e;}
  const meta=metaValid(JSON.parse(ctx.decrypt(0xffffffff,b64(m.meta,MAX_META,16)).toString('utf8'))),path=join(dest,meta.name),receiptPath=join(dest,'.observatory-receipt.json');let saved;
  try{await regular(receiptPath);saved=JSON.parse(await readFile(receiptPath));}catch(e){if(e.code!=='ENOENT')throw e;}
  let existing;try{existing=await fileDigest(path,meta.plaintext_bytes);}catch(e){if(e.code!=='ENOENT')throw e;}if(existing&&(existing.bytes!==meta.plaintext_bytes||existing.sha256!==meta.plaintext_sha256))fail(409,'destination_conflict');
  if(saved){if(!existing||!validReceipt(saved.receipt,m,receiver.signing.spki,saved.receipt_sig,now))fail(409,'receipt_conflict');return {...saved,path,replayed:true};}
  if(!existing){tmp=join(dest,'.incoming-'+randomBytes(8).toString('hex'));fd=await open(tmp,'wx',0o600);const whole=createHash('sha256');let total=0;for(const d of m.chunks){const plain=ctx.decrypt(d.index,await fetchChunk(d.index));try{total+=plain.length;if(total>meta.plaintext_bytes)fail(409,'plaintext_integrity');whole.update(plain);await fd.writeFile(plain);}finally{plain.fill(0);}}
   if(total!==meta.plaintext_bytes||whole.digest('hex')!==meta.plaintext_sha256)fail(409,'plaintext_integrity');await fd.sync();await fd.close();fd=null;try{await link(tmp,path);}catch(e){if(e.code==='EEXIST')fail(409,'destination_conflict');throw e;}await syncDir(dest);await unlink(tmp);tmp=null;}
  const receipt=receiptFor(receiver,m,now);await write(receiptPath,canonBytes(receipt));await syncDir(dest);await syncDir(base);return {...receipt,path,replayed:false};
 }finally{ctx.destroy();if(fd)await fd.close().catch(()=>{});if(tmp)await unlink(tmp).catch(()=>{});if(lock){await lock.close();await unlink(lockPath).catch(()=>{});}}
}
