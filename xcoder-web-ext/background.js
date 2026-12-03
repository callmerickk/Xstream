// Xcoder Web Worker: pulls jobs from the hub and runs them in the user's own logged-in tab.
// Never solves or hides security checks: on a check it reports 'check' and shows the tab.
const SITES = {
  arena: { provider: 'arena', url: 'https://lmarena.ai/?mode=direct' },
  freebuff: { provider: 'freebuffweb', url: 'https://freebuff.com/' },
};
const IDLE_CLOSE_MS = 5 * 60 * 1000;
const busy = new Set();

chrome.runtime.onInstalled.addListener(() => { chrome.alarms.create('tick', { periodInMinutes: 0.5 }); chrome.runtime.openOptionsPage(); });
chrome.runtime.onStartup.addListener(() => chrome.alarms.create('tick', { periodInMinutes: 0.5 }));
chrome.alarms.onAlarm.addListener((a) => { if (a.name === 'tick') fastLoop(); });
// Poll every 2.5 s while the browser runs. Each storage call keeps the service worker awake;
// the 30 s alarm restarts the loop if the browser put it to sleep.
let looping = false;
async function fastLoop() {
  if (looping) return; looping = true;
  try { for (;;) { await tick(); await chrome.storage.local.get('token'); await new Promise((r) => setTimeout(r, 2500)); } }
  catch { /* fall through */ } finally { looping = false; }
}
fastLoop();
chrome.action.onClicked.addListener(() => chrome.runtime.openOptionsPage());
chrome.runtime.onMessage.addListener((msg, _s, reply) => { if (msg?.type === 'tick-now') { tick().then(() => reply({ ok: true })); return true; } });

async function cfg() {
  const c = await chrome.storage.local.get({ hubUrl: 'https://130-210-108-240.sslip.io', token: '', accounts: [] });
  c.hubUrl = String(c.hubUrl || '').replace(/\/+$/, '');
  return c;
}

async function hub(c, route, body) {
  const r = await fetch(`${c.hubUrl}/api/worker/${route}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${c.token}` },
    body: JSON.stringify(body),
  });
  if (r.status === 204) return null;
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || `HTTP ${r.status}`);
  return j;
}

async function setStatus(alias, text) {
  const { status = {} } = await chrome.storage.local.get('status');
  status[alias] = { text, at: Date.now() };
  await chrome.storage.local.set({ status });
}

async function tick() {
  const c = await cfg();
  if (!c.token) return;
  await closeIdleTabs();
  for (const acc of c.accounts) {
    const site = SITES[acc.site];
    if (!site || !acc.alias || busy.has(acc.alias)) continue;
    try {
      const job = await hub(c, 'pull', { provider: site.provider, alias: acc.alias });
      if (!job) { await setStatus(acc.alias, 'ready'); continue; }
      runJob(c, acc, site, job); // one job per account, accounts run side by side
    } catch (e) { await setStatus(acc.alias, `hub error: ${e.message}`); }
  }
}

async function tabsMap() { return (await chrome.storage.session.get({ tabs: {} })).tabs; }
async function saveTab(alias, info) { const tabs = await tabsMap(); if (info) tabs[alias] = info; else delete tabs[alias]; await chrome.storage.session.set({ tabs }); }

async function closeIdleTabs() {
  const tabs = await tabsMap();
  for (const [alias, t] of Object.entries(tabs)) {
    if (busy.has(alias) || !t.ours || Date.now() - t.used < IDLE_CLOSE_MS) continue;
    try { await chrome.tabs.remove(t.id); } catch {}
    await saveTab(alias, null);
  }
}

function waitLoaded(tabId, ms = 45000) {
  return new Promise((resolve) => {
    const done = () => { chrome.tabs.onUpdated.removeListener(fn); clearTimeout(timer); setTimeout(resolve, 1500); };
    const fn = (id, info) => { if (id === tabId && info.status === 'complete') done(); };
    const timer = setTimeout(done, ms);
    chrome.tabs.onUpdated.addListener(fn);
  });
}

async function openTab(acc, site) {
  const url = acc.url || site.url;
  const known = (await tabsMap())[acc.alias];
  let tab = null;
  if (known) tab = await chrome.tabs.get(known.id).catch(() => null);
  if (tab) await chrome.tabs.update(tab.id, { url }); // fresh chat for every job
  else tab = await chrome.tabs.create({ url, active: !!acc.front });
  await saveTab(acc.alias, { id: tab.id, ours: !known || known.ours, used: Date.now() });
  await waitLoaded(tab.id);
  return tab;
}

async function runJob(c, acc, site, job) {
  busy.add(acc.alias);
  await setStatus(acc.alias, `job #${job.jobId}`);
  let last = 0, partial = '';
  const finish = async () => { busy.delete(acc.alias); const t = (await tabsMap())[acc.alias]; if (t) await saveTab(acc.alias, { ...t, used: Date.now() }); };
  try {
    const tab = await openTab(acc, site);
    const prompt = job.system ? `${job.system}\n\n${job.prompt}` : job.prompt;
    // The site may reload or change page after sending; reconnect and continue (max 3 times).
    let sentKey = null, tries = 0;
    await new Promise((resolve) => {
      const attach = () => {
        tries += 1;
        let port;
        try { port = chrome.tabs.connect(tab.id, { name: 'xcoder' }); } catch { port = null; }
        if (!port) return retry();
        port.onDisconnect.addListener(() => { if (busy.has(acc.alias)) retry(); });
        port.onMessage.addListener(async (m) => {
          if (m.type === 'sent') sentKey = m.key;
          else if (m.type === 'debug') hub(c, 'debug', { alias: acc.alias, text: m.text }).catch(() => {});
          else if (m.type === 'progress') {
            partial = m.text || partial;
            if (Date.now() - last > 3000) { last = Date.now(); hub(c, 'progress', { jobId: job.jobId, text: partial }).catch(() => {}); }
          } else if (m.type === 'done') {
            busy.delete(acc.alias); await hub(c, 'push', { jobId: job.jobId, text: m.text }).catch(() => {});
            await setStatus(acc.alias, 'ready'); port.disconnect(); resolve();
          } else if (m.type === 'check') {
            busy.delete(acc.alias);
            await hub(c, 'fail', { jobId: job.jobId, reason: 'check', detail: 'security check - solve it in your browser', partial }).catch(() => {});
            await setStatus(acc.alias, 'needs check: solve it in the open tab');
            chrome.tabs.update(tab.id, { active: true }).catch(() => {});
            port.disconnect(); resolve();
          } else if (m.type === 'error') {
            busy.delete(acc.alias);
            await hub(c, 'fail', { jobId: job.jobId, reason: m.reason || 'other', detail: m.detail || 'error', partial: m.partial || partial }).catch(() => {});
            await setStatus(acc.alias, `error: ${m.detail || ''}`); port.disconnect(); resolve();
          }
        });
        port.postMessage(sentKey ? { type: 'read', key: sentKey } : { type: 'run', prompt });
      };
      const retry = async () => {
        if (tries >= 4) {
          busy.delete(acc.alias);
          await hub(c, 'fail', { jobId: job.jobId, reason: 'other', detail: 'lost the tab after 4 tries', partial }).catch(() => {});
          return resolve();
        }
        await new Promise((r) => setTimeout(r, 2500));
        await waitLoaded(tab.id, 15000);
        attach();
      };
      attach();
    });
  } catch (e) {
    await hub(c, 'fail', { jobId: job.jobId, reason: 'other', detail: e.message, partial }).catch(() => {});
    await setStatus(acc.alias, `error: ${e.message}`);
  } finally { await finish(); }
}
