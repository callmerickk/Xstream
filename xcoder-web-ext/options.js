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
  return $('accs').value.split('\n').map((l) => l.trim().split(/\s+/)).filter((p) => p.length >= 2)
    .map(([site, alias, url]) => ({ site: site.toLowerCase(), alias, url: url || '' }))
    .filter((a) => ['arena', 'freebuff'].includes(a.site));
}
$('save').onclick = async () => {
  await chrome.storage.local.set({ hubUrl: $('hub').value.trim().replace(/\/+$/, ''), token: $('token').value.trim(), accounts: parse() });
  out(`Saved ${parse().length} account(s).`);
};
$('test').onclick = async () => {
  const hub = $('hub').value.trim().replace(/\/+$/, ''); const token = $('token').value.trim(); const lines = [];
  for (const a of parse()) {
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
