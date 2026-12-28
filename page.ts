// Bind native Resume to the same element and source the person already played.
// Keep the source in the page, never expose it to the applet.
let resumable: { item: HTMLMediaElement; source: string; key: string; route: string; account: string } | undefined;
function pauseLocal(doc: Document) {
  resumable = undefined;
  const local = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'))
    .filter(item => item.remote?.state !== 'connected');
  for (const item of local) if (!item.paused) item.pause();
  return { paused: local.every(item => item.paused), observed: local.length };
}

import { definePageModule, feed, startAgent, value } from '@moksha/page';

function owner(doc: Document) {
  const navigation = ['/explore', '/chat', '/activity', '/inbox', '/inbox/podcasts'];
  const selector = navigation.map(path => 'a[href="' + path + '"]').join(',');
  const candidates = new Set<string>();
  const checked = new Set<Element>();
  for (const anchor of doc.querySelectorAll<HTMLAnchorElement>(selector)) {
    if (anchor.origin !== 'https://substack.com') continue;
    let rail = anchor.parentElement;
    for (let depth = 0; rail && depth < 4; depth++, rail = rail.parentElement) {
      if (checked.has(rail)) continue;
      checked.add(rail);
      if (rail.querySelectorAll('a').length > 12) break;
      const links = rail.querySelectorAll<HTMLAnchorElement>(selector);
      if (new Set([...links].filter(a => a.origin === 'https://substack.com').map(a => a.pathname)).size < 3) continue;
      for (const profile of rail.querySelectorAll<HTMLAnchorElement>('a[href^="/@"][aria-label]')) {
        if (profile.origin !== 'https://substack.com' || !/^\/@[\w.-]+$/.test(profile.pathname)) return null;
        candidates.add(profile.pathname);
      }
    }
  }
  return candidates.size === 1 ? [...candidates][0] : null;
}

type Span = [string, number, number, string?];

function readBlock(block: Element, kind: string, prefix = '') {
  let text = prefix;
  const rich: Span[] = [];
  const anchors: string[] = [];
  const visit = (node: Node) => {
    if (node.nodeType === Node.TEXT_NODE) { text += node.textContent; return; }
    if (!(node instanceof Element) || node.matches('script,style,noscript,[hidden],button,svg')) return;
    const id = node.id || (node instanceof HTMLAnchorElement ? node.name : '');
    if (id && id.length <= 160 && anchors.length < 16) anchors.push(id);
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
  text = text.trimEnd();
  for (const span of rich) span[2] = Math.min(span[2], text.length);
  return { kind, text, rich, ...(anchors.length ? {anchors} : {}) };
}

function artwork(container: Element) {
  for (const image of container.querySelectorAll('img')) {
    const src = image.currentSrc || image.src;
    if (!src.startsWith('https://substackcdn.com/image/fetch/') || src.includes('?') || src.length > 1800) continue;
    if ((image.width && image.width < 90) || image.closest('a[href^="/@"]')) continue;
    return { src, alt: image.alt.slice(0, 200), ratio: image.naturalWidth ? image.naturalHeight / image.naturalWidth : 0.58 };
  }
  return {};
}

function publicationPost(link?: HTMLAnchorElement | null) {
  if (!link || link.protocol !== 'https:' || link.username || link.password || link.port ||
      !/^\/p\/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*$/.test(link.pathname) || link.href.length > 2048) return '';
  return link.origin + link.pathname;
}

function articleSource(body: Element) {
  const header = body.closest('article')?.querySelector('header,.post-header');
  const urls = new Set(Array.from(header?.querySelectorAll<HTMLAnchorElement>('a[href*="/p/"]') ?? [])
    .map(publicationPost).filter(Boolean));
  return urls.size === 1 ? [...urls][0] : '';
}

// An available paragraph alone says nothing about distribution or paid access.
function publicText(doc: Document, body: HTMLElement, source: string) {
  const article = body.closest('article');
  if (!source || !article || !body.getClientRects().length ||
      article.querySelector('.paywall,.paywall-jump,[data-testid="paywall"],[data-paywall="true"],[data-is-paid="true"]')) return '';
  const audience = article.getAttribute('data-audience');
  if (audience && audience !== 'everyone') return '';
  let free = audience === 'everyone';
  for (const tag of Array.from(doc.querySelectorAll('script[type="application/ld+json"]')).slice(0,8)) {
    const json = tag.textContent;
    if (!json || json.length > 200000) continue;
    try {
      const record = JSON.parse(json);
      if (!['Article','NewsArticle','BlogPosting'].includes(record?.['@type']) || record.url !== source) continue;
      if (record.isAccessibleForFree !== true) return '';
      free = true;
    } catch { /* Ignore unrelated or incomplete structured data. */ }
  }
  if (!free) return '';
  const text = body.innerText.trim();
  return text.length <= 40000 ? text : '';
}

function articleRows(body: Element, rows: object[]) {
  const title = body.closest('article')?.querySelector('a[href*="/p/"]')?.textContent?.trim();
  if (title) rows.push({ kind: 'title', text: title });
  const article = body.closest('article');
  const head = article?.querySelector('header,.post-header');
  const deck = head?.querySelector<HTMLElement>('.subtitle,.post-subtitle');
  if (deck?.getClientRects().length && deck.innerText.trim()) rows.push({kind: 'deck',text:deck.innerText.trim().slice(0,500)});
  const source = head && postIdentity(head);
  if (source && 'author' in source) rows.push({kind: 'byline', ...source});
  const bodyStart = rows.length;
  for (const block of body.children) {
    if (block.matches('script,style,[hidden]')) continue;
    if (block.matches('.paywall,.paywall-jump,[data-testid="paywall"]') ||
        block.querySelector('.paywall,.paywall-jump,[data-testid="paywall"]')) {
      rows.push({kind:'embed', text:'Check access on Substack'});
      break;
    }
    if (block.matches('hr')) {
      rows.push({ kind: 'hr' });
      continue;
    }
    if ((block.matches('figure') || block.querySelector(':scope > figure:only-child')) && block.querySelector('img') && !block.querySelector('video,audio,iframe')) {
      const caption = block.querySelector('figcaption');
      const photo = artwork(block);
      if (rows.length === bodyStart && photo.src) rows.push({kind: 'lead', ...photo});
      else rows.push({kind: 'embed', ...photo, text: 'View original on Substack'});
      if (caption) rows.push(readBlock(caption, 'figcaption'));
      continue;
    }
    if (block.matches('ul,ol')) {
      let n = Number(block.getAttribute('start')) || 1;
      for (const item of block.children) {
        rows.push(readBlock(item, 'item', block.tagName === 'OL' ? (n++) + '. ' : '• '));
        if (item.querySelector('img,video,audio,iframe,embed,object,table'))
          rows.push({kind: 'embed', ...artwork(item), text: 'Open embedded content on Substack'});
      }
      continue;
    }
    const only = block.firstElementChild;
    const heading = /^H[1-6]$/.test(block.tagName) ||
      (block.matches('div,section') && block.childElementCount === 1 && only &&
        /^H[1-6]$/.test(only.tagName) && !only.matches('[hidden]') &&
        block.textContent?.trim() === only.textContent?.trim());
    const kind = heading ? 'heading' : block.tagName.toLowerCase();
    const row = readBlock(block, kind);
    // Heading link buttons are navigation, not a missing interactive embed.
    const media = 'img,video,audio,iframe,embed,object,canvas,table,form' + (heading ? '' : ',button');
    if (row.text.trim()) rows.push(row);
    if (block.matches(media) || block.querySelector(media) || (!row.text.trim() && !block.matches('p,br,hr'))) {
      rows.push({kind: 'embed', ...artwork(block), text: block.querySelector('img')?.alt || 'Open embedded content on Substack'});
    }
  }
}

const notePath = /^\/(?:@[\w.-]+|profile\/\d+-[\w-]+)\/note\/c-\d+$/;
const profilePath = /^\/(?:@[\w.-]+|profile\/\d+-[\w-]+)$/;

function byline(card: Element, path: string): Partial<ReturnType<typeof identity>> {
  const link = [...card.querySelectorAll<HTMLAnchorElement>('a[href]')].find(a =>
    a.origin === 'https://substack.com' && profilePath.test(a.pathname) && path.startsWith(a.pathname + '/note/') && a.textContent?.trim());
  return link ? identity(link, card) : {};
}

function inboxInfo(card: HTMLElement, path: string) {
  const labels = (card.innerText || '').split('\n').map(s=>s.trim());
  const reading = labels.find(label=>/^\d{1,3}\s+min(?:ute)?s?\s+read$/i.test(label)) ?? '';
  const paid = labels.some(label=>/^(?:paid|paid subscribers only)$/i.test(label)) ||
    !!card.querySelector('[aria-label="Paid"],[aria-label="Paid subscribers only"]');
  // Publication dates do not identify the day the reader opened a post.
  const readAt = path === '/inbox/history' ? card.dataset.readAt ?? '' : '';
  const time = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d\d:\d\d)$/.test(readAt) ? Date.parse(readAt) : NaN;
  return {reading, paid, readAt:Number.isFinite(time) && time > 0 ? time : 0};
}

