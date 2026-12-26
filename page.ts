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

function extract(doc: Document) {
  const path = doc.location.pathname;
  const data = { path, rows: [] as object[], overflow: false };
  if (!owner(doc)) return '';
  const body = doc.querySelector('article .available-content .body.markup');
  if (body && /^\/(home|inbox)\/post\//.test(path)) {
    const title = body.closest('article')?.querySelector('a[href*="/p/"]')?.textContent?.trim();
    if (title) data.rows.push({ kind: 'title', text: title });
    for (const block of body.children) {
      const text = block.textContent?.trim() || '';
      const image = block.querySelector('img');
      if (image || block.querySelector('video,audio,iframe') || block.matches('figure,table,pre')) {
        data.rows.push({ kind: 'embed', text: image?.alt || text.slice(0, 120) || 'Open media on Substack' });
      } else if (text) {
        const kind = /^H[1-6]$/.test(block.tagName) ? 'heading' : block.tagName.toLowerCase();
        data.rows.push({ kind, text, rich: [...block.querySelectorAll('strong,b,em,i,a,code')].slice(0,60)
          .map(e => [e.tagName, e.textContent?.slice(0,500)]) });
      }
    }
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
