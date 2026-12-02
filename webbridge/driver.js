// Drives one chat website in its own Chrome/Chromium profile (built by Xcoder workers, reviewed).
import { chromium } from 'playwright-core';

const split = (sel) => String(sel || '').split(',').map((s) => s.trim()).filter(Boolean);

async function first(page, list, visibleOnly = false) {
  for (const sel of split(list)) {
    const els = await page.$$(sel);
    for (const el of els) {
      if (!visibleOnly || (await el.isVisible().catch(() => false))) return el;
    }
  }
  return null;
}

async function lastOf(page, list) {
  for (const sel of split(list)) {
    const els = await page.$$(sel);
    if (els.length) return els[els.length - 1];
  }
  return null;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// UI lines that sit after an answer on chat sites; cut the answer there.
const NOISE = /^(generating response|jump to latest response|stop generating|thinking\.*)$/i;
const TAIL = /^(reply|ask (anything|a question)|message|type a message|send|tools|fast|2nd opinion|regenerate|copy|share|all chats are|ai can make mistakes|new chat)\b/i;

/** Generic reader: page text that appears after the last copy of the prompt. */
async function answerAfterPrompt(page, prompt) {
  // Read the page as text, but keep code blocks as ``` fences (innerText alone loses them).
  const text = await page.evaluate(() => {
    const root = (document.querySelector('main') || document.body);
    if (!root) return '';
    const clone = root.cloneNode(true);
    clone.querySelectorAll('pre').forEach((pre) => {
      const code = pre.querySelector('code') || pre;
      const cls = (code.className || '') + ' ' + (pre.className || '');
      const lang = (cls.match(/language-([\w+#-]+)/) || [])[1] || pre.getAttribute('data-language') || '';
      const marker = document.createElement('div');
      marker.textContent = '\n```' + lang + '\n' + code.textContent.replace(/\n$/, '') + '\n```\n';
      marker.style.whiteSpace = 'pre';
      pre.replaceWith(marker);
    });
    // innerText needs the clone in the document to honour layout; attach it off-screen.
    clone.style.position = 'absolute'; clone.style.left = '-99999px'; clone.style.width = '1000px';
    document.body.appendChild(clone);
    const t = clone.innerText; clone.remove(); return t;
  }).catch(() => '');
  const key = prompt.trim().split('\n').filter((l) => l.trim()).pop()?.trim().slice(-120);
  if (!key) return '';
  const i = text.lastIndexOf(key);
  if (i < 0) return '';
  const lines = text.slice(i + key.length).split('\n').map((l) => l.trimEnd());
  const out = [];
  let inCode = false;
  for (const line of lines) {
    if (line.trim().startsWith('```')) inCode = !inCode;
    if (!inCode && TAIL.test(line.trim())) break;
    if (!inCode && NOISE.test(line.trim())) continue;
    out.push(line);
  }
  return out.join('\n').trim();
}


const MODEL_RX = /\b(gpt|o\d|claude|llama|mistral|gemini|grok|qwen|deepseek|luna|sonnet|haiku|opus|mixtral|phi|kimi|glm)\b/i;

/** Click the site's model picker (a visible button whose text looks like a model name). */
async function openModelPicker(page) {
  const btns = await page.$$('button, [role="button"], [role="combobox"]');
  for (const b of btns) {
    const t = ((await b.innerText().catch(() => '')) || (await b.getAttribute('aria-label')) || '').trim();
    if (t && t.length < 60 && MODEL_RX.test(t) && (await b.isVisible().catch(() => false))) { await b.click(); await sleep(800); return true; }
  }
  return false;
}

async function visibleOptions(page) {
  const els = await page.$$('[role="option"], [role="menuitem"], [role="menuitemradio"], [role="radio"], li, label, button');
  const out = [];
  for (const el of els) {
    if (!(await el.isVisible().catch(() => false))) continue;
    const t = (await el.innerText().catch(() => '')).trim().split('\n')[0].trim();
    if (t && t.length < 60 && MODEL_RX.test(t) && !out.some((o) => o.name === t)) out.push({ name: t, el });
  }
  return out;
}

/** New images that appeared in the page since `beforeSrcs`, as data URLs (works for blob: too). */
async function newImages(page, beforeSrcs) {
  return page.evaluate(async (before) => {
    const seen = new Set(before);
    const imgs = [...document.querySelectorAll('main img, img')].filter((i) => i.naturalWidth >= 128 && i.src && !seen.has(i.src));
    const out = [];
    for (const img of imgs.slice(-6)) {
      try {
        const blob = await (await fetch(img.src)).blob();
        out.push(await new Promise((r) => { const fr = new FileReader(); fr.onload = () => r(fr.result); fr.readAsDataURL(blob); }));
      } catch { out.push(img.src); }
    }
    return out;
  }, beforeSrcs).catch(() => []);
}

export class SiteDriver {
  constructor({ site, profileDir }) {
    this.site = site;
    this.profileDir = profileDir;
    this.context = null;
    this.page = null;
    this.queue = Promise.resolve();
  }

  async open() {
    if (this.context) return;
    // On the PC we use the installed Chrome; on the server WB_CHANNEL is empty -> bundled Chromium.
    const channel = process.env.WB_CHANNEL === undefined ? 'chrome' : process.env.WB_CHANNEL || undefined;
    this.context = await chromium.launchPersistentContext(this.profileDir, {
      channel,
      headless: false,
      viewport: null,
      args: ['--disable-blink-features=AutomationControlled', '--start-maximized'],
    });
    this.context.on('close', () => { this.context = null; this.page = null; });
    const pages = this.context.pages();
    this.page = pages[0] || (await this.context.newPage());
    for (const p of pages.slice(1)) await p.close().catch(() => {});
    await this.page.goto(this.site.url, { waitUntil: 'domcontentloaded', timeout: 60000 });
  }

  /** Never solves anything: only reports that the user must do it. */
  async detectCheck() {
    if (!this.page) return;
    if (await this.page.$("iframe[src*='challenges.cloudflare']")) throw new Error('check');
    const text = await this.page.evaluate(() => document.body?.innerText || '').catch(() => '');
    if (/verify you are human|security check|captcha/i.test(text.slice(0, 4000))) throw new Error('check');
  }


  /** Models offered by the site (from its own picker on a fresh chat). */
  async listModels() {
    return this._queued(async () => {
      await this.open();
      await this.page.goto(this.site.url, { waitUntil: 'domcontentloaded', timeout: 60000 });
      await sleep(1500);
      await this.detectCheck();
      if (!(await openModelPicker(this.page))) return [];
      const names = (await visibleOptions(this.page)).map((o) => o.name);
      await this.page.keyboard.press('Escape').catch(() => {});
      return names;
    });
  }

  async _selectModel(name) {
    if (!(await openModelPicker(this.page))) return false;
    const opt = (await visibleOptions(this.page)).find((o) => o.name === name);
    if (!opt) { await this.page.keyboard.press('Escape').catch(() => {}); return false; }
    await opt.el.click();
    await sleep(800);
    // Some sites need an explicit confirm button after picking.
    const confirm = await first(this.page, "button:has-text('Start'), button:has-text('Confirm'), button:has-text('Done')", true);
    if (confirm) await confirm.click().catch(() => {});
    return true;
  }

  _queued(fn) {
    const run = this.queue.then(fn);
    this.queue = run.catch(() => {});
    return run;
  }

  ask(prompt, onText, opts = {}) {
    // One ask at a time; a failed ask must not block the next one.
    return this._queued(() => this._ask(prompt, onText, opts));
  }

  async _ask(prompt, onText, opts) {
    await this.open();
    const page = this.page;
    // Fresh chat when a model is chosen (sites lock the model once a chat starts),
    // otherwise continue the site chat that belongs to this conversation.
    if (opts.newChat || opts.model) {
      await page.goto(this.site.url, { waitUntil: 'domcontentloaded', timeout: 60000 });
      await sleep(1500);
      await this.detectCheck();
      if (opts.model && !(await this._selectModel(opts.model))) opts.onNote?.(`could not select ${opts.model}, using the site default`);
    } else if (opts.chatUrl && page.url() !== opts.chatUrl) {
      await page.goto(opts.chatUrl, { waitUntil: 'domcontentloaded', timeout: 60000 });
      await sleep(1200);
    }
    await this.detectCheck();
    const beforeImgs = await page.evaluate(() => [...document.querySelectorAll('img')].map((i) => i.src)).catch(() => []);

    const before = this.site.answer ? await lastOf(page, this.site.answer) : null;
    const beforeText = before ? (await before.innerText().catch(() => '')).trim() : '';

    if (opts.files?.length) {
      const fileInput = await page.$('input[type=file]');
      let ok = false;
      if (fileInput) {
        // A text file the box does not accept (accept= without text types) counts as refused.
        const accept = (await fileInput.getAttribute('accept').catch(() => '')) || '';
        const wantsText = opts.files.some((f) => /\.(txt|md)$/i.test(f));
        const textOk = !accept || /text|\.txt|\.md|\*/i.test(accept);
        if (!wantsText || textOk) {
          ok = await fileInput.setInputFiles(opts.files).then(() => true).catch(() => false);
          await sleep(2000);
          if (ok && wantsText) { // the site must show the file name, or it silently refused it
            const names = opts.files.map((f) => f.split('/').pop());
            const body = await page.evaluate(() => document.body.innerText).catch(() => '');
            const inputs = await page.$$eval('input[type=file]', (els) => els.reduce((n, e) => n + (e.files?.length || 0), 0)).catch(() => 0);
            ok = names.some((n) => body.includes(n) || body.includes(n.replace(/\.\w+$/, ''))) || inputs > 0;
          }
        }
      }
      if (!ok && opts.fallbackPrompt) {
        prompt = opts.fallbackPrompt;
        opts.onNote?.('This site did not accept the text file, so a shortened version of the conversation was sent instead.');
      } else if (!ok) opts.onNote?.(fileInput ? 'could not attach files on this site' : 'this site has no file upload; files were not sent');
    }
    const input = await first(page, this.site.input, true);
    if (!input) throw new Error('chat box not found (are you logged in?)');
    const editable = await input.evaluate((el) => el.isContentEditable);
    await input.click();
    if (editable) {
      await page.keyboard.press('Control+A');
      await page.keyboard.press('Delete');
      await page.keyboard.insertText(prompt);
    } else {
      await input.fill(prompt);
    }
    await sleep(300);
    const sendBtn = await first(page, this.site.send, true);
    if (sendBtn && (await sendBtn.isEnabled().catch(() => false))) await sendBtn.click();
    else await page.keyboard.press('Enter');

    const start = Date.now();
    let last = '';
    let stableSince = Date.now();
    while (Date.now() - start < 5 * 60 * 1000) {
      await this.detectCheck();
      let text = '';
      if (this.site.answer) {
        const el = await lastOf(page, this.site.answer);
        text = el ? (await el.innerText().catch(() => '')).trim() : '';
        if (text === beforeText || text === prompt.trim()) text = '';
      }
      if (!text) text = await answerAfterPrompt(page, prompt);
      // Drop leading label lines such as "Duck.ai said" or a model name like "GPT-6 Luna".
      let lines = text.split('\n');
      while (lines.length > 1 && (/\bsaid$/i.test(lines[0].trim()) || !lines[0].trim()
        || (lines[0].trim().length < 40 && !/[.!?:,]$/.test(lines[0].trim()) && MODEL_RX.test(lines[0])))) lines = lines.slice(1);
      text = lines.join('\n').trim();
      if (text !== last) {
        last = text;
        stableSince = Date.now();
        if (text) onText(text);
      } else if (last && Date.now() - stableSince >= 4000) {
        const busy = await first(page, this.site.busy, true);
        if (!busy) {
          opts.onImages?.(await newImages(page, beforeImgs));
          opts.onChatUrl?.(page.url());
          return last;
        }
      }
      await sleep(700);
    }
    if (last) return last;
    throw new Error('timeout');
  }

  /** Import a login made in a normal browser (cookie-export JSON). Cloudflare's bot-check cookies are skipped on purpose. */
  async importCookies(list) {
    await this.open();
    const skip = /^(cf_clearance|__cf_bm|_cfuvid|cf_chl.*)$/i;
    const host = new URL(this.site.url).hostname.replace(/^www\./, '');
    const cookies = (Array.isArray(list) ? list : []).filter((c) => c && c.name && !skip.test(c.name)).map((c) => ({
      name: String(c.name), value: String(c.value ?? ''),
      domain: c.domain || '.' + host, path: c.path || '/',
      expires: Number(c.expirationDate || c.expires) > 0 ? Math.floor(Number(c.expirationDate || c.expires)) : -1,
      httpOnly: !!c.httpOnly, secure: c.secure !== false,
      sameSite: ({ no_restriction: 'None', lax: 'Lax', strict: 'Strict', none: 'None' })[String(c.sameSite || '').toLowerCase()] || 'Lax',
    }));
    await this.context.addCookies(cookies);
    await this.page.goto(this.site.url, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(() => {});
    return cookies.length;
  }

  async close() {
    if (this.context) await this.context.close().catch(() => {});
    this.context = null;
    this.page = null;
  }
}
