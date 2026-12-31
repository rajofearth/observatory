import {PATH,MAX_BODY} from './wire.mjs';
export function httpHandler(relay){
 return async(req,res)=>{
  res.setHeader('Content-Type','application/json');res.setHeader('Cache-Control','no-store');res.setHeader('X-Content-Type-Options','nosniff');
  const send=(status,body)=>{res.statusCode=status;res.end(JSON.stringify(body));};
  try{
   if(req.method!=='POST'||req.url!==PATH)return send(405,{ok:false,error:'method'});
   if(!/^application\/json(?:\s*;\s*charset=utf-8)?$/i.test(req.headers['content-type']||''))return send(415,{ok:false,error:'content_type'});
   const length=Number(req.headers['content-length']||0);if(!Number.isSafeInteger(length)||length<0||length>MAX_BODY)return send(413,{ok:false,error:'body_size'});
   const parts=[];let n=0;for await(const chunk of req){n+=chunk.length;if(n>MAX_BODY)return send(413,{ok:false,error:'body_size'});parts.push(Buffer.from(chunk));}
   const r=await relay.handle({method:req.method,path:req.url,headers:req.headers,body:Buffer.concat(parts,n)});return send(r.status,r.body);
  }catch(e){return send(503,{ok:false,error:'relay_unavailable'});}
 };
}
