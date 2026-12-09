// Live updates (Xcoder AI 0.6): one event stream for the phone app and the web app. Any change through the app API
// (chats, accounts, roles, CLI, profile, plate, Claude handoffs) and every chat job start/finish is announced, so the
// other screen refreshes within a second.

import { EventEmitter } from 'node:events';

export const bus = new EventEmitter();
bus.setMaxListeners(200);

export function notify(type, data = {}) { bus.emit('ev', { type, ...data, at: Date.now() }); }

/** What a write to an /api/app path changed. */
export function kindOf(p) {
  const s = String(p || '');
  if (/^\/chats\//.test(s) || /^\/chats$/.test(s)) return { type: 'chats', id: s.split('/')[2] || '' };
  if (/^\/(keys|accounts|gemini|cli)/.test(s)) return { type: 'accounts' };
  if (/^\/roles/.test(s)) return { type: 'roles' };
  if (/^\/avatar/.test(s)) return { type: 'profile' };
  if (/^\/chatjobs/.test(s)) return { type: 'jobs' };
  if (/^\/claude/.test(s)) return { type: 'claude' };
  if (/^\/plate/.test(s)) return { type: 'plate' };
  if (/^\/(playbook|staged)/.test(s)) return { type: 'developer' };
  if (/^\/previews/.test(s)) return { type: 'previews' };
  return null;
}
