// Kaggle notebook endpoint: the user pastes an OpenAI-compatible base URL and a
// key (usually tunneled from their own notebook). Both live in secret_enc as
// JSON, so neither the URL nor the key is ever shown in clear.

import { streamChat, classifyError } from './openai_compat.js';

export function parseKaggleSecret(secret) {
  const raw = String(secret || '');
  if (raw.startsWith('{')) {
    try {
      const json = JSON.parse(raw);
      return { base: String(json.base || ''), key: String(json.key || '') };
    } catch {
      // fall through
    }
  }
  return { base: '', key: raw };
}

export function encodeKaggleSecret(base, key) {
  return JSON.stringify({ base: String(base || ''), key: String(key || '') });
}

export default {
  id: 'kaggle',
  kind: 'api',
  label: 'OmniRouter',   // OmniRoute running in a Kaggle notebook (id stays 'kaggle')
  short: 'kg',
  needsSecret: true,
  wired: true,
  channels: ['api'],
  phase: 1,

  async run({ prompt, system = '', messages = null, secret, signal, model, onProgress }) {
    const { base, key } = parseKaggleSecret(secret);
    if (!base) throw new Error('kaggle account has no base URL');
    return streamChat({
      base,
      model: model || 'auto',
      key,
      prompt,
      system,
      messages,
      signal,
      onProgress,
    });
  },

  classify(err) {
    return classifyError(err);
  },
};
