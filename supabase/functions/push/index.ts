import { createClient } from 'npm:@supabase/supabase-js@2';

const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!);
const ok = (b: unknown = { ok: true }) => new Response(JSON.stringify(b), { headers: { 'Content-Type': 'application/json' } });

const b64u = (b: ArrayBuffer | string) => {
  const s = typeof b === 'string' ? btoa(unescape(encodeURIComponent(b))) : btoa(String.fromCharCode(...new Uint8Array(b)));
  return s.replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
};

let cached: { tok: string; exp: number } | null = null;
async function accessToken(sa: any) {
  if (cached && cached.exp > Date.now() + 60000) return cached.tok;
  const now = Math.floor(Date.now() / 1000);
  const head = b64u(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claim = b64u(JSON.stringify({ iss: sa.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: 'https://oauth2.googleapis.com/token', iat: now, exp: now + 3600 }));
  const pem = sa.private_key.replace(/-----[^-]+-----/g, '').replace(/\s+/g, '');
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const sig = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, new TextEncoder().encode(head + '.' + claim));
  const jwt = head + '.' + claim + '.' + b64u(sig);
  const r = await fetch('https://oauth2.googleapis.com/token', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: 'grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=' + jwt });
  const j = await r.json();
  cached = { tok: j.access_token, exp: Date.now() + (j.expires_in || 3600) * 1000 };
  return cached.tok;
}

Deno.serve(async (req) => {
  const sec = req.headers.get('x-push-secret') || '';
  const { data: cfg } = await sb.from('push_config').select('secret,sa').eq('id', 1).single();
  if (!cfg || cfg.secret !== sec) return new Response('forbidden', { status: 403 });
  const raw = Deno.env.get('FCM_SERVICE_ACCOUNT');
  const sa = raw ? JSON.parse(raw) : cfg.sa;
  if (!sa) return ok({ skipped: 'no service account' });
  const p = await req.json();
  if (p.type === 'test') {
    const { data: tk } = await sb.from('push_tokens').select('token').eq('user_id', p.user_id);
    const at0 = await accessToken(sa);
    await Promise.all((tk || []).map((t: any) => fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
      method: 'POST', headers: { Authorization: 'Bearer ' + at0, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token: t.token, data: { type: 'msg', title: 'کفتر کاکل به سر', body: 'اعلان آزمایشی: همه‌چیز درست کار می‌کند ✅', conv: 'test' }, android: { priority: 'HIGH', ttl: '60s' } } }),
    })));
    return ok({ test: (tk || []).length });
  }

  if (p.type === 'greet') {
    const { data: all } = await sb.from('push_tokens').select('token,user_id');
    const { data: off } = await sb.from('user_settings').select('user_id').eq('notifications_enabled', false);
    const offSet = new Set((off || []).map((x: any) => x.user_id));
    const targets = (all || []).filter((t: any) => !offSet.has(t.user_id) && (!p.only_user || t.user_id === p.only_user));
    if (!targets.length) return ok({ greet: 0 });
    const atg = await accessToken(sa);
    await Promise.all(targets.map(async (t: any) => {
      const r = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
        method: 'POST', headers: { Authorization: 'Bearer ' + atg, 'Content-Type': 'application/json' },
        body: JSON.stringify({ message: { token: t.token, data: { type: 'msg', title: String(p.title || 'تقویم باستانی'), body: String(p.body || ''), conv: 'greet' }, android: { priority: 'HIGH', ttl: '43200s' } } }),
      });
      if (!r.ok) { const e = await r.text(); if (/UNREGISTERED|NOT_FOUND|INVALID_ARGUMENT/.test(e)) await sb.from('push_tokens').delete().eq('token', t.token); }
    }));
    return ok({ greet: targets.length });
  }

  const { data: members } = await sb.from('conversation_members').select('user_id,muted_until').eq('conversation_id', p.conversation_id);
  let ids = (members || []).filter((m: any) => m.user_id !== p.sender_id).map((m: any) => m);
  if (p.type === 'msg') ids = ids.filter((m: any) => !m.muted_until || new Date(m.muted_until) < new Date());
  const users = ids.map((m: any) => m.user_id);
  if (!users.length) return ok();
  const { data: toks } = await sb.from('push_tokens').select('token').in('user_id', users);
  if (!toks?.length) return ok();

  const { data: who } = await sb.from('profiles').select('display_name,username').eq('id', p.sender_id).single();
  const name = who?.display_name || who?.username || 'کفتر کاکل به سر';
  const { data: conv } = await sb.from('conversations').select('type,title').eq('id', p.conversation_id).single();
  const group = conv && conv.type !== 'direct' && conv.type !== 'private';

  let data: Record<string, string>;
  if (p.type === 'call') {
    data = { type: 'call', title: group ? (conv?.title || name) : name, body: (p.call_type === 'video' ? 'تماس تصویری ورودی' : 'تماس صوتی ورودی') + (group ? ' از ' + name : ''), conv: p.conversation_id, call_id: p.call_id };
  } else if (p.type === 'cancel') {
    data = { type: 'cancel', conv: p.conversation_id, call_id: p.call_id };
  } else {
    const labels: Record<string, string> = { image: '📷 عکس', video: '🎬 ویدیو', audio: '🎤 پیام صوتی', voice: '🎤 پیام صوتی', file: '📎 فایل', sticker: 'استیکر', location: '📍 مکان' };
    const body = p.body || labels[p.kind] || 'پیام جدید';
    data = { type: 'msg', title: group ? (conv?.title || name) : name, body: group ? name + ': ' + body : body, conv: p.conversation_id };
  }

  const at = await accessToken(sa);
  await Promise.all(toks.map(async (t: any) => {
    const r = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
      method: 'POST', headers: { Authorization: 'Bearer ' + at, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token: t.token, data, android: { priority: 'HIGH', ttl: p.type === 'msg' ? '86400s' : '45s' } } }),
    });
    if (!r.ok) {
      const e = await r.text();
      if (/UNREGISTERED|NOT_FOUND|INVALID_ARGUMENT/.test(e)) await sb.from('push_tokens').delete().eq('token', t.token);
    }
  }));
  return ok({ sent: toks.length });
});
