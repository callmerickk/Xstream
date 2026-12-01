// AES-256-GCM helpers for stored provider keys.
// HUB_SECRET is 64 hex chars (32 bytes) and lives only in ~/xcoder/.env.

import crypto from 'node:crypto';

const FORMAT = 'v1';
const IV_BYTES = 12;

function key() {
  const hex = String(process.env.HUB_SECRET || '').trim();
  if (!/^[0-9a-fA-F]{64}$/.test(hex)) {
    throw new Error('HUB_SECRET must be 64 hex chars (32 bytes); check ~/xcoder/.env');
  }
  return Buffer.from(hex, 'hex');
}

/** Encrypt a secret string. Returns "v1:<iv>:<tag>:<ciphertext>" (all hex). */
export function encrypt(plain) {
  if (plain === undefined || plain === null || plain === '') return null;
  const iv = crypto.randomBytes(IV_BYTES);
  const cipher = crypto.createCipheriv('aes-256-gcm', key(), iv);
  const ciphertext = Buffer.concat([cipher.update(String(plain), 'utf8'), cipher.final()]);
  return [FORMAT, iv.toString('hex'), cipher.getAuthTag().toString('hex'), ciphertext.toString('hex')].join(':');
}

/** Decrypt a value produced by encrypt(). */
export function decrypt(encoded) {
  if (!encoded) return null;
  const parts = String(encoded).split(':');
  if (parts.length !== 4 || parts[0] !== FORMAT) throw new Error('unsupported secret format');
  const [, ivHex, tagHex, ctHex] = parts;
  const decipher = crypto.createDecipheriv('aes-256-gcm', key(), Buffer.from(ivHex, 'hex'));
  decipher.setAuthTag(Buffer.from(tagHex, 'hex'));
  return Buffer.concat([decipher.update(Buffer.from(ctHex, 'hex')), decipher.final()]).toString('utf8');
}

/** Never expose more than the last four characters of anything secret. */
export function mask(secret) {
  const s = String(secret ?? '');
  if (!s) return '';
  return '••••' + s.slice(-4);
}
