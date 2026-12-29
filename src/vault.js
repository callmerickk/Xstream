// Password vault API. Mounted behind the dashboard session auth in server.js.
import crypto from 'node:crypto';

import { all, get, run, logEvent } from './db.js';
import { encrypt, decrypt } from './secrets.js';

const MIN_LEN = 12;
const MAX_LEN = 64;
const DEFAULT_LEN = 20;
const ALPHABET =
  'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789' +
  '!@#$%^&*()-_=+[]{};:,.?';

// Created on import. Uses the `run` helper (guaranteed by server.js imports)
// instead of a raw `db.exec`, so we do not depend on db.js exporting the handle.
run(`CREATE TABLE IF NOT EXISTS vault (
  id INTEGER PRIMARY KEY,
  label TEXT NOT NULL,
  site TEXT,
  login TEXT,
  secret_enc TEXT NOT NULL,
  note TEXT,
  created_at INTEGER,
  updated_at INTEGER
)`);

function clean(value) {
  if (value === undefined || value === null) return null;
  const s = String(value).trim();
  return s ? s : null;
}

function passwordLength(value) {
  const n = Number.parseInt(value, 10);
  if (!Number.isFinite(n)) return DEFAULT_LEN;
  return Math.min(MAX_LEN, Math.max(MIN_LEN, n));
}

function generatePassword(len = DEFAULT_LEN) {
  const n = passwordLength(len);
  let out = '';
  for (let i = 0; i < n; i += 1) out += ALPHABET[crypto.randomInt(ALPHABET.length)];
  return out;
}

function entryOut(row) {
  return {
    id: row.id,
    label: row.label,
    site: row.site,
    login: row.login,
    note: row.note,
    created_at: row.created_at,
    updated_at: row.updated_at,
  };
}

function validId(value) {
  const id = Number(value);
  return Number.isInteger(id) && id > 0 ? id : 0;
}

function findEntry(id) {
  return id ? get('SELECT * FROM vault WHERE id = ?', id) : null;
}

export function mountVault(app) {
  app.get('/api/vault', (req, res) => {
    const entries = all(
      'SELECT id, label, site, login, note, created_at, updated_at FROM vault ORDER BY id DESC',
    );
    res.json({ ok: true, entries });
  });

  // Registered before the :id route so "generate" is never read as an id.
  app.get('/api/vault/generate', (req, res) => {
    res.json({ password: generatePassword(req.query.len) });
  });

  app.get('/api/vault/:id/reveal', (req, res) => {
    const id = validId(req.params.id);
    const entry = findEntry(id);
    if (!entry) {
      res.status(404).json({ error: 'entry not found' });
      return;
    }
    try {
      const password = decrypt(entry.secret_enc);
      logEvent('info', `vault entry ${entry.id} revealed`);
      res.json({ password });
    } catch (err) {
      logEvent('warn', `vault entry ${entry.id} could not be decrypted`);
      res.status(500).json({ error: 'could not decrypt entry' });
    }
  });

  app.post('/api/vault', (req, res) => {
    const label = clean(req.body?.label);
    if (!label) {
      res.status(400).json({ error: 'label is required' });
      return;
    }

    const rawPassword = req.body?.password;
    if (rawPassword !== undefined && rawPassword !== null && typeof rawPassword !== 'string') {
      res.status(400).json({ error: 'password must be a string' });
      return;
    }

    const password = rawPassword ? rawPassword : generatePassword(DEFAULT_LEN);
    let secretEnc;
    try {
      secretEnc = encrypt(password);
    } catch (err) {
      logEvent('warn', 'vault encrypt failed');
      res.status(500).json({ error: 'could not encrypt password' });
      return;
    }

    const now = Date.now();
    run(
      'INSERT INTO vault (label, site, login, secret_enc, note, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
      label, clean(req.body?.site), clean(req.body?.login), secretEnc, clean(req.body?.note), now, now,
    );

    const created = get('SELECT * FROM vault WHERE id = last_insert_rowid()');
    logEvent('info', `vault entry ${created?.id ?? '?'} created`);
    res.json({ ok: true, entry: created ? entryOut(created) : null });
  });

  app.put('/api/vault/:id', (req, res) => {
    const id = validId(req.params.id);
    const existing = findEntry(id);
    if (!existing) {
      res.status(404).json({ error: 'entry not found' });
      return;
    }

    const body = req.body || {};
    const label = Object.prototype.hasOwnProperty.call(body, 'label')
      ? clean(body.label)
      : existing.label;
    if (!label) {
      res.status(400).json({ error: 'label is required' });
      return;
    }

    let secretEnc = existing.secret_enc;
    if (body.password !== undefined && body.password !== null && body.password !== '') {
      if (typeof body.password !== 'string') {
        res.status(400).json({ error: 'password must be a string' });
        return;
      }
      try {
        secretEnc = encrypt(body.password);
      } catch (err) {
        logEvent('warn', `vault entry ${id} encrypt failed`);
        res.status(500).json({ error: 'could not encrypt password' });
        return;
      }
    }

    const site = Object.prototype.hasOwnProperty.call(body, 'site') ? clean(body.site) : existing.site;
    const login = Object.prototype.hasOwnProperty.call(body, 'login') ? clean(body.login) : existing.login;
    const note = Object.prototype.hasOwnProperty.call(body, 'note') ? clean(body.note) : existing.note;

    run(
      'UPDATE vault SET label = ?, site = ?, login = ?, secret_enc = ?, note = ?, updated_at = ? WHERE id = ?',
      label, site, login, secretEnc, note, Date.now(), id,
    );

    logEvent('info', `vault entry ${id} updated`);
    const updated = findEntry(id);
    res.json({ ok: true, entry: updated ? entryOut(updated) : null });
  });

  app.delete('/api/vault/:id', (req, res) => {
    const id = validId(req.params.id);
    const entry = findEntry(id);
    if (!entry) {
      res.status(404).json({ error: 'entry not found' });
      return;
    }

    run('DELETE FROM vault WHERE id = ?', id);
    logEvent('warn', `vault entry ${id} deleted`);
    res.json({ ok: true });
  });
}

export default mountVault;
