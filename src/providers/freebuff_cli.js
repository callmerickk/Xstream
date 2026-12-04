const CLIENT = String.raw`
import os, sys, json, time, subprocess
H = os.environ['HOME']; job = json.loads(sys.stdin.read())
os.makedirs(H + '/jobs', exist_ok=True); os.makedirs(H + '/results', exist_ok=True)
def alive():
    try:
        os.kill(int(open(H + '/driver.pid').read().strip()), 0); return True
    except Exception: return False
if not alive():
    if os.fork() == 0:
        os.setsid()
        if os.fork() == 0:
            fd = os.open('/dev/null', os.O_RDWR); os.dup2(fd, 0); os.dup2(fd, 1); os.dup2(fd, 2)
            os.execv('/usr/bin/python3', ['python3', '/home/ubuntu/xcoder/runner/freebuff_driver.py'])
        os._exit(0)
tmp = H + '/jobs/' + job['id'] + '.tmp'; open(tmp, 'w').write(json.dumps(job)); os.replace(tmp, H + '/jobs/' + job['id'] + '.json')
res = H + '/results/' + job['id'] + '.json'; t0 = time.time()
while time.time() - t0 < 870:
    if os.path.exists(res):
        data = open(res).read(); os.remove(res); print(data.replace('\n', ' ')); sys.exit(0)
    time.sleep(2)
print(json.dumps({'ok': False, 'error': 'timeout', 'detail': 'no result in 870 s'}))
`;

const RUNNER_URL = `http://127.0.0.1:${process.env.XRUN_PORT || 8790}/run`;
const RUNNER_TOKEN = process.env.XRUN_TOKEN || '';

function classify(err) {
  const text = `${err?.output ?? ''} ${err?.message ?? ''}`;
  if (/freebuff limit/i.test(text)) return 'limit';
  if (/freebuff login/i.test(text)) return 'auth';
  if (/freebuff (timeout|crash|empty)/i.test(text)) return 'other';
  if (/session (?:remaining|expired|ended)|come back|try again later|quota/i.test(text)) return 'limit';
  if (/rate.?limit|too many requests|temporarily|upstream/i.test(text)) return 'rate';
  if (/log ?in|sign ?in|unauthor|not authenticated/i.test(text)) return 'auth';
  return 'other';
}

async function run({ prompt, system = '', account, signal, jobId }) {
  const home = (process.env.FREEBUFF_HOME ||
    (account?.home || account?.alias || 'fb-main').toLowerCase().replace(/[^a-z0-9-]/g, '-').slice(0, 30));

  const full = system ? `${system}\n\n${prompt}` : String(prompt);
  const payload = {
    code: CLIENT,
    stdin: JSON.stringify({ id: String(jobId || Date.now()), prompt: full }),
    timeout_s: 900,
    home,
    no_mem_limit: true,
  };

  const signals = [signal, AbortSignal.timeout(930_000)].filter(Boolean);
  const combinedSignal = signals.length ? AbortSignal.any(signals) : undefined;

  let res;
  try {
    res = await fetch(RUNNER_URL, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${RUNNER_TOKEN}`,
      },
      body: JSON.stringify(payload),
      signal: combinedSignal,
    });
  } catch (e) {
    throw new Error('freebuff runner: ' + e.message);
  }

  let data;
  try {
    data = await res.json();
  } catch {
    throw new Error('freebuff runner: invalid JSON response');
  }

  if (data.exit !== 0 || data.timed_out) {
    const err = new Error('freebuff runner failed');
    err.output = data.stderr || data.stdout || 'unknown';
    throw err;
  }

  let parsed;
  try {
    const lastLine = data.stdout.trim().split('\n').pop();
    parsed = JSON.parse(lastLine);
  } catch {
    throw new Error('freebuff runner: invalid result JSON');
  }

  if (!parsed.ok) {
    const err = new Error(`freebuff ${parsed.error}: ${parsed.detail || ''}`);
    err.output = parsed.detail || '';
    throw err;
  }

  return { text: parsed.text, model: 'freebuff-cli' };
}

export default {
  id: 'freebuff',
  kind: 'cli',
  label: 'Freebuff',
  short: 'fb',
  needsSecret: false,
  wired: true,
  channels: ['cli', 'remote'],
  phase: 1,
  run,
  classify,
  _detect: async () => ({ ok: true }),
};
