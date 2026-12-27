// The page's worker: shows an alert when the server wakes it. The wake-up itself carries nothing; the text is asked for here.
const db = () => new Promise((ok, no) => { const r = indexedDB.open('xg', 1); r.onupgradeneeded = () => r.result.createObjectStore('kv'); r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); });
const token = async () => { const d = await db(); return new Promise((ok) => { const r = d.transaction('kv').objectStore('kv').get('token'); r.onsuccess = () => ok(r.result); r.onerror = () => ok(null); }); };
const line = (m) => ({ text: m.text, gif: 'GIF', sticker: 'Sticker', photo: 'Photo', video: 'Video', voice: 'Voice message', file: 'File', call: 'Call' }[m.kind] || 'New message');
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
self.addEventListener('push', (e) => e.waitUntil((async () => {
  let t = 'Xconnect'; let body = 'You have something new'; let ring = false;
  try {
    const k = await token(); const r = k && await fetch('api/peek', { headers: { Authorization: `Bearer ${k}` } });
    if (r && r.ok) { const p = await r.json(); t = p.peer; ring = !!p.ring; body = p.ring ? (p.ring.video ? 'Video call. Tap to answer' : 'Voice call. Tap to answer') : p.n > 0 && p.last ? (p.n > 1 ? `${p.n} new messages` : line(p.last)) : p.state === 'ok' ? 'You can chat now' : body; }
  } catch { /* no internet: the plain line above */ }
  await self.registration.showNotification(t, { body, icon: 'icon-192.png', badge: 'icon-192.png', tag: ring ? 'ring' : 'msg', renotify: true, requireInteraction: ring, vibrate: ring ? [600, 300, 600, 300, 600, 300, 600] : [120, 60, 120] });
})()));
self.addEventListener('notificationclick', (e) => { e.notification.close(); e.waitUntil((async () => {
  for (const c of await self.clients.matchAll({ type: 'window', includeUncontrolled: true })) { if ('focus' in c) return c.focus(); }
  return self.clients.openWindow('./');
})()); });
