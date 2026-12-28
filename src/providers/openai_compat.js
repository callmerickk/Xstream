import { capOf } from '../caps.js';
import { get } from '../db.js';
import { withSlot } from '../slots.js';
import { perKey, markKeyLimited } from '../keymodels.js';
// Generic OpenAI-compatible chat adapter (streaming) plus model discovery.

const TIMEOUT_MS = 180_000;

/** Map an adapter error to the router's vocabulary: check | rate | limit | auth | other. */
export function classifyError(err, extra = '') {
  const text = `${extra} ${err?.body ?? ''} ${err?.message ?? ''} ${err?.output ?? ''}`;
  const status = Number(err?.status || 0);

  if (/captcha|security check|verify (that )?you are|are you a (?:robot|human)|human verification|unusual activity/i.test(text)) {
    return 'check';
  }
  // Short-lived throttling: the account is fine, this model needs a break.
  if (status === 429 || /rate.?limit|too many requests|temporarily rate|upstream/i.test(text)) {
    return 'rate';
  }
  // OpenRouter "fewer max_tokens … can only afford N": that model on this key asked for too much; not the account.
  if (/fewer max_tokens|can only afford/i.test(text)) return 'rate';
  if (err?.keyModel) return 'rate';   // 0.6.8: credit refusal of one key for one model: that pair rests, not the key
  // Exhausted quota/credits: the account itself rests.
  if (status === 402 || /quota|credit|insufficient|exceed.*(daily|monthly)/i.test(text)) {
    return 'limit';
  }
  // 15 Dec: Groq answers HTTP 400 "Organization has been restricted" for a banned org: the key is dead, not "other".
  if (/organi[sz]ation has been restricted|account (?:has been )?(?:suspended|deactivated|banned)/i.test(text)) return 'auth';
  if (status === 401 || status === 403 || /unauthor|invalid api key|missing api key|api key (?:is )?(?:invalid|expired)/i.test(text)) {
    return 'auth';
  }
  return 'other';
}

async function getJson(url, { secret, signal, timeout = 30_000 } = {}) {
  const ac = new AbortController();
  const timer = setTimeout(() => ac.abort(new Error('timeout')), timeout);
  const onAbort = () => ac.abort(new Error('aborted'));
  if (signal) {
    if (signal.aborted) onAbort();
    else signal.addEventListener('abort', onAbort, { once: true });
  }
  try {
    const res = await fetch(url, {
      headers: {
        accept: 'application/json',
        ...(secret ? { authorization: `Bearer ${secret}` } : {}),
      },
      signal: ac.signal,
    });
    const body = await res.text();
    if (!res.ok) {
      const err = new Error(`HTTP ${res.status} on GET ${url}`);
      err.status = res.status;
      err.body = body.slice(0, 1000);
      err.headers = Object.fromEntries(res.headers.entries());
      throw err;
    }
    try {
      return JSON.parse(body);
    } catch {
      const err = new Error(`non-JSON response from ${url}`);
      err.body = body.slice(0, 500);
      throw err;
    }
  } finally {
    clearTimeout(timer);
    if (signal) signal.removeEventListener?.('abort', onAbort);
  }
}

/**
 * /models entries with their context window when the API reports one.
 * OpenRouter: context_length on the entry or top_provider.context_length.
 */
export async function listModelEntries(base, { secret, signal } = {}) {
  const json = await getJson(`${String(base).replace(/\/+$/, '')}/models`, { secret, signal });
  return (json?.data || [])
    .map((entry) => {
      const id = entry?.id;
      if (typeof id !== 'string' || !id) return null;
      const ctx = Number(
        entry?.context_length
        ?? entry?.contextLength
        ?? entry?.top_provider?.context_length
        ?? entry?.max_context_length
        ?? 0,
      );
      return { id, ctx: Number.isFinite(ctx) && ctx > 0 ? Math.round(ctx) : 0 };
    })
    .filter(Boolean);
}

export async function listModels(base, { secret, signal } = {}) {
  return (await listModelEntries(base, { secret, signal })).map((entry) => entry.id);
}

/**
 * POST /chat/completions with stream:true. Calls onProgress(fullTextSoFar) as
 * chunks arrive; returns the complete text of this attempt.
 */
