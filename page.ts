// Bind native Resume to the same element and source the person already played.
// Keep the source in the page, never expose it to the applet.
let resumable: { item: HTMLMediaElement; source: string; key: string; route: string; account: string; from: number } | undefined;
// Tells this document from the one before and after it.
const sheet = crypto.randomUUID();
// Everything that played here, because an element can play on after the page has taken it out.
const played = new Set<HTMLMediaElement>();
// The one start that the applet asked for. It ends by itself when nothing was heard in time.
let attempt: { item: HTMLMediaElement; until: number; refused?: boolean } | undefined;
// When the person last pressed something on the page, and the player that began because of it.
let touched = 0;
let tapped: HTMLMediaElement | undefined;
function silence(doc: Document) {
  attempt = undefined;
  touched = 0;
  const local = [...new Set([...doc.querySelectorAll<HTMLMediaElement>('audio,video'), ...played])]
    .filter(item => item.remote?.state !== 'connected');
  for (const item of local) if (!item.paused) item.pause();
  return { paused: local.every(item => item.paused), observed: local.length, sheet };
}
function pauseLocal(doc: Document) {
  resumable = tapped = undefined;
  return silence(doc);
}
// Heard means that the time in the recording moves, and not that Play was accepted.
function sounding(item: HTMLMediaElement) {
  return resumable?.item === item && !item.paused && !item.ended && !item.muted && item.volume !== 0 &&
    !(item.readyState < 3) && item.currentTime > resumable.from + 0.1;
}
function begin(item: HTMLMediaElement, until: number | undefined, failed: () => void) {
  touched = 0;
  tapped = undefined;
  const mine: NonNullable<typeof attempt> = attempt = { item, until: until ?? Infinity };
  void item.play().catch(() => {
    mine.refused = true;
    failed();
  });
  if (until !== undefined) setTimeout(() => {
    if (attempt === mine && !sounding(item)) item.pause();
    if (attempt === mine) attempt = undefined;
  }, until - Date.now());
}

import { definePageModule, feed, startAgent, value } from '@moksha/page';

/** The page's own session data as it reads now. More than one of them can disagree, so then there is none. */
function sessionText(doc: Document) {
  const scripts = doc.querySelectorAll('script#preloads-json');
  return scripts.length === 1 && scripts[0].getAttribute('type') === 'application/json' ? scripts[0].textContent ?? '' : '';
}

let session: {text: string; name: string} | undefined;
/** The name of the person this document was made for, by the page's own session data. It can be older than what shows. */
function sessionHandle(doc: Document) {
  const text = sessionText(doc);
  // The page can change its data in place, so only the same words name the same person.
  if (session?.text === text) return session.name;
  let name = '';
  try {
    let data = text && text.length <= 6000000 ? JSON.parse(text) : undefined;
    if (typeof data === 'string') data = JSON.parse(data);
    if (typeof data?.user?.handle === 'string') name = data.user.handle;
  } catch { /* Without it nobody is named. */ }
  session = {text, name};
  return name;
}

/** The profile a link leads to, whichever way its address is written. */
function linkedPerson(link: HTMLAnchorElement) {
  return link.origin === 'https://substack.com' ? link.pathname.match(/^\/(?:@|%40|profile\/)[^/]*/i)?.[0] : undefined;
}

/**
 * The reader this document belongs to, by the site's menu. The menu is the one part marked as navigation outside the
 * page's own content. With none, or more than one, nobody can say what belongs to it, and that proves nobody. What the
 * page shows elsewhere, such as people it recommends, counts neither for nor against.
 */
