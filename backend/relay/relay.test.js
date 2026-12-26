import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {createHmac} from 'node:crypto';
const secret='a'.repeat(64), props=new Map([['OBS_SIGNAL_RELAY_SECRET',secret],['OBS_SIGNAL_TO','owner@example.test']]);
let sent=[],locked=false;
const context=vm.createContext({
 ContentService:{MimeType:{JSON:'json'},createTextOutput(text){return {setMimeType(){return JSON.parse(text)}}}},
 PropertiesService:{getScriptProperties(){return {getProperty:k=>props.get(k),setProperty:(k,v)=>props.set(k,v)}}},
 Utilities:{computeHmacSha256Signature:(s,k)=>[...createHmac('sha256',k).update(s).digest()]},
 LockService:{getScriptLock(){return {tryLock(){if(locked)return false;locked=true;return true},releaseLock(){locked=false}}}},
 MailApp:{getRemainingDailyQuota:()=>100,sendEmail(...args){sent.push(args)}},
});
vm.runInContext(readFileSync(new URL('Code.gs',import.meta.url),'utf8'),context);
const make=(id='signal-1700000000123',ts=Math.floor(Date.now()/1000))=>({id,ts,signature:createHmac('sha256',secret).update(id+'.'+ts).digest('hex')});
const send=input=>context.doPost({postData:{contents:JSON.stringify(input)}});
assert.equal(send(make()).ok,true);
assert.equal(sent.length,1);
assert.deepEqual(sent[0].slice(0,2),['owner@example.test','Observatory activity signal']);
assert.equal(send(make()).duplicate,true);
assert.equal(sent.length,1);
assert.equal(send({...make(),signature:'b'.repeat(64)}).ok,false);
assert.equal(send(make('signal-1700000000124',Math.floor(Date.now()/1000)-301)).ok,false);
assert.equal(send({...make(),recipient:'attacker@example.test'}).ok,false);
assert.equal(send(make('private-info')).ok,false);
assert.equal(sent.length,1);
assert.equal(locked,false);
console.log('10 relay receiver checks passed');
