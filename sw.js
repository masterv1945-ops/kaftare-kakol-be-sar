/* minimal service worker: enables installing the site as an app and lets notifications work on Android.
   It deliberately does NOT cache anything, so updates always arrive immediately. */
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
/* only the LiveKit call library is cached (so it still loads if its CDN gets blocked later); everything else always goes to the network */
self.addEventListener('fetch', e => {
  const r = e.request;
  if (r.method !== 'GET' || !/livekit-client/.test(r.url)) return;
  e.respondWith(caches.open('kk-lk').then(async c => {
    const hit = await c.match(r); if (hit) return hit;
    const res = await fetch(r);
    if (res && (res.ok || res.type === 'opaque')) c.put(r, res.clone()).catch(() => {});
    return res;
  }));
});
self.addEventListener('notificationclick', e => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(list => {
    for (const c of list) { if ('focus' in c) return c.focus(); }
    return self.clients.openWindow('./');
  }));
});
