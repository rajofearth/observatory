import {mkdir,open,readFile,rename,unlink,stat,link,rm,readdir} from 'node:fs/promises';
import {resolve,join,dirname} from 'node:path';
import {randomBytes} from 'node:crypto';
import {sha,fail} from './wire.mjs';
const validPath=p=>typeof p==='string'&&/^observatory-relay\/v1\/(?:ledger\.json|objects\/[a-f0-9-]{36}\/[0-9]{1,4}-[a-f0-9]{64}\.bin|receipts\/[a-f0-9-]{36}\.json)$/.test(p);
function requirePath(p){if(!validPath(p))fail(400,'invalid_internal_path');}
export class MemoryStore{
 #objects=new Map();
 async getTagged(p){requirePath(p);const b=this.#objects.get(p);return b?{body:Buffer.from(b),etag:sha(b)}:null;}
 async get(p){return (await this.getTagged(p))?.body??null;}
 async head(p){const x=await this.getTagged(p);return x?{size:x.body.length}:null;}
 async cas(p,etag,b){requirePath(p);const prior=this.#objects.get(p);if((prior?sha(prior):null)!==etag)return false;this.#objects.set(p,Buffer.from(b));return true;}
 async putIfAbsent(p,b){return this.cas(p,null,b);}
 async remove(p){requirePath(p);this.#objects.delete(p);}
 async hasData(){return [...this.#objects.keys()].some(p=>p.includes("/objects/")||p.includes("/receipts/"));}
 inspectSynthetic(){return [...this.#objects].map(([path,bytes])=>({path,bytes:Buffer.from(bytes)}));}
}
export class DirectoryStore{
 constructor(root){this.root=resolve(root);}
 path(p){requirePath(p);return join(this.root,p);}
 async getTagged(p){try{const b=await readFile(this.path(p));return {body:b,etag:sha(b)};}catch(e){if(e.code==='ENOENT')return null;throw e;}}
 async get(p){return (await this.getTagged(p))?.body??null;}
 async head(p){try{return {size:(await stat(this.path(p))).size};}catch(e){if(e.code==='ENOENT')return null;throw e;}}
 async atomicTemp(dest,b){await mkdir(dirname(dest),{recursive:true,mode:0o700});const tmp=dest+'.'+randomBytes(8).toString('hex')+'.tmp',fd=await open(tmp,'wx',0o600);try{await fd.writeFile(b);await fd.sync();}finally{await fd.close();}return tmp;}
 async syncDir(p){try{const f=await open(dirname(p),'r');try{await f.sync();}finally{await f.close();}}catch(e){if(!['EINVAL','EPERM','EISDIR'].includes(e.code))throw e;}}
 async putIfAbsent(p,b){const dest=this.path(p),tmp=await this.atomicTemp(dest,b);try{await link(tmp,dest);await this.syncDir(dest);return true;}catch(e){if(e.code==='EEXIST')return false;throw e;}finally{await unlink(tmp).catch(()=>{});}}
 async cas(p,etag,b){const dest=this.path(p);await mkdir(dirname(dest),{recursive:true,mode:0o700});const lock=dest+'.lock';let l;try{l=await open(lock,'wx',0o600);}catch(e){if(e.code==='EEXIST')return false;throw e;}
   try{const old=await this.getTagged(p);if((old?.etag??null)!==etag)return false;const tmp=await this.atomicTemp(dest,b);try{await rename(tmp,dest);await this.syncDir(dest);return true;}finally{await unlink(tmp).catch(()=>{});}}finally{await l.close();await unlink(lock).catch(()=>{});}}
 async hasData(){for(const suffix of ["objects","receipts"]){try{if((await readdir(join(this.root,"observatory-relay/v1",suffix))).length)return true;}catch(e){if(e.code!=="ENOENT")throw e;}}return false;}
 async remove(p){const dest=this.path(p);try{await unlink(dest);await this.syncDir(dest);}catch(e){if(e.code!=='ENOENT')throw e;}}
}
