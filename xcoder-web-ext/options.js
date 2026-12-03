const $ = (id) => document.getElementById(id);
const out = (t) => { $('out').textContent = t; };
async function load() {
  const c = await chrome.storage.local.get({ hubUrl: 'https://130-210-108-240.sslip.io', token: '', accounts: [], status: {} });
  $('hub').value = c.hubUrl; $('token').value = c.token;
  $('accs').value = c.accounts.map((a) => [a.site, a.alias, a.url].filter(Boolean).join(' ')).join('\n');
  const st = Object.entries(c.status).map(([a, s]) => `${a}: ${s.text} (${new Date(s.at).toLocaleTimeString()})`);
  out(st.length ? st.join('\n') : 'No activity yet.');
}
function parse() {
  return $('accs').value.split('\n').map((l) => l.trim().split(/\s+/)).filter((p) => p[0])
    .map(([site, alias, url]) => (alias && /^https?:/i.test(alias) ? { site: site.toLowerCase(), alias: '', url: alias } : { site: site.toLowerCase(), alias: alias || '', url: url || '' }))
    .filter((a) => ['arena', 'freebuff'].includes(a.site));
}
const PROVIDER = { arena: 'arena', freebuff: 'freebuffweb' };
$('save').onclick = async () => {
  const hub = $('hub').value.trim().replace(/\/+$/, ''); const token = $('token').value.trim(); const msgs = [];
  const accounts = [];
  for (const a of parse()) {
    if (!a.alias) { // just a site name: ask the hub for a new browser account
      try {
        const r = await fetch(`${hub}/api/worker/register`, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: JSON.stringify({ provider: PROVIDER[a.site] }) });
        const j = await r.json().catch(() => ({}));
        if (!r.ok) { msgs.push(`${a.site}: ${j.error || 'HTTP ' + r.status}`); continue; }
        a.alias = j.alias; msgs.push(`${a.site}: new account ${a.alias}`);
      } catch (e) { msgs.push(`${a.site}: ${e.message}`); continue; }
    }
    accounts.push(a);
  }
  await chrome.storage.local.set({ hubUrl: hub, token, accounts });
  $('accs').value = accounts.map((a) => [a.site, a.alias, a.url].filter(Boolean).join(' ')).join('\n');
  out([...msgs, `Saved ${accounts.length} account(s).`].join('\n'));
};
$('test').onclick = async () => {
  const hub = $('hub').value.trim().replace(/\/+$/, ''); const token = $('token').value.trim(); const lines = [];
  for (const a of parse().filter((x) => x.alias)) {
    try {
      const r = await fetch(`${hub}/api/worker/heartbeat`, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: JSON.stringify({ alias: a.alias }) });
      const j = await r.json().catch(() => ({}));
      lines.push(`${a.alias}: ${r.ok ? 'OK' : j.error || 'HTTP ' + r.status}`);
    } catch (e) { lines.push(`${a.alias}: ${e.message}`); }
  }
  out(lines.join('\n') || 'Add an account line first.');
};
$('now').onclick = () => chrome.runtime.sendMessage({ type: 'tick-now' }, () => setTimeout(load, 1500));
load();

// Copies only the Freebuff login session (never Cloudflare cookies) into the server's cloud browser,
// so Freebuff runs on the server like duck.ai and this phone can be off.
$('fblogin').onclick = async () => {
  if (!confirm('Copy your Freebuff login session to your Xcoder server? Only freebuff.com cookies are sent.')) return;
  const hub = $('hub').value.trim().replace(/\/+$/, ''); const token = $('token').value.trim();
  const skip = /^(cf_clearance|__cf_bm|_cfuvid|cf_chl.*)$/i;
  const all = (await chrome.cookies.getAll({ domain: 'freebuff.com' })).filter((c) => !skip.test(c.name));
  if (!all.length) return out('No Freebuff login found. Log in to freebuff.com in this browser first.');
  out(`Sending ${all.length} Freebuff cookies…`);
  try {
    const r = await fetch(`${hub}/api/worker/site-login`, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: JSON.stringify({ site: 'freebuff', cookies: all }) });
    const j = await r.json().catch(() => ({}));
    out(r.ok ? `Done: Freebuff is logged in on the server (${j.imported} cookies, account ${j.account}). In Xcoder Web pick "Freebuff" (not "your browser").` : `Failed: ${j.error || 'HTTP ' + r.status}`);
  } catch (e) { out(`Failed: ${e.message}`); }
};