export async function streamChat({
  base, model, key, prompt, system = '', messages = null, extraHeaders = {}, signal, onProgress, timeout = TIMEOUT_MS, maxTokens = 0, effort = '', onActivity = null,
}) {
  const ac = new AbortController();
  const timer = setTimeout(() => ac.abort(new Error('provider timeout')), timeout);
  const onAbort = () => ac.abort(new Error('aborted'));
  if (signal) {
    if (signal.aborted) onAbort();
    else signal.addEventListener('abort', onAbort, { once: true });
  }
  const url = `${String(base).replace(/\/+$/, '')}/chat/completions`;
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        ...(key ? { authorization: `Bearer ${key}` } : {}),
        ...extraHeaders,
      },
      body: JSON.stringify({
        model,
        messages: Array.isArray(messages) && messages.length
          ? messages
          : [
            { role: 'system', content: String(system || '') },
            { role: 'user', content: String(prompt || '') },
          ],
        max_tokens: maxTokens > 0 ? maxTokens : 4000,
        ...(effort ? { reasoning_effort: effort } : {}),
        stream: true,
      }),
      signal: ac.signal,
    });

    if (!res.ok) {
      const body = await res.text();
      const err = new Error(`HTTP ${res.status} from ${url}`);
      err.status = res.status;
      err.body = body.slice(0, 2000);
      // Limit detection reads Retry-After / x-ratelimit-reset* from here.
      err.headers = Object.fromEntries(res.headers.entries());
      throw err;
    }

    const contentType = String(res.headers.get('content-type') || '');
    if (!contentType.includes('event-stream')) {
      // This provider ignored stream:true (or a stub answered directly).
      const body = await res.text();
      let json;
      try {
        json = JSON.parse(body);
      } catch {
        const err = new Error('non-JSON completion body');
        err.status = res.status;
        err.body = body.slice(0, 500);
        throw err;
      }
      const content = json?.choices?.[0]?.message?.content ?? json?.choices?.[0]?.text;
      if (typeof content !== 'string' || !content.trim()) {
        const err = new Error('empty completion');
        err.body = body.slice(0, 500);
        throw err;
      }
      onProgress?.(content);
      return {
        text: content,
        model: json?.model || model,
        finishReason: json?.choices?.[0]?.finish_reason ?? null,
      };
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let text = '';
    let buffer = '';
    let finishReason = null; let thinking = false;

    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split('\n');
      buffer = lines.pop() || '';
      for (const raw of lines) {
        const line = raw.trim();
        if (!line.startsWith('data:')) continue;
        const payload = line.slice(5).trim();
        if (!payload || payload === '[DONE]') continue;
        let json;
        try {
          json = JSON.parse(payload);
        } catch {
          continue;
        }
        if (json?.error) {
          const err = new Error(json.error.message || 'provider stream error');
          err.body = JSON.stringify(json.error).slice(0, 500);
          throw err;
        }
        const choice = json?.choices?.[0];
        if (choice?.finish_reason) finishReason = String(choice.finish_reason);
        if (!thinking && !text && (choice?.delta?.reasoning_content || choice?.delta?.reasoning)) { thinking = true; onActivity?.({ phase: 'think', text: 'Thinking it through…', detail: String(model).split('|').pop() }); }
        const delta = choice?.delta?.content ?? choice?.message?.content ?? choice?.text;
        if (typeof delta === 'string' && delta) {
          text += delta;
          onProgress?.(text);
        }
      }
    }

    if (!text.trim()) throw Object.assign(new Error('empty completion'), { body: 'stream produced no text' });
    return { text, model, finishReason };
  } finally {
    clearTimeout(timer);
    if (signal) signal.removeEventListener?.('abort', onAbort);
  }
}

/**
 * makeOpenAI({ id, label, short, base, model, extraHeaders })
 * `base` and `model` may be values or async ({ account, secret, signal }) => value.
 * The router's chosen model (from the models table) wins over the default.
 */
const API_SLOTS = 3;
const smallOut = new Set();   // provider|model pairs that refused a bigger output budget
/**
 * 0.6.6: the output budget for one answer. A fixed 4000 cut long code answers short ("incomplete answer (length)")
 * and set off continuation loops. Now: a quarter of the model's context, between 4000 and 16000 (8000 when the
 * context is unknown), never above a free model's measured cap or what a paid model's credit affords.
 */
export function outputBudget(providerId, modelId) {
  if (smallOut.has(`${providerId}|${modelId}`)) return 4000;
  let ctx = 0;
  try { ctx = Number(get('SELECT ctx FROM models WHERE provider = ? AND model = ?', providerId, modelId)?.ctx) || 0; } catch { /* no table in tests */ }
  let out = ctx ? Math.max(4000, Math.min(16000, Math.round(ctx / 4))) : 8000;
  if (providerId === 'openrouter') out = Math.min(out, 4000);   // big max_tokens trips OpenRouter's credit check
  const cap = capOf(providerId, modelId);
  if (cap > 0) out = Math.min(out, Math.max(cap, 256));
  return out;
}

