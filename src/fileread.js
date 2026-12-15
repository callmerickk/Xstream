// 0.9.2 (15 Dec): every attached file becomes text a model can read, with a short "what was read" line for the chip.
// zip / .skill / jar / tar / tgz: safe unpack (≤ 50 MB, ≤ 2,000 files, no path escapes) → tree + text of code/text files.
// docx / pptx / xlsx / odt: their XML text. pdf: pdftotext. Images: named (vision models get them separately).
// Audio / video: length via ffprobe. Results are cached next to the upload (read.txt + meta.read).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

const MAX_UNPACKED = 50 << 20;
const MAX_FILES = 2000;
const PER_FILE = 40_000;
const TOTAL = 400_000;
const TEXT_EXT = /\.(txt|md|markdown|mdx|rst|csv|tsv|json|jsonc|ya?ml|toml|ini|cfg|conf|env\.example|xml|html?|css|scss|less|js|mjs|cjs|jsx|ts|tsx|vue|svelte|py|rb|php|java|kt|kts|gradle|swift|go|rs|c|h|cc|cpp|hpp|cs|m|mm|sh|bash|zsh|ps1|bat|sql|graphql|gql|proto|lua|dart|r|scala|clj|ex|exs|erl|hs|ml|pl|tex|srt|vtt|lrc|log|gitignore|dockerfile|makefile|properties|lock)$/i;
const SKIP_DIR = /(^|\/)(node_modules|\.git|build|dist|\.gradle|\.idea|__pycache__|\.next|out|target|vendor|Pods)(\/|$)/;
const IMG = /\.(png|jpe?g|gif|webp|bmp|heic|heif|svg|ico)$/i;
const AV = /\.(mp3|m4a|aac|wav|flac|ogg|opus|mp4|mkv|mov|webm|avi|3gp)$/i;

const run = (cmd, args, opts = {}) => execFileSync(cmd, args, { encoding: 'utf8', maxBuffer: 64 << 20, timeout: 60_000, stdio: ['ignore', 'pipe', 'ignore'], ...opts });
const isTexty = (s) => !s.includes('\u0000') && (s.match(/�/g) || []).length < s.length / 50;
const xmlText = (x) => String(x || '')
  .replace(/<\/(w:p|a:p|text:p|text:h)>/g, '\n').replace(/<(w:tab|w:br)\/?>/g, '\t').replace(/<[^>]+>/g, '')
  .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&')
  .replace(/\n{3,}/g, '\n\n').trim();
const words = (s) => (String(s).match(/\S+/g) || []).length;
const fence = (name, body) => `File: ${name}\n\`\`\`\n${body}\n\`\`\``;

function unzipEntry(file, entry) { try { return run('unzip', ['-p', file, entry]); } catch { return ''; } }

function officeText(file, name) {
  const ext = path.extname(name).toLowerCase();
  if (ext === '.docx' || ext === '.odt') {
    const t = xmlText(unzipEntry(file, ext === '.docx' ? 'word/document.xml' : 'content.xml'));
    return { text: t, summary: `${ext.slice(1)} · ${words(t).toLocaleString('en')} words read` };
  }
  let list = [];
  try { list = run('unzip', ['-Z1', file]).split('\n'); } catch { return { text: '', summary: `${ext.slice(1)} · could not open` }; }
  if (ext === '.pptx') {
    const slides = list.filter((e) => /^ppt\/slides\/slide\d+\.xml$/.test(e)).sort((a, b) => Number(a.match(/\d+/)[0]) - Number(b.match(/\d+/)[0]));
    const t = slides.map((s, i) => `--- slide ${i + 1} ---\n${xmlText(unzipEntry(file, s))}`).join('\n');
    return { text: t, summary: `pptx · ${slides.length} slides read` };
  }
  // xlsx: shared strings + every sheet as tab-separated rows
  const shared = [...unzipEntry(file, 'xl/sharedStrings.xml').matchAll(/<si>([\s\S]*?)<\/si>/g)].map((m) => xmlText(m[1]));
  const sheets = list.filter((e) => /^xl\/worksheets\/sheet\d+\.xml$/.test(e)).sort();
  const out = [];
  for (const s of sheets) {
    const rows = [...unzipEntry(file, s).matchAll(/<row[^>]*>([\s\S]*?)<\/row>/g)].slice(0, 2000).map((r) =>
      [...r[1].matchAll(/<c([^>]*)>([\s\S]*?)<\/c>/g)].map((c) => {
        const v = (c[2].match(/<v>([\s\S]*?)<\/v>/) || c[2].match(/<t[^>]*>([\s\S]*?)<\/t>/) || [])[1] || '';
        return /t="s"/.test(c[1]) ? (shared[Number(v)] ?? '') : xmlText(v);
      }).join('\t'));
    out.push(`--- ${path.basename(s, '.xml')} ---\n${rows.join('\n')}`);
  }
  return { text: out.join('\n'), summary: `xlsx · ${sheets.length} sheet${sheets.length === 1 ? '' : 's'} read` };
}

