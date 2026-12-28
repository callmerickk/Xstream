const $ = (i) => document.getElementById(i);
const say = (t, ok) => { $('m').textContent = t; $('m').className = ok ? 'ok' : 'no'; };
fetch('/api/calls-key').then(async (r) => { if (r.status === 401) { $('s').textContent = 'Log in to Xcoder AI, then open this page again.'; $('l').hidden = true; $('l').style.display = 'none'; $('a').hidden = false; return; } $('a').style.display = 'none'; $('s').textContent = (await r.json()).ready ? 'It is on. You can put in a new key here if you ever need to.' : 'Not on yet. It takes about two minutes, once.'; }).catch(() => { $('s').textContent = 'No internet. Try again.'; });
$('f').onchange = async (e) => {
  const f = e.target.files[0]; e.target.value = ''; if (!f) return; if (f.size > 20000) { say("That isn't the key file. It is a small file that ends in .json"); return; }
  let k; try { k = JSON.parse(await f.text()); } catch { say("That isn't the key file. It ends in .json"); return; }
  say('Checking it with Google…', true); try { const r = await fetch('/api/calls-key', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(k) }); const j = await r.json(); if (r.ok) { say('Done. Calls now ring when Xstream is closed.', true); $('s').textContent = 'It is on.'; } else say(j.error || 'That did not work. Try again'); } catch { say('No internet. Try again'); }
};