function owner(doc: Document) {
  const marks = [...doc.querySelectorAll('nav,[role="navigation"]')].filter(part => !part.closest('main,[role="main"],article'));
  if (marks.length !== 1) return null;
  const menu = marks[0], links = [...menu.querySelectorAll<HTMLAnchorElement>('a[href]')];
  const known = ['/explore', '/chat', '/activity', '/inbox', '/inbox/podcasts'];
  if (known.filter(path => links.some(link => link.origin === 'https://substack.com' && link.pathname === path)).length < 3) return null;
  // Whichever way its address is written, and with or without a label, a profile here names somebody.
  const people = new Set(links.map(linkedPerson).filter(person => person !== undefined));
  // Substack takes the address off the menu's item for the page that is open. On your own profile that is the only item
  // that names you. It counts when nothing else is current, no profile is linked beside it, and this address is the profile
  // of the person the document was made for. Neither the address nor the session data is enough alone.
  const current = [...menu.querySelectorAll('[aria-current="page"]')];
  const mine = current.filter(item => item.matches('a[aria-label]:not([href])') && item.querySelector('img'));
  if (mine.length) {
    const path = doc.location.pathname;
    return current.length === 1 && !people.size && mine[0].getAttribute('aria-label')?.trim() && doc.location.origin === 'https://substack.com' &&
      /^\/@[\w.-]+$/.test(path) && path === '/@' + sessionHandle(doc) ? path : null;
  }
  const [person] = people;
  return people.size === 1 && /^\/@[\w.-]+$/.test(person) &&
    links.some(link => link.matches('[href^="/@"][aria-label]') && link.origin === 'https://substack.com' && link.pathname === person) ? person : null;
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

/** A quote belongs to its own row, even when the enclosing Note has no words or pictures. */
function belongsTo(card: Element, child: Element) {
  return child.closest('[data-entity-key]') === card.closest('[data-entity-key]');
}

const noteBodies = ['.FeedProseMirror', '[class*="feedCommentBody-"]'];
function noteBody(card: Element) {
  for (const selector of noteBodies) {
    const found = [...card.querySelectorAll<HTMLElement>(selector)].find(body =>
      belongsTo(card, body) && !body.querySelector('[data-entity-key]') && onView(body));
    if (found) return found;
  }
}

function artwork(container: Element) {
  for (const image of container.querySelectorAll('img')) {
    const src = image.currentSrc || image.src;
    if (!src.startsWith('https://substackcdn.com/image/fetch/') || src.includes('?') || src.length > 1800) continue;
    if ((image.width && image.width < 90) || image.closest('a[href^="/@"]')) continue;
    // A picture in a note inside this one belongs to that note.
    if (!belongsTo(container, image)) continue;
    return { src, alt: image.alt.slice(0, 200), ratio: image.naturalWidth ? image.naturalHeight / image.naturalWidth : 0.58 };
  }
  return {};
}

const attachedLink = 'a[href*="/p/"]';
/**
 * The links of the one post a note shows below its words. A link in the words is something the writer mentions, so it is
 * never that post, and neither is what a note inside this one shows. Only links that lead to a post itself count. Two
 * posts can't be told apart, and then there is none.
 */
function attachedPost(item: Element) {
  const links = [...item.querySelectorAll<HTMLAnchorElement>(attachedLink)].filter(link =>
    belongsTo(item, link) && !link.closest('.FeedProseMirror') && publicationPost(link) && onView(link));
  const posts = new Set(links.map(publicationPost));
  return {links, address: posts.size === 1 ? [...posts][0] : ''};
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
    // The writer's box for signing up. Its words stay, and the app has its own way to subscribe.
    if (block.querySelector('form .subscribe-btn') && !block.querySelector('img,video,audio,iframe,embed,object,canvas,table')) {
      for (const words of block.querySelectorAll('p')) {
        const row = readBlock(words, 'p');
        if (!words.closest('form') && row.text.trim()) rows.push(row);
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

const paidEpisodesPath = '/inbox/podcasts/paid';

function rendered(item: Element) {
  return !!item.getClientRects().length && !item.closest('[hidden],[inert],[aria-hidden="true"]') && getComputedStyle(item).visibility === 'visible';
}

/**
 * Substack's list of paid episodes. Only its empty shape has been seen: one list of tabs with Paid chosen, below the heading "Paid" one container, and in
 * it nothing but the sentence. The view that was left can stay in the document too. So whatever else stands there or
 * looks like a post near the chosen tab is unclear, and then the person looks at Substack's own page.
 */
function paidEpisodes(doc: Document) {
  const named = (items: Iterable<HTMLElement>) => [...items].filter(item => item.textContent?.trim() === 'Paid' && rendered(item));
  const chosen = named(doc.querySelectorAll<HTMLElement>('[role="tab"][aria-selected="true"]'));
  if (chosen.length !== 1) return undefined;
  let root: HTMLElement | null = chosen[0], headings: HTMLElement[] = [];
  for (let level = 0; level < 5 && !headings.length; level++) {
    root = root.parentElement;
    if (!root || root.querySelectorAll('[role="tablist"]').length > 1 ||
        [...root.querySelectorAll('[role="tab"]')].filter(tab => tab.textContent?.trim() === 'Paid').length > 1) return undefined;
    headings = named(root.querySelectorAll<HTMLElement>('h1,h2,h3'));
  }
  const heading = headings[0], part = heading?.parentElement, box = heading?.nextElementSibling;
  if (!root || !part || headings.length !== 1 || !root.contains(part)) return undefined;
  const shown = 'a[href],button,img,video,audio,iframe,h1,h2,h3,h4,h5,h6,[role="heading"],[role="tabpanel"]';
  const below = [...part.querySelectorAll<HTMLElement>('*')].filter(item => heading.compareDocumentPosition(item) & 4 && rendered(item));
  const words = below.filter(item => [...item.childNodes].some(node => node.nodeType === 3 && node.textContent?.trim()));
  const posts = [...root.querySelectorAll('a[href*="/post/"],a[href*="/p/"]')].some(link => rendered(link) && !link.closest('aside,nav'));
  // Words that stand right in the part belong to no item below it.
  const loose = [...part.childNodes].some(node => node.nodeType === 3 && node.textContent?.trim());
  const more = posts || loose || below.some(item => item.matches(shown));
  // While the page changes, two tabs can be chosen at once. Then the sentence can belong to either.
  const lists = root.querySelectorAll('[role="tablist"]');
  const alone = lists.length === 1 && lists[0].contains(chosen[0]) &&
    [...root.querySelectorAll<HTMLElement>('[role="tab"][aria-selected="true"]')].filter(rendered).length === 1;
  const line = words.length === 1 && !more ? words[0] : undefined;
  const empty = alone && heading.tagName === 'H2' && box?.tagName === 'DIV' && line?.tagName === 'DIV' && line !== box && box.contains(line) &&
    line.textContent?.trim() === 'No paid episodes';
  return {part, empty, unclear: !empty && (more || words.length > 0)};
}

function postNumber(link: HTMLAnchorElement) {
  return link.origin === 'https://substack.com' && link.pathname.match(/^\/(?:home|inbox)\/post\/(?:p-)?(\d+)$/)?.[1] || '';
}

const notePath = /^\/(?:@[\w.-]+|profile\/\d+-[\w-]+)\/note\/c-\d+$/;
const profilePath = /^\/(?:@[\w.-]+|profile\/\d+-[\w-]+)$/;

function byline(card: Element, path: string): Partial<ReturnType<typeof identity>> {
  const link = [...card.querySelectorAll<HTMLAnchorElement>('a[href]')].find(a =>
    a.origin === 'https://substack.com' && profilePath.test(a.pathname) && path.startsWith(a.pathname + '/note/') &&
    belongsTo(card, a) && !a.closest('.FeedProseMirror') && a.textContent?.trim());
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

const timeSelector = 'time[datetime]';
function timestamp(card: Element) {
  const times = [...card.querySelectorAll<HTMLTimeElement>(timeSelector)].filter(time => belongsTo(card, time));
  if (times.length !== 1 || !times[0].getClientRects().length) return {};
  const stamp = Date.parse(times[0].dateTime);
  return {when: times[0].innerText.trim().slice(0, 22), stamp: Number.isFinite(stamp) ? stamp : 0};
}

/** A numeric author URL is a reader profile only when this account's response names exactly one handle for that ID. */
function authorProfile(path: string) {
  const id = path.match(/^\/profile\/(\d+)-[\w-]+$/)?.[1];
  if (!id || String(people.get(id)?.id) !== id) return path;
  let selected = '';
  for (const [handle, number] of handles) {
    if (number !== id) continue;
    if (selected || !/^[\w.-]{1,80}$/.test(handle)) return path;
    selected = handle;
  }
  return selected ? '/@' + selected : path;
}

function identity(link: HTMLAnchorElement, card: Element) {
  const author = link.textContent!.trim().slice(0, 150);
  const image = Array.from(card.querySelectorAll<HTMLAnchorElement>('a[href]'))
    .find(a => a.origin === link.origin && a.pathname === link.pathname && belongsTo(card, a) && a.querySelector('img'))?.querySelector('img');
  const source = image?.currentSrc || image?.src || '';
  const avatar = /^https:\/\/substackcdn\.com\/image\/fetch\/[^?#]+$/.test(source) && source.length <= 1800 ? source : '';
  return {author, profile: authorProfile(link.pathname), avatar, ...timestamp(card)};
}

function postIdentity(card: Element): Partial<ReturnType<typeof identity>> {
  const links = Array.from(card.querySelectorAll<HTMLAnchorElement>('a[href]')).filter(a =>
    a.origin === 'https://substack.com' && profilePath.test(a.pathname) && !a.closest('.FeedProseMirror,.body.markup') &&
    belongsTo(card, a) && a.textContent?.trim() && a.getClientRects().length);
  return links.length && links.every(a => a.pathname === links[0].pathname) ? identity(links[0], card) : {};
}

function pollPreview(container: Element, entity?: Element | null) {
  const groups = [...container.querySelectorAll<HTMLElement>(pollGroups)]
    .filter(group => (entity === undefined || group.closest('[data-entity-key]') === entity) &&
      group.getClientRects().length && !group.closest('[hidden],[inert],[aria-hidden="true"]'));
  if (groups.length !== 1) return undefined;
  const group = groups[0];
  const choices = [...group.querySelectorAll<HTMLElement>(pollOptions)]
    .filter(item => (entity === undefined || item.closest('[data-entity-key]') === entity) &&
      item.getClientRects().length && !item.closest('[hidden],[inert],[aria-hidden="true"]'));
  if (choices.length < 2 || choices.length > 12) return undefined;
  const options = choices.map(choice => choice.innerText.trim().slice(0,180));
  if (options.some(label => !label) || new Set(options).size !== options.length) return undefined;
  return {kind:'poll', options, closed:group.matches('[data-closed="true"]')};
}

const pollGroups = '[data-testid="poll"],[role="radiogroup"][aria-label*="poll" i]';
const pollOptions = '[role="radio"],[data-testid="poll-option"]';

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

const permalink = '[class*="permalinkHeader-"]';
function discussion(doc: Document, path: string, rows: object[]) {
  // The underlying timeline stays mounted. Only read the permalink and its reply column.
  const header = [...doc.querySelectorAll(permalink)].find(el =>
    [...el.querySelectorAll<HTMLAnchorElement>('a[href*="/note/"]')].some(a =>
      a.origin === 'https://substack.com' && notePath.test(a.pathname) && a.pathname.split("/").pop() === path.split("/").pop()));
  if (!header || !header.parentElement) return;
  const body = noteBody(header);
  const image = artwork(header);
  const poll = pollPreview(header, header.closest('[data-entity-key]'));
  const media = [...header.querySelectorAll('video,iframe,audio')].some(el => belongsTo(header, el));
  if (!body && !image.src && !poll && !media) return;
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
  if (image.src || media) {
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
        const named = container?.getAttribute('data-comment-id');
        const control = named && link.pathname.endsWith('/c-' + named) && header.parentElement.contains(container)
          ? likeControl(container as HTMLElement, link.pathname, 'reply') : undefined;
        if (text) replies.push({
          container: container && header.parentElement.contains(container) ? container : null,
          row: {kind: 'reply', ...byline(card, link.pathname), text: text.length > 900 ? text.slice(0, 900) + '…' : text,
            target: link.pathname, closed: replyBlocked(card), ...(control ? {liked: control.on, likeControl: control.token} : {})},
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

/** Require a canonical address and a post number from the same record. Conflicting pairs stay unresolved. */
function indexPost(address: unknown, id: unknown) {
  if (typeof address !== 'string' || address.length > 2048 ||
      !(typeof id === 'string' || Number.isSafeInteger(id)) || !/^[1-9]\d*$/.test(String(id))) return;
  try {
    const url = new URL(address);
    if (url.protocol !== 'https:' || url.username || url.password || url.port ||
        !/^\/p\/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*$/.test(url.pathname)) return;
    const key = url.origin + url.pathname, path = '/home/post/p-' + id;
    if (inboxRoutes.has(key) || inboxRoutes.size < 256)
      inboxRoutes.set(key, (inboxRoutes.get(key) ?? path) === path ? path : '');
  } catch { /* Ignore an unusable link. */ }
}

function indexInbox(body: string) {
  // Use only a post's own canonical URL and numeric ID, never an enclosing publication ID.
  let remaining = 3000;
  function visit(record: unknown, depth: number) {
    if (!record || typeof record !== 'object' || depth > 7 || --remaining < 0) return;
    if ('canonical_url' in record && 'id' in record) indexPost(record.canonical_url, record.id);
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

function face(node: Element) {
  const image = node.querySelector<HTMLImageElement>('img');
  const source = image?.currentSrc || image?.src || '';
  return /^https:\/\/substackcdn\.com\/image\/fetch\/[^?#]+$/.test(source) && source.length <= 1800 ? {avatar: source} : {};
}

type AccountEvent = {
  kind: 'accountLink'; title: string; target: string; category: string; unread: boolean;
  mention: boolean; others?: string[]; avatar?: string; detail?: string;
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

// What Substack's own data says about the posts, notes and people on this page.
// It only adds detail to rows already found in the document, never a new row.
type Json = Record<string, any>;
type Fact = Record<string, string | number | boolean>;
const facts = new Map<string, Fact>();
/** By number. A handle can pass to someone else. */
const people = new Map<string, Fact>();
/** The number each handle stood for when the site last said so. */
const handles = new Map<string, string>();
const publications = new Map<string, Fact>();
const memberships = new Map<string, Fact>();
let factsAt: Document | undefined;
/** Whose page the facts were learned on, and when another account took it over. */
let reader = '', readerSince = 0;

/** What one account was told is never shown to the next. */
function bindReader(account: string | null) {
  if (!account) { likes.clear(); return; }
  if (account === reader) return;
  if (reader) {
    for (const store of [facts, people, handles, publications, memberships, inboxRoutes]) store.clear();
    blocks = listing = undefined;
    likes.clear();
    readerSince = Date.now();
  }
  reader = account;
}

const personOf = (handle: string) => people.get(handles.get(handle.toLowerCase()) ?? '');

function asset(url: unknown, width: number) {
  if (typeof url !== 'string' || !url.startsWith('https://') || url.length > 900) return '';
  if (url.startsWith('https://substackcdn.com/image/fetch/')) return url.includes('?') ? '' : url;
  return 'https://substackcdn.com/image/fetch/w_' + width + ',c_limit,f_auto,q_auto:good,fl_progressive:steep/' + encodeURIComponent(url);
}

function words(text: unknown, limit: number) {
  return typeof text === 'string' ? text.trim().slice(0, limit) : '';
}

function count(number: unknown) {
  return typeof number === 'number' && Number.isFinite(number) && number >= 0 ? Math.floor(number) : undefined;
}

/** The reader's own choices, each with the total it moves. */
const choices: Record<string, string> = {liked: 'likes', restacked: 'restacks', follows: 'followers'};
/** When the request for the data being learned went out, by the clock. */
let readAt = 0;
/** Whether something sent at this moment is too old to say what the choice is now. */
function outdated(fact: Fact, name: string, sent: number) {
  return sent < Number(fact[name + 'At'] ?? 0);
}

/** What a reply about an item must state itself. When the newest one doesn't, nobody knows it any more. */
const stated = ['audience', 'place', 'seat', 'invited', 'clash', 'titled', 'named', 'recording', 'paid', 'liked', 'restacked'];

/** Keeps other known values, so an incomplete reply never erases a fuller one. An older one only fills gaps. */
function remember(store: Map<string, Fact>, key: string, next: Record<string, string | number | boolean | undefined>) {
  const fact = store.get(key) ?? {};
  const older = readAt < Number(fact.at ?? 0);
  const late = Object.keys(choices).filter(name => outdated(fact, name, readAt));
  for (const [name, item] of Object.entries(next)) {
    if (older && (name in fact || stated.includes(name))) continue;
    if (late.some(choice => name === choice || name === choices[choice])) continue;
    if (item === undefined || item === '') {
      if (stated.includes(name)) delete fact[name];
      continue;
    }
    fact[name] = item;
    if (name in choices) fact[name + 'At'] = readAt;
  }
  if (!older) fact.at = readAt;
  store.delete(key);
  store.set(key, fact);
  if (store.size > 600) store.delete(store.keys().next().value!);
}

function publicationFact(publication: Json | undefined) {
  const home = typeof publication?.base_url === 'string' ? publication.base_url :
    typeof publication?.custom_domain === 'string' ? 'https://' + publication.custom_domain :
    /^[\w-]+$/.test(publication?.subdomain ?? '') ? 'https://' + publication!.subdomain + '.substack.com' : '';
  return {pub: words(publication?.name, 120), logo: asset(publication?.logo_url, 160),
    home: /^https:\/\/[\w.-]+$/.test(home) ? home + '/' : ''};
}

/** A real number, or nothing. */
function whole(id: unknown) { return Number.isSafeInteger(id) && Number(id) > 0 ? Number(id) : undefined; }

/**
 * The post's own publication, from the same answer. It can stand beside the post and under each of its writers, and
 * every one of those records must say the same. Access.java follows the same rule for what it reads itself.
 */
function ownPublication(post: Json, near: Json | undefined): {place?: Json; clash?: true} {
  const id = whole(post.publication_id);
  if (!id) return {};
  const places: Json[] = near?.id === id ? [near!] : [];
  for (const writer of Array.isArray(post.publishedBylines) ? post.publishedBylines : [])
    for (const place of Array.isArray(writer?.publicationUsers) ? writer.publicationUsers : [])
      if (place?.publication?.id === id) places.push(place.publication);
  const clash = new Set(places.map(place => place.invite_only)).size > 1 || ['name', 'subdomain', 'custom_domain']
    .some(name => new Set(places.filter(place => name in place).map(place => place[name])).size > 1);
  return clash ? {clash: true} : {place: places[0]};
}

/** The recording's own id. Its address and every id beside it must name the same one, and none may be a preview. */
function recordingOf(post: Json) {
  const upload = post.podcastUpload;
  if ([post.is_editor_preview, post.free_unlock_required, post.should_send_free_preview, upload?.is_free_preview].includes(true) ||
    post.podcast_preview_upload_id || post.podcastPreviewUpload || post.podcastFields?.free_podcast_url) return undefined;
  if (upload?.post_id && upload.post_id !== post.id) return undefined;
  const ids = [post.podcast_upload_id, upload?.id].filter(id => id !== undefined && id !== null && id !== '');
  if (post.podcast_url) ids.push(/^https:\/\/api\.substack\.com\/api\/v1\/audio\/upload\/([0-9a-f-]{36})\/src$/.exec(String(post.podcast_url))?.[1]);
  return ids.length && ids.every(id => id === ids[0]) && /^[0-9a-f]{8}-([0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(String(ids[0])) ? String(ids[0]) : undefined;
}

function learnPost(post: Json, near: Json | undefined) {
  indexPost(post.canonical_url, post.id);
  // Another publication's name or word never stands in for this one's.
  const {place: mine, clash} = ownPublication(post, near);
  const writer = Array.isArray(post.publishedBylines) ? post.publishedBylines[0] : undefined;
  const length = count(post.wordcount);
  const audio = count(post.podcast_duration);
  remember(facts, 'p-' + post.id, {
    headline: words(post.title, 240), deck: words(post.subtitle ?? post.description, 400), ...publicationFact(mine ?? (post.publication_id ? undefined : near)),
    cover: asset(post.cover_image, 640), minutes: length ? Math.max(1, Math.round(length / 230)) : undefined,
    seconds: audio || undefined, video: post.type === 'video' || !!post.video_upload_id || undefined,
    // What this very answer said, word for word. Whether that makes the post open to everyone is decided in Access.java.
    audience: typeof post.audience === 'string' ? post.audience.slice(0, 40) : undefined,
    place: whole(post.publication_id), seat: whole(mine?.id), clash,
    invited: typeof mine?.invite_only === 'boolean' ? mine.invite_only : undefined,
    titled: !!words(post.title, 240) || undefined, named: !!publicationFact(mine).pub || undefined,
    recording: post.type === 'podcast' ? recordingOf(post) : undefined,
    aloud: post.has_voiceover === true || !!post.voiceover_upload_id || undefined,
    paid: post.audience ? post.audience === 'only_paid' || post.audience === 'founding' : undefined,
    date: Date.parse(post.post_date) || undefined, by: words(writer?.name, 120), handle: words(writer?.handle, 80),
    face: asset(writer?.photo_url, 160),
    likes: count(post.reaction_count), comments: count(post.comment_count), restacks: count(post.restacks),
    liked: 'reaction' in post ? !!post.reaction : undefined, restacked: 'restacked' in post ? !!post.restacked : undefined,
  });
}

function learnNote(note: Json) {
  remember(facts, 'c-' + note.id, {
    body: words(note.body, 2400), by: words(note.name, 120), handle: words(note.handle, 80), face: asset(note.photo_url, 160),
    pub: words(note.user_primary_publication?.name, 120), date: Date.parse(note.date) || undefined,
    likes: count(note.reaction_count), comments: count(note.children_count), restacks: count(note.restacks),
    liked: 'reaction' in note ? !!note.reaction : undefined, restacked: 'restacked' in note ? !!note.restacked : undefined,
  });
}

/** A byline only names someone. What the reader does with that person comes from the person's own record. */
function learnPerson(person: Json, byline: boolean) {
  const handle = person.handle.toLowerCase(), id = String(person.id), before = handles.get(handle);
  if (before && before !== id) {
    // Someone else has this handle now. An answer from before the change doesn't bring the old one back.
    if (readAt < Number(people.get(before)?.at ?? 0)) return;
    people.delete(before);
  }
  handles.delete(handle);
  handles.set(handle, id);
  if (handles.size > 600) handles.delete(handles.keys().next().value!);
  if (byline) { remember(people, id, {id: person.id, name: words(person.name, 120), face: asset(person.photo_url, 320)}); return; }
  // A profile's own record that leaves out what the reader does with this person means nobody knows it any more.
  const known = people.get(id), whole = ['isFollowing', 'followerCount', 'subscriberCountString', 'primaryPublication'].some(name => name in person);
  if (known && whole && readAt >= Number(known.at ?? 0))
    for (const [name, said] of [['follows', person.isFollowing], ['subscribed', person.isSubscribed], ['followsYou', person.followsViewer], ['messages', person.can_dm]])
      if (typeof said !== 'boolean' && !outdated(known, name, readAt)) delete known[name];
  // An empty text or picture is an answer too, but only the profile's own newest record can give it.
  const newest = whole && readAt >= Number(known?.at ?? 0);
  remember(people, id, {
    id: person.id, name: words(person.name, 120), face: asset(person.photo_url, 320), bio: words(person.bio, 700),
    followers: count(person.followerCount), subscribers: words(person.subscriberCountString, 60),
    follows: typeof person.isFollowing === 'boolean' ? person.isFollowing : undefined,
    subscribed: typeof person.isSubscribed === 'boolean' ? person.isSubscribed : undefined,
    followsYou: typeof person.followsViewer === 'boolean' ? person.followsViewer : undefined,
    messages: typeof person.can_dm === 'boolean' ? person.can_dm : undefined,
    ...publicationFact(person.primaryPublication),
  });
  if (newest) for (const [name, said] of [['bio', person.bio], ['face', person.photo_url]])
    if (said === null || typeof said === 'string' && !said.trim()) people.get(id)![name] = '';
}

/** Whom the reader blocked, by number. Unknown until the site says. */
let blocks: Set<number> | undefined;

function learnPlan(item: Json) {
  const plan = item.membership_state === 'subscribed' ? item.is_founding ? 'founding' : 'paid' :
    item.membership_state === 'free_signup' ? 'free' : '';
  if (plan) remember(memberships, (Number.isInteger(item.user_id) ? item.user_id : '') + ':' + item.publication_id, {plan});
}

/** The reader's own subscription to a publication. A record of someone else's never counts. */
function subscription(origin: string, reader: unknown) {
  for (const [id, fact] of publications) {
    if (fact.home !== origin + '/') continue;
    const plan = (reader && memberships.get(reader + ':' + id)?.plan) || memberships.get(':' + id)?.plan;
    return {...(plan ? {plan} : {}), ...(fact.logo ? {logo: fact.logo} : {})};
  }
  return {};
}

/** Whether Substack made this page for someone who is signed in. */
function signedIn(doc: Document) {
  if (owner(doc)) return true;
  try {
    let data = JSON.parse(doc.querySelector('script#preloads-json[type="application/json"]')?.textContent ?? 'null');
    if (typeof data === 'string') data = JSON.parse(data);
    return Number.isInteger(data?.user?.id) && data.user.id > 0;
  } catch { return false; }
}

/**
 * The visit ends when a page with the agreed address starts to load, which is too early for the page after a sign-in.
 * So that page finishes first, and only then goes on to the agreed address. If it never finishes, the person returns.
 */
function finishSignIn(doc: Document) {
  const timer = window.setInterval(() => {
    if (doc.location.pathname !== '/') { window.clearInterval(timer); return; }
    if (doc.readyState !== 'complete' || !signedIn(doc)) return;
    window.clearInterval(timer);
    doc.location.replace('/?from=signed-in');
  }, 400);
}

/** Takes over what the site's data says. Sent is when it was asked for. */
function learn(root: unknown, sent: number) {
  if (sent < readerSince) return;
  readAt = Number.isFinite(sent) ? sent : 0;
  let left = 9000;
  const visit = (node: unknown, publication: Json | undefined, depth: number, byline = false): void => {
    if (!node || typeof node !== 'object' || depth > 10 || left-- <= 0) return;
    if (Array.isArray(node)) { for (const item of node) visit(item, publication, depth + 1, byline); return; }
    const item = node as Json;
    const near = item.publication ?? item.pub ?? publication;
    if (Number.isInteger(item.id) && item.id > 0) {
      if (typeof item.title === 'string' && typeof item.canonical_url === 'string') learnPost(item, near);
      else if (typeof item.body === 'string' && 'user_id' in item) learnNote(item);
      else if (/^[\w.-]+$/.test(item.handle ?? '') && 'photo_url' in item) learnPerson(item, byline);
      else if (typeof item.name === 'string' && (item.subdomain || item.custom_domain)) remember(publications, String(item.id), publicationFact(item));
    }
    if (Number.isInteger(item.publication_id) && typeof item.membership_state === 'string') learnPlan(item);
    for (const [name, child] of Object.entries(item))
      if (child && typeof child === 'object' && name !== 'body_json' && name !== 'theme') visit(child, near, depth + 1, /byline/i.test(name));
  };
  visit(root, undefined, 0);
}

function readFacts(doc: Document) {
  if (factsAt === doc) return;
  const script = doc.querySelector<HTMLElement>('script#preloads-json[type="application/json"]');
  if (!script?.textContent) return;
  factsAt = doc;
  if (script.textContent.length > 6000000) return;
  try {
    let data = JSON.parse(script.textContent);
    if (typeof data === 'string') data = JSON.parse(data);
    // The page was asked for before any reply it fetched, so those stay in force.
    learn(data, performance.timeOrigin);
  } catch { /* The rows still come from the document. */ }
}

const entity = (target: unknown) => typeof target === 'string'
  ? target.match(/^\/(?:home|inbox)\/post\/(?:p-)?(\d+)$/)?.[1].replace(/^/, 'p-') ?? target.match(/\/note\/(c-\d+)$/)?.[1] ?? '' : '';

/** An attached article gets its own metadata only when the publication URL names one known post. */
function attachment(linked: ReturnType<typeof attachedPost>) {
  const article = linked.address, path = inboxRoutes.get(article);
  const known = path ? facts.get(entity(path)) : undefined;
  const label = linked.links.find(link => !link.querySelector('[data-entity-key]') && link.innerText.trim());
  const title = label?.innerText.trim().split('\n', 1)[0] ?? '';
  return {article, articleTitle: known?.headline ?? title.slice(0, 160),
    ...(path ? {articlePath: path, articlePublication: known?.pub, articleDeck: known?.deck, articleMinutes: known?.minutes}
      : path === '' ? {articleDisputed: true} : {})};
}

function enrich(row: Json) {
  const fact = facts.get(entity(row.target));
  if (!fact) return;
  const {body, cover, face, date, by, seconds, paid, open, at, ...rest} = fact;
  Object.assign(row, rest);
  if (body && row.kind === 'note' && !row.poll) row.text = body;
  if (cover && !row.src && row.kind !== 'note') row.src = cover;
  if (face && !row.avatar) row.avatar = face;
  if (by && !row.author) row.author = by;
  if (date && !row.stamp) row.stamp = date;
  if (seconds && !row.seconds) row.seconds = seconds;
  if (paid) row.paid = true;
}

// Home's two feeds and the feed of one topic share one layout.
const feedPath = /^\/(?:home\/(?:base\/subscribed|category\/\d{1,9}))?$/;
/** Substack moves a topic's page from the first of these addresses to the second. The number is the topic either way. */
const topicPath = /^\/(?:home|explore)\/category\/(\d{1,9})$/;
/** One name for both addresses of a topic. Every other path is itself. */
const plain = (path: string) => path.replace(topicPath, '/home/category/$1');
/** The addresses of Substack's rankings, and the words its lists have for the same two kinds. */
const boardKinds: Record<string, string> = {paid: 'paid', rising: 'trending'};
const boardPath = /^\/leaderboard\/[a-z0-9-]{1,60}(?:\/(?:paid|rising))?$/;
const suggestionsPath = '/home/suggestions';
/**
 * Lists that only arrive as replies, kept for one visit to the page that asked for them. Each address answers for its
 * own part. `more` is what the last answer said about a next page, and undefined where it said nothing.
 */
type Part = {list: string; first: string; next: string; page: number; seen: Set<string>; board: boolean; more?: boolean; sent: number; empty?: boolean; ranked: Json[];
  people: Map<string, string>; feed?: {read: boolean; end: boolean}};
let listing: {visit: object; path: string; parts: Map<string, Part>} | undefined;

// These only say where a visit came from. The page is the same without them.
const visitNames = new Set(['utm_source', 'utm_medium', 'utm_campaign', 'utm_content', 'utm_term']);
/**
 * What an address asks for. Only three things may differ without making it another page: the forms Substack has for one
 * post and for one topic by their number, and the names above. Anything else counts as another page, also when it may be harmless. A post's
 * number and a path as written are marked apart, so no path of the site's can look like one of those forms.
 */
function place({pathname, search}: Location) {
  const post = pathname.match(/^\/(?:home|inbox)\/post\/(?:p-)?(\d+)$/)?.[1];
  const asked = search.replace(/^\?/, '').split('&').filter(part => part && !visitNames.has(part.split('=')[0]));
  return (post ? 'post:' + post : 'path:' + plain(pathname)) + (asked.length ? '?' + asked.join('&') : '');
}

/**
 * The address this document came with, and how often it has shown another one since. It is kept as long as the document,
 * so a longer or a new list can't take a changed address for the one that was asked for.
 */
type Stay = {doc: Document; first: string; away: boolean; times: number; heard: Set<() => void>};
let stay: Stay | undefined;
function stayOf(doc: Document): Stay {
  if (stay?.doc === doc) return stay;
  const mine: Stay = stay = {doc, first: place(doc.location), away: false, times: 0, heard: new Set()};
  const tell = () => { if (strays(mine)) for (const one of [...mine.heard]) one(); };
  const view = doc.defaultView;
  const history = (view as unknown as {navigation?: EventTarget} | null)?.navigation;
  if (history?.addEventListener) history.addEventListener('currententrychange', tell);
  // A browser that doesn't tell is asked. A visit shorter than this can be missed there.
  else view?.setInterval?.(tell, 250);
  return mine;
}
/** Looks where the document is now, and says whether that changed since anyone looked. */
function strays(mine: Stay) {
  const away = place(mine.doc.location) !== mine.first;
  if (away === mine.away) return false;
  mine.away = away;
  if (away) mine.times++;
  return true;
}

/** The page this document shows and since when, where the browser tells of a change without a new document. */
let route = {key: '', since: 0, told: false};
/** A chart's query chooses what is ranked, so another query is another page. */
const routeKey = ({pathname, search}: Location) => boardPath.test(pathname) ? pathname + search : plain(pathname);
function followRoute(doc: Document) {
  const history = (doc.defaultView as unknown as {navigation?: EventTarget} | null)?.navigation;
  route = {key: routeKey(doc.location), since: 0, told: !!history?.addEventListener};
  history?.addEventListener('currententrychange', () => {
    const key = routeKey(doc.location);
    if (key !== route.key) route = {key, since: Date.now(), told: true};
  });
}

/**
 * Whether a reply asked for at this time belongs to the page that shows now. Without word of changes a new page counts
 * from when it was first seen, so an earlier reply is left out rather than given to the wrong page.
 */
function onRoute(key: string, sent: number) {
  if (!route.told && route.key !== key) route = {key, since: Date.now(), told: false};
  return route.key === key && sent >= route.since;
}

// Substack's own code goes on in these by the query name cursor, with the cursor the answer before gave.
const cursorLists = /^\/api\/v1\/(?:reader\/feed(?:\/user-suggestions|\/profile\/\d+)?|users\/\d+\/reads)$/;
// These count their pages from 0, and each answer says whether there is another.
const pageLists = /^\/api\/v1\/category\/leaderboard\/(\d+\/[a-z-]+)$/;
// This one answers with everything it has.
const wholeLists = /^\/api\/v1\/reader\/publications\/recommended$/;
const placeName = /cursor|offset|after|before|page|start|skip|token/i, sizeName = /^(?:page_?size|per_?page)$/i;

/** What a request asks for besides the place in the list. The order says nothing. */
function filters(search: string, place: string) {
  const query = new URLSearchParams(search);
  query.delete(place);
  query.sort();
  return query.toString();
}

const namesIn = (search: string) => [...new Set(new URLSearchParams(search).keys())].sort().join();

function learnList(doc: Document, url: URL, reply: Json, sent: number) {
  const path = plain(doc.location.pathname);
  // The page before this one asked for it, so it says nothing about this one.
  if (!onRoute(routeKey(doc.location), sent)) return;
  const items: Json[] | undefined = Array.isArray(reply.items) ? reply.items : undefined;
  const board = boardPath.test(path) && !!items && !!(items[0]?.publication || !items.length);
  const feed = /^\/api\/v1\/reader\/feed(?:\/profile\/\d+)?$/.test(url.pathname) && !!items;
  const reads = /^\/@[\w.-]+\/reads$/.test(path) && /^\/api\/v1\/users\/\d+\/reads$/.test(url.pathname);
  const offered = [reply.suggestions, ...(items ?? []).map(item => item?.userSuggestions)].filter(group => Array.isArray(group));
  if (!board && !feed && !reads && !offered.length) return;
  if (listing?.visit !== route) listing = {visit: route, path, parts: new Map()};
  const last = listing.parts.get(url.pathname);
  if (last && sent < last.sent) return;
  const cursors = cursorLists.test(url.pathname), pages = pageLists.test(url.pathname), place = cursors ? 'cursor' : pages ? 'page' : '';
  const at = place && url.searchParams.get(place) || '';
  const further = pages ? !/^0?$/.test(at) : !!at;
  // Any other name that points into a list means this isn't its beginning, and nothing says what came before.
  if ([...url.searchParams].some(([name, value]) => name !== place && placeName.test(name) && !sizeName.test(name) && !['', '0'].includes(value))) {
    // It only shows that the list it belongs to may go on, and never against that list's own word.
    const rest = new URLSearchParams(url.search);
    for (const name of [...rest.keys()]) if (placeName.test(name)) rest.delete(name);
    if (last && last.more === undefined && filters(rest.toString(), '') === filters(last.first, place)) last.more = true;
    return;
  }
  if (further) {
    // Only the place where the last answer stopped goes on, with the same filters.
    if (!last || filters(url.search, place) !== filters(last.first, place)) return;
    if (pages ? last.more !== true || at !== String(last.page + 1) : at !== last.next) return;
  } else if (last && !place && namesIn(url.search) !== namesIn(last.first)) {
    // Another list under the same address. It could begin anywhere, so neither its rows nor the earlier ones stand.
    listing.parts.delete(url.pathname);
    return;
  }
  const part: Part = further ? last! : {list: url.pathname, first: url.search, next: '', page: 0, seen: new Set(), board, sent, ranked: [], people: new Map()};
  const next = cursors ? reply.nextCursor ?? reply.next_cursor : undefined;
  part.sent = sent;
  part.page = further && pages ? last!.page + 1 : 0;
  // A place that was asked for before leads round in a circle, so the list ends there.
  part.seen.add(at);
  part.next = next && !part.seen.has(String(next)) ? String(next) : '';
  part.more = cursors ? !!part.next : wholeLists.test(url.pathname) ? false : typeof reply.more === 'boolean' ? reply.more : undefined;
  if (board) for (const item of items!) {
    const home = publicationFact(item.publication);
    if (home.home && part.ranked.length < 120 && !part.ranked.some(row => row.target === home.home))
      part.ranked.push({kind: 'directory', category: 'publication', rank: part.ranked.length + 1, title: home.pub, avatar: home.logo,
        text: words(item.publication.hero_text, 200), author: words(item.user?.name ?? item.publication.author_name, 120), target: home.home});
  }
  for (const group of offered) for (const {user} of group.filter((item: Json) => item?.user))
    if (/^[\w.-]{1,80}$/.test(user.handle ?? '') && Number.isInteger(user.id) && part.people.size < 120)
      part.people.set(String(user.id), user.handle);
  // The first answer can say that there is nothing. One that holds something this can't read doesn't say so.
  // Suggestions come wrapped, so the people inside count and not the wrappers.
  part.empty = !further && !next && part.more !== true && !part.people.size && !part.ranked.length &&
    (board ? !items!.length && /leaderboard|categor|rank|recommended/i.test(url.pathname) :
      offered.length > 0 && (items ?? []).every(item => Array.isArray(item?.userSuggestions)) && offered.every(group => !group.length));
  // Only the site's own last page proves that a feed is empty or has ended.
  if (feed) part.feed = {read: further || items!.length > 0, end: !part.next};
  listing.parts.set(url.pathname, part);
}

/** What the lists of this visit hold. Nothing from an earlier visit to the same page comes back. */
const partsOf = (path: string) => listing?.visit === route && listing.path === path ? [...listing.parts.values()] : [];
/**
 * The one list a page shows, with its own word on whether it goes on. Substack can ask for others beside it, such as a
 * short recommendation, and those neither add rows nor continue it. A page of one kind shows only a ranking of that kind,
 * and one whose topic is known only the ranking with that number and kind, whichever answer came last.
 */
function listOf(path: string, wanted = '') {
  const kind = boardPath.test(path) ? boardKinds[path.split('/')[3] ?? ''] : undefined;
  const fits = (part: Part) => path === suggestionsPath ? /\/user-suggestions$/.test(part.list) :
    !boardPath.test(path) ? /\/reads$/.test(part.list) :
    part.board && (wanted ? rankingOf(part) === wanted : !kind || rankingOf(part)?.split('/')[1] === kind);
  return partsOf(path).filter(fits).sort((a, b) => Number(wholeLists.test(a.list)) - Number(wholeLists.test(b.list)) || b.sent - a.sent)[0];
}
/** The number of the topic and the kind of ranking, as Substack's own request for the rows named them. */
const rankingOf = (part?: Part) => part?.list.match(pageLists)?.[1];
const goesOn = (path: string) => listOf(path)?.more === true;

function suggested(path: string) {
  const parts = path === suggestionsPath ? [listOf(path)].filter(part => !!part) : partsOf(path);
  return [...new Map(parts.flatMap(part => [...part.people]))].slice(0, 120).map(([id, handle]): Json => {
    const person = people.get(id) ?? {};
    return {kind: 'directory', category: 'profile', title: person.name || '@' + handle, text: person.bio ?? '',
      avatar: person.face ?? '', target: '/@' + handle, person: id, follows: person.follows};
  });
}

/** Learns a like, restack or follow the person made on the site itself. Returns whether it was news. */
function accept(url: string, method: string, sent: number, request?: string) {
  if (sent < readerSince) return false;
  const path = new URL(url).pathname;
  const on = method === 'POST';
  const reaction = path.match(/^\/api\/v1\/(comment|post)\/(\d+)\/reaction$/);
  if (reaction) return toggle((reaction[1] === 'post' ? 'p-' : 'c-') + reaction[2], 'liked', on, sent);
  if (path === '/api/v1/restack/feed' && request) {
    const body = JSON.parse(request);
    const key = body.commentId ? 'c-' + body.commentId : body.postId ? 'p-' + body.postId : '';
    return !!key && toggle(key, 'restacked', on, sent);
  }
  const follow = path.match(/^\/api\/v1\/feed\/(\d+)\/follow$/);
  const person = follow && people.get(follow[1]);
  if (!person || outdated(person, 'follows', sent)) return false;
  person.follows = on;
  person.followsAt = sent;
  return true;
}

function toggle(key: string, name: string, on: boolean, sent: number) {
  const fact = facts.get(key) ?? {}, total = choices[name];
  if (outdated(fact, name, sent)) return false;
  if (typeof fact[total] === 'number' && fact[name] !== on) fact[total] = Math.max(0, Number(fact[total]) + (on ? 1 : -1));
  fact[name] = on;
  fact[name + 'At'] = sent;
  facts.set(key, fact);
  return true;
}

/**
 * An answer about a note leaves out the reader's like when there is none, which alone could mean that it wasn't said.
 * The note's own button settles it. Substack marks a liked one with a class, and says nothing in words.
 */
function unliked(card: Element, key: string): {liked?: boolean} {
  const fact = facts.get(key);
  if (!fact || 'liked' in fact || typeof fact.likes !== 'number' || 'likedAt' in fact) return {};
  const buttons = [...card.querySelectorAll('button[aria-label="Like"]')].filter(button => button.closest('[data-entity-key]') === card);
  if (buttons.length !== 1 || !buttons[0].className) return {};
  return [buttons[0], ...buttons[0].querySelectorAll('[class]')].some(part => activeMark(part.getAttribute('class') ?? '')) ? {} : {liked: false};
}

// A Like must belong to an identified item. A toolbar near a post, or the page URL, is not a binding.
const heart = 'button:is([aria-label="Like"],[aria-label="Unlike"])';
// A count can also open the list of people. Only an explicit pressed toggle in the post action bar qualifies.
const postHeart = 'button:is([aria-label="Like"],[aria-label="Unlike"],[aria-label="Like post"],[aria-label="Unlike post"],' +
  '.post-ufi [aria-pressed][aria-label$=" Like"],.post-ufi [aria-pressed][aria-label$=" Likes"])';

// A progress bar, color pulse or transform does not change the fields that the reader uses.
function layoutStyles(value: string | null) {
  return value?.match(/(?:^|;)\s*(?:display|visibility|content-visibility)\s*:[^;]*/gi)?.join(';') ?? '';
}
// Keep hidden candidates in this list. A visible card can gain a body, link or poll independently.
const layoutItems = [
  '[data-entity-key]', '[role="tablist"]', '[role="tab"]', 'a.reader2-inbox-post', ...noteBodies,
  '[data-entity-key] ' + attachedLink, timeSelector, pollGroups, ':is(' + pollGroups + ') :is(' + pollOptions + ')',
  ':is([data-entity-key],.reader2-page-body) a:is([href*="/@"],[href*="/profile/"])',
  'a[href*="/inbox/podcasts/"]', 'article .available-content .body.markup', 'article :is(.post-subtitle,.subtitle)',
  'button[aria-label="Comment"]', postHeart, permalink, viewer,
].join(',');
// Losing a selector can also drop an item or change its access without a visibility change.
const readerClasses = new Set([
  'FeedProseMirror', 'reader2-inbox-post', 'reader2-page-body', 'post-ufi', 'post-header', 'available-content',
  'body', 'markup', 'paywall', 'paywall-jump', 'comments-page', 'comment', 'comment-anchor', 'comment-body',
  'comment-content', 'comment-author-name', 'comment-input-form', 'post-subtitle', 'subtitle',
]);
function classRoles(value: string) {
  return value.split(/\s+/).filter(name => readerClasses.has(name) ||
    /(?:feedCommentBody|permalinkHeader|modalViewer|lockedInput|searchResultRow|body)-/.test(name)).join(' ');
}
function activeMark(value: string) {
  return /(?:^|\s)active-/.test(value);
}

/** A post can put its actions inside the article or in a sibling toolbar in the same single-post viewer. */
function articleHeart(container: HTMLElement, button: HTMLButtonElement, key: string) {
  const article = container.tagName === 'ARTICLE' ? container : container.querySelector<HTMLElement>('article');
  if (!article || container !== article && container.querySelectorAll('article').length !== 1 ||
      article.querySelector('article') || button.closest('.comments-page,[data-comment-id],aside,[role="menu"]')) return false;
  const bodies = article.querySelectorAll('.available-content .body.markup');
  if (bodies.length !== 1 || !onView(bodies[0])) return false;
  const ids = new Set<string>();
  for (const part of [container, article]) {
    if (part.dataset.postId) ids.add('p-' + part.dataset.postId);
    if (part.dataset.entityKey) ids.add(part.dataset.entityKey);
  }
  const header = article.querySelector<HTMLElement>('header,.post-header');
  if (header?.dataset.postId) ids.add('p-' + header.dataset.postId);
  const direct = button.closest<HTMLElement>('[data-post-id]');
  if (direct?.dataset.postId && article.contains(direct)) ids.add('p-' + direct.dataset.postId);
  for (const link of header?.querySelectorAll<HTMLAnchorElement>('a[href]') ?? []) {
    if (link.closest('aside,blockquote,.body.markup,[hidden],[aria-hidden="true"]')) continue;
    const publication = publicationPost(link), number = postNumber(link);
    if (publication) ids.add(entity(inboxRoutes.get(publication)) || '?');
    if (number) ids.add('p-' + number);
  }
  if (ids.size !== 1 || !ids.has(key)) return false;
  if (article.contains(button)) return true;
  if (!container.matches(viewer) || button.closest(viewer) !== container) return false;
  // A sibling button must share the post's own action row with the documented Comment control.
  // Never walk past the toolbar into an ancestor that also contains the article or another item.
  for (let group = button.parentElement; group && group !== container; group = group.parentElement) {
    if (group.contains(article) || group.querySelector('article,.comments-page,[data-comment-id],[data-entity-key]')) return false;
    const comments = group.querySelectorAll('button[aria-label="Comment"]');
    if (comments.length === 1 && onView(comments[0])) return true;
  }
  return false;
}
let likeNetwork = false;
const controls = new WeakMap<HTMLButtonElement, {visit: typeof route; key: string; id: string; owner: string; card: HTMLElement}>();
type LikeOwner = 'feed' | 'note' | 'reply' | 'post';
function likeControl(card: HTMLElement, target: string, kind: LikeOwner = 'feed') {
  const key = entity(target);
  if (!likeNetwork || !/^[cp]-[1-9]\d{0,17}$/.test(key) ||
      (kind === 'feed' && card.dataset.entityKey !== key) ||
      (card.dataset.entityKey && card.dataset.entityKey !== key) ||
      card.parentElement?.closest('[data-entity-key]') || card.querySelector('[data-entity-key]') ||
      card.closest('article header,aside,blockquote,form,[hidden],[inert],[aria-hidden="true"]')) return;
  const modal = card.closest('[role="dialog"]');
  if (kind === 'feed' && modal) return;
  if (kind === 'reply' && (card.dataset.commentId !== key.slice(2) ||
      card.querySelector('[data-comment-id]') || card.querySelectorAll('.FeedProseMirror').length !== 1)) return;
  let locator = kind === 'post' ? postHeart : heart;
  let buttons = card.querySelectorAll<HTMLButtonElement>(locator);
  if (kind === 'post' && buttons.length > 1) {
    // Header and footer bars can repeat. Never choose a button by order or count.
    locator = ':is(header,.post-header) .post-ufi ' + postHeart;
    buttons = card.querySelectorAll<HTMLButtonElement>(locator);
    if (buttons.length !== 1 || !buttons[0].closest('article') || buttons[0].closest('.available-content')) return;
  }
  const button = buttons[0], fact = facts.get(key);
  if (buttons.length !== 1 || !fact || (!button.className && !button.hasAttribute('aria-pressed')) ||
      button.closest('[role="dialog"]') !== modal ||
      button.closest('a,form,blockquote,[hidden],[inert],[aria-hidden="true"],[aria-disabled="true"],.FeedProseMirror,.body.markup,.comment-content') ||
      button.matches(':disabled') || !onView(button)) return;
  const note = key.startsWith('c-');
  // Discard contradictory IDs, quoted items, and article previews with their own controls.
  for (const part of [card, button, button.closest('[data-comment-id],[data-post-id]')]) {
    if (part && (part.hasAttribute(note ? 'data-post-id' : 'data-comment-id') ||
        (part.getAttribute(note ? 'data-comment-id' : 'data-post-id') ?? key.slice(2)) !== key.slice(2))) return;
  }
  if (kind === 'post') {
    if (!articleHeart(card, button, key)) return;
  } else {
    const items = new Set<string>();
    for (const link of card.querySelectorAll<HTMLAnchorElement>('a[href]')) {
      if (link.closest('.FeedProseMirror,.body.markup,blockquote,[hidden],[aria-hidden="true"]')) continue;
      const post = publicationPost(link);
      if (link.origin === 'https://substack.com' && notePath.test(link.pathname)) items.add(link.pathname);
      else if (postNumber(link)) items.add('/home/post/p-' + postNumber(link));
      else if (post) items.add(inboxRoutes.get(post) || '?');
    }
    if (items.size !== 1 || !items.has(target)) return;
  }
  const label = button.getAttribute('aria-label') ?? '';
  const counted = /^\d[\d,.KM]* Likes?$/.test(label);
  if (!/^(?:Unlike|Like)(?: post)?$/.test(label) && !counted) return;
  if (counted && (kind !== 'post' || typeof fact.liked !== 'boolean' || !button.closest('.post-ufi'))) return;
  const active = /^Unlike\b/.test(label) || [button, ...button.querySelectorAll('[class]')].some(
    part => activeMark(part.getAttribute('class') ?? ''));
  const pressed = button.getAttribute('aria-pressed');
  if (pressed !== null && pressed !== 'true' && pressed !== 'false' || active && pressed === 'false') return;
  const marked = active || pressed === 'true';
  // Only the observed feed layout treats an omitted reaction plus an inactive button as unliked.
  const absent = (kind === 'feed' || pressed === 'false') && typeof fact.likes === 'number' && !('likedAt' in fact) && !marked;
  const on = fact.liked ?? (absent ? false : undefined);
  if (typeof on !== 'boolean' || on !== marked) return;
  let token = controls.get(button);
  if (!token || token.visit !== route || token.key !== key || token.owner !== reader || token.card !== card) {
    token = {visit: route, key, id: crypto.randomUUID(), owner: reader, card};
    controls.set(button, token);
  }
  return {button, on, token: token.id, locator};
}

// A permalink can leave the old feed mounted underneath it. Scope the lookup to this layer every time.
function findLike(doc: Document, target: string) {
  const key = entity(target), here = doc.location.pathname;
  if (!/^[cp]-[1-9]\d{0,17}$/.test(key)) return;
  let selector = '[data-entity-key="' + key + '"]', kind: LikeOwner = 'feed';
  if (notePath.test(here)) {
    if (here === target) { kind = 'note'; selector = permalink; }
    else if (notePath.test(target)) {
      kind = 'reply';
      selector = '[data-comment-id="' + key.slice(2) + '"]';
    } else return;
  } else if (entity(here)) {
    if (here !== target || !key.startsWith('p-')) return;
    kind = 'post';
    selector = doc.querySelector(viewer + ' article') ? viewer : 'article';
  }
  const owners = doc.querySelectorAll<HTMLElement>(selector);
  if (owners.length !== 1 || !onView(owners[0])) return;
  const card = owners[0];
  if ([...doc.querySelectorAll('dialog[open],[aria-modal="true"]')].some(modal => !modal.contains(card))) return;
  if (kind === 'reply') {
    const headers = doc.querySelectorAll(permalink);
    if (headers.length !== 1 || !headers[0].parentElement?.contains(card) || headers[0].contains(card) ||
        ![...headers[0].querySelectorAll<HTMLAnchorElement>('a[href]')].some(link =>
          link.origin === 'https://substack.com' && link.pathname === here && !link.closest('.FeedProseMirror'))) return;
  }
  const found = likeControl(card, target, kind);
  if (!found) return;
  const exact = selector + ' ' + found.locator;
  const matches = doc.querySelectorAll(exact);
  if (matches.length === 1 && matches[0] === found.button) return {...found, selector: exact};
}

type Like = {target: string; submissionId: string; attemptId: string; owner: string; on: boolean;
  started: number; result?: {accepted: boolean; revision: string}};
const likes = new Map<string, Like>();
let likeRevision = 0;

function recordLike(doc: Document, request: Like, accepted: boolean) {
  if (request.result || likes.get(request.target) !== request || request.owner !== owner(doc)) return;
  request.result = {accepted, revision: String(++likeRevision)};
}

// A status, a new count or a filled heart is not a receipt. Match the known endpoint, operation,
// item and dispatch window, then require the server's explicit result for that request.
function likeResponse(doc: Document, path: string, method: string, sent: number, body: string) {
  const match = path.match(/^\/api\/v1\/(comment|post)\/(\d+)\/reaction$/);
  if (!match) return false;
  const request = likes.get((match[1] === 'post' ? 'p-' : 'c-') + match[2]);
  if (!request || request.result || (method === 'POST') !== request.on) return false;
  if (!(sent >= request.started && sent < request.started + 10000)) return true;
  if (typeof body !== 'string' || body.length > 16000) return true;
  let reply;
  try { reply = JSON.parse(body); } catch { return true; }
  if (!reply || typeof reply !== 'object' || reply.error || reply.errors || typeof reply.success !== 'boolean') return true;
  const id = reply[match[1] + '_id'];
  if (id !== undefined && String(id) !== match[2]) return true;
  if ('reaction' in reply && Boolean(reply.reaction) !== request.on) return true;
  recordLike(doc, request, reply.success);
  return !reply.success || request.owner !== owner(doc);
}

function likeEvidence(doc: Document, args: unknown) {
  const {target, submissionId, attemptId} = (args || {}) as Json;
  const request = likes.get(target);
  if (request && request.owner === owner(doc) && request.submissionId === submissionId && request.attemptId === attemptId) {
    // A new, independent item read can settle a toggle when the change response was empty.
    const fact = facts.get(target);
    if (fact?.liked === request.on && Number(fact.likedAt) > request.started &&
        Number(fact.likedAt) < request.started + 10000 && Number(fact.at) === Number(fact.likedAt))
      recordLike(doc, request, true);
    if (request.result) return {target, submissionId, attemptId, ...request.result};
  }
  return {revision: String(likeRevision)};
}

/** Wakes the readers after a reply that may not change the document. */
function refreshReaders(doc: Document) {
  doc.documentElement.setAttribute('data-facts', String((Number(doc.documentElement.getAttribute('data-facts')) || 0) + 1));
}

/**
 * Whether the page shows this item. A part of the page that is put away counts as hidden. A dialog can put away the whole
 * page behind it, and that says nothing about its parts.
 */
function onView(item: Element) {
  const off = item.closest('[hidden],[inert],[aria-hidden="true"]'), main = item.closest('main,[role="main"]');
  if (off && (!main || !off.contains(main))) return false;
  if (item.getClientRects().length > 0 && getComputedStyle(item).visibility === 'visible') return true;
  for (const child of item.children)
    if (child.getClientRects().length > 0 && getComputedStyle(child).visibility === 'visible') return true;
  return false;
}

/** What is chosen in each row of tabs with this name. One that has no single choice says nothing, and then none does. */
function chosen(main: Element | null, label: string): string[] {
  const names = [...main?.querySelectorAll<HTMLElement>(`[role="tablist"][aria-label="${label}"]`) ?? []]
    .filter(onView)
    .map(list => [...list.querySelectorAll('[role="tab"][aria-selected="true"]')].map(tab => tab.textContent?.trim().slice(0, 80) ?? ''));
  return names.every(name => name.length === 1 && name[0]) ? names.flat() : [];
}

function extract(doc: Document, profile: string, visible: number, wanted = '') {
  bindReader(profile);
  const limit = visible + 1;
  const pathname = doc.location.pathname;
  onRoute(routeKey(doc.location), 0); // Notes the change of page as early as anything here looks.
  const filter = new URLSearchParams(doc.location.search).get('searching');
  const directory = pathname.startsWith('/search/') && filter && ['profile','publication','podcast'].includes(filter);
  if (pathname.startsWith('/search/') && filter && !directory && filter !== 'all_posts')
    return JSON.stringify({ path: pathname + doc.location.search, unsupported: true });
  const posts = pathname.startsWith('/search/') && filter === 'all_posts';
  // Found posts can be narrowed by who wrote them and when. Other values are Substack's defaults.
  const query = new URLSearchParams(doc.location.search);
  const narrowed = posts ? (query.get('filter') === 'subscribed' ? '&filter=subscribed' : '')
    + (/^(day|week|month|year)$/.test(query.get('dateRange') ?? '') ? '&dateRange=' + query.get('dateRange') : '') : '';
  const path = posts || directory ? pathname + '?searching=' + filter + narrowed : plain(pathname);
  const activityBadge = !!doc.querySelector('a[href="/activity"][data-unread="true"],a[href="/activity"] [aria-label="Unread"]');
  const data = { path, activityBadge, source: '', offlineText: '', rows: [] as object[], more: false, overflow: false, truncated: false, empty: '', media: '', closed: false, profile };
  // Shows and collections beside a list of episodes. They are counted apart, so neither takes the other's place.
  const shows: Json[] = [];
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
          mention: category === 'Replies' && /\bmentioned\b/i.test(title), ...timestamp(node), ...face(node),
          ...(lines.length > (activity ? 2 : 1) ? {detail: lines.slice(activity ? 2 : 1).join('\n').slice(0, 300)} : {})});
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
    const mine = '/' + path.split('/')[1] === profile;
    const seen = new Set<string>();
    for (const link of panel.querySelectorAll<HTMLAnchorElement>('a[href]')) {
      if (link.protocol !== 'https:' || link.username || link.password || link.pathname !== '/' ||
          link.origin === doc.location.origin || seen.has(link.origin) || !link.parentElement?.querySelector(':scope > button')) continue;
      const lines = link.innerText.split('\n').map(s => s.trim()).filter(Boolean);
      const title = lines.shift()?.slice(0, 140);
      if (!title) continue;
      seen.add(link.origin);
      data.rows.push({kind: 'directory', category: 'publication', title, target: link.origin + '/',
        text: lines.join('\n').slice(0, 450), external: true,
        ...(mine ? subscription(link.origin, personOf(profile.slice(2))?.id) : {})});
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
  // The first paint can be the only one. Index the document's own canonical post IDs before
  // deciding whether its Inbox and article links have to leave the reader.
  readFacts(doc);
  const self = personOf(profile.slice(2));
  if (self?.name || self?.face) Object.assign(data, {me: {name: self.name, face: self.face,
    ...(self.home === undefined ? {} : {pub: self.pub, logo: self.logo, home: self.home, subscribers: self.subscribers})}});
  if (pathname !== path && topicPath.test(pathname)) {
    // The new address can stay for a moment while another topic is drawn, so the page has to name its topic itself.
    const [topic, ...others] = new Set(chosen(main, 'Categories'));
    if (!topic || others.length) return JSON.stringify({...data, unconfirmed: true});
    Object.assign(data, {topic});
  }
  const body = doc.querySelector('article .available-content .body.markup');
  const media = doc.querySelectorAll('article video,article audio');
  if (media.length === 1 && /^\/(home|inbox)\/post\//.test(path)) {
    data.media = media[0].tagName === 'VIDEO' ? 'Video' : 'Audio';
    data.rows.push({kind: 'player', text: data.media});
  }
  if (person?.[1] === 'reads') {
    data.overflow = goesOn(path);
    // Without Substack's own word that the list ended, nobody can say how long it is.
    if (listOf(path)?.more === false && data.rows.length < limit) Object.assign(data, {whole: true});
  } else if (person?.[1] === 'posts') {
    data.overflow = true;
  } else if (notePath.test(path)) {
    data.closed = discussion(doc, path, data.rows) ?? true;
    data.overflow = true;
  } else if (body && /^\/(home|inbox)\/post\//.test(path)) {
    articleRows(body, data.rows);
    data.source = articleSource(body);
    // A header can also link to another post. Only Substack's own answer says that both addresses are this one.
    const number = path.match(/^\/(?:home|inbox)\/post\/(?:p-)?(\d+)$/)?.[1];
    if (data.source && number && inboxRoutes.get(data.source) === '/home/post/p-' + number) Object.assign(data, {same: true});
    data.offlineText = publicText(doc,body as HTMLElement,data.source);
    const thread = doc.querySelector(threadSelector);
    data.closed = !!thread && (thread.matches('[data-comments-disabled="true"]') ||
      !!thread.querySelector('[data-comments-disabled="true"]'));
    // The box for writing is there, and its button says that this account can't use it.
    const writing = thread?.querySelector('form.comment-input-form');
    if (writing?.querySelector('button[class*="lockedInput-"]')) Object.assign(data, {locked: true});
    // Only an actual box says that this account may write where others need to pay.
    else if (writing?.querySelector('textarea:not([disabled]),[contenteditable="true"]')) Object.assign(data, {open: true});
    // Access and completeness cannot be inferred from the last visible paragraph.
    data.overflow = true;
  } else if (directory && filter) {
    directoryResults(doc, filter, data.rows, limit);
  } else if (posts || path.startsWith('/inbox')) {
    const seen = new Set<string>();
    // Only what is surely the paid list counts there. Shows may belong to the view that was left.
    const paid = path === paidEpisodesPath ? paidEpisodes(doc) : undefined;
    if (path.startsWith('/inbox/podcasts') && path !== paidEpisodesPath) {
      const links = (main ?? doc).querySelectorAll<HTMLAnchorElement>('a[href*="/inbox/podcasts/"]');
      for (const link of links) {
        const target = link.pathname;
        if (link.origin !== 'https://substack.com' || link.username || link.password ||
            !/^\/inbox\/podcasts\/(show|see-all)\/[a-zA-Z0-9_-]{1,128}$/.test(target) ||
            target === path || seen.has(target) || !link.getClientRects().length ||
            link.closest('[hidden],[inert],[aria-hidden="true"]')) continue;
        const title = (link.innerText.trim() || link.getAttribute('aria-label') ||
          link.querySelector('img')?.alt || '').trim().slice(0, 160);
        // A link that only says "See all" names no show.
        if (!title || /^see (?:all|more)$/i.test(title)) continue;
        seen.add(target);
        shows.push({kind: 'directory', title, category: target.includes('/show/') ? 'show' : 'collection',
          target, external: false, ...artwork(link)});
        if (shows.length >= limit) break;
      }
    }
    // One list can hold both kinds of link, and a card can change from one to the other. They are read together in the
    // order of the list, so the first card of a post counts and a hidden one takes no place.
    const column = path === paidEpisodesPath ? paid?.part : doc.querySelector('.reader2-page-body') ?? main ?? doc;
    const audio = path.startsWith('/inbox/podcasts') || path === '/inbox/media';
    const addressed = path.startsWith('/inbox') && !path.startsWith('/inbox/podcasts');
    if (paid?.unclear) Object.assign(data, {unclear: true});
    for (const link of paid ? [] : column?.querySelectorAll<HTMLAnchorElement>(
        'a[href*="/post/"]' + (addressed ? ',a.reader2-inbox-post[href]' : '')) ?? []) {
      if (data.rows.length >= limit) break;
      if (link.closest('aside,nav,[hidden],[aria-hidden=true]')) continue;
      const number = postNumber(link);
      let card: HTMLElement = link, key = number, kind = audio ? 'episode' : 'post', target = '/home/post/p-' + number, source, disputed = false;
      if (number) {
        if (seen.has(key)) continue;
        for (let depth = 0; card.parentElement && depth < 4 && (card.innerText || '').trim().length < 12; depth++) {
          if ([...card.parentElement.querySelectorAll<HTMLAnchorElement>('a[href*="/post/"]')]
            .some(other => other.pathname !== link.pathname)) break;
          card = card.parentElement;
        }
      } else {
        if (!addressed || link.protocol !== 'https:' || link.username || link.password || !/^\/p\/[^/]+$/.test(link.pathname)) continue;
        const url = link.origin + link.pathname, known = inboxRoutes.get(url);
        key = known?.split('p-').pop() || url;
        if (url.length > 2048 || seen.has(key)) continue;
        if (!known) kind = 'publication';
        disputed = known === '';
        target = known || url;
        source = publicationPost(link);
      }
      const text = (card.innerText || card.textContent || '').trim();
      if (text.length < (number ? 4 : 1)) continue;
      seen.add(key);
      data.rows.push({kind, text: text.slice(0, 500), seconds: audio ? episodeSeconds(text) : 0,
        ...inboxInfo(card,path), ...postIdentity(card), ...timestamp(card), ...artwork(card), ...(number ? {} : {source}), ...(disputed ? {disputed} : {}), target});
    }
    if (column && !data.rows.length && !shows.length) {
      const messages: Record<string,string> = {
        '/inbox/paid': 'You’re all caught up.',
        '/inbox/saved': 'You’re all caught up.',
        '/inbox/podcasts/latest': 'New episodes from shows you subscribe to show up here.',
        [paidEpisodesPath]: 'No paid episodes',
        '/inbox/podcasts/saved': 'Nothing saved yet',
      };
      const empty = messages[path];
      // The sentence has to stand by itself in the list. The same words inside a card, or below cards that could not be
      // read, don't say that the list is empty.
      const said = paid ? paid.empty : (column as HTMLElement).innerText?.split('\n').some(line => line.trim() === empty);
      if (empty && said &&
          ![...column.querySelectorAll<HTMLElement>('a[href*="/post/"],a[href*="/p/"]')].some(link =>
            link.getClientRects().length && !link.closest('aside,nav,[hidden],[aria-hidden=true]'))) data.empty = empty;
    }
  } else if (boardPath.test(path) || path === suggestionsPath) {
    const list = listOf(path, wanted);
    data.rows = (path === suggestionsPath ? suggested(path) : list?.ranked ?? []).slice(0, limit);
    data.overflow = data.rows.length > 0 && list?.more === true;
    if (boardPath.test(path)) Object.assign(data, {ranking: rankingOf(list) ?? ''});
    // Said outright, so the last copy of a list that has since emptied isn't shown again.
    if (!data.rows.length && list?.empty)
      data.empty = path === suggestionsPath ? 'Substack has nobody to suggest now' : 'Nothing is ranked here now';
  } else if (person || feedPath.test(path) || path === '/explore' || path.startsWith('/search/')) {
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
    // The topic was named inside the page's own part, so its cards come from there too.
    for (const item of ((person || pathname !== path) && main ? main : doc).querySelectorAll<HTMLElement>('[data-entity-key]')) {
      const key = item.dataset.entityKey || '';
      // One that isn't shown can belong to the list before, and mustn't stand in for the same card further down.
      if (!/^[cp]-\d+$/.test(key) || seen.has(key) || !onView(item)) continue;
      const post = key.startsWith('p-');
      const link = [...item.querySelectorAll<HTMLAnchorElement>('a[href*="/note/"]')].find(a =>
        a.origin === 'https://substack.com' && notePath.test(a.pathname) && a.pathname.endsWith('/' + key) && belongsTo(item, a));
      const target = post ? '/home/post/' + key : link?.pathname;
      if (!target) continue;
      const attribution = post ? postIdentity(item) : byline(item, target);
      const author = attribution.author;
      const linked = attachedPost(item);
      const preview = post && linked.address ? linked.links.find(link => link.textContent?.trim()) : undefined;
      const own = post ? preview : noteBody(item);
      const card = own ?? item;
      const nested = !!card.querySelector('[data-entity-key]');
      // A textless outer card must not borrow the nested author's body or the attached article's title.
      const text = nested || !post && !own && linked.links.length ? '' : card.innerText || card.textContent || '';
      const lines = text.split('\n').map(s => s.trim())
        .filter(s => s && s !== author && !/^(Subscribe|Follow|\d+[smhdw]?|[\d,.]+[KM]?)$/.test(s));
      const image = linked.links.length ? linked.address ? linked.links.map(artwork).find(found => found.src) ?? {} : {} : artwork(item);
      const poll = post ? undefined : pollPreview(item, item);
      if (!lines.length && poll) lines.push('Poll');
      if (!lines.length && image.src && !linked.links.length) lines.push(image.alt || 'View image');
      if (!lines.length && (nested || linked.links.length)) lines.push(post ? 'View post' : 'View note');
      if (!lines.length) continue;
      seen.add(key);
      const attached = !post && linked.address ? attachment(linked) : {};
      const control = likeControl(item, target);
      data.rows.push({...attached, ...image, poll: !!poll, ...(poll ? {choices: poll.options, ended: poll.closed} : {}),
        source: post ? linked.address : '', kind: post ? 'post' : 'note', ...attribution, ...(control ? {liked: control.on} : unliked(item, key)),
        ...(control ? {likeControl: control.token} : {}), target, text: lines.join('\n').slice(0,600)});
      if (data.rows.length >= limit) break;
    }
  }
  for (const row of [...data.rows, ...shows]) enrich(row);
  const feeds = partsOf(path).flatMap(part => part.feed ?? []);
  const ended = feeds.length > 0 && feeds.every(feed => feed.end), read = feeds.some(feed => feed.read);
  if (feedPath.test(path) && partsOf(path).length) {
    const near = suggested(path).filter(person => !person.follows).slice(0, 12);
    if (near.length) Object.assign(data, {people: near});
    if (ended && read) Object.assign(data, {end: true});
    if (ended && !read && !data.rows.length) data.empty = 'You have nothing here yet';
  }
  if (person && ended && !read && !data.rows.length) data.empty = 'There is nothing on this tab.';
  const about = facts.get(entity(path)) ?? (person && personOf(path.split('/')[1].slice(1)));
  if (about) {
    const {at, ...known} = about;
    const control = entity(path) && data.rows.length ? findLike(doc, path) : undefined;
    if (control) Object.assign(known, {likeControl: control.token, liked: control.on});
    Object.assign(data, {about: person && blocks?.has(Number(about.id)) ? {...known, blocked: true} : known});
  }
  // Offer continuation only when the signed-in document contains another row.
  if (!notePath.test(path) && !/^\/(home|inbox)\/post\//.test(path) && (data.rows.length > visible || shows.length > visible)) {
    data.rows.splice(visible);
    shows.splice(visible);
    data.more = visible < 120;
    // Rows that are here already say nothing about more on the site, until this page can't show them.
    if (!data.more) data.overflow = true;
    delete (data as {end?: boolean}).end;
  }
  // Episodes first. What the site adds late to its shows moves none of them.
  data.rows.push(...shows);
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
    setLiked({document: doc}, args) {
      const {target, submissionId, attemptId, item, on, source} = args;
      const account = owner(doc);
      if (!account || account !== reader || doc.location.origin !== 'https://substack.com' ||
          typeof on !== 'boolean' || typeof item !== 'string' || !/^[cp]-[1-9]\d{0,17}$/.test(target) ||
          entity(item) !== target || plain(doc.location.pathname) !== source) throw new Error('Item moved');
      const initial = findLike(doc, item);
      if (!initial || initial.token !== args.control) throw new Error('No verified Like control');
      if (initial.on === on) return {satisfied: true};
      let request: Like | undefined;
      return {
        steps: [{op: 'click', target: {css: initial.selector}, timeoutMs: 2200}],
        guard(element: Element | null, completed: number) {
          if (completed || request || !element || element !== initial.button || account !== owner(doc) ||
              doc.location.origin !== 'https://substack.com' || plain(doc.location.pathname) !== source) return false;
          const now = findLike(doc, item);
          if (now?.button !== element || now.token !== initial.token || now.selector !== initial.selector || now.on === on) return false;
          request = {target, submissionId, attemptId, owner: account, on, started: Date.now()};
          likes.set(target, request);
          if (likes.size > 128) likes.delete(likes.keys().next().value!);
          return true;
        },
        until: () => !!request && (!!request.result || Date.now() - request.started > 3600),
      };
    },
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
    stayOf(doc); // Before anything of the site's can change it.
    if (doc.location.pathname + doc.location.search === '/?from=sign-in') finishSignIn(doc);
    const silenceHidden = () => { if (doc.hidden) pauseLocal(doc); };
    doc.addEventListener('visibilitychange', silenceHidden);
    const press = (event: Event) => { if (event.isTrusted) touched = Date.now(); };
    doc.addEventListener('click', press, true);
    doc.addEventListener('keydown', press, true);
    doc.addEventListener('play', event => {
      silenceHidden();
      const item = event.target;
      if (!(item instanceof HTMLMediaElement)) return;
      for (const old of played) if (old.paused && !old.isConnected) played.delete(old);
      played.add(item);
      // One press on the page is one start.
      if (Date.now() - touched < 5000) tapped = item;
      else if (tapped === item) tapped = undefined;
      touched = 0;
    }, true);
    doc.addEventListener('playing', event => {
      const item = event.target;
      if (!(item instanceof HTMLMediaElement) || !item.closest('article') || doc.hidden ||
          !item.currentSrc || item.remote?.state === 'connected') return;
      const account = owner(doc);
      if (!account) { resumable = undefined; return; }
      // A buffer refill or seek can fire playing again for the same episode.
      if (resumable?.item === item && resumable.source === item.currentSrc && resumable.account === account &&
          resumable.route === doc.location.pathname) { resumable.from = item.currentTime; return; }
      resumable = {item, source: item.currentSrc, key: crypto.randomUUID(), route: doc.location.pathname, account,
        from: item.currentTime};
    }, true);
    doc.addEventListener('emptied', event => {
      if (resumable?.item === event.target) resumable = undefined;
    }, true);
    page.net.holdMedia(true);
    followRoute(doc);
    likeNetwork = page.net.supported;
    if (page.net.supported) {
      page.net.tap(['/api/v1/'], response => {
        const url = new URL(response.url);
        if (url.origin !== 'https://substack.com' || response.status < 200 || response.status > 299) return;
        bindReader(owner(doc));
        if (response.method === 'GET') {
          if (response.body.length > 2000000 || !/^\s*[{[]/.test(response.body)) return;
          const reply = JSON.parse(response.body);
          learn(reply, Number(response.sentAt));
          if (Number(response.sentAt) < readerSince) return;
          learnList(doc, url, reply, Number(response.sentAt));
          if (url.pathname === '/api/v1/blocks/ids' && Array.isArray(reply.blocks)) blocks = new Set(reply.blocks);
        } else if (response.method === 'POST' || response.method === 'DELETE') {
          if (likeResponse(doc, url.pathname, response.method, Number(response.sentAt), response.body)) return;
          if (!accept(response.url, response.method, Number(response.sentAt), response.requestBody)) return;
        } else return;
        refreshReaders(doc);
      }, {requestBody: true});
    }
    if (page.net.supported && location.pathname.startsWith('/inbox')) {
      const route = location.pathname;
      page.net.tap(['/api/v1/inbox/', '/api/vn/inbox/'], response => {
        if (location.pathname !== route || response.status !== 200 || response.method !== 'GET') return;
        if (Number(response.sentAt) >= readerSince && new URL(response.url).origin === 'https://substack.com' &&
            response.body.length <= 2000000) indexInbox(response.body);
      });
    }
  },
  controls: {
    // Check the mounted document without navigating, clicking or returning any content.
    checkSite(args: {route: string}, doc: Document) {
      if (doc.location.origin !== 'https://substack.com' || args.route.split('?')[0] !== plain(doc.location.pathname))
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
      if (page.truncated || page.unclear) return {status: 'partial'};
      if (page.rows?.some((row: {kind: string}) => !['actions','byline','title','deck','hr'].includes(row.kind)))
        return {status: 'readable'};
      // A blank list may be empty or still loading. Only report a possible
      // layout change if visible site content failed to produce reader rows.
      const area = doc.querySelector<HTMLElement>('main,[role="main"]');
      if (doc.readyState !== 'complete' || !area?.getClientRects().length || !area.innerText.trim())
        return {status: 'unknown'};
      return {status: 'unrecognized'};
    },
    canWrite(_args: Record<string, never>, doc: Document) {
      return doc.location.origin === 'https://substack.com' && doc.location.pathname === '/' && !!owner(doc) &&
        doc.querySelectorAll(createSelector).length === 1;
    },
    // Tells one document from the next, whether it has finished loading and where it is. It says nothing about who is signed in.
    document(_args: Record<string, never>, doc: Document) {
      const born = doc.defaultView?.performance.timeOrigin;
      if (!born) return null; // Without a name it could be any document.
      return {id: String(born), ready: doc.readyState === 'complete',
        route: doc.location.origin === 'https://substack.com' ? doc.location.pathname : ''};
    },
    // Says that nobody is signed in only when Substack's own session data says so outright.
    // A Sign in button proves nothing: it can be drawn before the account is, or stand in a sheet.
    accountState(_args: Record<string, never>, doc: Document) {
      if (doc.location.origin !== 'https://substack.com' || doc.readyState !== 'complete') return 'unknown';
      if (/^\/(?:sign-in|account)(?:\/|$)/.test(doc.location.pathname) || owner(doc)) return 'unknown';
      if (doc.querySelector('a[href="/activity"],a[href="/chat"],a[href^="/@"][aria-label="Profile"],[contenteditable="true"]')) return 'unknown';
      try {
        const text = sessionText(doc);
        let data = text ? JSON.parse(text) : undefined;
        if (typeof data === 'string') data = JSON.parse(data);
        const named = [data?.user_id, data?.currentUser].some(value => value !== undefined && value !== null);
        return data && Object.hasOwn(data, 'user') && data.user === null && !named ? 'signedOut' : 'unknown';
      } catch { return 'unknown'; }
    },
    revealSetting(args: {title: string}, doc: Document) {
      if (doc.location.pathname !== '/settings' || !owner(doc)) return false;
      const section = settingsSections(doc).get(args.title);
      if (!section) return false;
      section.scrollIntoView({block: 'center', behavior: 'instant'});
      return true;
    },
    playback(args: {route: string; operation: string; owner?: string; episode?: string; until?: number; key?: string;
        seconds?: number; rate?: number}, doc: Document) {
      if (args.operation === 'stopLocal') return pauseLocal(doc);
      // Pause is for everything here, also when the page is no longer the expected one.
      if (args.operation === 'pause') silence(doc);
      const candidates = doc.querySelectorAll<HTMLMediaElement>('article video,article audio');
      if (candidates.length !== 1 || args.route !== doc.location.pathname) return null;
      const player = candidates[0];
      if (player.remote?.state === 'connected') return null;
      const account = owner(doc);
      if (args.owner !== undefined && args.owner !== account) return null;
      if (args.episode !== undefined && args.episode !== doc.location.pathname.replace(/^.*\/(?:p-)?/, '')) return null;
      const bound = resumable?.account === account && resumable?.item === player && resumable.source === player.currentSrc &&
        resumable.route === args.route && !player.error ? resumable.key : '';
      const key = player.ended ? '' : bound;
      if (args.operation !== 'pause') {
        if (!account) return null;
        switch (args.operation) {
          case 'speed':
            if (!key || key !== args.key || doc.hidden || !((args.rate ?? 0) >= 0.5 && args.rate! <= 3)) return null;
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
            if (args.until !== undefined && !(args.until > Date.now())) return null;
            if (doc.hidden || player.tagName !== 'AUDIO' || player.error || player.ended || player.loop ||
                !/^\/(?:home|inbox)\/post\/(?:p-)?[0-9]+$/.test(args.route)) return null;
            // One attempt for this visible episode. Browser policy can still require a tap.
            if (player.paused) begin(player, args.until, () => {});
            break;
          case 'resume':
            if (!key || key !== args.key || doc.hidden || !player.paused || resumable?.key !== key) return null;
            if (args.until !== undefined && !(args.until > Date.now())) return null;
            resumable.from = player.currentTime;
            // Never hold up Pause waiting on the network. The next status refresh confirms play.
            begin(player, args.until, () => { if (resumable?.key === key) resumable = undefined; });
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
      const loading = !player.paused && !player.ended && player.readyState < 3;
      const marks = {
        ...(loading ? {loading} : {}), ...(sounding(player) ? {sounding: true} : {}), ...(tapped === player ? {tapped: true} : {}),
        ...(attempt?.item === player && attempt.refused ? {refused: true} : {}),
      };
      return { ...marks, sheet, key, endedKey:player.ended ? bound : '', rate: player.playbackRate, captions: !!current, available: tracks.length > 0, caption, seekable: !!key && player.seekable.length > 0, paused: player.paused, elapsed: Math.floor(player.currentTime), duration: Math.floor(player.duration) };
    },
  },
  readers: {
    owner: value(owner),
    draftEvidence: value(draftEvidence),
    likeEvidence: value(likeEvidence),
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
        // The visit, how many rows, and on the page of a ranking which one the app asked for.
        const [, size, wanted] = String(key).split('-');
        const count = Number(size);
        const visible = Number.isInteger(count) && count >= 24 && count <= 120 ? count : 24;
        const here = stayOf(document);
        let last: string | undefined;
        let version = 0;
        let timer: number | undefined;
        // Class names can hide an entire subtree. Sample affected controls at most once per
        // batch and keep only weak references between batches. The first observation is a read.
        const accountList = document.location.pathname === '/chat' || document.location.pathname === '/activity';
        const candidates = accountList ? layoutItems + ',:is(main,[role="main"]) a[href]' : layoutItems;
        const layout = new Set<Element>();
        let shown = new WeakMap<Element, number>();
        let checkingLayout = false;
        function visibilityChanged() {
          let changed = false;
          const affected = new Set<Element>();
          for (const node of layout) {
            if (!node.isConnected) continue;
            const item = node.closest(candidates);
            if (item) affected.add(item);
            for (const child of node.querySelectorAll(candidates)) affected.add(child);
          }
          for (const item of affected) {
            // A timestamp, chat link or poll option needs its own box. A Note can also
            // show through a child when its wrapper uses display: contents.
            const state = (onView(item) ? 1 : 0) + (item.getClientRects().length ? 2 : 0);
            if (shown.get(item) !== state) changed = true;
            shown.set(item, state);
          }
          return changed;
        }
        let told = false; // Whether the last answer named another address.
        let counted = 0; // How many visits elsewhere it named.
        function publish() {
          timer = undefined;
          if (signal.aborted) return;
          const skip = checkingLayout && !visibilityChanged();
          if (!checkingLayout) shown = new WeakMap();
          layout.clear();
          checkingLayout = false;
          if (skip) return;
          strays(here);
          const {away, times} = here;
          const raw = !away && initialOwner && initialOwner === owner(document) ? extract(document, initialOwner, visible, wanted) : '';
          if (raw === last && away === told && times === counted) return;
          told = away;
          counted = times;
          last = raw;
          const parts = sections(raw);
          // Both are empty, but another address is known to be wrong and a page that names nobody is not.
          // Every answer goes on naming the visits elsewhere, also in a new list, because an earlier one may never be read.
          const revision = key + '-' + (++version) + (times ? '-left' + times + '.' + sheet : '') + (away ? '-moved' : '');
          output.publish(parts.map((text, index) => ({
            key: String(index), value: { value: revision + ':' + parts.length + ':' + index + ':' + text },
          })), { complete: true });
        }
        // Another address is told at once, before its content comes. The right one waits for its content as always, so
        // a short visit elsewhere is still told on its own.
        function follow() {
          if (signal.aborted) return;
          checkingLayout = false;
          if (here.away) { window.clearTimeout(timer); publish(); }
          else if (timer === undefined) timer = window.setTimeout(publish, 180);
        }
        here.heard.add(follow);
        const article = here.first.startsWith('post:');
        const observer = new MutationObserver(changes => {
          if (signal.aborted || timer !== undefined && !checkingLayout) return;
          // An article's player clock can change in the same batch as an animation.
          // Classify them separately so neither forces a read of the entire article.
          const changed = changes.some(change => {
            const node = change.target;
            if (change.attributeName === 'data-testid' && node instanceof Element)
              return [change.oldValue, node.getAttribute('data-testid')].some(value =>
                value === 'poll' || value === 'poll-option' || value === 'paywall');
            if (change.attributeName === 'style' && node instanceof Element) {
              if (layoutStyles(change.oldValue) !== layoutStyles(node.getAttribute('style'))) layout.add(node);
              return false;
            }
            if (change.attributeName === 'class' && node instanceof Element) {
              const before = change.oldValue ?? '', after = node.getAttribute('class') ?? '';
              if (before === after) return false;
              if (classRoles(before) !== classRoles(after)) return true;
              const button = node.closest(postHeart);
              if (button && (activeMark(before) !== activeMark(after) || button === node && Boolean(before) !== Boolean(after)))
                return true;
              layout.add(node);
              return false;
            }
            if (change.type === 'attributes' || !article || here.away || place(document.location) !== here.first)
              return true;
            if (change.type === 'childList' &&
                [...change.addedNodes, ...change.removedNodes].some(child => child.nodeType === Node.ELEMENT_NODE))
              return true;
            const target = node instanceof Element ? node : node.parentElement;
            return !target || !!target.closest('article .available-content .body.markup, article a[href*="/p/"], .comments-page, #preloads-json') ||
              !document.querySelector('article .available-content .body.markup');
          });
          if (!changed && !layout.size) return;
          checkingLayout = !changed;
          if (timer === undefined) timer = window.setTimeout(publish, 180);
        });
        observer.observe(document, { childList: true, subtree: true, characterData: true,
          attributes: true, attributeOldValue: true, attributeFilter: [
            'href', 'id', 'type', 'src', 'srcset', 'alt', 'datetime', 'role', 'class', 'style', 'data-entity-key',
            'aria-label', 'aria-current', 'aria-selected', 'data-unread', 'data-chat-type', 'data-testid', 'disabled',
            'data-replies-disabled', 'data-post-id', 'data-comment-id', 'data-parent-id', 'data-parent-comment-id',
            'data-comments-disabled', 'aria-disabled', 'data-closed', 'data-audience', 'data-paywall',
            'data-is-paid', 'data-read-at', 'data-facts', 'aria-pressed', 'hidden', 'inert', 'aria-hidden',
          ] });
        signal.addEventListener('abort', () => {
          observer.disconnect();
          layout.clear();
          window.clearTimeout(timer);
          here.heard.delete(follow);
          last = undefined;
        }, { once: true });
        publish();
      },
    }),
  },
}));
