// Two browser pages against the local server: she is the guest page, he is the same page as his app shows it (window.XG).
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';
const base = 'http://127.0.0.1:8799/x';
const log = (...a) => console.log(...a);
fs.mkdirSync('h6', { recursive: true });
const api = async (m, p, tok, b) => { const r = await fetch(`${base}/api/${p}`, { method: m, headers: { 'content-type': 'application/json', ...(tok ? { authorization: `Bearer ${tok}` } : {}) }, body: b ? JSON.stringify(b) : undefined }); return [r.status, await r.json().catch(() => null)]; };
const [, o] = await api('POST', 'owner/new', 'u1abc'); await api('POST', 'owner/name', o.token, { name: 'rickytest' });
const br = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox'] });
const shot = async (p, n) => { await new Promise((r) => setTimeout(r, 700)); await p.screenshot({ path: `h6/${n}.png` }); log('shot', n); };
const byText = async (p, sel, t) => p.evaluateHandle((s, t) => [...document.querySelectorAll(s)].find((e) => e.textContent.trim() === t || e.getAttribute('aria-label') === t) || null, sel, t);
const click = async (p, sel, t) => { const ok = await p.evaluate((s, t) => { const e = [...document.querySelectorAll(s)].find((e) => (e.textContent.trim() === t || e.getAttribute('aria-label') === t) && e.offsetParent !== null && getComputedStyle(e).visibility !== 'hidden'); if (!e) return false; e.click(); return true; }, sel, t); if (!ok) log('  not found (visible):', t); return ok; };
const ctx1 = await br.createBrowserContext(); const ctx2 = await br.createBrowserContext();
const g = await ctx1.newPage(); await g.setViewport({ width: 412, height: 860, isMobile: true, hasTouch: false, deviceScaleFactor: 2 });
g.on('pageerror', (e) => log('guest page error:', e.message));
await g.goto(`${base}/rickytest`); await g.waitForSelector('#f1');
await g.click('#f1 .pri'); await g.waitForSelector('#nm', { visible: true }); await g.type('#nm', 'Pal'); await g.click('#ad'); await g.click('#f2 .pri');
await new Promise((r) => setTimeout(r, 1500));
const id = await g.evaluate(() => JSON.parse(localStorage.getItem('xg') || '{}').id);
log('guest chat made:', !!id);
log('accept', (await api('POST', `chat/${id}/accept`, o.token))[0]);
const h = await ctx2.newPage(); await h.setViewport({ width: 412, height: 860, isMobile: true, hasTouch: false, deviceScaleFactor: 2 });
h.on('pageerror', (e) => log('owner page error:', e.message));
await h.evaluateOnNewDocument((t, c) => { window.XG = { token: () => t, chat: () => c, back() {}, save() {}, shown() {} }; }, o.token, id);
await h.goto(`${base}/`); await h.waitForSelector('#tx', { visible: true, timeout: 15000 }).catch(() => log('owner: no composer'));
await g.reload(); await g.waitForSelector('#tx', { visible: true, timeout: 15000 }).catch(() => log('guest: no composer'));
await new Promise((r) => setTimeout(r, 2500));
const say = async (p, t) => { await p.click('#tx'); await p.type('#tx', t); await p.click('#sd'); await new Promise((r) => setTimeout(r, 1500)); };
await say(g, 'hello from the guest page'); await say(h, 'hello from his app page');
await new Promise((r) => setTimeout(r, 2500));
await shot(g, '01-guest-two-messages'); await shot(h, '02-owner-two-messages');
// he holds her message (right click on a computer), two kinds of reaction, then pin
const held = async (p, text) => { const m = await p.evaluateHandle((t) => [...document.querySelectorAll('#ls .m')].find((e) => e.textContent.includes(t)) || null, text); const e = m.asElement(); if (!e) { log('  no message', text); return null; } const b = await e.boundingBox(); await p.mouse.move(b.x + Math.min(60, b.width / 2), b.y + b.height / 2); await p.mouse.down(); await new Promise((r) => setTimeout(r, 520)); await p.mouse.up(); await new Promise((r) => setTimeout(r, 700)); return e; };
if (await held(h, 'hello from the guest page')) { await shot(h, '03-owner-held'); log('held menu:', await h.evaluate(() => [...document.querySelectorAll('#hs button')].map((b) => b.getAttribute('aria-label')).join(', ')), '| quick:', await h.evaluate(() => [...document.querySelectorAll('#qr button')].map((b) => b.textContent).join(' '))); await click(h, '#qr button, .qr button, button', '❤️'); }
await new Promise((r) => setTimeout(r, 1200));
if (await held(h, 'hello from the guest page')) { await click(h, '#qr button, .qr button, button', '👍'); }
await new Promise((r) => setTimeout(r, 1200));
if (await held(h, 'hello from the guest page')) { await click(h, '#hs button', 'Pin'); }
await new Promise((r) => setTimeout(r, 2500));
await shot(h, '04-owner-two-kinds-and-pinned'); await shot(g, '05-guest-sees-two-kinds-and-pin');
log('guest sees pin bar:', await g.evaluate(() => !document.getElementById('pnb').hidden), ' reactions:', await g.evaluate(() => [...document.querySelectorAll('.re')].map((e) => e.textContent).join(' | ')));
// she edits her message
if (await held(g, 'hello from the guest page')) { await click(g, '#hs button', 'Edit'); await g.evaluate(() => { document.getElementById('tx').value = ''; }); await g.type('#tx', 'hello again, changed'); await g.click('#sd'); }
await new Promise((r) => setTimeout(r, 2500));
await shot(h, '06-owner-sees-edited-with-time'); await shot(g, '06b-guest-after-edit'); log('owner pin bar after edit:', await h.evaluate(() => document.getElementById('pnb').textContent)); log('owner sees:', await h.evaluate(() => [...document.querySelectorAll('#ls .m time')].map((e) => e.textContent).join(' | ')));
// bubble colour on his page, then online switch on hers
await h.click('#mo').catch(() => {}); await new Promise((r) => setTimeout(r, 800)); await shot(h, '07-owner-chat-sheet');
await h.evaluate(() => [...document.querySelectorAll('#sh .rw')].find((e) => e.textContent.includes('Bubble colour'))?.click());
await new Promise((r) => setTimeout(r, 800)); await shot(h, '08-owner-bubble-colours');
const sw = await h.$$('#sh .bub button'); if (sw[3]) { await sw[3].click(); } await new Promise((r) => setTimeout(r, 900)); await shot(h, '09-owner-colour-picked');
await g.click('#mo').catch(() => {}); await new Promise((r) => setTimeout(r, 800));
const onl = await g.evaluateHandle(() => [...document.querySelectorAll('#sh .rw')].find((e) => /online/i.test(e.textContent)) || null); if (onl.asElement()) { await onl.asElement().click(); await new Promise((r) => setTimeout(r, 700)); await shot(g, '10-guest-online-sheet'); const hide = await g.evaluateHandle(() => [...document.querySelectorAll('#sh .rw')].find((e) => /hide/i.test(e.textContent)) || null); if (hide.asElement()) await hide.asElement().click(); } else log('  no online row');
await new Promise((r) => setTimeout(r, 1500)); await shot(h, '11-owner-after-she-hid-online'); log('owner status line:', await h.evaluate(() => document.getElementById('ps').textContent));
// a file from her page
fs.writeFileSync('/tmp/note.txt', 'a small test file');
const fi = await g.$('#fi'); await fi.uploadFile('/tmp/note.txt'); await new Promise((r) => setTimeout(r, 3000));
await shot(g, '12-guest-file-sent'); await shot(h, '13-owner-file-with-time-left');
log('owner file line:', await h.evaluate(() => [...document.querySelectorAll('#ls .m')].map((e) => e.textContent).filter((t) => /note|KB|left|Expired/.test(t)).join(' | ')));
await br.close(); process.exit(0);
