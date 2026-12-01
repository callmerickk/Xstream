// Local OpenAI-compatible stub for tests. Streams SSE, cuts one connection on
// purpose (checkpoint test), answers by prompt marker, and returns HTTP 429
// once for the rate-limit test.
import http from 'node:http';
import fs from 'node:fs';

const LOG = process.env.STUB_LOG || '/tmp/stub-requests.jsonl';
fs.writeFileSync(LOG, '');
let cutDone = false;
let rateHit = false;

function sse(res) {
  res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive' });
}
function sendDelta(res, text) {
  res.write(`data: ${JSON.stringify({ choices: [{ delta: { content: text } }] })}\n\n`);
}

function contentFor(prompt) {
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
  if (prompt.includes('--- SUBTASK RESULTS ---')) {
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
    let json = {};
    try { json = JSON.parse(body); } catch { /* ignore */ }
    const user = json?.messages?.find((m) => m.role === 'user')?.content || '';
    const system = json?.messages?.find((m) => m.role === 'system')?.content || '';
    const model = String(json?.model || '');
    fs.appendFileSync(LOG, `${JSON.stringify({ model, system: system.slice(0, 200), prompt: user.slice(0, 4000), at: Date.now() })}\n`);

    // One short-lived rate limit: the router must park the model, not the account.
    if (model === 'rate-model' && user.includes('RATEMARK') && !rateHit) {
      rateHit = true;
      res.writeHead(429, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ error: { message: 'rate limit exceeded, slow down', type: 'rate_limit' } }));
      return;
    }

    const shouldCut = !cutDone
      && model === 'cut-model'
      && user.includes('CUTMARK')
      && !user.includes('--- PARTIAL')
      && !user.includes('WORK TO REVIEW')
      && !user.includes('Final check');

    if (shouldCut) {
      cutDone = true;
      sse(res);
      sendDelta(res, 'PART1 ');
      setTimeout(() => { res.destroy(); }, 60);
      return;
    }

    const content = contentFor(user);
    sse(res);
    const half = Math.ceil(content.length / 2);
    sendDelta(res, content.slice(0, half));
    sendDelta(res, content.slice(half));
    res.write('data: [DONE]\n\n');
    res.end();
  });
}).listen(Number(process.env.STUB_PORT || 3001), '127.0.0.1', () => console.log('stub up'));
