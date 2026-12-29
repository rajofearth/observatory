import assert from 'node:assert/strict';
import {createPrivateKey,createHash} from 'node:crypto';
import {readFile,mkdtemp,rm,realpath,lstat} from 'node:fs/promises';
import {createServer} from 'node:http';
import {tmpdir} from 'node:os';
import {join,resolve,dirname,basename} from 'node:path';
import {pathToFileURL} from 'node:url';
import {spawn} from 'node:child_process';
const exe=process.env.OBS_NATIVE_WINDOWS_QA_EXE;if(process.platform!=='win32'||!exe)throw Error('Windows-only explicit synthetic QA executable required');
const transport=process.env.OBS_TRANSPORT_ROOT;if(!transport)throw Error('explicit recovered transport source root required');
const m=path=>import(pathToFileURL(join(transport,'src',path)).href);
const {createRelay}=await m('relay.mjs'),{DirectoryStore}=await m('store.mjs'),{httpHandler}=await m('http.mjs'),{signedRequest,sealTransfer,decryptTransfer,receiptFor,validReceipt,manifestHash}=await m('wire.mjs');
const vector=resolve('fixtures/relay-vector-v1.json'),fixture=JSON.parse(await readFile(vector,'utf8'));assert.match(fixture.warning,/SYNTHETIC TEST KEYS ONLY/);
const key=s=>createPrivateKey({key:Buffer.from(s,'base64'),format:'der',type:'pkcs8'}),peer=d=>({id:d.id,signing:{spki:d.sign_spki,privateKey:key(d.sign_private_pkcs8_b64)},encryption:{spki:d.enc_spki,privateKey:key(d.enc_private_pkcs8_b64)}});
const phone=peer(fixture.sender),pc=peer(fixture.receiver),root=await mkdtemp(join(tmpdir(),'ObservatoryRelaySyntheticQA-')),data=Buffer.alloc(2*1024*1024+97);for(let i=0;i<data.length;i++)data[i]=(i*157+(i>>>12))&255;
const sha=b=>createHash('sha256').update(b).digest('hex');
const relay=createRelay(new DirectoryStore(join(root,'relay')),fixture.owner_pinned,{total_bytes:16*1024*1024,max_transfer_bytes:5*1024*1024,rolling_ops:10000});await relay.bootstrap(fixture.registry);
const server=createServer(httpHandler(relay));await new Promise((r,j)=>{server.once('error',j);server.listen(18081,'127.0.0.1',r)});const port=server.address().port,url='http://127.0.0.1:'+port+'/api/relay';
const rpc=async(d,doc,expect=200)=>{const r=signedRequest(d,doc),res=await fetch(url,{method:'POST',body:r.body,headers:{...r.headers,'content-type':'application/json'},redirect:'error'});const body=await res.json();assert.equal(res.status,expect,body.error);return body;};
const native=phase=>new Promise((resolve,reject)=>{const child=spawn(exe,[phase,root,vector],{stdio:['ignore','pipe','pipe']}),to=setTimeout(()=>child.kill('SIGTERM'),90000);let out='',err='';child.stdout.on('data',b=>out+=b);child.stderr.on('data',b=>err+=b);child.on('error',reject);child.on('exit',code=>{clearTimeout(to);if(code!==0)return reject(Error('native '+phase+': '+err.slice(0,1000)));try{resolve(JSON.parse(out.trim()))}catch(e){reject(e)}});});
try{
 const first=await native('send-first'),id=first.id;let status=await rpc(pc,{action:'status',id});assert.equal(status.state,'reserved');assert.deepEqual(status.present,[0]);assert.equal((await rpc(phone,{action:'inbox'})).items.length,0);
 const resumed=await native('send-resume');assert.equal(resumed.manifest_sha256,first.manifest_sha256);const inbox=await rpc(phone,{action:'inbox'});assert.equal(inbox.items.length,1);const t=inbox.items[0],ciphertext=[];for(const d of t.manifest.chunks){const c=await rpc(phone,{action:'read',id,index:d.index});ciphertext.push(Buffer.from(c.payload,'base64'));}
 const decoded=decryptTransfer({receiver:phone,senderSpki:pc.signing.spki,manifest:t.manifest,manifest_sig:t.manifest_sig,ciphertext});assert(decoded.plaintext.equals(data));const ack=receiptFor(phone,t.manifest);await rpc(phone,{action:'ack',...ack});const done=await native('send-ack');assert.equal(done.manifest_sha256,first.manifest_sha256);console.log('PASS native C++→Node: interrupted chunk 0, resume only 1/2, invisible precommit, exact plaintext SHA, signed receipt and known spool prune');
 const reverse=sealTransfer({sender:phone,receiver:pc,kind:'file',name:'reverse Δ.bin',mime:'application/octet-stream',plaintext:data,chunkSize:1024*1024}),rid=reverse.manifest.id;await rpc(phone,{action:'reserve',manifest:reverse.manifest,manifest_sig:reverse.manifest_sig});for(const [index,c] of reverse.ciphertext.entries())await rpc(phone,{action:'chunk',id:rid,index,payload:c.toString('base64')});await rpc(phone,{action:'commit',id:rid});
 const conflict=await native('recv-conflict');assert.equal(conflict.manifest_sha256,manifestHash(reverse.manifest));assert.equal((await rpc(phone,{action:'status',id:rid})).state,'committed');
 const lost=await native('recv-lost');assert.equal(lost.manifest_sha256,manifestHash(reverse.manifest));assert.equal((await rpc(phone,{action:'status',id:rid})).state,'committed');
 const received=await native('recv-ack');assert.equal(received.manifest_sha256,manifestHash(reverse.manifest));const st=await rpc(phone,{action:'status',id:rid});assert.equal(st.state,'acked');assert(validReceipt(st.receipt,reverse.manifest,pc.signing.spki,st.receipt_sig,Date.now()));assert((await readFile(join(root,'received','reverse Δ.bin'))).equals(data));console.log('PASS Node→native C++: conflict preserved, exact plaintext, lost ACK retry does not rewrite, signed receipt verified');
 console.log(JSON.stringify({result:'PASS',bytes:data.length,sha256:sha(data),directions:2,network:'actual WinHTTP literal loopback 127.0.0.1:18081, synthetic-only',crypto:'native CNG NCrypt and DPAPI, Windows hardware test',production:false}));
}finally{await new Promise(r=>server.close(r));const real=await realpath(root),parent=await realpath(tmpdir());if(dirname(real)===parent&&basename(real).startsWith('ObservatoryRelaySyntheticQA-')&&!(await lstat(root)).isSymbolicLink())await rm(real,{recursive:true,force:true});else console.error('Synthetic QA folder retained: path guard');}
