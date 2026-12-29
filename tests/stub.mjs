// Local OpenAI-compatible stub for tests. Streams SSE, cuts one connection on
// purpose (checkpoint test), answers by prompt marker, and returns HTTP 429
// once for the rate-limit test.
import http from 'node:http';
import fs from 'node:fs';

const LOG = process.env.STUB_LOG || '/tmp/stub-requests.jsonl';
const NOTIFY_LOG = process.env.NOTIFY_LOG || '/tmp/notify.jsonl';
fs.writeFileSync(LOG, '');
fs.writeFileSync(NOTIFY_LOG, '');
let cutDone = false;
let rateHit = false;
let pairHit = false;
let raHit = false;
const limHit = new Set();
let lenPart = 0;
let batchBroken = false;

function sse(res) {
  res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive' });
}
function sendDelta(res, text, finishReason = null) {
  res.write(`data: ${JSON.stringify({ choices: [{ delta: { content: text }, finish_reason: finishReason }] })}\n\n`);
}

const LEN_FILE = 'Here is the file:\n```js\n// file: src/long.js\nexport const a = 1;\nexport const b = 2;\nexport const c = 3;\n```\nSUMMARY:\n- long file ready';

function contentFor(prompt) {
  if (prompt.includes('--- VERIFY ERRORS ---')) {
    return 'Fixed the broken file:\n```js\n// file: out/batch.js\nexport const batchOk = 1;\n```\nSUMMARY:\n- fixed the verifier failure\nOPEN: none';
  }
  if (prompt.includes('SUBTASK RESULTS (swarm)')) {
    if (!batchBroken) {
      batchBroken = true;
      return 'Merged batch.\n```js\n// file: out/batch.js\nconst broken = ;\n```\nSUMMARY:\n- merged the batch\nOPEN: none';
    }
    return 'Merged batch.\n```js\n// file: out/batch.js\nexport const batchOk = 1;\n```\nSUMMARY:\n- merged the batch\nOPEN: none';
  }
  if (prompt.includes('EDITBAD')) {
    return 'Edit:\n```js\n// edit: src/notify.js\n<<<<<<< SEARCH\nthis line does not exist anywhere\n=======\nreplaced\n>>>>>>> REPLACE\n```\nSUMMARY:\n- tried an edit';
  }
  if (prompt.includes('EDITMARK')) {
    return 'Edit:\n```js\n// edit: src/notify.js\n<<<<<<< SEARCH\nconst recentlyRung = new Map();\n=======\nconst recentlyRung = new Map(); // edited by test\n>>>>>>> REPLACE\n```\nSUMMARY:\n- edited notify.js';
  }
  if (prompt.includes('LENMARK')) {
    if (prompt.includes('WORK TO REVIEW') || prompt.includes('Final check')) return LEN_FILE;
    return 'WRITE';
  }
  if (prompt.includes('FASTMARK')) {
    if (prompt.includes('WORK TO REVIEW')) return 'FASTFINAL\nSUMMARY:\n- fast ok\nOPEN: none';
    return 'FASTWRITE';
  }
  if (prompt.includes('BADSTAGE')) {
    return 'Staged file follows.\n```js\n// file: src/bad.js\nconst broken = ;\n```\nOPEN: the file has a syntax error on purpose\nSUMMARY:\n- staged a broken file';
  }
  if (prompt.includes('STAGEMARK')) {
    return 'Staged file follows.\n```js\n// file: src/x.js\nexport const stagedValue = 42;\n```\nSUMMARY:\n- staged src/x.js';
  }
  if (prompt.includes('--- PARTIAL WORK ALREADY DONE')) return 'PART2';
  if (prompt.includes('Return ONLY a JSON array')) {
    return JSON.stringify([{ title: 'one', instructions: 'do one' }, { title: 'two', instructions: 'do two' }]);
  }
  if (prompt.includes('--- BATCH ITEMS / SUBTASK RESULTS ---')) {
    return 'ASSEMBLED FINAL\n```js out/demo.js\nconsole.log("demo")\n```\nOPEN: confirm the demo output\nSUMMARY:\n- assembled two subtasks\n- risk: none';
  }
  if (prompt.includes('Final check')) return 'SUPERB\nSUMMARY:\n- supervised ok';
  if (prompt.includes('WORK TO REVIEW')) return 'REVIEWED';
  if (/Reply with (the single word )?OK/i.test(prompt)) return 'OK';
  return 'WRITE';
}

