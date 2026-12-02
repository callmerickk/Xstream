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

  ask(prompt, onText) {
    // One ask at a time; a failed ask must not block the next one.
    const run = this.queue.then(() => this._ask(prompt, onText));
    this.queue = run.catch(() => {});
    return run;
  }

  async _ask(prompt, onText) {
    await this.open();
    await this.detectCheck();
    const page = this.page;

    const before = await lastOf(page, this.site.answer);
    const beforeText = before ? (await before.innerText().catch(() => '')).trim() : '';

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
      const el = await lastOf(page, this.site.answer);
      let text = el ? (await el.innerText().catch(() => '')).trim() : '';
      if (text === beforeText || text === prompt.trim()) text = '';
      if (text !== last) {
        last = text;
        stableSince = Date.now();
        if (text) onText(text);
      } else if (last && Date.now() - stableSince >= 4000) {
        const busy = await first(page, this.site.busy, true);
        if (!busy) return last;
      }
      await sleep(700);
    }
    if (last) return last;
    throw new Error('timeout');
  }

  async close() {
    if (this.context) await this.context.close().catch(() => {});
    this.context = null;
    this.page = null;
  }
}
