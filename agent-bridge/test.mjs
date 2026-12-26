import test from 'node:test';
import assert from 'node:assert/strict';
import { PassThrough } from 'node:stream';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { BASE,createReader,checkSignal,validDate,validateOrigin } from './client.mjs';
test('fixed deployment origin validation rejects paths, credentials, non-HTTPS and arbitrary ports',()=>{
 assert.equal(validateOrigin('https://owner.example'),'https://owner.example');
 for(const v of ['http://owner.example','https://owner.example/x','https://owner.example:443','https://owner.example@evil.test','https://owner.example?x=1']) assert.throws(()=>validateOrigin(v),/OBSERVATORY_SYNC_ORIGIN/);
});
import { serve,tools } from './server.mjs';
const FAKE='FAKE_READ_TOKEN_TEST_ONLY_0123456789';
const NOW=Date.parse('2026-12-26T03:00:00.000Z');
const DATE='2026-12-25';
const stamp=new Date(NOW-60000).toISOString();
const summary={
 period_start_ms:1798156200000,period_end_ms:1798242600000,timezone:'Asia/Kolkata',app_version:'0.3.0',
 usage:{observed_events:100,screen_on_ms_estimate:300000,apps:Array.from({length:13},(_,i)=>({package:'test.app'+i,label:'App '+i,foreground_ms_estimate:1000-i,opens_estimate:1}))},
 inventory:{available:true,visible_count:13,apps:[{package:'test.app0'}],permission_grants_by_name:[{permission:'android.permission.TEST',apps_granted:2}]},
 calls:{incoming:1,outgoing:2,frequent_callers:[{caller_id:'pseudo1',caller_label:'FAKE_PRIVATE_NAME',calls:2,duration_seconds:16,incoming:1}]},
 diagnostics:{events:1,last_error:'FAKE_DIAGNOSTIC_PRIVATE_DETAIL',history_record_count:99},
 collector_health_samples:[{ram_available_bytes:1000,listener_connected:true}],
 battery:{samples:[{pct:42,ts:1798156200000},{pct:41,ts:1798156201000}]},
 motion:{steps_observed:5,usable_fixes:2}
};
function fixture(kind,opts={}){
 const date=opts.date??(kind==='weekly'?'2026-12-27':DATE);
 const id=opts.id??(kind==='signal'?'signal-fake1':kind==='snapshot'?'snapshot-fake1':kind+'-'+date);
 const data=opts.data??(kind==='signal'?{signal_type:'whatsapp_activity',callback_count:3,first_callback_ms:NOW-180000,last_callback_ms:NOW-120000}:summary);
 return {schema:1,id,kind,date,received_at:opts.received??stamp,data};
}
const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{'content-type':'application/json'}});
function makeReader(overrides={}){
 const calls=[];
 const fetchImpl=async (href,options)=>{
   const u=new URL(href);assert.equal(u.origin,BASE);assert.equal(options.method,'GET');assert.equal(options.redirect,'error');
   calls.push({path:u.pathname,query:u.search});
   if(u.pathname==='/api/health'){assert.equal(options.headers.Authorization,undefined);return json({ok:true,service:'observatory-sync',schema:1});}
   assert.equal(u.pathname,'/api/read');assert.equal(options.headers.Authorization,'Bearer '+FAKE);
   const kind=u.searchParams.get('kind'),date=u.searchParams.get('date')||undefined;
   const value=overrides[kind];
   if(typeof value==='function')return value({kind,date});
   if(value instanceof Response)return value;
   return json(value??fixture(kind,{date}));
 };
 return {reader:createReader({token:FAKE,fetchImpl}),calls};
}
test('health is public, private report path pinned, summary compact and names/error text omitted',async()=>{
 const {reader,calls}=makeReader();
 assert.deepEqual(await reader.health(),{ok:true,service:'observatory-sync',schema:1,private_access_checked:false});
 const r=await reader.read('daily',{date:DATE});
 assert.equal(r.status,'received');assert.equal(r.partial,false);assert.equal(r.data.usage.apps.length,10);
 assert.equal(r.data.usage.apps_total,13);assert.equal(r.data.calls.frequent_callers[0].caller_id,'pseudo1');
 assert.equal(r.data.diagnostics.has_error,true);assert.equal(r.data.battery.latest_sample.pct,41);
 assert.equal(r.data.inventory.apps,undefined);
 const serialized=JSON.stringify(r);assert.ok(!serialized.includes('FAKE_PRIVATE_NAME'));assert.ok(!serialized.includes('FAKE_DIAGNOSTIC_PRIVATE_DETAIL'));assert.ok(!serialized.includes(FAKE));
 assert.deepEqual(calls,[{path:'/api/health',query:''},{path:'/api/read',query:'?kind=daily&date='+DATE}]);
});
test('aggregate preserves allowed detail without direct caller names or diagnostic text',async()=>{
 const {reader}=makeReader();const r=await reader.read('snapshot',{mode:'aggregate'});
 assert.equal(r.partial,true);assert.equal(r.data.usage.apps.length,13);assert.equal(r.data.inventory.apps.length,1);
 assert.equal(r.data.calls.frequent_callers[0].caller_label,undefined);assert.equal(r.data.diagnostics.last_error,undefined);
});
test('missing data, nightly previews and weekly final have distinguishable statuses',async()=>{
 const {reader}=makeReader({daily:json({},404),weekly:fixture('weekly',{id:'weekly-preview-2026-12-27',data:{...summary,partial:true}})});
 assert.deepEqual(await reader.read('daily',{date:DATE}),{kind:'daily',date:DATE,status:'not_received'});
 const r=await reader.read('weekly',{date:'2026-12-27'});assert.equal(r.partial,true);assert.equal(r.status,'received');
});
test('signal only generic metadata, reject unexpected raw fields',async()=>{
 const {reader}=makeReader();
 const r=await reader.read('signal');assert.equal(r.data.callback_count,3);assert.equal(r.data.signal_type,'whatsapp_activity');
 const unsafe=makeReader({signal:fixture('signal',{data:{...fixture('signal').data,message_text:'must not leak'}})}).reader;
 await assert.rejects(unsafe.read('signal'),/unsafe backend response/);
 const bad=makeReader({snapshot:fixture('snapshot',{data:{...summary,motion:{latitude:19.2}}})}).reader;
 await assert.rejects(bad.read('snapshot'),/unsafe backend response/);
});
test('handshake and synthetic fixtures never treated as real device activity',async()=>{
 const handshake=makeReader({snapshot:fixture('snapshot',{id:'handshake-fake1',data:{stage:'connection_confirmed',app_version:'0.3.0'}})}).reader;
 assert.equal((await handshake.read('snapshot')).status,'handshake');
 const synthetic=makeReader({snapshot:fixture('snapshot',{id:'synthetic-test-1'})}).reader;
 assert.equal((await synthetic.read('snapshot')).status,'synthetic');
});
test('invalid date, report kind and arbitrary destinations cannot trigger fetch',async()=>{
 const {reader,calls}=makeReader();
 assert.equal(validDate('2024-02-29'),true);assert.equal(validDate('2026-02-29'),false);
 await assert.rejects(reader.read('https://evil.example'),/Unsupported report kind/);
 await assert.rejects(reader.read('daily',{date:'2026-02-31'}),/valid YYYY-MM-DD/);
 await assert.rejects(reader.read('snapshot',{date:DATE}),/does not take a date/);
 await assert.rejects(reader.read('snapshot',{mode:'raw'}),/Unsupported view/);assert.equal(calls.length,0);
});
test('read token missing/401 and redirect response fail closed without secret output',async()=>{
 const missing=createReader({token:'',fetchImpl:()=>{throw Error('must not fetch');}});
 await assert.rejects(missing.read('signal'),/OBSERVATORY_READ_TOKEN/);
 const auth=makeReader({signal:json({error:FAKE},401)}).reader;
 await assert.rejects(auth.read('signal'),e=>e.message.includes('authorization')&&!e.message.includes(FAKE));
 const redirect=makeReader({signal:new Response('',{status:302,headers:{location:'https://evil.example/'}})}).reader;
 await assert.rejects(redirect.read('signal'),/HTTP 302/);
});
test('size bounds and envelope mismatch',async()=>{
 const oversize=makeReader({snapshot:new Response('x'.repeat(330*1024),{status:200})}).reader;
 await assert.rejects(oversize.read('snapshot'),/too large/);
 const wrong=makeReader({daily:fixture('daily',{date:'2026-12-24'})}).reader;
 await assert.rejects(wrong.read('daily',{date:DATE}),/unsafe backend response/);
});
test('new signal, dedup, six-hour fallback and stale hourly fallback',async()=>{
 const {reader}=makeReader();const opts={now:NOW,lastSuccessfulBrowserCheckUtc:new Date(NOW-60*60000).toISOString()};
 const next=await checkSignal(reader,opts);assert.equal(next.reason,'new_real_signal');assert.equal(next.action,'inspect_whatsapp');assert.equal(next.checkpoint_after_success.last_processed_signal_id,'signal-fake1');
 const quiet=await checkSignal(reader,{...opts,lastProcessedSignalId:'signal-fake1'});assert.equal(quiet.action,'skip');assert.equal(quiet.checkpoint_after_success,null);
 const fallback=await checkSignal(reader,{...opts,lastProcessedSignalId:'signal-fake1',lastSuccessfulBrowserCheckUtc:new Date(NOW-6*3600000).toISOString()});
 assert.equal(fallback.reason,'six_hour_read_only_fallback');assert.equal(fallback.action,'inspect_whatsapp');
 const stale=makeReader({snapshot:fixture('snapshot',{received:new Date(NOW-49*3600000).toISOString()})}).reader;
 const due=await checkSignal(stale,{...opts,lastProcessedSignalId:'signal-fake1'});assert.equal(due.reason,'hourly_fallback_device_or_backend_unverified');
 const held=await checkSignal(stale,{...opts,lastProcessedSignalId:'signal-fake1',lastSuccessfulBrowserCheckUtc:new Date(NOW-30*60000).toISOString()});assert.equal(held.action,'skip');
});

