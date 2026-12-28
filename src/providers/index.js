// Provider registry. Every provider allows unlimited accounts and a random alias.
// `channels` says which account channels are valid for it; freebuff has two.

import {
  makeOpenAI, freemodelModel, openrouterModel, freemodelDiscover, openrouterDiscover, listModelEntries, streamChat, classifyError,
} from './openai_compat.js';
import freebuff from './freebuff_cli.js';
import { arena, duck, v0, freebuffweb } from './remote.js';
import kaggle from './kaggle.js';
import { makeCliProvider } from '../clis.js';

function pendingCli(id, label, short) {
  return {
    id,
    kind: 'cli',
    label,
    short,
    needsSecret: false,
    wired: false, // Phase 2: addable and testable, not runnable yet
    channels: ['cli'],
    phase: 2,
    async run() {
      throw new Error('not wired yet');
    },
    classify() {
      return 'other';
    },
  };
}

export const PROVIDERS = {
  freellmapi: makeOpenAI({
    id: 'freellmapi',
    label: 'FreeLLMAPI',
    short: 'fl',
    base: () => process.env.FREELLMAPI_BASE || 'http://127.0.0.1:3001/v1',
    // FreeLLMAPI routes by itself; confirm the router model name in its README.
    model: 'auto',
    router: true,
    fallbackSecret: async () => process.env.FREELLMAPI_KEY || null,
  }),

  freemodel: makeOpenAI({
    id: 'freemodel',
    label: 'FreeModel',
    short: 'fm',
    base: () => process.env.FREEMODEL_BASE || 'https://freemodel.in/v1',
    model: freemodelModel,
    discover: freemodelDiscover,
  }),

  openrouter: makeOpenAI({
    id: 'openrouter',
    label: 'OpenRouter',
    short: 'or',
    base: () => process.env.OPENROUTER_BASE || 'https://openrouter.ai/api/v1',
    model: openrouterModel,
    discover: openrouterDiscover,
    extraHeaders: {
      'HTTP-Referer': 'https://github.com/xcoder-hub',
      'X-Title': 'xcoder hub',
    },
  }),

  gemini: makeOpenAI({
    id: 'gemini',
    label: 'Google AI Studio',
    short: 'gm',
    base: () => process.env.GEMINI_BASE || 'https://generativelanguage.googleapis.com/v1beta/openai',
    model: () => process.env.GEMINI_MODEL || 'gemini-3-flash',
    discover: async ({ secret }) => (await listModelEntries('https://generativelanguage.googleapis.com/v1beta/openai', { secret })).map((e) => ({ id: String(e.id).replace(/^models\//, ''), ctx: e.ctx })),
  }),

  nara: makeOpenAI({
    id: 'nara',
    label: 'NaraRouter',
    short: 'nr',
    base: () => process.env.NARA_BASE || 'https://router.bynara.id/v1',
    model: () => process.env.NARA_MODEL || 'deepseek-v4-flash',
    discover: async ({ secret }) => (await listModelEntries('https://router.bynara.id/v1', { secret })).map((e) => ({ id: String(e.id), ctx: e.ctx })),
  }),

  freebuff,

  arena,
  duck,
  v0,
  freebuffweb,

  // Command-line accounts (0.4): wired as soon as the CLI is installed on the server (see clis.js).
  geminicli: makeCliProvider('geminicli'),
  chatgpt: makeCliProvider('chatgpt'),
  mistral: makeCliProvider('mistral'),
  claude: makeCliProvider('claude'),

  kaggle,

  // Xcoder AI app (keys added from the app): direct APIs. Anthropic, OpenAI, Groq and DeepSeek all speak the
  // OpenAI chat format at these bases. `custom` = any OpenAI-compatible host; its secret is {base,key} and its
  // model rows are stored as "<alias>|<model>" so each host keeps its own list.
  anthropic: makeOpenAI({
    id: 'anthropic', label: 'Anthropic', short: 'an',
    base: () => 'https://api.anthropic.com/v1',
    model: () => 'claude-sonnet-4-5',
    discover: async ({ secret }) => (await listModelEntries('https://api.anthropic.com/v1', { secret })).map((e) => ({ id: String(e.id), ctx: e.ctx })),
  }),
  openai: makeOpenAI({
    id: 'openai', label: 'OpenAI', short: 'oa',
    base: () => 'https://api.openai.com/v1',
    model: () => 'gpt-5-mini',
    discover: async ({ secret }) => (await listModelEntries('https://api.openai.com/v1', { secret }))
      .filter((e) => /^(gpt|o\d|chatgpt)/i.test(String(e.id)) && !/(audio|realtime|tts|transcribe|image|search)/i.test(String(e.id)))
      .map((e) => ({ id: String(e.id), ctx: e.ctx })),
  }),
  groq: makeOpenAI({
    id: 'groq', label: 'Groq', short: 'gq',
    base: () => 'https://api.groq.com/openai/v1',
    model: () => 'llama-3.3-70b-versatile',
    discover: async ({ secret }) => (await listModelEntries('https://api.groq.com/openai/v1', { secret }))
      .filter((e) => !/(whisper|tts|guard)/i.test(String(e.id))).map((e) => ({ id: String(e.id), ctx: e.ctx })),
  }),
  deepseek: makeOpenAI({
    id: 'deepseek', label: 'DeepSeek', short: 'ds',
    base: () => 'https://api.deepseek.com/v1',
    model: () => 'deepseek-chat',
    discover: async ({ secret }) => (await listModelEntries('https://api.deepseek.com/v1', { secret })).map((e) => ({ id: String(e.id), ctx: e.ctx })),
  }),
  custom: {
    id: 'custom', kind: 'api', label: 'Custom host', short: 'cu', needsSecret: true, wired: true, channels: ['api'], phase: 1,
    async run({ prompt, system = '', messages = null, secret, signal, model, onProgress, onActivity, jobId = '' }) {
      const { base, key } = parseCustom(secret);
      if (!base) throw new Error('custom account has no host');
      return streamChat({ base, model: String(model || '').split('|').pop() || 'auto', key, prompt, system, messages, signal, onProgress, onActivity,
        // 0.9.3: the Kaggle models think out of sight before they answer: little for chats, more for tasks
        ...(/^http:\/\/127\.0\.0\.1:\d+\/llm\//.test(base) ? { effort: /^(chat-|app-|pref-)/.test(String(jobId)) ? 'low' : 'high', maxTokens: 8000, timeout: 600_000 } : {}) });
    },
    classify(err) { return classifyError(err); },
    async discover({ account, secret }) {
      const { base, key } = parseCustom(secret);
      if (!base) return [];
      return (await listModelEntries(base, { secret: key })).map((e) => ({ id: `${account.alias}|${e.id}`, ctx: e.ctx }));
    },
  },
};

export function parseCustom(secret) {
  try { const j = JSON.parse(String(secret || '')); return { base: String(j.base || ''), key: String(j.key || '') }; } catch { return { base: '', key: '' }; }
}

export const PROVIDER_IDS = Object.keys(PROVIDERS);

// 0.9.1: every provider run passes the gatekeeper (secrets masked by code; approved models get full text)
let gate = null;
import('../gate.js').then((g) => { gate = g; }).catch(() => {});
export function getProvider(id) {
  const p = PROVIDERS[String(id || '')] || null;
  return p && gate ? gate.gateProvider(p) : p;
}

export function channelsOf(provider) {
  if (!provider) return [];
  return Array.isArray(provider.channels) && provider.channels.length
    ? provider.channels
    : [provider.kind];
}

export function listProviders() {
  return PROVIDER_IDS.map((id) => {
    const p = PROVIDERS[id];
    return {
      id: p.id,
      label: p.label,
      kind: p.kind,
      short: p.short,
      channels: channelsOf(p),
      router: Boolean(p.router),
      needsSecret: Boolean(p.needsSecret),
      wired: Boolean(p.wired),
      phase: p.phase || 1,
    };
  });
}
