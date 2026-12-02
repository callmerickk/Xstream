// Runs pending deploy/once/*.sh steps. Called by `npm install` (postinstall) from the
// auto-updater, which may use sudo; the hub service itself cannot (NoNewPrivileges).
import fs from 'node:fs';
try {
  // The updater does not load the hub's .env; read it so phone rings work.
  for (const line of fs.readFileSync(new URL('../.env', import.meta.url), 'utf8').split('\n')) {
    const m = line.match(/^([A-Z0-9_]+)=(.*)$/);
    if (m && !(m[1] in process.env)) process.env[m[1]] = m[2].replace(/^['"]|['"]$/g, '');
  }
} catch {}
const { runOnceSteps } = await import('../src/once.js');
try { await runOnceSteps(); } catch (e) { console.error('once:', e?.message || e); }
try { await import('./memory.mjs'); } catch (e) { console.error('memory:', e?.message || e); }
// Pick up new webbridge code on every deploy (it is a separate service).
try {
  const { execFileSync } = await import('node:child_process');
  execFileSync('sudo', ['-n', 'systemctl', 'try-restart', 'webbridge'], { stdio: 'ignore' });
} catch {}
process.exit(0); // never fail the install because of a setup step