const rpc=(id,method,params={})=>({jsonrpc:'2.0',id,method,params});
const meta={'io.modelcontextprotocol/protocolVersion':'2026-07-28','io.modelcontextprotocol/clientCapabilities':{}};
async function stdio(messages,reader){
 const input=new PassThrough(),output=new PassThrough(),lines=[];
 output.setEncoding('utf8');let buffer='';output.on('data',c=>{buffer+=c;let n;while((n=buffer.indexOf('\n'))>=0){lines.push(JSON.parse(buffer.slice(0,n)));buffer=buffer.slice(n+1);}});
 const p=serve({input,output,reader});input.end(messages.map(JSON.stringify).join('\n')+'\n');await p;
 return new Map(lines.map(x=>[x.id,x]));
}
test('legacy MCP initialize/list/call, no responses to notifications, no write tool',async()=>{
 const {reader}=makeReader();
 const replies=await stdio([
   rpc(1,'initialize',{protocolVersion:'2025-11-25',capabilities:{},clientInfo:{name:'test',version:'1'}}),
   {jsonrpc:'2.0',method:'notifications/initialized'},
   rpc(2,'tools/list'),rpc(3,'tools/call',{name:'observatory_daily_report',arguments:{date:DATE}}),
   rpc(4,'tools/call',{name:'observatory_latest_signal',arguments:{url:'https://evil.example'}}),
   rpc(5,'tools/call',{name:'observatory_weekly_report',arguments:{date:DATE}}),
   rpc(6,'tools/call',{name:'write_report',arguments:{}})
 ],reader);
 assert.equal(replies.size,6);assert.equal(replies.get(1).result.protocolVersion,'2025-11-25');
 assert.deepEqual(replies.get(2).result.tools.map(x=>x.name),tools.map(x=>x.name));
 assert.ok(replies.get(2).result.tools.every(t=>t.annotations.readOnlyHint));
 assert.equal(replies.get(3).result.structuredContent.status,'received');
 assert.equal(replies.get(4).error.code,-32602);assert.equal(replies.get(5).error.code,-32602);assert.equal(replies.get(6).error.code,-32602);
});
test('modern MCP discovery and independent metadata-based calls, downgrade error',async()=>{
 const {reader}=makeReader();const r=await stdio([
  rpc('discover','server/discover',{_meta:meta}),
  rpc('health','tools/call',{_meta:meta,name:'observatory_health',arguments:{}}),
  rpc('list','tools/list',{_meta:meta}),
  rpc('bad','tools/list',{_meta:{...meta,'io.modelcontextprotocol/protocolVersion':'2099-01-01'}})
 ],reader);
 assert.equal(r.get('discover').result.resultType,'complete');
 assert.ok(r.get('discover').result.supportedVersions.includes('2026-07-28'));
 assert.equal(r.get('health').result.structuredContent.ok,true);
 assert.equal(r.get('list').result._meta['io.modelcontextprotocol/serverInfo'].name,'observatory-agent-bridge');
 assert.equal(r.get('bad').error.code,-32022);
});
test('production subprocess starts and refuses private read with missing token without networking',async()=>{
 const child=spawn(process.execPath,[fileURLToPath(new URL('./server.mjs',import.meta.url))],{env:{...process.env,OBSERVATORY_READ_TOKEN:''},stdio:['pipe','pipe','pipe']});
 let stdout='',stderr='';child.stdout.setEncoding('utf8').on('data',s=>stdout+=s);child.stderr.setEncoding('utf8').on('data',s=>stderr+=s);
 child.stdin.end([rpc(1,'initialize',{protocolVersion:'2025-11-25',capabilities:{},clientInfo:{name:'test',version:'1'}}),
 {jsonrpc:'2.0',method:'notifications/initialized'},
 rpc(2,'tools/call',{name:'observatory_latest_signal'})].map(JSON.stringify).join('\n')+'\n');
 const exit=await new Promise((resolve,reject)=>{child.once('error',reject);child.once('close',resolve);});assert.equal(exit,0);assert.equal(stderr,'');
 const lines=stdout.trim().split('\n').map(JSON.parse);assert.equal(lines.length,2);assert.equal(lines[1].result.isError,true);assert.ok(lines[1].result.content[0].text.includes('OBSERVATORY_READ_TOKEN'));
});
test('limited transport reports retain omission metadata and original counts in both views',async()=>{
 const data=structuredClone(summary);
 data.usage.apps=data.usage.apps.slice(0,5);
 data.battery.samples=data.battery.samples.slice(-1);
 data.transport_projection={limited:true,reason:'report_size_limit',limit_bytes:250000,full_detail:'retained_on_device',
   omitted_list_detail:{'usage.apps':{original_count:13,included_count:5,selection:'existing_order_prefix'},'battery.samples':{original_count:2,included_count:1,selection:'most_recent'}}};
 const {reader}=makeReader({daily:fixture('daily',{data})});
 const result=await reader.read('daily',{date:DATE});
 assert.equal(result.partial,false);
 assert.equal(result.data.usage.apps_total,13);
 assert.equal(result.data.usage.apps_received,5);
 assert.equal(result.data.battery.sample_count,2);
 assert.equal(result.data.battery.sample_detail_received,1);
 assert.equal(result.data.battery.first_sample,null);
 assert.equal(result.data.battery.latest_sample.pct,41);
 assert.deepEqual(result.data.transport_projection,data.transport_projection);
 const aggregate=await reader.read('daily',{date:DATE,mode:'aggregate'});
 assert.equal(aggregate.data.usage.apps.length,5);
 assert.deepEqual(aggregate.data.transport_projection,data.transport_projection);
 data.transport_projection.omitted_list_detail['battery.samples'].included_count=0;
 await assert.rejects(makeReader({daily:fixture('daily',{data})}).reader.read('daily',{date:DATE}),/Inconsistent report projection/);
});

