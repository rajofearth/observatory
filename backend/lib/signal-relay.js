import { createHmac } from 'node:crypto';
const SIGNAL = /^signal-[0-9]{10,16}$/;
export function buildSignal(record, secret, now = Date.now()) {
  if (!secret || !/^[a-f0-9]{64}$/.test(secret)) return null;
  if (record?.kind !== 'signal' || record?.data?.signal_type !== 'whatsapp_activity' || !SIGNAL.test(record.id)) return null;
  const ts = Math.floor(now / 1000);
  const signature = createHmac('sha256', secret).update(`${record.id}.${ts}`).digest('hex');
  return { id: record.id, ts, signature };
}
// Opt-in: only the explicitly configured, Google-hosted mail relay receives a generic signal ID.
// Never export report payload, contacts, notification text, tokens, or locations.
export async function relaySignal(record, env = process.env, request = fetch) {
  const body = buildSignal(record, env.OBS_SIGNAL_RELAY_SECRET);
  if (!body || !env.OBS_SIGNAL_RELAY_URL) return { status: 'disabled_or_not_signal' };
  let url;
  try { url = new URL(env.OBS_SIGNAL_RELAY_URL); } catch { return { status: 'invalid_config' }; }
  if (url.origin !== 'https://script.google.com' || !/^\/macros\/s\/[\w-]+\/exec$/.test(url.pathname) || url.search || url.hash || url.username || url.password) return { status: 'invalid_config' };
  const signal = AbortSignal.timeout(6500);
  try {
    let response = await request(url, { method: 'POST', redirect: 'manual', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), signal });
    // Apps Script ContentService responds through a one-time Googleusercontent URL. Follow as GET, without payload.
    if ([301,302,303].includes(response.status)) {
      const next = new URL(response.headers.get('location') || '', url);
      if (next.origin !== 'https://script.googleusercontent.com') return { status: 'unexpected_redirect' };
      response = await request(next, { method: 'GET', redirect: 'error', signal });
    }
    if (!response.ok) return { status: 'relay_unavailable' };
    const result = await response.json();
    return { status: result?.ok === true ? (result.duplicate ? 'duplicate' : 'accepted') : 'relay_rejected' };
  } catch { return { status: 'relay_unavailable' }; }
}
