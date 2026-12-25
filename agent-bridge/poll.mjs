#!/usr/bin/env node
/* One-shot process for a scheduler. Read-only: caller acknowledges in its own
 * private checkpoint only after the actual browser review/report delivery succeeds.
 */
import { createReader,checkSignal,validDate,validId } from './client.mjs';

async function main(){
  const [command,...rest]=process.argv.slice(2);
  const reader=createReader({token:process.env.OBSERVATORY_READ_TOKEN||''});
  if(command==='signal'){
    // Placeholder "-" represents no prior checkpoint.
    if(rest.length>2)throw new Error('Usage: node poll.mjs signal [lastProcessedSignalId|-] [lastSuccessfulBrowserCheckUtc|-]');
    const [lastId,lastCheck]=rest;
    return checkSignal(reader,{lastProcessedSignalId:lastId&&lastId!=='-'?lastId:undefined,lastSuccessfulBrowserCheckUtc:lastCheck&&lastCheck!=='-'?lastCheck:undefined});
  }
  if(command==='report'){
    const [kind,date,seen]=rest;
    if(rest.length<2||rest.length>3||!['daily','weekly'].includes(kind)||!validDate(date)||
      (seen&&seen!=='-'&&!validId(seen)))throw new Error('Usage: node poll.mjs report daily|weekly YYYY-MM-DD [lastDeliveredReportId|-]');
    if(kind==='weekly'&&new Date(date+'T12:00:00Z').getUTCDay()!==0)throw new Error('Weekly report date must be the week-ending Sunday.');
    const r=await reader.read(kind,{date});
    return {kind,date,status:r.status,changed:r.status==='received'&&r.id!==seen,
      ...(r.status==='received'&&r.id!==seen?{report:r,checkpoint_after_delivery:{kind,date,last_delivered_report_id:r.id}}:{id:r.id??null}),
      ...(r.status==='received'?{partial:r.partial}:{})};
  }
  if(command==='health'&&rest.length===0)return reader.health();
  throw new Error('Usage: node poll.mjs signal [lastSignalId|-] [lastBrowserCheckUtc|-] | report daily|weekly YYYY-MM-DD [lastDeliveredReportId|-] | health');
}
main().then(r=>process.stdout.write(JSON.stringify(r,null,2)+'\n')).catch(e=>{
  // Controlled usage errors are safe; network failures are reported without raw response bodies.
  const m=e?.message||'';
  const safe=/^(Usage:|Weekly report date|Invalid checkpoint|Invalid last|Set the owner-authorized|Read authorization|Observatory backend|Unexpected|Report period|Backend response|Backend returned)/.test(m);
  process.stderr.write((safe?m:'Observatory polling failed.')+'\n');process.exitCode=1;
});