test('unconfigured production bridge refuses network requests even with a syntactically valid test token',async()=>{
 const child=spawn(process.execPath,[fileURLToPath(new URL('./server.mjs',import.meta.url))],{env:{...process.env,OBSERVATORY_SYNC_ORIGIN:'',OBSERVATORY_READ_TOKEN:FAKE},stdio:['pipe','pipe','pipe']});
 let stdout='',stderr='';child.stdout.setEncoding('utf8');child.stderr.setEncoding('utf8');child.stdout.on('data',s=>stdout+=s);child.stderr.on('data',s=>stderr+=s);
 child.stdin.end([rpc(1,'initialize',{protocolVersion:'2025-11-25',capabilities:{},clientInfo:{name:'test',version:'1'}}),
 {jsonrpc:'2.0',method:'notifications/initialized'},
 rpc(2,'tools/call',{name:'observatory_health'}),
 rpc(3,'tools/call',{name:'observatory_latest_signal'})].map(JSON.stringify).join('\n')+'\n');
 const exit=await new Promise((resolve,reject)=>{child.once('error',reject);child.once('close',resolve);});
 assert.equal(exit,0);assert.equal(stderr,'');const lines=stdout.trim().split('\n').map(JSON.parse);
 assert.equal(lines.length,3);for(const r of lines.slice(1)){assert.equal(r.result.isError,true);assert.match(r.result.content[0].text,/OBSERVATORY_SYNC_ORIGIN/);}
});
