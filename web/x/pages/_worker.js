// Xconnect's short address. Everything comes from the Xconnect server; nothing is kept here.
const HOME = 'https://130-210-108-240.sslip.io';
export default {
  async fetch(req) {
    const u = new URL(req.url);
    const h = new Headers(req.headers);
    h.delete('cookie'); h.set('x-xg-ip', req.headers.get('cf-connecting-ip') || '');
    const r = await fetch(`${HOME}/x${u.pathname}${u.search}`, { method: req.method, headers: h, body: ['GET', 'HEAD'].includes(req.method) ? undefined : req.body, redirect: 'manual', duplex: 'half' });
    return new Response(r.body, r);
  },
};
