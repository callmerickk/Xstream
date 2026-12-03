// Runs inside the chat site. Types the job, waits for the answer, reads it back.
// On a security check it stops and reports 'check'; the user solves it.
(() => {
  if (window.__xcoderWorker) return; window.__xcoderWorker = true;
  const INPUT = 'textarea, div[contenteditable="true"]';
  const SEND = 'button[type=submit], button[aria-label*="Send" i], button[data-testid*="send" i]';
  const BUSY = 'button[aria-label*="Stop" i], button[title*="Stop" i]';
  const NOISE = /^(generating response|jump to latest response|stop generating|thinking\.?\.?\.?|copy|retry|regenerate|share|double tap|ask followup\.*|max|edit|continue interface work)$/i;
  // Where an answer ends (its Copy button, suggestion chips, ads) and status lines before it.
  const STOP = /^(copy|start a build|try a template|explain something|sponsored|ask followup\.*)$/i;
  const LEAD = /^(show more|show less|worked for .*|working for .*|thought for .*|thinking for .*|sending\.*|max|buffy|powerful|high|medium|low)$/i;
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  // offsetParent is null for position:fixed boxes (mobile chat inputs), so use client rects.
  const visible = (el) => !!el && el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden';

  // A real check is a VISIBLE challenge (sites keep invisible check frames around all the time).
  function checkShown() {
    const frames = [...document.querySelectorAll('iframe[src*="challenges.cloudflare.com"], iframe[src*="hcaptcha"], iframe[src*="recaptcha"]')]
      .filter((f) => { const r = f.getBoundingClientRect(); return r.width > 120 && r.height > 50 && getComputedStyle(f).visibility !== 'hidden'; });
    if (frames.length || document.querySelector('#challenge-form')) return true;
    const title = (document.title || '').toLowerCase();
    return /just a moment|attention required/.test(title) || /verify you are human/i.test((document.body?.innerText || '').slice(0, 3000));
  }

  async function findInput() {
    for (let i = 0; i < 40; i++) {
      const all = [...document.querySelectorAll(INPUT)].filter((e) => !e.disabled && !e.readOnly);
      // Prefer a laid-out box; background tabs on phones may have no layout, so fall back to any.
      const el = all.filter(visible).pop() || (i >= 6 ? all.pop() : null);
      if (el) return el;
      if (checkShown()) return null;
      await sleep(500);
    }
    return null;
  }

  function diag() {
    return `url=${location.pathname}${location.search} title=${document.title.slice(0, 40)} textarea=${document.querySelectorAll('textarea').length} editable=${document.querySelectorAll('[contenteditable="true"]').length} inputs=${document.querySelectorAll('input').length} hidden=${document.hidden}`;
  }

  function typeInto(el, text) {
    el.focus();
    if (el.tagName === 'TEXTAREA') {
      Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(el, text);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    } else {
      document.execCommand('selectAll', false);
      document.execCommand('insertText', false, text);
    }
  }

  async function send(el) {
    await sleep(400);
    const btn = [...document.querySelectorAll(SEND)].filter((b) => visible(b) && !b.disabled).pop();
    if (btn) btn.click();
    else el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
  }

  // Page text with <pre> blocks turned back into ``` fences, so code stays code.
  function pageText() {
    const root = document.querySelector('main') || document.body;
    const clone = root.cloneNode(true);
    // Buttons, chips, menus and the message box are page controls, never part of an answer.
    clone.querySelectorAll('button, [role="button"], form, textarea, input, select, nav, aside, header, footer, [role="menu"], [role="toolbar"], [contenteditable="true"]').forEach((e) => e.remove());
    clone.querySelectorAll('pre').forEach((pre) => {
      const code = pre.querySelector('code') || pre;
      const lang = ((code.className || '').match(/language-([\w+#-]+)/) || [])[1] || '';
      pre.replaceWith(document.createTextNode(`\n\`\`\`${lang}\n${code.textContent.replace(/\n$/, '')}\n\`\`\`\n`));
    });
    clone.style.cssText = 'position:fixed;left:-99999px;top:0;width:900px;white-space:normal';
    document.body.appendChild(clone);
    const text = clone.innerText;
    clone.remove();
    return text;
  }

  // Find the user's message in the page, climb to its row in the chat thread, and read only
  // the rows after it. Galleries, chips and side panels outside the thread are never read.
  function threadAfter(key) {
    const root = document.querySelector('main') || document.body;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    let hit = null;
    for (let n = walker.nextNode(); n; n = walker.nextNode()) if (n.textContent.includes(key.slice(-40))) hit = n.parentElement;
    if (!hit) return null;
    let row = hit;
    while (row.parentElement && row.parentElement !== root && row.parentElement.children.length < 2) row = row.parentElement;
    if (row.parentElement && row.parentElement.children.length < 2) return null;
    const box = document.createElement('div');
    for (let sib = row.nextElementSibling; sib; sib = sib.nextElementSibling) box.appendChild(sib.cloneNode(true));
    return box;
  }

  function textOf(node) {
    node.querySelectorAll('button, [role="button"], form, textarea, input, select, nav, aside, [role="menu"], [role="toolbar"], [contenteditable="true"]').forEach((e) => e.remove());
    node.querySelectorAll('pre').forEach((pre) => {
      const code = pre.querySelector('code') || pre;
      const lang = ((code.className || '').match(/language-([\w+#-]+)/) || [])[1] || '';
      pre.replaceWith(document.createTextNode(`\n\`\`\`${lang}\n${code.textContent.replace(/\n$/, '')}\n\`\`\`\n`));
    });
    node.style.cssText = 'position:fixed;left:-99999px;top:0;width:900px;white-space:normal';
    document.body.appendChild(node);
    const text = node.innerText;
    node.remove();
    return text;
  }

  function clean(text) {
    let inCode = false; const out = [];
    for (const line of text.split('\n')) {
      const t = line.trim();
      if (t.startsWith('```')) inCode = !inCode;
      if (!inCode) {
        if (STOP.test(t) && out.join('').trim()) break;
        if (NOISE.test(t) || LEAD.test(t)) continue;
      }
      out.push(line);
    }
    return out.join('\n').replace(/^\s+|\s+$/g, '');
  }

  function answerAfter(key) {
    const box = threadAfter(key);
    if (box) return clean(textOf(box));
    const text = pageText();
    const at = text.lastIndexOf(key);
    return at < 0 ? '' : clean(text.slice(at + key.length));
  }

  // Some sites show "Working for 12s" instead of a Stop button while the agent runs.
  const busyText = () => /working for \d+\s*s|sending\.\.\.|generating/i.test((document.querySelector('main') || document.body).innerText.slice(-3000));

  async function waitAnswer(post0, key) {
    const post = (m) => { if (['done', 'error', 'check'].includes(m.type)) { try { post0({ type: 'debug', text: outline() }); } catch {} } post0(m); };
    const start = Date.now(); let last = '', stableSince = Date.now();
    while (Date.now() - start < 6 * 60 * 1000) {
      await sleep(700);
      if (checkShown()) return post({ type: 'check' });
      const text = answerAfter(key);
      if (text !== last) { last = text; stableSince = Date.now(); post({ type: 'progress', text }); }
      const busy = [...document.querySelectorAll(BUSY)].some(visible) || busyText();
      if (last && !busy && Date.now() - stableSince > 5000) return post({ type: 'done', text: last });
    }
    post({ type: 'error', reason: 'other', detail: 'timed out after 6 minutes', partial: last });
  }

  // Short outline of the chat area (tags, classes, roles, text starts), sent to the hub after
  // every job, so the reader can be fixed without screenshots. No input values are included.
  function outline() {
    const root = document.querySelector('main') || document.body; const lines = [];
    const walk = (el, d) => {
      if (lines.length > 400 || d > 14) return;
      const kids = [...el.children];
      const own = [...el.childNodes].filter((n) => n.nodeType === 3).map((n) => n.textContent.trim()).join(' ').slice(0, 60);
      const cls = (typeof el.className === 'string' ? el.className : '').split(/\s+/).filter(Boolean).slice(0, 3).join('.');
      if (!['SCRIPT', 'STYLE', 'SVG', 'PATH', 'TEXTAREA', 'INPUT'].includes(el.tagName)) {
        lines.push(`${'  '.repeat(Math.min(d, 10))}${el.tagName.toLowerCase()}${cls ? '.' + cls : ''}${el.getAttribute('role') ? '[' + el.getAttribute('role') + ']' : ''}${own ? ' "' + own + '"' : ''}`);
        kids.forEach((k) => walk(k, d + 1));
      }
    };
    walk(root, 0);
    return `${location.host}${location.pathname}\n` + lines.slice(-300).join('\n');
  }

  async function run(port, prompt) {
    const post = (m) => { try { port.postMessage(m); } catch {} };
    const el = await findInput();
    if (!el) return post(checkShown() ? { type: 'check' } : { type: 'error', detail: 'chat box not found: ' + diag() });
    const key = prompt.trim().split('\n').filter((l) => l.trim()).pop().trim().slice(-80);
    typeInto(el, prompt);
    await send(el);
    post({ type: 'sent', key }); // if the site reloads now, the background reconnects and asks us to just read
    await waitAnswer(post, key);
  }

  chrome.runtime.onConnect.addListener((port) => {
    if (port.name !== 'xcoder') return;
    port.onMessage.addListener((m) => {
      if (m.type === 'run') run(port, String(m.prompt || ''));
      if (m.type === 'read') waitAnswer((x) => { try { port.postMessage(x); } catch {} }, String(m.key || ''));
    });
  });
})();
