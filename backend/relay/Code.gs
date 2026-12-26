// Standalone Google Apps Script web app. Execute as owner, fixed destination, send-only permission.
// Script Properties: OBS_SIGNAL_RELAY_SECRET (64 random hex characters), OBS_SIGNAL_TO (owner's own inbox).
function doPost(e) {
  const response = (data) => ContentService.createTextOutput(JSON.stringify(data)).setMimeType(ContentService.MimeType.JSON);
  let input;
  try {
    if (!e || !e.postData || !e.postData.contents || e.postData.contents.length > 512) return response({ok:false});
    input = JSON.parse(e.postData.contents);
    if (!input || !/^signal-[0-9]{10,16}$/.test(input.id) || !Number.isSafeInteger(input.ts) ||
        Math.abs(Math.floor(Date.now()/1000)-input.ts)>300 || !/^[a-f0-9]{64}$/.test(input.signature) ||
        Object.keys(input).sort().join(',') !== 'id,signature,ts') return response({ok:false});
    const properties = PropertiesService.getScriptProperties();
    const secret = properties.getProperty('OBS_SIGNAL_RELAY_SECRET');
    const recipient = properties.getProperty('OBS_SIGNAL_TO');
    if (!secret || !/^[a-f0-9]{64}$/.test(secret) || !recipient || !/^[^\s,@]+@[^\s,@]+\.[^\s,@]+$/.test(recipient)) return response({ok:false});
    const expected = Utilities.computeHmacSha256Signature(input.id+'.'+input.ts, secret).map(b => ('0'+(b & 255).toString(16)).slice(-2)).join('');
    let difference = 0;
    for(let i=0;i<64;i++) difference |= expected.charCodeAt(i)^input.signature.charCodeAt(i);
    if (difference !== 0) return response({ok:false});
    const lock = LockService.getScriptLock();
    if(!lock.tryLock(1000))return response({ok:false});
    try {
      const now = Date.now();
      const history = JSON.parse(properties.getProperty('OBS_SIGNAL_HISTORY') || '{}');
      for (const id of Object.keys(history)) if (now-history[id]>86400000) delete history[id];
      if (Object.prototype.hasOwnProperty.call(history,input.id)) return response({ok:true,duplicate:true});
      if (Object.keys(history).length >= 48 || MailApp.getRemainingDailyQuota()<1) return response({ok:false});
      MailApp.sendEmail(recipient,'Observatory activity signal', 'New private activity signal. ID: '+input.id+'\nCheck the authenticated Observatory backend. No message content is included.');
      history[input.id]=now;
      properties.setProperty('OBS_SIGNAL_HISTORY',JSON.stringify(history));
      return response({ok:true});
    } finally { lock.releaseLock(); }
  } catch (error) { return response({ok:false}); }
}
