// Xcoder AI app API part 5 (0.9.2, 15 Dec, owner only): Skills, Connectors (manual + "find from a GitHub link"),
// Plugins (bundles of skills + connector suggestions + an instruction), and "what was read" for attachments.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { all, run, logEvent, DATA_DIR } from './db.js';
import { listSkills, getSkill, saveSkill, setSkill, deleteSkill, importSkillFile, importSkillDir, parseSkillMd, slug } from './skills.js';
import { addConnector, removeConnector, setConnector, connectorTools } from './tools/connectors.js';
import { runPreferred } from './appjobs.js';
import { filesRead } from './appapi2.js';

const FILES = path.join(DATA_DIR, 'app-files');
const safeId = (s) => String(s || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64);
const uploadPath = (id) => { try { const d = path.join(FILES, safeId(id)); const m = JSON.parse(fs.readFileSync(path.join(d, 'meta.json'), 'utf8')); return { file: path.join(d, m.name), name: m.name }; } catch { return null; } };
const bad = (res, e, code = 400) => res.status(code).json({ error: String(e?.message || e) });

// ---------- GitHub reading (public repos) ----------
function parseGh(url) {
  const m = String(url || '').trim().match(/github\.com\/([\w.-]+)\/([\w.-]+?)(?:\.git)?(?:\/(?:tree|blob)\/([^/]+)(?:\/(.*))?)?\/?(?:[#?].*)?$/i);
  return m ? { owner: m[1], repo: m[2], ref: m[3] || 'HEAD', sub: (m[4] || '').replace(/\/$/, '') } : null;
}
async function ghRaw(g, file) {
  const p = [g.sub, file].filter(Boolean).join('/');
  try { const r = await fetch(`https://raw.githubusercontent.com/${g.owner}/${g.repo}/${g.ref}/${p}`, { signal: AbortSignal.timeout(15_000) }); return r.ok ? (await r.text()).slice(0, 30_000) : ''; } catch { return ''; }
}
async function ghZip(g) {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xgh-'));
  const r = await fetch(`https://codeload.github.com/${g.owner}/${g.repo}/zip/${g.ref}`, { signal: AbortSignal.timeout(60_000) });
  if (!r.ok) throw new Error(`GitHub download failed (HTTP ${r.status}) — private repos need a zip upload`);
  const buf = Buffer.from(await r.arrayBuffer());
  if (buf.length > 60 << 20) throw new Error('repo zip over 60 MB');
  const zip = path.join(tmp, 'repo.zip'); fs.writeFileSync(zip, buf);
  const list = execFileSync('unzip', ['-Z1', zip], { encoding: 'utf8', maxBuffer: 32 << 20 }).split('\n').filter(Boolean);
  if (list.length > 8000 || list.some((e) => e.startsWith('/') || e.split('/').includes('..'))) throw new Error('unsafe or too big repo');
  execFileSync('unzip', ['-qq', '-o', zip, '-d', path.join(tmp, 'x')], { timeout: 120_000 });
  const top = fs.readdirSync(path.join(tmp, 'x'))[0];
  const root = path.join(tmp, 'x', top || '', g.sub || '');
  return { tmp, root };
}

// ---------- connector finder ----------
const FINDER_SYSTEM = 'You read a GitHub repository and find how to connect to its MCP server. Reply with ONLY a JSON object, no prose: '
  + '{"found":true|false,"name":"kebab-name (2-30 chars a-z0-9-)","kind":"http"|"sse"|"stdio","target":"https URL for http/sse, or one of npx|node|uvx|python3 for stdio",'
  + '"args":["…"],"env":[{"name":"ENV_OR_HEADER","why":"what it is","header":true|false}],"tools":"one line: what its tools do","notes":"one line"}. '
  + 'Prefer a hosted https URL if the README gives one. For stdio use the package run command (e.g. npx -y pkg). Never invent URLs; if unsure set found=false and say why in notes.';

async function findConnector(url) {
  const g = parseGh(url);
  if (!g) throw new Error('paste a github.com link to a repository');
  const names = ['README.md', 'readme.md', 'package.json', 'server.json', 'mcp.json', '.mcp.json', 'smithery.yaml', 'pyproject.toml', 'Dockerfile'];
  const got = (await Promise.all(names.map(async (n) => [n, await ghRaw(g, n)]))).filter(([, t]) => t);
  if (!got.length) throw new Error('could not read the repository (is it public?)');
  const prompt = `Repository: github.com/${g.owner}/${g.repo}${g.sub ? `/${g.sub}` : ''}\n\n${got.map(([n, t]) => `=== ${n} ===\n${t.slice(0, 12_000)}`).join('\n\n')}`;
  const { text, model } = await runPreferred({ system: FINDER_SYSTEM, prompt });
  const m = String(text || '').match(/\{[\s\S]*\}/);
  if (!m) throw new Error('the model gave no answer — try again');
  let j; try { j = JSON.parse(m[0]); } catch { throw new Error('the model answer was not JSON — try again'); }
  return { ...j, name: slug(j.name || g.repo).slice(0, 30), repo: `${g.owner}/${g.repo}`, model };
}

// ---------- plugins ----------
function readJson(p) { try { return JSON.parse(fs.readFileSync(p, 'utf8')); } catch { return null; } }
function pluginFromDir(root, source) {
  const manifest = readJson(path.join(root, '.claude-plugin', 'plugin.json')) || readJson(path.join(root, 'plugin.json')) || {};
  const name = slug(manifest.name || path.basename(source || root).replace(/\.(zip|git)$/i, '')) || `plugin-${Date.now() % 100000}`;
  let skills = [];
  try { skills = importSkillDir(root, name); } catch { skills = []; }
  const mcp = readJson(path.join(root, '.mcp.json')) || readJson(path.join(root, 'mcp.json')) || {};
  const servers = mcp.mcpServers || mcp.servers || {};
  const connectors = Object.entries(servers).map(([n, s]) => ({
    name: slug(n).slice(0, 30), kind: s.url ? (s.type === 'sse' ? 'sse' : 'http') : 'stdio', target: s.url || s.command || '', args: s.args || [],
    env: Object.keys(s.env || s.headers || {}).map((k) => ({ name: k, header: Boolean(s.headers) })), added: false,
  }));
  let instruction = '';
  for (const f of ['CLAUDE.md', 'INSTRUCTIONS.md', 'AGENTS.md']) { try { instruction = fs.readFileSync(path.join(root, f), 'utf8').slice(0, 8000); break; } catch { /* next */ } }
  if (!skills.length && !connectors.length && !instruction) throw new Error('no skills, MCP servers or instructions found in it');
  run(`INSERT INTO plugins (name, source, about, instruction, skills, connectors, enabled, created_at) VALUES (?, ?, ?, ?, ?, ?, 1, ?)
       ON CONFLICT(name) DO UPDATE SET source = excluded.source, about = excluded.about, instruction = excluded.instruction, skills = excluded.skills, connectors = excluded.connectors`,
  name, String(source || ''), String(manifest.description || '').slice(0, 300), instruction, JSON.stringify(skills), JSON.stringify(connectors), Date.now());
  logEvent('info', `plugin ${name} installed: ${skills.length} skills, ${connectors.length} connector(s) to set up`);
  return name;
}
const pluginOut = (r) => ({ name: r.name, source: r.source, about: r.about, hasInstruction: Boolean(r.instruction), skills: JSON.parse(r.skills || '[]'), connectors: JSON.parse(r.connectors || '[]'), enabled: Boolean(r.enabled) });
export function mountAppApi5(app) {
  // ---------- attachments: what was read ----------
  app.post('/api/app/files/read', (req, res) => res.json({ files: filesRead(req.body?.ids) }));

  // ---------- skills ----------
  app.get('/api/app/skills', (req, res) => res.json({ skills: listSkills() }));
  app.get('/api/app/skills/:name', (req, res) => { const s = getSkill(req.params.name); s ? res.json(s) : bad(res, 'not found', 404); });
  app.post('/api/app/skills', (req, res) => {
    try {
      const b = req.body || {};
      if (b.markdown) { const p = parseSkillMd(b.markdown); res.json({ name: saveSkill({ name: b.name || p.name, whenToUse: b.whenToUse || p.when, body: p.body, auto: b.auto !== false }) }); return; }
      res.json({ name: saveSkill({ name: b.name, whenToUse: b.whenToUse, body: b.body, auto: b.auto !== false, enabled: b.enabled !== false }) });
    } catch (e) { bad(res, e); }
  });
  app.post('/api/app/skills/:name/set', (req, res) => { setSkill(req.params.name, { enabled: req.body?.enabled, auto: req.body?.auto }); res.json({ ok: true }); });
  app.delete('/api/app/skills/:name', (req, res) => { deleteSkill(req.params.name); res.json({ ok: true }); });
  app.post('/api/app/skills/import', async (req, res) => {
    try {
      if (req.body?.url) {
        const g = parseGh(req.body.url); if (!g) throw new Error('not a GitHub link');
        const { tmp, root } = await ghZip(g);
        try { res.json({ names: importSkillDir(root) }); } finally { fs.rmSync(tmp, { recursive: true, force: true }); }
        return;
      }
      const u = uploadPath(req.body?.fileId); if (!u) throw new Error('upload not found');
      res.json({ names: importSkillFile(u.file, u.name) });
    } catch (e) { bad(res, e); }
  });

  // ---------- connectors ----------
  app.get('/api/app/connectors', (req, res) => {
    res.json({ connectors: all('SELECT name, kind, target, enabled, tools_cache, cached_at, secret_enc FROM connectors ORDER BY name').map((r) => {
      let tools = null; try { tools = r.tools_cache ? JSON.parse(r.tools_cache).length : null; } catch { tools = null; }
      const host = (() => { try { return r.kind === 'stdio' ? r.target : new URL(r.target).host; } catch { return ''; } })();
      return { name: r.name, kind: r.kind, host, enabled: Boolean(r.enabled), tools, testedAt: Number(r.cached_at) || 0, hasSecret: Boolean(r.secret_enc) };
    }) });
  });
  app.post('/api/app/connectors', async (req, res) => {
    const b = req.body || {};
    const secrets = {};
    // Remote: a token becomes "Authorization: Bearer …" unless a header name is given. stdio: values are env vars.
    if (b.token) secrets[b.header || 'Authorization'] = b.header ? String(b.token) : `Bearer ${b.token}`;
    for (const e of Array.isArray(b.env) ? b.env : []) if (e?.name && e?.value) secrets[String(e.name)] = String(e.value);
    const args = Array.isArray(b.args) ? b.args.map(String) : String(b.args || '').split(/\s+/).filter(Boolean);
    const out = await addConnector({ name: slug(b.name).slice(0, 30), kind: b.kind || 'http', target: String(b.target || '').trim(), args, secrets });
    const ok = /saved/.test(out); res.status(ok ? 200 : 400).json(ok ? { ok, message: out } : { error: out });
  });
  app.post('/api/app/connectors/find', async (req, res) => { try { res.json(await findConnector(req.body?.url)); } catch (e) { bad(res, e); } });
  app.post('/api/app/connectors/:name/test', async (req, res) => {
    const out = await connectorTools(req.params.name, 'owner', { refresh: true });
    const failed = /failed|not found|is off|invalid/.test(out.split('\n')[0]);
    res.json({ ok: !failed, message: failed ? out.slice(0, 300) : `${out.split('\n').filter((l) => l.trim()).length} tools` });
  });
  app.post('/api/app/connectors/:name/set', (req, res) => res.json({ message: setConnector(req.params.name, { enabled: Boolean(req.body?.enabled) }) }));
  app.delete('/api/app/connectors/:name', (req, res) => res.json({ message: removeConnector(req.params.name) }));

  // ---------- plugins ----------
  app.get('/api/app/plugins', (req, res) => res.json({ plugins: all('SELECT * FROM plugins ORDER BY created_at DESC').map(pluginOut) }));
  app.post('/api/app/plugins/install', async (req, res) => {
    let tmp = null;
    try {
      let root; let source;
      if (req.body?.url) { const g = parseGh(req.body.url); if (!g) throw new Error('not a GitHub link'); ({ tmp, root } = await ghZip(g)); source = `${g.owner}/${g.repo}${g.sub ? `/${g.sub}` : ''}`; }
      else {
        const u = uploadPath(req.body?.fileId); if (!u) throw new Error('upload not found');
        tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xplug-'));
        const list = execFileSync('unzip', ['-Z1', u.file], { encoding: 'utf8', maxBuffer: 16 << 20 }).split('\n').filter(Boolean);
        if (list.length > 4000 || list.some((e) => e.startsWith('/') || e.split('/').includes('..'))) throw new Error('unsafe or too big zip');
        execFileSync('unzip', ['-qq', '-o', u.file, '-d', tmp], { timeout: 60_000 });
        const items = fs.readdirSync(tmp); root = items.length === 1 && fs.statSync(path.join(tmp, items[0])).isDirectory() ? path.join(tmp, items[0]) : tmp;
        source = u.name;
      }
      res.json({ name: pluginFromDir(root, source) });
    } catch (e) { bad(res, e); } finally { if (tmp) fs.rmSync(tmp, { recursive: true, force: true }); }
  });
  app.post('/api/app/plugins/:name/set', (req, res) => {
    const on = Boolean(req.body?.enabled); const n = slug(req.params.name);
    run('UPDATE plugins SET enabled = ? WHERE name = ?', on ? 1 : 0, n);
    run('UPDATE skills SET enabled = ? WHERE plugin = ?', on ? 1 : 0, n);
    res.json({ ok: true });
  });
  app.delete('/api/app/plugins/:name', (req, res) => { const n = slug(req.params.name); run('DELETE FROM skills WHERE plugin = ?', n); run('DELETE FROM plugins WHERE name = ?', n); res.json({ ok: true }); });
}