function archiveText(file, name) {
  const isZip = /\.(zip|skill|jar|apk|aar|xpi|crx|whl|nupkg|epub)$/i.test(name);
  let entries = [];
  try {
    if (isZip) {
      entries = run('unzip', ['-Z', '-l', file]).split('\n').map((l) => l.trim().split(/\s+/)).filter((p) => p.length >= 10 && /^[-dl]/.test(p[0]))
        .map((p) => ({ size: Number(p[3]) || 0, name: p.slice(9).join(' ') }));
    } else {
      entries = run('tar', ['-tvf', file]).split('\n').filter(Boolean).map((l) => { const p = l.trim().split(/\s+/); return { size: Number(p[2]) || 0, name: p.slice(5).join(' ') }; });
    }
  } catch { return { text: '', summary: 'archive · could not open' }; }
  const files = entries.filter((e) => e.name && !e.name.endsWith('/'));
  const bad = files.find((e) => e.name.startsWith('/') || e.name.split('/').includes('..'));
  if (bad) return { text: '', summary: 'archive · refused (a path leaves the folder)' };
  const total = files.reduce((n, e) => n + e.size, 0);
  if (files.length > MAX_FILES || total > MAX_UNPACKED) {
    const tree = files.slice(0, 400).map((e) => e.name).join('\n');
    return { text: `Archive ${name}: ${files.length} files, ${(total / 1048576).toFixed(1)} MB unpacked — too big to read whole. File list:\n${tree}`, summary: `archive · ${files.length} files listed (too big to read all)` };
  }
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xread-'));
  try {
    if (isZip) run('unzip', ['-qq', '-o', file, '-d', tmp]);
    else run('tar', ['-xf', file, '-C', tmp, '--no-same-owner', '--no-same-permissions']);
    let used = 0; let read = 0; let skipped = 0; const parts = [];
    const sorted = files.slice().sort((a, b) => (/readme|skill\.md|package\.json|manifest/i.test(b.name) ? 1 : 0) - (/readme|skill\.md|package\.json|manifest/i.test(a.name) ? 1 : 0));
    for (const e of sorted) {
      const p = path.join(tmp, e.name);
      if (!p.startsWith(tmp + path.sep) || SKIP_DIR.test(e.name)) { skipped += 1; continue; }
      let st; try { st = fs.lstatSync(p); } catch { skipped += 1; continue; }
      if (!st.isFile()) { skipped += 1; continue; }
      const base = path.basename(e.name);
      if (!(TEXT_EXT.test(base) || /^(readme|license|makefile|dockerfile|procfile)$/i.test(base)) || used >= TOTAL) { skipped += 1; continue; }
      const s = fs.readFileSync(p).subarray(0, PER_FILE).toString('utf8');
      if (!isTexty(s)) { skipped += 1; continue; }
      parts.push(fence(e.name, s + (st.size > PER_FILE ? '\n… (cut)' : '')));
      used += s.length; read += 1;
    }
    const tree = files.slice(0, 600).map((e) => e.name).join('\n');
    return { text: `Archive ${name} — ${files.length} files. Tree:\n${tree}\n\n${parts.join('\n\n')}`, summary: `${path.extname(name).slice(1) || 'archive'} · ${read} files read${skipped ? `, ${skipped} skipped` : ''}` };
  } catch (e) {
    return { text: '', summary: `archive · could not unpack (${String(e.message).slice(0, 60)})` };
  } finally { fs.rmSync(tmp, { recursive: true, force: true }); }
}

