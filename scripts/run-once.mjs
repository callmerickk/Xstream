// Runs pending deploy/once/*.sh steps. Called by `npm install` (postinstall) from the
// auto-updater, which may use sudo; the hub service itself cannot (NoNewPrivileges).
import { runOnceSteps } from '../src/once.js';
try { await runOnceSteps(); } catch (e) { console.error('once:', e?.message || e); }
process.exit(0); // never fail the install because of a setup step
