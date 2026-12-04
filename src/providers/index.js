// Provider registry. Every provider allows unlimited accounts and a random alias.
// `channels` says which account channels are valid for it; freebuff has two.

import {
  makeOpenAI, freemodelModel, openrouterModel, freemodelDiscover, openrouterDiscover, listModelEntries,
} from './openai_compat.js';
import freebuff from './freebuff_cli.js';
import { arena, duck, v0, freebuffweb } from './remote.js';
import kaggle from './kaggle.js';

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

  geminicli: pendingCli('geminicli', 'Gemini CLI', 'gc'),
  chatgpt: pendingCli('chatgpt', 'Codex CLI', 'cg'),
  mistral: pendingCli('mistral', 'Mistral Vibe CLI', 'ms'),
  claude: pendingCli('claude', 'Claude Code CLI', 'cl'),

  kaggle,
};

export const PROVIDER_IDS = Object.keys(PROVIDERS);

export function getProvider(id) {
  return PROVIDERS[String(id || '')] || null;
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