/** { text, summary } for one saved upload. Never throws. */
export function readFile(file, name, mime = '') {
  const size = (() => { try { return fs.statSync(file).size; } catch { return 0; } })();
  try {
    if (/\.(zip|skill|jar|apk|aar|tar|tgz|gz|tbz2|bz2|txz|xz|7z|epub|whl)$/i.test(name) && !/\.(docx|pptx|xlsx|odt)$/i.test(name)) {
      if (/\.gz$/i.test(name) && !/\.tar\.gz$/i.test(name)) {
        const s = run('gzip', ['-dc', file]).slice(0, TOTAL);
        return isTexty(s) ? { text: fence(name, s), summary: `gz · ${words(s).toLocaleString('en')} words read` } : { text: '', summary: 'gz · binary inside' };
      }
      if (/\.7z$/i.test(name)) return { text: '', summary: '7z · not supported, send a zip' };
      return archiveText(file, name);
    }
    if (/\.(docx|pptx|xlsx|odt)$/i.test(name)) { const r = officeText(file, name); return { text: r.text ? fence(name, r.text.slice(0, TOTAL)) : '', summary: r.summary }; }
    if (/\.pdf$/i.test(name)) {
      const t = run('pdftotext', ['-layout', file, '-']);
      let pages = 0; try { pages = Number((run('pdfinfo', [file]).match(/Pages:\s+(\d+)/) || [])[1]) || 0; } catch { /* no pdfinfo */ }
      const few = words(t) < 30;
      return { text: fence(name, t.slice(0, TOTAL)), summary: `pdf · ${pages ? `${pages} pages` : 'text'} read${few ? ' (looks scanned: little text)' : ''}` };
    }
    if (IMG.test(name) || /^image\//.test(mime)) return { text: `Image: ${name} (${size} bytes) — given to vision models as a picture.`, summary: 'image · shown to vision models' };
    if (AV.test(name) || /^(audio|video)\//.test(mime)) {
      let secs = 0; try { secs = Number(run('ffprobe', ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', file]).trim()) || 0; } catch { /* no ffprobe */ }
      const len = secs ? `${Math.floor(secs / 60)}:${String(Math.round(secs % 60)).padStart(2, '0')}` : '';
      return { text: `Media: ${name} (${size} bytes${len ? `, ${len} long` : ''}) — no transcript.`, summary: `${/\.(mp4|mkv|mov|webm|avi|3gp)$/i.test(name) ? 'video' : 'audio'}${len ? ` · ${len}` : ''} · named only` };
    }
    const s = fs.readFileSync(file).subarray(0, TOTAL).toString('utf8');
    if (isTexty(s)) return { text: fence(name, s + (size > TOTAL ? '\n… (cut)' : '')), summary: `${(path.extname(name).slice(1) || 'text')} · ${s.split('\n').length.toLocaleString('en')} lines read` };
    return { text: `File: ${name} (${size} bytes, ${mime || 'binary'}) — binary, not readable as text.`, summary: 'binary · named only' };
  } catch (e) {
    return { text: `File: ${name} (${size} bytes) — could not be read (${String(e.message).slice(0, 80)}).`, summary: 'could not read' };
  }
}

/** Cached read of an upload folder (meta.json + the file). */
export function readUpload(dir) {
  let meta; try { meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8')); } catch { return null; }
  const f = path.join(dir, meta.name);
  if (!fs.existsSync(f)) return null;
  const cache = path.join(dir, 'read.txt');
  if (meta.read && fs.existsSync(cache)) return { name: meta.name, text: fs.readFileSync(cache, 'utf8'), summary: meta.read };
  const r = readFile(f, meta.name, meta.mime);
  try { fs.writeFileSync(cache, r.text); fs.writeFileSync(path.join(dir, 'meta.json'), JSON.stringify({ ...meta, read: r.summary })); } catch { /* read-only */ }
  return { name: meta.name, text: r.text, summary: r.summary };
}