function episodeSeconds(text: string) {
  const clocks = text.split('\n').map(s=>s.trim()).filter(s=>/^(?:\d{1,2}:)?\d{1,2}:[0-5]\d$/.test(s));
  if (clocks.length !== 1) return 0;
  const parts = clocks[0].split(':').map(Number);
  if (parts.length === 3 && parts[1] >= 60) return 0;
  return parts.reduce((seconds,n)=>seconds*60+n,0);
}

function timestamp(card: Element) {
  const times = card.querySelectorAll<HTMLTimeElement>('time[datetime]');
  if (times.length !== 1 || !times[0].getClientRects().length) return {};
  const stamp = Date.parse(times[0].dateTime);
  return {when: times[0].innerText.trim().slice(0, 22), stamp: Number.isFinite(stamp) ? stamp : 0};
}

function identity(link: HTMLAnchorElement, card: Element) {
  const author = link.textContent!.trim().slice(0, 150);
  const image = Array.from(card.querySelectorAll<HTMLAnchorElement>('a[href]'))
    .find(a => a.origin === link.origin && a.pathname === link.pathname && a.querySelector('img'))?.querySelector('img');
  const source = image?.currentSrc || image?.src || '';
  const avatar = /^https:\/\/substackcdn\.com\/image\/fetch\/[^?#]+$/.test(source) && source.length <= 1800 ? source : '';
  return {author, profile: link.pathname, avatar, ...timestamp(card)};
}

function postIdentity(card: Element): Partial<ReturnType<typeof identity>> {
  const links = Array.from(card.querySelectorAll<HTMLAnchorElement>('a[href]')).filter(a =>
    a.origin === 'https://substack.com' && profilePath.test(a.pathname) && !a.closest('.FeedProseMirror,.body.markup') &&
    a.textContent?.trim() && a.getClientRects().length);
  return links.length && links.every(a => a.pathname === links[0].pathname) ? identity(links[0], card) : {};
}

function pollPreview(container: Element) {
  const groups = [...container.querySelectorAll<HTMLElement>('[data-testid="poll"],[role="radiogroup"][aria-label*="poll" i]')]
    .filter(group => group.getClientRects().length && !group.closest('[hidden],[inert],[aria-hidden="true"]'));
  if (groups.length !== 1) return undefined;
  const group = groups[0];
  const choices = [...group.querySelectorAll<HTMLElement>('[role="radio"],[data-testid="poll-option"]')]
    .filter(item => item.getClientRects().length && !item.closest('[hidden],[inert],[aria-hidden="true"]'));
  if (choices.length < 2 || choices.length > 12) return undefined;
  const options = choices.map(choice => choice.innerText.trim().slice(0,180));
  if (options.some(label => !label) || new Set(options).size !== options.length) return undefined;
  return {kind:'poll', options, closed:group.matches('[data-closed="true"]')};
}

function replyBlocked(container: Element) {
  return container.matches('[data-replies-disabled="true"]') ||
    !!container.querySelector('[data-replies-disabled="true"],button[aria-label="Reply"][disabled],button[aria-label="Reply"][aria-disabled="true"]');
}

const replyContainer = '.comment,[role="treeitem"],[data-comment-id],[data-parent-comment-id],[data-parent-id]';
type NoteReply = {
  container: Element | null;
  row: {kind: 'reply'; text: string; target: string; closed: boolean; author?: string};
};

function appendNoteThreads(replies: NoteReply[], rows: object[]) {
  // Match only explicit relationships inside this permalink. Adjacent replies,
  // quotes in the text and visual offsets provide no evidence of parentage.
  const ids = new Map<string, NoteReply | null>();
  const containers = new Map<Element, NoteReply | null>();
  for (const reply of replies) {
    const id = reply.row.target.split('/note/c-')[1];
    ids.set(id, ids.has(id) ? null : reply);
    if (reply.container) containers.set(reply.container, containers.has(reply.container) ? null : reply);
  }
  const children = new Map<NoteReply, NoteReply[]>();
  const parents = new Map<NoteReply, NoteReply>();
  for (const reply of replies) {
    const host = reply.container;
    const ancestor = host?.parentElement?.closest(replyContainer);
    const nested = ancestor && containers.get(ancestor);
    if (!host || containers.get(host) !== reply) continue;
    const references = new Set([host.getAttribute('data-parent-comment-id'), host.getAttribute('data-parent-id')]
      .filter((id): id is string => id != null).map(id => id.replace(/^c-/, '')));
    if (references.size > 1) continue;
    const parent = references.size ? ids.get([...references][0]) : nested;
    if (parent && parent !== reply && (!nested || nested === parent)) parents.set(reply, parent);
  }
  // The input is capped at forty replies. Follow each chain before adding
  // any edges so a cycle cannot reorder the affected rows or hide them.
  const roots: NoteReply[] = [];
  for (const reply of replies) {
    const parent = parents.get(reply);
    let steps = 0;
    for (let cursor = parent; cursor && steps < replies.length; cursor = parents.get(cursor)) steps++;
    if (!parent || steps === replies.length) {
      roots.push(reply);
      continue;
    }
    const group = children.get(parent) ?? [];
    group.push(reply);
    children.set(parent, group);
  }
  function append(reply: NoteReply, depth: number, parent?: string) {
    rows.push({...reply.row, depth: Math.min(3, depth), parent: depth > 3 ? parent : undefined});
    for (const child of children.get(reply) ?? []) append(child, depth + 1, reply.row.author);
  }
  for (const root of roots) append(root, 0);
}

function discussion(doc: Document, path: string, rows: object[]) {
  // The underlying timeline stays mounted. Only read the permalink and its reply column.
  const header = [...doc.querySelectorAll('[class*="permalinkHeader-"]')].find(el =>
    [...el.querySelectorAll<HTMLAnchorElement>('a[href*="/note/"]')].some(a =>
      a.origin === 'https://substack.com' && notePath.test(a.pathname) && a.pathname.split("/").pop() === path.split("/").pop()));
  if (!header || !header.parentElement) return;
  const body = header.querySelector('.FeedProseMirror') ?? header.querySelector('[class*="feedCommentBody-"]');
  const image = artwork(header);
  const poll = pollPreview(header);
  if (!body && !image.src && !poll && !header.querySelector('video,iframe,audio')) return;
  rows.push({ kind: 'byline', ...byline(header, path) });
  for (const block of body?.children ?? []) {
    if (block.matches('ul,ol')) {
      let n = Number(block.getAttribute('start')) || 1;
      for (const li of block.children) rows.push(readBlock(li, 'item', block.tagName === 'OL' ? (n++) + '. ' : '• '));
    } else {
      const row = readBlock(block, 'p');
      if (row.text) rows.push(row);
    }
  }
  if (image.src || header.querySelector('video,iframe,audio')) {
    rows.push({ kind: 'embed', ...image, text: 'View media on Substack' });
  }
  if (poll) rows.push(poll);
  rows.push({ kind: 'actions' });
  const seen = new Set([path]);
  const replies: NoteReply[] = [];
  for (const reply of header.parentElement.querySelectorAll('.FeedProseMirror')) {
    if (header.contains(reply) || reply.closest('[data-entity-key]')) continue;
    let card = reply.parentElement;
    for (let depth = 0; card && depth < 9 && card !== header.parentElement; depth++, card = card.parentElement) {
      if (card.querySelectorAll('.FeedProseMirror').length !== 1) break;
      const links = [...card.querySelectorAll<HTMLAnchorElement>('a[href*="/note/"]')].filter(a =>
        !reply.contains(a) && a.origin === 'https://substack.com' && notePath.test(a.pathname));
      const link = links[0];
      if (!link || !card.querySelector('button[aria-label*="Like"]')) continue;
      if (links.some(other => other.pathname !== link.pathname)) break;
      if (!seen.has(link.pathname)) {
        const text = ((reply as HTMLElement).innerText || reply.textContent || '').trim();
        const container = card.closest(replyContainer);
        if (text) replies.push({
          container: container && header.parentElement.contains(container) ? container : null,
          row: {kind: 'reply', ...byline(card, link.pathname), text: text.length > 900 ? text.slice(0, 900) + '…' : text,
            target: link.pathname, closed: replyBlocked(card)},
        });
        seen.add(link.pathname);
      }
      break;
    }
    if (seen.size > 40) break;
  }
  appendNoteThreads(replies, rows);
  return replyBlocked(header);
}

const inboxRoutes = new Map<string, string>();

function indexInbox(body: string) {
  // Use only a post's own canonical URL and numeric ID, never an enclosing publication ID.
  let remaining = 3000;
  function visit(record: unknown, depth: number) {
    if (!record || typeof record !== 'object' || depth > 7 || --remaining < 0) return;
    if ('canonical_url' in record && typeof record.canonical_url === 'string' && 'id' in record) {
      const id = record.id;
      if ((typeof id === 'string' || Number.isSafeInteger(id)) && /^\d+$/.test(String(id))) {
        try {
          const url = new URL(record.canonical_url);
          if (url.protocol === 'https:' && !url.username && !url.password && /^\/p\/[^/]+$/.test(url.pathname)) {
            const key = url.origin + url.pathname;
            const path = '/home/post/p-' + id;
            if (inboxRoutes.size < 256)
              inboxRoutes.set(key, (inboxRoutes.get(key) ?? path) === path ? path : '');
          }
        } catch { /* Ignore an unusable link. */ }
      }
    }
    for (const child of Object.values(record)) {
      if (remaining < 0) break;
      visit(child, depth + 1);
    }
  }
  try { visit(JSON.parse(body), 0); } catch { return; }
}

const viewer = '[class*="modalViewer-"]';
const threadSelector = viewer + ' .comments-page';
const commentsButton = viewer + ' button[aria-label="Comment"]';

function readComments(doc: Document) {
  const thread = doc.querySelector(threadSelector);
  if (!thread) return undefined;
  const rows: object[] = [];
  let remaining = 18000;
  for (const item of thread.querySelectorAll('.comment')) {
    const content = item.querySelector(':scope > .comment-content');
    const body = content?.querySelector<HTMLElement>('.comment-body');
    const anchor = item.querySelector(':scope > .comment-anchor[id^="comment-"]');
    if (!content || !body || !anchor || !/^comment-\d+$/.test(anchor.id)) continue;
    const author = content.querySelector('.comment-author-name')?.textContent?.trim().slice(0, 100);
    const text = (body.innerText || body.textContent || '').trim();
    if (!text) continue;
    let depth = 0;
    for (let parent = item.parentElement?.closest('.comment'); parent && depth < 3; parent = parent.parentElement?.closest('.comment')) depth++;
    const excerpt = text.length > 1200 ? text.slice(0, 1200) + '…' : text;
    const parent = item.parentElement?.closest('.comment')?.querySelector(':scope > .comment-content .comment-author-name');
    rows.push({ id: anchor.id, author, text: excerpt, depth, closed:replyBlocked(content), ...timestamp(content),
      parent: depth === 3 ? parent?.textContent?.trim().slice(0,100) : undefined });
    remaining -= excerpt.length;
    if (rows.length >= 40 || remaining <= 0) break;
  }
  return rows;
}

function directoryResults(doc: Document, filter: string, rows: object[], limit: number) {
  const seen = new Set<string>();
  const selector = '.reader2-page-body [class*="searchResultRow-"] > a[href]';
  for (const link of doc.querySelectorAll<HTMLAnchorElement>(selector)) {
    if (link.protocol !== 'https:' || link.username || link.password || link.href.length > 2048) continue;
    const profile = filter === 'profile';
    if (profile && (link.origin !== 'https://substack.com' || !/^\/@[\w.-]+$/.test(link.pathname))) continue;
    if (filter === 'podcast' && !/^\/(?:s\/[^/]+\/)?podcast\/?$/.test(link.pathname)) continue;
    if (filter === 'publication' && link.pathname !== '/') continue;
    const target = link.origin + link.pathname;
    if (seen.has(target)) continue;
    const lines = link.innerText.split('\n').map(s => s.trim()).filter(Boolean);
    const title = lines.shift()?.slice(0, 140);
    if (!title) continue;
    seen.add(target);
    rows.push({kind: 'directory', title, target, text: lines.join('\n').slice(0, 450),
      category: profile ? 'profile' : filter, external: link.origin !== 'https://substack.com'});
    if (rows.length >= limit) break;
  }
}

// Settings uses plain labels as well as linked headings. Never export field values.
function settingsSections(doc: Document) {
  const labels = /^(?:subscriptions|notifications|marketing|content preferences|muted accounts|blocked accounts|interests|content types|privacy|cookies|security|connected apps|account|profile|appearance|email settings|video autoplay|autoplay videos|explicit content|theme|push notifications|email notifications)$/i;
  const found = new Map<string, HTMLElement>();
  const walker = doc.createTreeWalker(doc.querySelector('main,[role="main"]') || doc.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const title = node.textContent?.trim() ?? '';
    const item = node.parentElement;
    if (!labels.test(title) || !item || item.closest('nav,footer,header,script,style,textarea,select,button,[contenteditable],[hidden],[inert],[aria-hidden=true],[role=dialog]')) continue;
    if (!item.getClientRects().length || getComputedStyle(item).visibility !== 'visible') continue;
    if (!found.has(title)) found.set(title, item);
  }
  return found;
}

type AccountEvent = {
  kind: 'accountLink'; title: string; target: string; category: string; unread: boolean;
  mention: boolean; others?: string[];
};

// Group only within the current window. Loading more must preserve the page boundary.
function groupActivity(events: AccountEvent[]) {
  const likes = new Map<string, AccountEvent>();
  const rows: AccountEvent[] = [];
  for (const event of events) {
    if (event.category === 'Likes') {
      const key = String(event.unread) + event.target;
      const first = likes.get(key);
      if (first) {
        (first.others ??= []).push(event.title);
        continue;
      }
      likes.set(key,event);
    }
    rows.push(event);
  }
  return rows.sort((a,b) => Number(b.unread) - Number(a.unread));
}

function extract(doc: Document, profile: string, visible: number) {
  const limit = visible + 1;
  const pathname = doc.location.pathname;
  const filter = new URLSearchParams(doc.location.search).get('searching');
  const directory = pathname.startsWith('/search/') && filter && ['profile','publication','podcast'].includes(filter);
  if (pathname.startsWith('/search/') && filter && !directory && filter !== 'all_posts')
    return JSON.stringify({ path: pathname + doc.location.search, unsupported: true });
  const posts = pathname.startsWith('/search/') && filter === 'all_posts';
  const path = posts || directory ? pathname + '?searching=' + filter : pathname;
  const activityBadge = !!doc.querySelector('a[href="/activity"][data-unread="true"],a[href="/activity"] [aria-label="Unread"]');
  const data = { path, activityBadge, source: '', offlineText: '', rows: [] as object[], more: false, overflow: false, truncated: false, empty: '', media: '', closed: false, profile };
  const person = path.match(/^\/@[\w.-]+(?:\/(posts|likes|replies|reads))?$/);
  const main = doc.querySelector('main,[role="main"]');
  if (path === '/activity' || path === '/chat' || path === '/settings') {
    // Account-bound read only. Never infer a recipient or submit a setting from these rows.
    if (path === '/settings') {
      for (const title of settingsSections(doc).keys()) data.rows.push({kind: 'accountLink', title, target: ''});
    } else if (main) {
      const seen = new Set<string>();
      const activity = path === '/activity';
      const events: AccountEvent[] = [];
      for (const node of main.querySelectorAll<HTMLAnchorElement>('a[href]')) {
        if (events.length >= limit) break;
        if (!node.getClientRects().length || node.closest('nav,footer,[hidden],[inert],[aria-hidden=true],[role=dialog]')) continue;
        if (node.origin !== 'https://substack.com' || node.username || node.password || node.search || node.hash) continue;
        const target = node.pathname;
        const follower = activity && /^\/@[\w.-]+$/.test(target) && /\b(?:followed you|started following you)\b/i.test(node.innerText);
        if (activity && !follower && !/^\/(?:home|inbox)\/post\/(?:p-)?[0-9]+$/.test(target) && !notePath.test(target)) continue;
        if (path === '/chat' && !/^\/chat\/(?:thread\/)?[0-9]{1,24}$/.test(target)) continue;
        const lines = node.innerText.split('\n').map(x => x.trim()).filter(Boolean);
        const title = lines.slice(0, activity ? 2 : 1).join(' · ').slice(0, 150);
        if (!title) continue;
        if (target.length > 240) continue;
        const key = activity ? target + '\n' + node.innerText : target;
        if (seen.has(key)) continue;
        seen.add(key);
        const unread = node.matches('[data-unread="true"]') || !!node.querySelector('[aria-label="Unread"]');
        const category = activity ? (follower ? 'Followers' : /\brestacked\b/i.test(title) ? 'Restacks' : /\b(?:replied|mentioned)\b/i.test(title) ? 'Replies'
          : /\bliked\b/i.test(title) ? 'Likes' : /\bfollowed\b/i.test(title) ? 'Followers' : '')
          : node.dataset.chatType === 'direct' ? 'Direct' : node.dataset.chatType === 'subscriber' ? 'Subscriber' : '';
        events.push({kind: 'accountLink', title, target, category, unread,
          mention: category === 'Replies' && /\bmentioned\b/i.test(title), ...timestamp(node)});
      }
      if (events.length > visible) {
        events.length = visible;
        data.more = visible < 120;
      }
      if (activity && events.some(event => event.unread)) data.activityBadge = true;
      data.rows = activity ? groupActivity(events) : events;
      if (!data.rows.length && activity && /you don[’']t have any activity yet/i.test((main as HTMLElement).innerText))
        data.empty = 'No activity yet';
    }
    if (data.rows.length > visible) {
      data.rows.length = visible;
      data.more = visible < 120;
    }
    data.overflow = true;
    return JSON.stringify(data);
  }
  if (person?.[1] === 'reads') {
    const tabs = [...doc.querySelectorAll<HTMLElement>('[role="tab"][aria-selected="true"]')]
      .filter(tab => tab.innerText.trim() === 'Subscriptions');
    const panel = tabs.length === 1 && tabs[0].closest('[class*="body-"]');
    if (!panel) return JSON.stringify({path, pendingTab: true});
    const seen = new Set<string>();
    for (const link of panel.querySelectorAll<HTMLAnchorElement>('a[href]')) {
      if (link.protocol !== 'https:' || link.username || link.password || link.pathname !== '/' ||
          link.origin === doc.location.origin || seen.has(link.origin) || !link.parentElement?.querySelector(':scope > button')) continue;
      const lines = link.innerText.split('\n').map(s => s.trim()).filter(Boolean);
      const title = lines.shift()?.slice(0, 140);
      if (!title) continue;
      seen.add(link.origin);
      data.rows.push({kind: 'directory', category: 'publication', title, target: link.origin + '/',
        text: lines.join('\n').slice(0, 450), external: true});
      if (data.rows.length >= limit) break;
    }
  } else if (person) {
    const selected = main?.querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim().toLowerCase();
    if (!main || selected !== (person[1] || 'activity')) return JSON.stringify({path, pendingTab: true});
    if (selected === 'posts') {
      const seen = new Set<string>();
      for (const card of main.querySelectorAll<HTMLAnchorElement>('a.reader2-inbox-post[href]')) {
        const id = card.pathname.match(/^\/@[\w.-]+\/(p-\d+)$/)?.[1];
        const text = card.innerText.trim();
        if (!id || seen.has(id) || card.origin !== 'https://substack.com' || !text) continue;
        seen.add(id);
        data.rows.push({kind: 'post', text: text.slice(0, 500), ...artwork(card), target: '/home/post/' + id});
        if (data.rows.length >= limit) break;
      }
    }
  }
  // Only after the selected tab has been recognized. The app rechecks account
  // proof before opening any local draft, including on a profile with no posts.
  if (person && '/' + path.split('/')[1] === profile) Object.assign(data, {ownProfile: true});
  const body = doc.querySelector('article .available-content .body.markup');
  const media = doc.querySelectorAll('article video,article audio');
  if (media.length === 1 && /^\/(home|inbox)\/post\//.test(path)) {
    data.media = media[0].tagName === 'VIDEO' ? 'Video' : 'Audio';
    data.rows.push({kind: 'player', text: data.media});
  }
  if (person?.[1] === 'posts' || person?.[1] === 'reads') {
    data.overflow = true;
  } else if (notePath.test(path)) {
    data.closed = discussion(doc, path, data.rows) ?? true;
    data.overflow = true;
  } else if (body && /^\/(home|inbox)\/post\//.test(path)) {
    articleRows(body, data.rows);
    data.source = articleSource(body);
    data.offlineText = publicText(doc,body as HTMLElement,data.source);
    const thread = doc.querySelector(threadSelector);
    data.closed = !!thread && (thread.matches('[data-comments-disabled="true"]') ||
      !!thread.querySelector('[data-comments-disabled="true"]'));
    // Access and completeness cannot be inferred from the last visible paragraph.
    data.overflow = true;
  } else if (directory && filter) {
    directoryResults(doc, filter, data.rows, limit);
  } else if (posts || path.startsWith('/inbox')) {
    const seen = new Set<string>();
    if (path.startsWith('/inbox/podcasts')) {
      const links = (main ?? doc).querySelectorAll<HTMLAnchorElement>('a[href*="/inbox/podcasts/"]');
      for (const link of links) {
        const target = link.pathname;
        if (link.origin !== 'https://substack.com' || link.username || link.password ||
            !/^\/inbox\/podcasts\/(show|see-all)\/[a-zA-Z0-9_-]{1,128}$/.test(target) ||
            target === path || seen.has(target) || !link.getClientRects().length ||
            link.closest('[hidden],[inert],[aria-hidden="true"]')) continue;
        const title = (link.innerText.trim() || link.getAttribute('aria-label') ||
          link.querySelector('img')?.alt || '').trim().slice(0, 160);
        if (!title) continue;
        seen.add(target);
        data.rows.push({kind: 'directory', title, category: target.includes('/show/') ? 'show' : 'collection',
          target, external: false});
        if (data.rows.length >= limit) break;
      }
    }
    const column = doc.querySelector('.reader2-page-body') ?? main ?? doc;
    for (const link of column.querySelectorAll<HTMLAnchorElement>('a[href*="/post/"]')) {
      if (link.closest('aside,nav,[hidden],[aria-hidden=true]')) continue;
      const id = link.pathname.match(/^\/(?:home|inbox)\/post\/(?:p-)?(\d+)$/)?.[1];
      if (!id || link.origin !== 'https://substack.com' || seen.has(id)) continue;
      let card: HTMLElement = link;
      for (let depth = 0; card.parentElement && depth < 4 && (card.innerText || '').trim().length < 12; depth++) {
        if ([...card.parentElement.querySelectorAll<HTMLAnchorElement>('a[href*="/post/"]')]
          .some(other => other.pathname !== link.pathname)) break;
        card = card.parentElement;
      }
      const text = (card.innerText || card.textContent || '').trim();
      if (text.length < 4) continue;
      seen.add(id);
      const audio = path.startsWith('/inbox/podcasts') || path === '/inbox/media';
      data.rows.push({kind: audio ? 'episode' : 'post', text: text.slice(0, 500), seconds:audio ? episodeSeconds(text) : 0,
        ...inboxInfo(card,path), ...postIdentity(card), ...timestamp(card), ...artwork(card), target: '/home/post/p-' + id});
      if (data.rows.length >= limit) break;
    }
    if (path.startsWith('/inbox') && !path.startsWith('/inbox/podcasts')) {
      for (const card of doc.querySelectorAll<HTMLAnchorElement>('a.reader2-inbox-post[href]')) {
        if (data.rows.length >= limit) break;
        if (card.protocol !== 'https:' || card.username || card.password || !/^\/p\/[^/]+$/.test(card.pathname)) continue;
        const url = card.origin + card.pathname;
        const target = inboxRoutes.get(url);
        const key = target?.split('p-').pop() || url;
        const text = (card.innerText || card.textContent || '').trim();
        if (!text || seen.has(key) || url.length > 2048) continue;
        seen.add(key);
        data.rows.push({kind: target ? path === '/inbox/media' ? 'episode' : 'post' : 'publication',
          text: text.slice(0, 500), seconds:path === '/inbox/media' ? episodeSeconds(text) : 0,
          ...inboxInfo(card,path), ...postIdentity(card), ...timestamp(card), ...artwork(card), source: publicationPost(card), target: target || url});
      }
    }
    if (!data.rows.length) {
      const messages: Record<string,string> = {
        '/inbox/paid': 'You’re all caught up.',
        '/inbox/saved': 'You’re all caught up.',
        '/inbox/podcasts/latest': 'New episodes from shows you subscribe to show up here.',
        '/inbox/podcasts/saved': 'Nothing saved yet',
      };
      const empty = messages[path];
      if (empty && doc.querySelector<HTMLElement>('main,[role="main"]')?.innerText?.includes(empty)) data.empty = empty;
    }
  } else if (person || path === '/' || path === '/explore' || path.startsWith('/search/')) {
    const seen = new Set<string>();
    if (path === '/explore' && main) {
      for (const link of main.querySelectorAll<HTMLAnchorElement>('a[href^="/discover/"],a[href^="/leaderboard/"],a[href^="/explore/"]')) {
        const title = link.innerText.trim().slice(0,100);
        if (!title || link.origin !== doc.location.origin || seen.has(link.pathname) || !link.getClientRects().length) continue;
        seen.add(link.pathname);
        data.rows.push({kind:'directory', category:'topic', title, target:link.origin + link.pathname});
        if (data.rows.length >= limit) break;
      }
    }
    for (const item of (person && main ? main : doc).querySelectorAll<HTMLElement>('[data-entity-key]')) {
      const key = item.dataset.entityKey || '';
      if (!/^[cp]-\d+$/.test(key) || seen.has(key)) continue;
      seen.add(key);
      const post = key.startsWith('p-');
      const link = [...item.querySelectorAll<HTMLAnchorElement>('a[href*="/note/"]')].find(a =>
        a.origin === 'https://substack.com' && notePath.test(a.pathname) && a.pathname.endsWith('/' + key));
      const target = post ? '/home/post/' + key : link?.pathname;
      if (!target) continue;
      const attribution = post ? postIdentity(item) : byline(item, target);
      const author = attribution.author;
      const preview = item.querySelector<HTMLAnchorElement>('a[href*="/p/"]');
      const card = post ? (preview?.textContent?.trim() ? preview : item) : item.querySelector<HTMLElement>('.FeedProseMirror') || item;
      const lines = (card.innerText || card.textContent || '').split('\n').map(s => s.trim())
        .filter(s => s && s !== author && !/^(Subscribe|Follow|\d+[smhdw]?|[\d,.]+[KM]?)$/.test(s)) || [];
      const image = artwork(preview || item);
      const poll = post ? undefined : pollPreview(item);
      if (!lines.length && poll) lines.push("Poll");
      if (!lines.length && image.src) lines.push(image.alt || 'View image');
      const attached = !post && preview && preview.protocol === 'https:' && !preview.username && !preview.password &&
        /^\/p\/[^/]+$/.test(preview.pathname) && preview.href.length <= 2048
        ? {article: preview.origin + preview.pathname, articleTitle: preview.innerText.trim().slice(0,160)} : {};
      if (lines.length) data.rows.push({...attached, ...image, poll: !!poll, source: post ? publicationPost(preview) : '', kind: post ? 'post' : 'note', ...attribution, target, text: lines.join('\n').slice(0,600)});
      if (data.rows.length >= limit) break;
    }
  }
  // Offer continuation only when the signed-in document contains another row.
  if (!notePath.test(path) && !/^\/(home|inbox)\/post\//.test(path) && data.rows.length > visible) {
    data.rows.length = visible;
    data.more = visible < 120;
    data.overflow = true;
  }
  // Reserve room for record metadata and escaping under the page SDK's 200 KB limit.
  const encoder = new TextEncoder();
  if (body && /^\/(home|inbox)\/post\//.test(path)) {
    // A file offer must never displace article content or discussion.
    const comments = readComments(doc);
    if (data.offlineText && encoder.encode(JSON.stringify(JSON.stringify({...data,comments}))).length >= 170000)
      data.offlineText = '';
    if (comments) {
      // Give comments a separate budget so opening discussion never removes article blocks.
      const enriched = JSON.stringify({...data, comments});
      if (encoder.encode(JSON.stringify(enriched)).length < 170000) return enriched;
    }
  }
  let encoded = JSON.stringify(data);
  while (data.rows.length && encoded.length > 56000 && encoder.encode(JSON.stringify(encoded)).length > 170000) {
    data.overflow = true;
    data.more = false;
    data.truncated = true;
    data.rows.splice(Math.floor(data.rows.length * .9));
    encoded = JSON.stringify(data);
  }
  return encoded;
}

// Split the serialized document, not its paragraphs. One paragraph can itself exceed a patch.
function sections(raw: string) {
  // Serialized JSON costs at most three UTF-8 bytes per UTF-16 unit, including
  // quoting the already escaped field. Skip the split scan for short windows.
  if (raw.length <= 7300) return [raw];
  const parts: string[] = [];
  let start = 0, bytes = 0;
  for (let i = 0; i < raw.length; i++) {
    const unit = raw.codePointAt(i)!;
    // Count a surrogate pair as one code point before deciding where to split.
    const cost = unit === 34 || unit === 92 ? 2 : unit < 128 ? 1 : unit < 2048 ? 2 : unit <= 65535 ? 3 : 4;
    if (bytes + cost > 21998) {
      parts.push(raw.slice(start, i));
      start = i;
      bytes = 0;
    }
    bytes += cost;
    if (unit > 65535) i++;
  }
  parts.push(raw.slice(start));
  return parts;
}

const editorSelector = '[role="dialog"] .ProseMirror[contenteditable="true"]';
const createSelector = 'button[aria-label="Create"]';
let pendingDraft: { target: string; submissionId: string; attemptId: string; text: string; author: string } | undefined;
let draftRevision = 1;

function matchesDraft(doc: Document, expected: string) {
  const editors = doc.querySelectorAll<HTMLElement>(editorSelector);
  if (editors.length !== 1) return false;
  const editor = editors[0];
  // A visual gap between two paragraphs is not a second newline in the draft.
  const inline = (node: Node): string => {
    if (node.nodeType === Node.TEXT_NODE) return node.textContent ?? '';
    if (node instanceof HTMLBRElement) return node.matches('.ProseMirror-trailingBreak') || node.parentNode?.childNodes.length === 1 ? '' : '\n';
    return [...node.childNodes].map(inline).join('');
  };
  const blocks = [...editor.childNodes].map(inline).join('\n');
  const normalize = (s: string) => s.replace(/\r\n?/g, '\n').replace(/\u00a0/g, ' ').trim();
  return normalize(blocks) === normalize(expected);
}

function draftEvidence(doc: Document) {
  const request = pendingDraft;
  if (!request || request.author !== owner(doc) || !matchesDraft(doc, request.text))
    return {revision: String(draftRevision)};
  pendingDraft = undefined;
  return { revision: String(++draftRevision), target: request.target, submissionId: request.submissionId,
    attemptId: request.attemptId, accepted: true };
}

let commentRequest: {target: string; submissionId: string; attemptId: string} | undefined;
let commentRevision = 1;
startAgent(definePageModule({
  commands: {
    openComments({document: doc}, args) {
      if (args.target !== doc.location.pathname || !doc.querySelector(viewer + ' article') ||
          doc.querySelector(threadSelector) || doc.querySelectorAll(commentsButton).length !== 1) {
        throw new Error('Discussion unavailable');
      }
      commentRequest = {target: args.target, submissionId: args.submissionId, attemptId: args.attemptId};
      return {
        steps: [{op: 'click', target: {css: commentsButton}}],
        guard: (el: Element | null) => doc.location.pathname === args.target &&
          !doc.querySelector(threadSelector) && !!el && el.matches(commentsButton) && doc.querySelectorAll(commentsButton).length === 1,
        until: () => !!doc.querySelector(threadSelector),
      };
    },
    prepareNote({ document: doc }, args) {
      const author = owner(doc);
      if (!author || doc.location.pathname !== '/' || args.target !== 'note-editor' ||
          typeof args.text !== 'string' || !args.text.trim() || args.text.length > 3000 ||
          doc.querySelector('[role="dialog"]') || doc.querySelectorAll(createSelector).length !== 1) {
        throw new Error('Note composer unavailable');
      }
      const request = pendingDraft = {author, text: args.text, target: args.target,
        submissionId: args.submissionId, attemptId: args.attemptId};
      window.setTimeout(() => { if (pendingDraft === request) pendingDraft = undefined; }, 15000);
      return {
        steps: [
          {op: 'click', target: {css: createSelector}},
          {op: 'click', target: {role: 'menuitem', name: 'Note'}, timeoutMs: 2500},
          {op: 'type', target: {css: editorSelector}, text: args.text, timeoutMs: 3000},
        ],
        guard(element: Element | null, completed: number) {
          if (!element || doc.location.pathname !== '/' || owner(doc) !== author || pendingDraft !== request) return false;
          if (completed === 0) return element.matches(createSelector);
          if (completed === 1) return element.matches('button[role="menuitem"]') && element.textContent?.trim() === 'Note';
          return completed === 2 && element.matches(editorSelector) && doc.querySelectorAll(editorSelector).length === 1 &&
            !(element.textContent || '').trim() && !element.querySelector('img,video,audio') &&
            !!element.closest('[role="dialog"]')?.querySelector('button');
        },
        until: () => matchesDraft(doc, args.text),
      };
    },
  },
  start(page) {
    const doc = page.document;
    const silenceHidden = () => { if (doc.hidden) pauseLocal(doc); };
    doc.addEventListener('visibilitychange', silenceHidden);
    doc.addEventListener('play', silenceHidden, true);
    doc.addEventListener('playing', event => {
      const item = event.target;
      if (!(item instanceof HTMLMediaElement) || !item.closest('article') || doc.hidden ||
          !item.currentSrc || item.remote?.state === 'connected') return;
      const account = owner(doc);
      if (!account) { resumable = undefined; return; }
      // A buffer refill or seek can fire playing again for the same episode.
      if (resumable?.item === item && resumable.source === item.currentSrc && resumable.account === account &&
          resumable.route === doc.location.pathname) return;
      resumable = {item, source: item.currentSrc, key: crypto.randomUUID(), route: doc.location.pathname, account};
    }, true);
    doc.addEventListener('emptied', event => {
      if (resumable?.item === event.target) resumable = undefined;
    }, true);
    page.net.holdMedia(true);
    if (page.net.supported && location.pathname.startsWith('/inbox')) {
      const route = location.pathname;
      page.net.tap(['/api/v1/inbox/', '/api/vn/inbox/'], response => {
        if (location.pathname !== route || response.status !== 200 || response.method !== 'GET') return;
        if (new URL(response.url).origin === 'https://substack.com') indexInbox(response.body);
      });
    }
  },
  controls: {
    // Check the mounted document without navigating, clicking or returning any content.
    checkSite(args: {route: string}, doc: Document) {
      if (doc.location.origin !== 'https://substack.com' || args.route.split('?')[0] !== doc.location.pathname)
        return {status: 'moved'};
      if (doc.readyState === 'loading') return {status: 'loading'};
      const profile = owner(doc);
      if (!profile) return {status: 'account'};
      const page = JSON.parse(extract(doc, profile, 24));
      if (page.unsupported) return {status: 'unsupported'};
      if (page.path !== args.route) return {status: 'moved'};
      if (page.pendingTab || doc.querySelector('main[aria-busy="true"],[role="main"][aria-busy="true"]'))
        return {status: 'loading'};
      if (page.empty) return {status: 'empty'};
      if (page.truncated) return {status: 'partial'};
      if (page.rows?.some((row: {kind: string}) => !['actions','byline','title','deck','hr'].includes(row.kind)))
        return {status: 'readable'};
      // A blank list may be empty or still loading. Only report a possible
      // layout change if visible site content failed to produce reader rows.
      const area = doc.querySelector<HTMLElement>('main,[role="main"]');
      if (doc.readyState !== 'complete' || !area?.getClientRects().length || !area.innerText.trim())
        return {status: 'unknown'};
      return {status: 'unrecognized'};
    },
    revealSetting(args: {title: string}, doc: Document) {
      if (doc.location.pathname !== '/settings' || !owner(doc)) return false;
      const section = settingsSections(doc).get(args.title);
      if (!section) return false;
      section.scrollIntoView({block: 'center', behavior: 'instant'});
      return true;
    },
    playback(args: {route: string; operation: string; key?: string; seconds?: number; rate?: number}, doc: Document) {
      if (args.operation === 'stopLocal') return pauseLocal(doc);
      const candidates = doc.querySelectorAll<HTMLMediaElement>('article video,article audio');
      if (candidates.length !== 1 || args.route !== doc.location.pathname) return null;
      const player = candidates[0];
      if (player.remote?.state === 'connected') return null;
      const account = owner(doc);
      const bound = resumable?.account === account && resumable?.item === player && resumable.source === player.currentSrc &&
        resumable.route === args.route && !player.error ? resumable.key : '';
      const key = player.ended ? '' : bound;
      if (args.operation === 'pause') player.pause();
      else {
        if (!account) return null;
        switch (args.operation) {
          case 'speed':
            if (!key || key !== args.key || doc.hidden || ![0.75, 1, 1.25, 1.5, 1.75, 2].includes(args.rate ?? 0)) return null;
            player.playbackRate = args.rate!;
            break;
          case 'captions': {
            if (!key || key !== args.key || doc.hidden) return null;
            const tracks = Array.from(player.textTracks).filter(t => t.kind === 'captions' || t.kind === 'subtitles');
            if (!tracks.length) return null;
            const current = tracks.find(t => t.mode === 'showing');
            if (current) current.mode = 'disabled';
            else tracks[0].mode = 'showing';
            break;
          }
          case 'startEpisode':
            if (doc.hidden || player.tagName !== 'AUDIO' || player.error || player.ended || player.loop ||
                !/^\/(?:home|inbox)\/post\/(?:p-)?[0-9]+$/.test(args.route)) return null;
            // One attempt for this visible episode. Browser policy can still require a tap.
            if (player.paused) void player.play().catch(() => {});
            break;
          case 'resume':
            if (!key || key !== args.key || doc.hidden || !player.paused) return null;
            // Never hold up Pause waiting on the network. The next status refresh confirms play.
            void player.play().catch(() => {
              if (resumable?.key === key) resumable = undefined;
            });
            break;
          case 'forward':
          case 'rewind':
          case 'seek': {
            const seconds = args.operation === 'seek' ? args.seconds :
              Math.max(0, Math.min(Math.floor(player.duration), Math.floor(player.currentTime) + (args.operation === 'forward' ? 15 : -15)));
            if (!key || key !== args.key || doc.hidden || !Number.isFinite(player.duration) ||
                typeof seconds !== 'number' || !Number.isInteger(seconds) || seconds < 0 || seconds > player.duration)
              return null;
            let accepted = false;
            for (let i = 0; i < player.seekable.length; i++) {
              if (seconds >= player.seekable.start(i) && seconds <= player.seekable.end(i)) {
                player.currentTime = seconds;
                accepted = true;
                break;
              }
            }
            if (!accepted) return null;
            break;
          }
          case 'status': break;
          default: return null;
        }
      }
      const tracks = Array.from(player.textTracks).filter(t => t.kind === 'captions' || t.kind === 'subtitles');
      const current = tracks.find(t => t.mode === 'showing');
      const caption = Array.from(current?.activeCues ?? []).map(cue => 'text' in cue ? String(cue.text) : '').join(' ').slice(0,300);
      return { key, endedKey:player.ended ? bound : '', rate: player.playbackRate, captions: !!current, available: tracks.length > 0, caption, seekable: !!key && player.seekable.length > 0, paused: player.paused, elapsed: Math.floor(player.currentTime), duration: Math.floor(player.duration) };
    },
  },
  readers: {
    owner: value(owner),
    draftEvidence: value(draftEvidence),
    commentsEvidence: value(doc => {
      if (!commentRequest || doc.location.pathname !== commentRequest.target || !doc.querySelector(threadSelector))
        return {revision: String(commentRevision)};
      const action = commentRequest;
      commentRequest = undefined;
      return {...action, accepted: true, revision: String(++commentRevision)};
    }),
    reading: feed({
      keyed: true, max: 16,
      load(key, signal, output) {
        const initialOwner = owner(document);
        const count = Number(String(key).split('-')[1]);
        const visible = Number.isInteger(count) && count >= 24 && count <= 120 ? count : 24;
        const route = document.location.pathname + document.location.search;
        let last: string | undefined;
        let version = 0;
        let timer: number | undefined;
        function publish() {
          timer = undefined;
          if (signal.aborted) return;
          const raw = initialOwner && initialOwner === owner(document) && document.location.pathname + document.location.search === route
            ? extract(document, initialOwner, visible) : '';
          if (raw === last) return;
          last = raw;
          const parts = sections(raw);
          const revision = key + '-' + (++version);
          output.publish(parts.map((text, index) => ({
            key: String(index), value: { value: revision + ':' + parts.length + ':' + index + ':' + text },
          })), { complete: true });
        }
        const article = /^\/(home|inbox)\/post\//.test(route);
        const observer = new MutationObserver(changes => {
          if (timer !== undefined || signal.aborted) return;
          // A running player updates its clock even when the article stays still.
          // Keep structural updates and navigation rail changes for account proof.
          if (article && document.location.pathname + document.location.search === route &&
              document.querySelector('article .available-content .body.markup') &&
              changes.every(change => {
                if (change.type === 'attributes') return false;
                if (change.type === 'childList' &&
                    [...change.addedNodes, ...change.removedNodes].some(node => node.nodeType === Node.ELEMENT_NODE))
                  return false;
                const target = change.target instanceof Element ? change.target : change.target.parentElement;
                return target && !target.closest('article .available-content .body.markup, article a[href*="/p/"], .comments-page');
              })) return;
          if (timer === undefined) timer = window.setTimeout(publish, 180);
        });
        observer.observe(document, { childList: true, subtree: true, characterData: true,
          attributes: true, attributeFilter: ['href', 'src', 'srcset', 'data-entity-key', 'aria-label', 'aria-selected', 'data-unread', 'data-chat-type', 'disabled', 'data-replies-disabled', 'data-comment-id', 'data-parent-id', 'data-parent-comment-id', 'data-comments-disabled', 'aria-disabled', 'data-closed', 'data-audience', 'data-paywall', 'data-is-paid', 'data-read-at'] });
        signal.addEventListener('abort', () => {
          observer.disconnect();
          window.clearTimeout(timer);
          last = undefined;
        }, { once: true });
        publish();
      },
    }),
  },
}));
