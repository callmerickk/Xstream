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
// Show the server's GitHub key so it can be given write access (git sync after apply_update).
try {
  const os = await import('node:os');
  const pubk = fs.readFileSync(`${os.homedir()}/.ssh/hub_deploy.pub`, 'utf8').trim();
  const { logEvent } = await import('../src/db.js');
  logEvent('info', `deploy key: ${pubk}`);
} catch {}
// Read-only key for the private logs repo (callmerickk/streamx-logs); the user adds the public part as a deploy key.
try {
  const os = await import('node:os'); const cp = await import('node:child_process');
  const k = `${os.homedir()}/.ssh/logs_deploy`;
  if (!fs.existsSync(k)) cp.execSync(`ssh-keygen -q -t ed25519 -N "" -C xcoder-logs -f ${k}`);
  const { logEvent } = await import('../src/db.js');
  logEvent('info', `logs key: ${fs.readFileSync(k + '.pub', 'utf8').trim()}`);
} catch {}
// Pick up new webbridge code on every deploy (it is a separate service).
try {
  const { execFileSync } = await import('node:child_process');
  execFileSync('sudo', ['-n', 'systemctl', 'try-restart', 'webbridge'], { stdio: 'ignore' });
} catch {}
process.exit(0); // never fail the install because of a setup step
