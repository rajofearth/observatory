import { createHash, timingSafeEqual } from 'node:crypto';
const KINDS = new Set(['daily','weekly','signal','snapshot']);
export function authorized(req, scope) {
 const match = /^Bearer ([A-Za-z0-9_-]{32,128})$/.exec(req.headers.authorization || '');
 const expected = process.env[scope === 'write' ? 'OBS_WRITE_SHA256' : 'OBS_READ_SHA256'];
 if (!match || !expected || !/^[0-9a-f]{64}$/.test(expected)) return false;
 return timingSafeEqual(createHash('sha256').update(match[1]).digest(),Buffer.from(expected,'hex'));
}
export function handlerHeaders(res) {res.setHeader('Cache-Control','no-store, private');res.setHeader('X-Content-Type-Options','nosniff');}
export function validKind(k){return KINDS.has(k)};
export function pathFor(kind,date){return `observatory/${kind}/${kind==='signal'||kind==='snapshot'?'latest':date}.json`}
export function validDate(date){return typeof date==='string'&&/^20\d{2}-\d{2}-\d{2}$/.test(date)&&!Number.isNaN(Date.parse(date))&&new Date(date).toISOString().slice(0,10)===date}
// Defense-in-depth: accepted reports must be metadata/summaries, never raw contacts, notifications, coordinates or tokens.
const blocked = /^(?:lat|latitude|lng|lon|longitude|coordinates|location_points|phone|phone_number|number|contact_number|notification_text|notification_title|message_body|message_text|otp|secret|password|token|authorization)$/i;
export function safeData(v, depth=0) {
 if(depth>12)return false;
 if(v===null||typeof v==='boolean')return true;
 if(typeof v==='number')return Number.isFinite(v);
 if(typeof v==='string')return v.length<=512;
 if(Array.isArray(v))return v.length<=10000&&v.every(a=>safeData(a,depth+1));
 if(v&&typeof v==='object')return Object.keys(v).length<=2000&&Object.entries(v).every(([k,x])=>k.length<=120&&!blocked.test(k)&&safeData(x,depth+1));
 return false;
}
