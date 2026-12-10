// Per-model output caps (Xcoder AI 0.6.5): a free model with a small token cap, or a paid model limited by what the
// account's credit can afford. Kept in memory (filled from the DB by acctmodels.js); providers clamp max_tokens.
const caps = new Map();
export function setCap(provider, model, n) { if (Number(n) > 0) caps.set(`${provider}|${model}`, Math.floor(Number(n))); else caps.delete(`${provider}|${model}`); }
export function capOf(provider, model) { return caps.get(`${provider}|${model}`) || 0; }
