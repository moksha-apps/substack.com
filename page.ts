import { definePageModule, startAgent, value } from '@moksha/page';

function owner(doc: Document) {
  let rail = doc.querySelector('a[href="/explore"]')?.parentElement;
  for (let depth = 0; rail && depth < 4; depth++, rail = rail.parentElement) {
    if (rail.querySelectorAll('a').length > 12) break;
    const profiles = rail.querySelectorAll<HTMLAnchorElement>('a[href^="/@"][aria-label]');
    if (profiles.length === 1 && rail.querySelector('a[href="/chat"]') && rail.querySelector('a[href="/activity"]')) {
      const profile = profiles[0];
      if (profile.origin === 'https://substack.com' && /^\/@[\w.-]+$/.test(profile.pathname)) return profile.pathname;
    }
  }
  return null;
}

type Span = [string, number, number, string?];

function readBlock(block: Element, kind: string, prefix = '') {
  let text = prefix;
  const rich: Span[] = [];
  const visit = (node: Node) => {
    if (node.nodeType === Node.TEXT_NODE) { text += node.textContent; return; }
    if (!(node instanceof Element) || node.matches('script,style,noscript,[hidden],button,svg')) return;
    if (node.tagName === 'BR') { text += '\n'; return; }
    const start = text.length;
    for (const child of node.childNodes) visit(child);
    const end = text.length;
    if (end > start && node.matches('b,strong,code,em,i,s,del,mark,a')) {
      const span: Span = [node.tagName, start, end];
      if (node instanceof HTMLAnchorElement) {
        if (node.protocol !== 'https:' || node.href.length > 2048 || node.username || node.password) return;
        span.push(node.href);
      }
      rich.push(span);
    }
    if (node.matches('p,li,blockquote,tr,figcaption') && !text.endsWith('\n')) text += '\n';
    if (node.matches('td,th')) text += '\t';
  };
  visit(block);
  return { kind, text: text.trimEnd(), rich };
}

function articleRows(body: Element, rows: object[]) {
  const title = body.closest('article')?.querySelector('a[href*="/p/"]')?.textContent?.trim();
  if (title) rows.push({ kind: 'title', text: title });
  for (const block of body.children) {
    if (block.matches('script,style,[hidden]')) continue;
    if (block.matches('.paywall,.paywall-jump,[data-testid="paywall"]') ||
        block.querySelector('.paywall,.paywall-jump,[data-testid="paywall"]')) break;
    if (block.matches('ul,ol')) {
      let n = Number(block.getAttribute('start')) || 1;
      for (const item of block.children) rows.push(readBlock(item, 'item', block.tagName === 'OL' ? (n++) + '. ' : '• '));
      continue;
    }
    const kind = /^H[1-6]$/.test(block.tagName) ? 'heading' : block.tagName.toLowerCase();
    const row = readBlock(block, kind);
    const media = 'img,video,audio,iframe,embed,object,canvas,table,button,form';
    if (row.text.trim()) rows.push(row);
    if (block.matches(media) || block.querySelector(media) || (!row.text.trim() && !block.matches('p,br,hr'))) {
      rows.push({kind: 'embed', text: block.querySelector('img')?.alt || 'Open embedded content on Substack'});
    }
  }
}

function extract(doc: Document) {
  const path = doc.location.pathname;
  const data = { path, rows: [] as object[], overflow: false };
  if (!owner(doc)) return '';
  const body = doc.querySelector('article .available-content .body.markup');
  if (body && /^\/(home|inbox)\/post\//.test(path)) {
    articleRows(body, data.rows);
    // Access and completeness cannot be inferred from the last visible paragraph.
    data.overflow = true;
  } else if (path === '/' || path.startsWith('/search/')) {
    const seen = new Set<string>();
    for (const item of doc.querySelectorAll<HTMLElement>('[data-entity-key]')) {
      const key = item.dataset.entityKey || '';
      if (!/^[cp]-\d+$/.test(key) || seen.has(key)) continue;
      seen.add(key);
      const post = key.startsWith('p-');
      const link = item.querySelector<HTMLAnchorElement>('a[href*="/note/"]');
      const target = post ? '/home/post/' + key : link?.pathname;
      if (!target || (!post && !/^\/@[\w.-]+\/note\/c-\d+$/.test(target))) continue;
      const author = [...item.querySelectorAll('a[href^="/@"]')].find(a => a.textContent?.trim())?.textContent?.trim();
      const preview = item.querySelector<HTMLElement>('a[href*="/p/"]');
      const lines = (post && preview ? preview : item).innerText?.split('\n').map(s => s.trim())
        .filter(s => s && s !== author && !/^(Subscribe|Follow|\d+[smhdw]?|[\d,.]+[KM]?)$/.test(s)) || [];
      if (lines.length) data.rows.push({kind: post ? 'post' : 'note', author: author || '', target, text: lines.join('\n').slice(0,600)});
      if (data.rows.length >= 24) break;
    }
  }
  // Stay under one delivery patch. Never show a cut-off article as complete.
  const encoder = new TextEncoder();
  while (data.rows.length && encoder.encode(JSON.stringify(JSON.stringify(data))).length > 26000) {
    data.overflow = true;
    data.rows.splice(Math.floor(data.rows.length * .85));
  }
  return JSON.stringify(data);
}

startAgent(definePageModule({ readers: { owner: value(owner), reading: value(extract) } }));
