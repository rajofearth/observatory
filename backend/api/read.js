import { get } from '@vercel/blob';
import { authorized,handlerHeaders,validKind,validDate,pathFor } from '../lib/common.js';
export default async function(req,res){
 handlerHeaders(res);
 if(req.method!=='GET')return res.status(405).json({error:'method'});
 if(!authorized(req,'read'))return res.status(401).json({error:'unauthorized'});
 const kind=req.query.kind,date=req.query.date;
 if(!validKind(kind)||((kind==='daily'||kind==='weekly')&&!validDate(date)))return res.status(400).json({error:'invalid_query'});
 try{
  const r=await get(pathFor(kind,date),{access:'private',useCache:false});
  if(!r||r.statusCode!==200||!r.stream)return res.status(404).json({error:'not_received'});
  const body=await new Response(r.stream).text();
  res.setHeader('Content-Type','application/json');return res.status(200).send(body);
 }catch(e){return res.status(503).json({error:'read_unavailable'});}
}
