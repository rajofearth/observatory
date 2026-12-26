import { put } from '@vercel/blob';
import { relaySignal } from '../lib/signal-relay.js';
import { authorized, handlerHeaders,validKind,validDate,pathFor,safeData } from '../lib/common.js';
export default async function(req,res){
 handlerHeaders(res);
 if(req.method!=='POST')return res.status(405).json({error:'method'});
 if(!authorized(req,'write'))return res.status(401).json({error:'unauthorized'});
 try{
  let x=typeof req.body==='string'?JSON.parse(req.body):req.body;
  if(!x||x.schema!==1||!validKind(x.kind)||!validDate(x.date)||typeof x.id!=='string'||!/^[A-Za-z0-9_-]{1,80}$/.test(x.id)||!x.data||!safeData(x.data))return res.status(400).json({error:'invalid_summary'});
  if(Buffer.byteLength(JSON.stringify(x),'utf8')>250000)return res.status(413).json({error:'too_large'});
  const record={schema:1,id:x.id,kind:x.kind,date:x.date,received_at:new Date().toISOString(),data:x.data};
  await put(pathFor(x.kind,x.date),JSON.stringify(record),{access:'private',addRandomSuffix:false,allowOverwrite:true,contentType:'application/json',cacheControlMaxAge:60});
  // The encrypted/local and authenticated backend report already succeeded. Relay failure must never lose it.
  const wake = await relaySignal(record);
  return res.status(200).json({ok:true,id:x.id,received_at:record.received_at,wake_status:wake.status});
 }catch(e){return res.status(503).json({error:'sync_unavailable'});}
}
