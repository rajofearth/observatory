/* Production adapter is pinned to one origin and four read-only report kinds.
 * No arbitrary URLs or network destinations, no redirects, no write token.
 */
// The process owner chooses one fixed origin. MCP tool parameters cannot change it.
export function validateOrigin(value) {
  if (typeof value !== 'string' || !/^https:\/\/[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?\.[A-Za-z]{2,}$/.test(value))
    throw new Error('Set OBSERVATORY_SYNC_ORIGIN to one HTTPS DNS origin without a port, path, query or credentials.');
  const url = new URL(value);
  return url.origin;
}
const configuredOrigin = process.env.OBSERVATORY_SYNC_ORIGIN || '';
export const BASE = configuredOrigin ? validateOrigin(configuredOrigin) : 'https://observatory-sync.example.invalid';
export const KINDS = ['snapshot', 'signal', 'daily', 'weekly'];
const TOKEN = /^[A-Za-z0-9_-]{32,128}$/;
const ID = /^[A-Za-z0-9_-]{1,80}$/;
const BODY_LIMIT = 320 * 1024;
const FORBIDDEN = /^(?:lat|latitude|lng|lon|longitude|coordinates|location_points|gps_points|route_points|precise_route|raw_route|phone|phone_number|number|contact_number|notification_text|notification_title|notification_body|message_body|message_text|message_content|sms|otp|secret|password|token|authorization|write_token|read_token)$/i;
const AGGREGATE_FIELDS = [
  'period_start_ms','period_end_ms','timezone','device_model','sdk','app_version','partial',
  'permission_snapshot','usage','wifi_network','mobile_network','notification_statistics','calls',
  'media_counts','playback','battery','motion','inventory','audio_volume_samples','app_habits',
  'collector_health_samples','coverage','package_changes','diagnostics','note'
];

const PROJECTABLE_FIELDS = new Set([
  'usage.apps','wifi_network.uid_buckets','mobile_network.uid_buckets',
  'notification_statistics.apps','calls.frequent_callers','playback.apps',
  'inventory.apps','inventory.permission_grants_by_name','inventory.added_since_previous_inventory',
  'inventory.removed_since_previous_inventory','app_habits.top_apps','app_habits.inactive_candidates',
  'battery.samples','audio_volume_samples','collector_health_samples','package_changes'
]);
function projectionMetadata(data) {
  if (!own(data,'transport_projection')) return null;
  const p=data.transport_projection;
  if(!object(p)||p.limited!==true||p.reason!=='report_size_limit'||p.full_detail!=='retained_on_device'||
     p.limit_bytes!==250000||!object(p.omitted_list_detail)) throw new Error('Invalid report projection metadata.');
  const details={};
  for(const [path,m] of Object.entries(p.omitted_list_detail)){
    if(!PROJECTABLE_FIELDS.has(path)||!object(m)||!Number.isSafeInteger(m.original_count)||
       !Number.isSafeInteger(m.included_count)||m.included_count<0||m.original_count<=m.included_count||
       !['existing_order_prefix','most_recent'].includes(m.selection)) throw new Error('Invalid report projection metadata.');
    const value=path.split('.').reduce((v,k)=>object(v)?v[k]:undefined,data);
    if(!Array.isArray(value)||value.length!==m.included_count)throw new Error('Inconsistent report projection metadata.');
    details[path]=pick(m,['original_count','included_count','selection']);
  }
  if(Object.keys(details).length===0)throw new Error('Empty report projection metadata.');
  return {limited:true,reason:'report_size_limit',limit_bytes:250000,full_detail:'retained_on_device',omitted_list_detail:details};
}

function object(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }
function safeDate(s) {
  return typeof s === 'string' && /^20\d{2}-\d{2}-\d{2}$/.test(s) &&
    Number.isFinite(Date.parse(s)) && new Date(s).toISOString().slice(0,10) === s;
}
export const validDate = safeDate;
export function validId(s) { return typeof s === 'string' && ID.test(s); }
export function validTimestamp(s) {
  return typeof s === 'string' && /^20\d{2}-\d{2}-\d{2}T/.test(s) && s.length <= 40 && Number.isFinite(Date.parse(s));
}
const own = (o,k) => object(o) && Object.hasOwn(o,k);
function pick(o, keys) {
  const out = {};
  if (object(o)) for (const k of keys) if (Object.hasOwn(o,k)) out[k] = o[k];
  return out;
}
function finite(n) { return typeof n === 'number' && Number.isFinite(n); }
function verifySafe(v, depth = 0) {
  if (depth > 12) return false;
  if (v === null || typeof v === 'boolean') return true;
  if (typeof v === 'number') return finite(v);
  if (typeof v === 'string') return v.length <= 512;
  if (Array.isArray(v)) return v.length <= 10000 && v.every(x => verifySafe(x,depth+1));
  return object(v) && Object.entries(v).length <= 2000 &&
    Object.entries(v).every(([k,x]) => k.length<=120 && !FORBIDDEN.test(k) &&
      !['__proto__','constructor','prototype'].includes(k) && verifySafe(x,depth+1));
}

async function boundedJson(response) {
  const contentLength = response.headers.get('content-length');
  if (contentLength && Number(contentLength) > BODY_LIMIT) throw new Error('Backend response is too large.');
  if (!response.body) throw new Error('Backend returned no data.');
  const reader = response.body.getReader();
  const parts = []; let size=0;
  try {
    for (;;) {
      const {done,value}=await reader.read();
      if (done) break;
      size+=value.byteLength;
      if (size>BODY_LIMIT) { try { await reader.cancel(); } catch {} throw new Error('Backend response is too large.'); }
      parts.push(Buffer.from(value));
    }
    try { return JSON.parse(Buffer.concat(parts,size).toString('utf8')); }
    catch { throw new Error('Backend returned invalid JSON.'); }
  } finally { reader.releaseLock(); }
}

function redactData(data) {
  // The server already rejects sensitive raw keys. Revalidate and narrow the
  // output again. Call labels may contain a human name; keep pseudonymous ID/counts.
  const out=pick(data,AGGREGATE_FIELDS);
  const projection=projectionMetadata(data);if(projection)out.transport_projection=projection;
  if (object(out.calls)) {
    out.calls={...out.calls};
    if (Array.isArray(out.calls.frequent_callers)) {
      out.calls.frequent_callers=out.calls.frequent_callers.map(c =>
        pick(c,['caller_id','calls','duration_seconds','incoming']));
    }
  }
  // Diagnostics may contain free-form text. Expose the error flag/count, not that text.
  if (object(out.diagnostics)) {
    const d=out.diagnostics;
    out.diagnostics={...pick(d,['events','history_record_count','last_collect_ms','local_outbox_pending']),
      has_error: typeof d.last_error==='string' && d.last_error.length>0};
  }
  return out;
}
const top = (v,n) => Array.isArray(v) ? v.slice(0,n) : [];
function compact(data) {
  const o={...data};
  const original=(path,available)=>o.transport_projection?.omitted_list_detail?.[path]?.original_count??available;
  const shrink=(k,name,n)=>{if(object(o[k])&&Array.isArray(o[k][name])){
    const source=o[k][name];o[k]={...o[k],[name]:top(source,n),[name+'_total']:original(k+'.'+name,source.length),[name+'_received']:source.length};}};
  shrink('usage','apps',10);
  shrink('notification_statistics','apps',10);
  shrink('wifi_network','uid_buckets',5);shrink('mobile_network','uid_buckets',5);
  shrink('calls','frequent_callers',5);shrink('playback','apps',5);
  if (object(o.inventory)) {
    const i=o.inventory;
    o.inventory={...pick(i,['available','visible_count','system_count','non_system_count','last_inventory_ms']),
      added_since_previous_inventory_count:Array.isArray(i.added_since_previous_inventory)?original("inventory.added_since_previous_inventory",i.added_since_previous_inventory.length):null,
      removed_since_previous_inventory_count:Array.isArray(i.removed_since_previous_inventory)?original("inventory.removed_since_previous_inventory",i.removed_since_previous_inventory.length):null,
      top_permission_grants:top(i.permission_grants_by_name,10)};
  }
  if (object(o.app_habits)) {
    o.app_habits={...o.app_habits};
    delete o.app_habits.inactive_candidates;
  }
  if (object(o.battery) && Array.isArray(o.battery.samples)) {
    const b=o.battery.samples;
    o.battery={...o.battery,first_sample:original("battery.samples",b.length)===b.length?(b[0]??null):null,latest_sample:b.at(-1)??null,sample_count:original("battery.samples",b.length),sample_detail_received:b.length};
    delete o.battery.samples;
  }
  for (const key of ['audio_volume_samples','collector_health_samples','package_changes']) {
    if(Array.isArray(o[key])) {const a=o[key];o[key+'_count']=original(key,a.length);o[key+'_detail_received']=a.length;o[key+'_latest']=a.at(-1)??null;delete o[key];}
  }
  return o;
}

function envelope(raw,kind,date,mode) {
  if(!object(raw)||raw.schema!==1||raw.kind!==kind||!validId(raw.id)||!safeDate(raw.date)||
    (date!==undefined&&raw.date!==date)||!validTimestamp(raw.received_at)||!object(raw.data)||!verifySafe(raw.data))
    throw new Error('Unexpected or unsafe backend response.');
  const meta=pick(raw,['schema','id','kind','date','received_at']);
  if(raw.id.startsWith('synthetic-')) return {...meta,status:'synthetic',note:'Test fixture, not user activity.'};
  if(kind==='snapshot'&&(raw.id.startsWith('handshake-')||raw.data.stage==='connection_confirmed'))
    return {...meta,status:'handshake',data:pick(raw.data,['stage','device_model','sdk','app_version'])};
  if(kind==='signal') {
    const d=raw.data;
    if(d.signal_type!=='whatsapp_activity'||!Number.isSafeInteger(d.callback_count)||d.callback_count<1||
       !finite(d.first_callback_ms)||!finite(d.last_callback_ms)||d.first_callback_ms<=0||d.last_callback_ms<d.first_callback_ms)
      throw new Error('Unexpected signal metadata.');
    return {...meta,status:'received',data:pick(d,['first_callback_ms','last_callback_ms','callback_count','signal_type'])};
  }
  if(!finite(raw.data.period_start_ms)||!finite(raw.data.period_end_ms)||raw.data.period_end_ms<raw.data.period_start_ms)
    throw new Error('Report period is absent or invalid.');
  const data=redactData(raw.data);
  const partial=kind==='snapshot'||raw.data.partial===true||raw.id.startsWith('daily-preview-')||raw.id.startsWith('weekly-preview-');
  return {...meta,status:'received',partial,data:mode==='aggregate'?data:compact(data)};
}

/** fetchImpl is dependency injection for fixture tests, never a tool argument. */
export function createReader({token='',fetchImpl=globalThis.fetch}={}) {
  // Never print or return the token. Require proper syntax only for private reads.
  async function request(path,{privateRead=false,signal}={}) {
    if(privateRead&&!TOKEN.test(token)) throw new Error('Set the owner-authorized OBSERVATORY_READ_TOKEN environment secret.');
    if(!configuredOrigin&&fetchImpl===globalThis.fetch) throw new Error('Set the owner-authorized OBSERVATORY_SYNC_ORIGIN before making network requests.');
    const headers={Accept:'application/json'};
    if(privateRead) headers.Authorization='Bearer '+token;
    let res;
    try {
      const timed=AbortSignal.timeout(15000);
      res=await fetchImpl(BASE+path,{method:'GET',headers,redirect:'error',
        cache:'no-store',signal:signal?AbortSignal.any([signal,timed]):timed});
    } catch { throw new Error('Observatory backend unavailable or timed out.'); }
    if(res.status===404&&privateRead){await res.body?.cancel().catch(()=>{});return null;}
    if(res.status!==200){await res.body?.cancel().catch(()=>{});
      if(res.status===401||res.status===403) throw new Error('Read authorization was rejected; ask the owner to reconnect the read token.');
      throw new Error('Observatory backend returned HTTP '+res.status+'.');
    }
    try{return await boundedJson(res);}
    catch(e){if(e?.message?.startsWith('Backend'))throw e;throw new Error('Observatory backend response could not be read.');}
  }
  async function health(signal) {
    const d=await request('/api/health',{signal});
    if(!object(d)||d.ok!==true||d.service!=='observatory-sync'||d.schema!==1)
      throw new Error('Unexpected health response.');
    return {ok:true,service:d.service,schema:d.schema,private_access_checked:false};
  }
  async function read(kind,{date,mode='summary',signal}={}) {
    if(!KINDS.includes(kind))throw new Error('Unsupported report kind.');
    if(!['summary','aggregate'].includes(mode))throw new Error('Unsupported view.');
    const dated=kind==='daily'||kind==='weekly';
    if(dated?!safeDate(date):date!==undefined)throw new Error(dated?'Provide a valid YYYY-MM-DD date.':'This latest endpoint does not take a date.');
    const query=new URLSearchParams({kind});
    if(dated)query.set('date',date);
    const raw=await request('/api/read?'+query.toString(),{privateRead:true,signal});
    return raw===null?{kind,...(dated?{date}:{}),status:'not_received'}:envelope(raw,kind,date,mode);
  }
  return {health,read};
}

/** Pure checkpoint assessment: no file writes and no automatic acknowledgement. */
export async function checkSignal(reader,{lastProcessedSignalId,lastSuccessfulBrowserCheckUtc,now=Date.now(),signal}={}) {
  if(lastProcessedSignalId!==undefined&&!validId(lastProcessedSignalId)) throw new Error('Invalid last processed signal id.');
  if(lastSuccessfulBrowserCheckUtc!==undefined&&!validTimestamp(lastSuccessfulBrowserCheckUtc))throw new Error('Invalid last successful browser check time.');
  if(!finite(now))throw new Error('Invalid check time.');
  const [snapshot,latest]=await Promise.allSettled([
    reader.read('snapshot',{signal}),reader.read('signal',{signal})
  ]);
  const s=snapshot.status==='fulfilled'?snapshot.value:null;
  const l=latest.status==='fulfilled'?latest.value:null;
  const real=s?.status==='received';
  const fresh=real && now-Date.parse(s.received_at)<48*60*60*1000 && Date.parse(s.received_at)<=now+5*60*1000;
  const newSignal=l?.status==='received' && l.id!==lastProcessedSignalId;
  const last=lastSuccessfulBrowserCheckUtc?Date.parse(lastSuccessfulBrowserCheckUtc):null;
  const elapsed=last===null?Infinity:Math.max(0,now-last);
  let action,reason;
  if(newSignal){action='inspect_whatsapp';reason='new_real_signal';}
  else if(!fresh||latest.status==='rejected'){
    action=elapsed>=60*60*1000?'inspect_whatsapp':'skip';
    reason=action==='inspect_whatsapp'?'hourly_fallback_device_or_backend_unverified':'hourly_fallback_not_due';
  }else{
    action=elapsed>=6*60*60*1000?'inspect_whatsapp':'skip';
    reason=action==='inspect_whatsapp'?'six_hour_read_only_fallback':'no_new_signal';
  }
  return {
    action,reason,checked_at:new Date(now).toISOString(),
    snapshot:s?pick(s,['id','status','received_at','date','partial']):{status:'unavailable'},
    signal:l?pick(l,['id','status','received_at','date','data']):{status:'unavailable'},
    ...(!s||!l?{read_failed:true}:{}),
    checkpoint_after_success:action==='inspect_whatsapp'?{
      last_successful_browser_check_utc:'<record time after successful independent browser check>',
      ...(l?.status==='received'?{last_processed_signal_id:l.id}:{})
    }:null
  };
}