export function makeOpenAI({
  id, label, short, base, model, extraHeaders = {}, fallbackSecret = null, discover = null, phase = 1, router = false,
}) {
  return {
    id,
    kind: 'api',
    label,
    short,
    needsSecret: true,
    wired: true,
    channels: ['api'],
    phase,
    router,

    async run({ prompt, system = '', messages = null, account, secret, signal, model: chosenModel, onProgress }) {
      const baseUrl = typeof base === 'function' ? await base({ account, secret, signal }) : base;
      const key = secret || (fallbackSecret ? await fallbackSecret() : null);
      if (!key) {
        const err = new Error('no API key available for this account');
        err.status = 401;
        throw err;
      }
      const modelId = chosenModel
        || (typeof model === 'function' ? await model({ account, secret: key, signal }) : model);
      const once = (maxTokens) => streamChat({
        base: baseUrl, model: modelId, key, prompt, system, messages, extraHeaders, signal, onProgress, maxTokens,
      });
      // 0.6.6: at most API_SLOTS answers at once per key (more just trips the free per-minute limits); the rest wait.
      return withSlot(account, 1, async () => {   // 0.9.1: one run per key+model (limits are per model)
        const budget = outputBudget(id, modelId);
        try { return await once(budget); } catch (err) {
          // The model refused that many output tokens: remember it and ask again with the old safe 4000.
          const body = String(err?.body || '');
          // 0.6.8: this key has no credit for a non-free model: park only this key+model; the router moves on.
          if (id === 'openrouter' && perKey(id, modelId) && (err?.status === 402 || /insufficient credits|settings\/credits|requires more credits/i.test(body)) && !/fewer max_tokens/i.test(body)) {
            if (account) markKeyLimited(account, modelId, body);
            err.keyModel = true;
            throw err;
          }
          // OpenRouter: "requires more credits, or fewer max_tokens … can only afford N" → ask for what it affords.
          const afford = /fewer max_tokens/i.test(body) && Number((body.match(/can only afford (\d+)/i) || [])[1]);
          if (afford && afford >= 60 && afford < budget) return once(Math.min(4000, afford - 30));
          if (budget > 4000 && err?.status === 400 && /max_tokens|max_completion|maximum.{0,40}tokens|output tokens|context length/i.test(body)) {
            smallOut.add(`${id}|${modelId}`);
            return once(4000);
          }
          throw err;
        }
      }, modelId);
    },

    classify(err) {
      return classifyError(err);
    },

    discover,
  };
}

// --- FreeModel --------------------------------------------------------------
const freemodelCache = new Map();
function freemodelBase() {
  return process.env.FREEMODEL_BASE || 'https://freemodel.in/v1';
}

export async function freemodelModel({ account, secret, signal }) {
  const key = account?.id ?? 'default';
  const hit = freemodelCache.get(key);
  if (hit && Date.now() - hit.at < 6 * 60 * 60 * 1000) return hit.id;

  const ids = await listModels(freemodelBase(), { secret, signal });
  if (!ids.length) throw new Error('freemodel: /models returned no model ids');
  const free = ids.filter((id) => /:free$/i.test(id));
  const pool = free.length ? free : ids;
  const id = pool.find((x) => /haiku/i.test(x)) || pool[0];
  freemodelCache.set(key, { id, at: Date.now() });
  return id;
}

export async function freemodelDiscover({ secret, signal }) {
  return listModelEntries(freemodelBase(), { secret, signal });
}

// --- OpenRouter -------------------------------------------------------------
function openrouterBase() {
  return process.env.OPENROUTER_BASE || 'https://openrouter.ai/api/v1';
}
const openrouterCache = { at: 0, entries: [] };

export async function openrouterEntries({ signal } = {}) {
  if (openrouterCache.entries.length && Date.now() - openrouterCache.at < 6 * 60 * 60 * 1000) {
    return openrouterCache.entries;
  }
  const entries = (await listModelEntries(openrouterBase(), { signal }))
    .filter((entry) => entry.id.endsWith(':free'));
  if (!entries.length) throw new Error('openrouter: no :free models listed');
  openrouterCache.entries = entries;
  openrouterCache.at = Date.now();
  return entries;
}

export async function openrouterIds({ signal } = {}) {
  return (await openrouterEntries({ signal })).map((entry) => entry.id);
}

export async function openrouterModel({ signal } = {}) {
  const ids = await openrouterIds({ signal });
  return ids.find((id) => /qwen/i.test(id)) || ids.find((id) => /deepseek/i.test(id)) || ids[0];
}

export async function openrouterDiscover({ signal }) {
  return openrouterEntries({ signal });
}