http.createServer((req, res) => {
  let body = '';
  req.on('data', (chunk) => { body += chunk; });
  req.on('end', () => {
    // Notification sink: ntfy rings and the optional webhook both land here.
    if (req.method === 'POST' && /^\/(?:ntfy|webhook)/.test(String(req.url || ''))) {
      fs.appendFileSync(NOTIFY_LOG, `${JSON.stringify({
        path: req.url,
        title: req.headers.title || '',
        priority: req.headers.priority || '',
        body,
        at: Date.now(),
      })}\n`);
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end('{"ok":true}');
      return;
    }

    let json = {};
    try { json = JSON.parse(body); } catch { /* ignore */ }
    const messages = Array.isArray(json?.messages) ? json.messages : [];
    const userMessages = messages.filter((m) => m.role === 'user').map((m) => String(m.content || ''));
    const user = userMessages[0] || '';
    const allText = userMessages.join('\n');
    const isContinue = userMessages.some((text) => /Continue exactly where you stopped/i.test(text));
    const system = messages.find((m) => m.role === 'system')?.content || '';
    const model = String(json?.model || '');
    fs.appendFileSync(LOG, `${JSON.stringify({ model, system: system.slice(0, 200), prompt: user.slice(0, 4000), cont: isContinue, at: Date.now() })}\n`);

    const respond = () => {
    // Retry-After: 90 -> the account+model pair must cool exactly 90 seconds.
    if (model === 'ra-model' && allText.includes('RAMARK') && !raHit) {
      raHit = true;
      res.writeHead(429, { 'content-type': 'application/json', 'retry-after': '90' });
      res.end(JSON.stringify({ error: { message: 'rate limit exceeded', type: 'rate_limit' } }));
      return;
    }

    // One short-lived upstream rate limit: the router must park the model, not
    // the account (this provider says 'upstream' in the error text).
    if (model === 'rate-model' && user.includes('RATEMARK') && !rateHit) {
      rateHit = true;
      res.writeHead(429, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ error: { message: 'upstream temporarily rate-limited, slow down', type: 'rate_limit' } }));
      return;
    }

    // A plain rate limit (no 'upstream'): only this account+model pair cools.
    if (model === 'pair-model' && allText.includes('PAIRMARK') && !pairHit) {
      pairHit = true;
      res.writeHead(429, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ error: { message: 'rate limit exceeded, slow down', type: 'rate_limit' } }));
      return;
    }

    // A cut answer with finish_reason 'length': the router must auto-continue
    // on the same account+model until the file is complete.
    if (model === 'len-model' && allText.includes('LENMARK')) {
      if (/WORK TO REVIEW|Final check/.test(allText)) {
        sse(res);
        sendDelta(res, LEN_FILE, 'stop');
        res.write('data: [DONE]\n\n');
        res.end();
        return;
      }
      lenPart += 1;
      const parts = [
        'Here is the file:\n```js\n// file: src/long.js\nexport const a = 1;\n',
        'export const b = 2;\n',
        'export const c = 3;\n```\n',
      ];
      const part = parts[Math.min(lenPart - 1, parts.length - 1)];
      sse(res);
      sendDelta(res, part, lenPart >= parts.length ? 'stop' : 'length');
      res.write('data: [DONE]\n\n');
      res.end();
      return;
    }

    const shouldCut = !cutDone
      && model === 'cut-model'
      && allText.includes('CUTMARK')
      && !allText.includes('--- PARTIAL')
      && !allText.includes('WORK TO REVIEW')
      && !allText.includes('Final check');

    if (shouldCut) {
      cutDone = true;
      sse(res);
      sendDelta(res, 'PART1 ');
      setTimeout(() => { res.destroy(); }, 60);
      return;
    }

    // The manager's lists: ch-dead is always out of quota; ch-lim and ch-lim2 hit it once, ch-lim in the middle of its answer.
    if (model === 'ch-dead' || (/^ch-lim/.test(model) && !limHit.has(model) && /LIMMARK/.test(allText))) {
      limHit.add(model);
      sse(res);
      if (model === 'ch-lim') sendDelta(res, 'HALF1 ');
      setTimeout(() => { res.write(`data: ${JSON.stringify({ error: { message: 'daily quota exceeded' } })}\n\n`); res.end(); }, 60);
      return;
    }

    const content = contentFor(allText);
    sse(res);
    const half = Math.ceil(content.length / 2);
    sendDelta(res, content.slice(0, half));
    sendDelta(res, content.slice(half), 'stop');
    res.write('data: [DONE]\n\n');
    res.end();
    };

    // SLOWMARK keeps a job in flight long enough to observe concurrency caps.
    if (/HOLDMARK/.test(allText) && !/WORK TO REVIEW/.test(allText)) setTimeout(respond, 9000);
    else if (/SLOWMARK/.test(allText)) setTimeout(respond, 700);
    else respond();
  });
}).listen(Number(process.env.STUB_PORT || 3001), '127.0.0.1', () => console.log('stub up'));
