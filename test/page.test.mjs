import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import { stripTypeScriptTypes } from 'node:module';

const source = stripTypeScriptTypes(readFileSync(new URL('../page.ts',import.meta.url),'utf8'))
  .replace("import { definePageModule, feed, startAgent, value } from '@moksha/page';","");

function fixture(path) {
  const origin = 'https://substack.com';
  let module, observer;
  const nav = ['/chat','/activity','/explore'].map(pathname => ({pathname, origin}));
  const profile = {origin,pathname:'/@synthetic'};
  const rail = {
    querySelectorAll(selector) {
      if (selector.includes('aria-label')) return [profile];
      return nav;
    }
  };
  for (const link of nav) link.parentElement = rail;
  const anchors = [];
  const timers = [];
  const main = {querySelectorAll: () => anchors, innerText:''};
  const document = {
    location:{pathname:path, origin, search:''},
    querySelector(selector) { return selector.startsWith('main,') ? main : null; },
    querySelectorAll(selector) { return selector.startsWith('a[href="/explore"]') ? nav : []; }
  };
  const identity = value => value;
  const page = {
    definePageModule:identity, feed:identity, value:identity,
    startAgent(value) { module = value; }
  };
  class Media {}
  runInNewContext(source, {
    document, ...page, HTMLMediaElement:Media, crypto:{randomUUID:()=>"synthetic-key"},
    URLSearchParams, TextEncoder, URL, NodeFilter:{SHOW_TEXT:4}, Node:{TEXT_NODE:3}, HTMLBRElement:class {},
    getComputedStyle:element=>({visibility:element.visibility}), window:{setTimeout: (fn,ms=0) => { if (ms < 1000) fn(); else timers.push(fn); },clearTimeout(){}},
    MutationObserver:class { constructor(fn) { observer=fn; } observe(){} disconnect(){} }
  });
  function link(target,title,kind='',unread=false) {
    anchors.push({pathname:target,origin,innerText:title,dataset:{chatType:kind},getClientRects:()=>[{}],
      closest:()=>null, querySelector:()=>null,querySelectorAll:()=>[],matches:()=>unread});
  }
  const batches = [];
  const signal = new AbortController();
  const load = () => module.readers.reading.load('1-24',signal.signal,{
    publish(parts) {
      const body = parts.map(row=>row.value.value.replace(/^[^:]+:\d+:\d+:/,'')).join('');
      batches.push(body ? JSON.parse(body) : null);
    }
  });
  return {module,profile,document,link,load,batches,signal,Media,update:()=>observer([]),expire:()=>timers.splice(0).forEach(fn=>fn())};
}

test('only a matching owner and loaded profile tab offer local drafts, even without posts', () => {
  const profile = (route, selected) => {
    const f = fixture(route);
    f.document.querySelector('main,[role="main"]').querySelector = () => ({textContent:selected});
    f.load();
    return f;
  };
  const own = profile('/@synthetic/posts','Posts');
  assert.equal(own.batches[0].ownProfile, true);
  assert.deepEqual(own.batches[0].rows, []);
  own.profile.pathname='/@newowner';
  own.update();
  assert.equal(own.batches[1], null);
  assert.equal(profile('/@synthetic','Activity').batches[0].ownProfile, true);
  assert.equal(profile('/@synthetic2/posts','Posts').batches[0].ownProfile, undefined);
  assert.equal(profile('/@synthetic/posts','Likes').batches[0].ownProfile, undefined);
});

test('Check site reports only the current page status without visiting a route or returning text', () => {
  const f = fixture('/inbox/paid');
  const main = f.document.querySelector('main,[role="main"]');
  main.getClientRects = () => [{}];
  const check = (status, route='/inbox/paid') => {
    const result = f.module.controls.checkSite({route}, f.document);
    assert.deepEqual({...result}, {status});
    assert.equal(f.document.location.pathname, '/inbox/paid');
  };
  f.document.readyState='loading';
  check('loading');
  f.document.readyState='complete';
  check('unknown');
  main.innerText='You’re all caught up.';
  check('empty');
  main.innerText='Synthetic layout with no recognized articles';
  check('unrecognized');
  main.getClientRects = () => [];
  check('unknown');
  f.link('/home/post/p-10','Synthetic item');
  check('readable');
  const query=f.document.querySelector;
  f.document.querySelector=s=>s.includes('aria-busy') ? main : query(s);
  check('loading');
  f.document.querySelector=query;
  check('moved','/chat');
  f.profile.pathname='/sign-in';
  check('account');
  const search = fixture('/search/term');
  search.document.location.search='?searching=unsupported';
  assert.equal(search.module.controls.checkSite({route:'/search/term'},search.document).status,'unsupported');
  search.document.location.search='?searching=profile';
  assert.equal(search.module.controls.checkSite({route:'/search/term'},search.document).status,'moved');
});

function noteFixture() {
  const path='/@synthetic/note/c-1';
  const f=fixture(path);
  const origin=f.document.location.origin;
  const bodies=[];
  const column={querySelectorAll:()=>bodies, contains:()=>true};
  const header={
    parentElement:column, contains:()=>false, matches:()=>false,
    querySelectorAll:s=>s.includes('/note/') ? [{origin,pathname:path}] : [],
    querySelector:s=>s==='.FeedProseMirror' ? {children:[]} : null,
  };
  const query=f.document.querySelectorAll;
  f.document.querySelectorAll=s=>s.includes('permalinkHeader') ? [header] : query(s);
  function reply(id, parent, nested, closed=false) {
    const profile='/profile/'+id+'-reader';
    const link={origin,pathname:profile+'/note/c-'+id};
    const author={origin,pathname:profile,textContent:'Writer '+id,querySelector:()=>null};
    const body={innerText:'Reply '+id,contains:()=>false,closest:()=>null};
    const container={
      getAttribute:name=>name==='data-parent-comment-id' ? parent ?? null : null,
      parentElement:{closest:()=>nested ?? null}
    };
    body.parentElement={
      closest:()=>container, matches:()=>closed,
      querySelectorAll:s=>s==='.FeedProseMirror' ? [body] : s.includes('/note/') ? [link] : s==='a[href]' ? [author] : [],
      querySelector:s=>s.includes('Like') ? {} : null,
    };
    bodies.push(body);
    return container;
  }
  function rows() {
    f.load();
    return f.batches[0].rows.filter(row=>row.kind==='reply');
  }
  return {reply,rows};
}

test('Note replies follow the identified parent, retain restrictions and cap indentation at three', () => {
  const f=noteFixture();
  const root=f.reply(2);
  f.reply(7);
  f.reply(4,'c-3');
  f.reply(3,null,root,true);
  f.reply(5,'4');
  f.reply(6,'5');
  f.reply(6,'5');
  const rows=f.rows();
  assert.deepEqual(rows.map(row=>row.depth),[0,1,2,3,3,0]);
  assert.deepEqual(rows.map(row=>row.text),[2,3,4,5,6,7].map(id=>'Reply '+id));
  assert.equal(rows[4].parent,'Writer 5');
  assert.equal(rows[3].parent,undefined);
  assert.equal(rows[1].closed,true);
  assert.equal(rows[2].closed,false);
  assert.equal(rows[1].target,'/profile/3-reader/note/c-3');
});

test('Note replies without a unique parent stay flat and each reply appears once', () => {
  const f=noteFixture();
  const first=f.reply(2);
  f.reply(3,'missing');
  f.reply(4,'3',first);
  f.reply(5,'5');
  f.reply(6,'7');
  f.reply(7,'6');
  const last=f.reply(8);
  last.getAttribute=name=>name==='data-parent-id' ? '2' : '3';
  const rows=f.rows();
  assert.deepEqual(rows.map(row=>row.text),[2,3,4,5,6,7,8].map(id=>'Reply '+id));
  assert.ok(rows.every(row=>row.depth===0 && !row.parent));
});

test('deep Note threads stop at forty replies and retain the last visible parent', () => {
  const f=noteFixture();
  for (let i=2;i<45;i++) f.reply(i,String(i-1));
  const rows=f.rows();
  assert.equal(rows.length,40);
  assert.equal(rows.at(-1).depth,3);
  assert.equal(rows.at(-1).parent,'Writer 40');
});

test('chat keeps valid thread links, drops duplicates and clears rows when proof changes', () => {
  const f = fixture('/chat');
  f.link('/chat/thread/2','Example','subscriber',true);
  f.link('/chat/thread/2','Duplicate');
  f.link('/chat/4','Direct example','direct');
  f.link('/chat/requests','Not a thread');
  f.link('/chat/thread/'+ '4'.repeat(25),'Invalid identifier');
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>[row.category,row.unread]),[['Subscriber',true],['Direct',false]]);
  f.update();
  assert.equal(f.batches.length,1);
  f.profile.pathname = '/@another';
  f.update();
  assert.equal(f.batches[1],null);
});

test('activity filters links and drops a late delivery after navigation', () => {
  const f = fixture('/activity');
  f.link('/home/post/p-42','Sample mentioned you');
  f.link('/@synthetic/note/c-34','Example restacked a Note');
  f.link('/settings','Settings');
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>row.category),['Replies','Restacks']);
  f.document.location.pathname='/chat';
  f.update();
  assert.equal(f.batches[1],null);
  f.signal.abort();
  f.document.location.pathname='/activity';
  f.update();
  assert.equal(f.batches.length,2);
});

test('activity keeps unread likes separate, preserves mentions and limits profile links', () => {
  const f = fixture('/activity');
  f.link('/home/post/p-1','First liked your post');
  f.link('/home/post/p-1','Second liked your post','',true);
  f.link('/home/post/p-1','Third liked your post','',true);
  f.link('/home/post/p-1','Third liked your post','',true);
  f.link('/home/post/p-2','Another liked your post','',true);
  f.link('/@reader','Example started following you');
  f.link('/@ignore','Profile');
  f.link('/home/post/p-3','Example mentioned you');
  f.load();
  const {rows,activityBadge} = f.batches[0];
  assert.equal(activityBadge,true);
  assert.deepEqual(rows.map(row=>row.category),['Likes','Likes','Likes','Followers','Replies']);
  assert.deepEqual(rows.map(row=>row.unread),[true,true,false,false,false]);
  assert.deepEqual(rows[0].others,['Third liked your post']);
  assert.equal(rows[4].mention,true);
  assert.equal(rows[3].target,'/@reader');
  f.profile.pathname='/@other';
  f.update();
  assert.equal(f.batches[1],null);
});

test('folded likes count against the loaded window before grouping', () => {
  const f = fixture('/activity');
  for (let i=0;i<25;i++) f.link('/home/post/p-7','Example '+i+' liked your post','',i===24);
  f.load();
  const {rows,more,activityBadge} = f.batches[0];
  assert.equal(rows.length,1);
  assert.equal(rows[0].others.length,23);
  assert.equal(more,true);
  assert.equal(activityBadge,false);
});

test('pagination reserves the next visible row without exposing it', () => {
  const f = fixture('/chat');
  for (let i=0;i<25;i++) f.link('/chat/'+i,'Example '+i);
  f.load();
  assert.equal(f.batches[0].more,true);
  assert.equal(f.batches[0].rows.length,24);
});

test('settings deduplicates visible headings and reveals a section only on request', () => {
  const f = fixture('/settings');
  let scrolled = 0;
  const item = (textContent,hidden=false,editor=false) => ({
    textContent, parentElement:{
      closest:()=>editor, getClientRects:()=>[{}],visibility:hidden?'hidden':'visible',
      scrollIntoView() { scrolled++; }
    }
  });
  const items = [item('Privacy'),item('Privacy'),item('Subscriptions',true),item('Email settings',false,true),
    item('Synthetic field value'),item('Security')];
  f.document.createTreeWalker = () => {
    let index=0;
    return {nextNode:()=>items[index++]};
  };
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>row.title),['Privacy','Security']);
  assert.equal(scrolled,0);
  const reveal=title=>f.module.controls.revealSetting({title},f.document);
  assert.equal(reveal('Subscriptions'),false);
  assert.equal(reveal('Privacy'),true);
  f.document.location.pathname='/';
  assert.equal(reveal('Privacy'),false);
  assert.equal(scrolled,1);
});

test('Inbox canonicalizes duplicate post links and clears stale rows after owner proof disappears', () => {
  const f = fixture('/inbox');
  f.link('/inbox/post/7','Synthetic article');
  f.link('/home/post/p-7','Same article');
  f.link('/inbox/post/8','Next article');
  f.link('/chat/8','Wrong section');
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>row.target),['/home/post/p-7','/home/post/p-8']);
  f.profile.pathname = '/settings';
  f.update();
  assert.equal(f.batches[1],null);
});

test('Explore preserves topic order and a replaced query cannot repaint the search', () => {
  const f = fixture('/explore');
  f.link('/discover/books','Books');
  f.link('/discover/books','Already shown');
  f.link('/discover/news','News');
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>row.title),['Books','News']);
  const search=fixture('/search/books');
  search.document.location.search='?searching=profile';
  const query=search.document.querySelectorAll;
  const link = (url,innerText)=>Object.assign(new URL(url),{innerText});
  search.document.querySelectorAll = selector => selector.includes('searchResultRow') ? [
    link('https://substack.com/@sample','Synthetic profile'),
    link('https://example.org/@sample','Outside profile'),
    link('https://substack.com/@sample','Duplicate')
  ] : query(selector);
  search.load();
  assert.deepEqual(search.batches[0].rows.map(row=>row.target),['https://substack.com/@sample']);
  search.document.location.search='?searching=publication';
  search.update();
  assert.equal(search.batches[1],null);
});

test('commands refuse an ambiguous or missing editor and discussion', () => {
  const f = fixture('/');
  const context={document:f.document};
  const args={target:'note-editor',submissionId:'test',attemptId:'test',text:'Synthetic'};
  assert.throws(()=>f.module.commands.prepareNote(context,args),/unavailable/);
  assert.throws(()=>f.module.commands.openComments(context,{target:'/'}),/unavailable/);
});

test('a Note transfer stops at review and guards occupied editors and changed owners', () => {
  const f = fixture('/');
  const create = {matches:selector=>selector.includes('Create')};
  const editor = {
    matches:selector=>selector.includes('ProseMirror'),
    textContent:'Existing text', childNodes:[], querySelector:()=>null,
    closest:()=>({querySelector:()=>({})})
  };
  const query = f.document.querySelectorAll;
  f.document.querySelectorAll = selector => {
    if (selector.includes('ProseMirror')) return [editor];
    if (selector.includes('Create')) return [create];
    return query(selector);
  };
  const args = {target:'note-editor',submissionId:'test',attemptId:'test',text:'First\nSecond'};
  const action = f.module.commands.prepareNote({document:f.document},args);
  assert.deepEqual(Array.from(action.steps,step=>step.op),['click','click','type']);
  assert.equal(action.guard(create,0),true);
  assert.equal(action.guard(editor,2),false);
  editor.textContent='';
  assert.equal(action.guard(editor,2),true);
  editor.querySelector=()=>({});
  assert.equal(action.guard(editor,2),false);
  editor.querySelector=()=>null;
  f.profile.pathname='/@other';
  assert.equal(action.guard(editor,2),false);
  editor.childNodes = ['First','Second'].map(textContent=>({childNodes:[{nodeType:3,textContent}]}));
  assert.equal(f.module.readers.draftEvidence(f.document).accepted,undefined);
  f.profile.pathname='/@synthetic';
  assert.equal(action.until(),true);
  assert.equal(f.module.readers.draftEvidence(f.document).accepted,true);
  assert.equal(f.module.readers.draftEvidence(f.document).accepted,undefined);
  assert.equal(action.guard(editor,2),false);

  const delayed = f.module.commands.prepareNote({document:f.document},args);
  f.expire();
  assert.equal(delayed.guard(editor,2),false);
  assert.equal(f.module.readers.draftEvidence(f.document).accepted,undefined);
});

test('polling follows the same episode without replaying or seeking', () => {
  const route='/home/post/p-3';
  const {module,document,Media,profile}=fixture(route);
  const events={};
  document.addEventListener=(name,fn)=>{events[name]=fn;};
  let time=12.8;
  const player=Object.assign(new Media(),{currentSrc:'synthetic',closest:()=>true,textTracks:[],seekable:{length:0},
    paused:false,tagName:'AUDIO',duration:180,play:()=>assert.fail('unexpected play'),pause:()=>assert.fail('unexpected pause')});
  Object.defineProperty(player,'currentTime',{get:()=>time,set:()=>assert.fail('unexpected seek')});
  const query=document.querySelectorAll;
  document.querySelectorAll=selector=>selector==='article video,article audio'?[player]:query(selector);
  module.start({document,net:{holdMedia(){},supported:false}});
  const status=()=>module.controls.playback({route,operation:'status'},document);
  assert.equal(status().key,'');
  events.playing({target:player});
  const first=status();
  assert.ok(first.key);
  assert.equal(first.elapsed,12);
  time=16.2;
  assert.equal(status().key,first.key);
  assert.equal(status().elapsed,16);
  player.paused=true;
  assert.equal(status().paused,true);
  assert.equal(status().key,first.key);
  profile.pathname='/@other';
  assert.equal(status().key,'');
  profile.pathname='/@synthetic';
  events.emptied({target:player});
  assert.equal(status().key,'');
});

test('speed and caption controls bind to a previously played source and route', () => {
  const route = '/home/post/p-1';
  const {module,document,Media} = fixture(route);
  const events = {};
  document.addEventListener = (name,fn) => { events[name]=fn; };
  const track = {kind:'captions',mode:'disabled',activeCues:[{text:'Synthetic caption'}]};
  const player = Object.assign(new Media(), {currentSrc:'synthetic',closest:()=>true,playbackRate:1,
    seekable:{length:1},duration:120,currentTime:10,textTracks:[track]});
  const query = document.querySelectorAll;
  document.querySelectorAll = selector => selector === 'article video,article audio' ? [player] : query(selector);
  module.start({document,net:{holdMedia(){},supported:false}});
  const control = (operation,rate) => module.controls.playback({route,operation,key:'synthetic-key',rate},document);
  assert.equal(control('speed',1.25),null);
  events.playing({target:player});
  assert.equal(control('speed',1.25).rate,1.25);
  assert.equal(control('speed',10),null);
  assert.equal(control('captions').caption,'Synthetic caption');
  assert.equal(control('captions').caption,'');
  player.currentSrc='replacement';
  assert.equal(control('speed',2),null);
  assert.equal(control('captions'),null);
});

test('Inbox metadata keeps a reading timestamp distinct from the publication date', () => {
  const info = runInNewContext(source.slice(source.indexOf('function inboxInfo('),
    source.indexOf('function episodeSeconds(')) + '\ninboxInfo');
  const card={innerText:'Headline\nPaid subscribers only\n5 min read',dataset:{},querySelector:()=>null};
  assert.equal(info(card,'/inbox/history').readAt,0);
  card.dataset.readAt='2025-04-12T08:30:00Z';
  assert.equal(info(card,'/inbox').readAt,0);
  const item=info(card,'/inbox/history');
  assert.equal(item.readAt,Date.parse(card.dataset.readAt));
  assert.equal(item.paid,true);
  assert.equal(item.reading,'5 min read');
  card.dataset.readAt='not a date';
  card.innerText='Paid attention to a 5 min read';
  assert.equal(info(card,'/inbox/history').readAt,0);
  assert.equal(info(card,'/inbox/history').paid,false);
  assert.equal(info(card,'/inbox/history').reading,'');
});

test('Listen sums only unambiguous clocks and leaves the loaded order intact', () => {
  const f=fixture('/inbox/media');
  f.link('/home/post/p-7','Episode one\n1:02:03');
  f.link('/home/post/p-8','Episode two\n42:35');
  f.link('/home/post/p-9','Episode three\n12:00\n3:00');
  f.link('/home/post/p-10','Episode four\n12:78');
  f.load();
  assert.deepEqual(f.batches[0].rows.map(row=>row.seconds),[3723,2555,0,0]);
});

test('Play all rejects hidden, remote, video and ambiguous players and binds completion to a played source', () => {
  const route='/home/post/p-1';
  const {module,document,Media,profile}=fixture(route);
  const events={};
  document.addEventListener=(name,fn)=>{events[name]=fn;};
  const query=document.querySelectorAll;
  let plays=0;
  const player=Object.assign(new Media(),{currentSrc:'synthetic',closest:()=>true,textTracks:[],seekable:{length:0},
    paused:true,tagName:'AUDIO',play:async()=>{plays++;}});
  const players=[player];
  document.querySelectorAll=selector=>selector==='article video,article audio'?players:query(selector);
  module.start({document,net:{holdMedia(){},supported:false}});
  const control=operation=>module.controls.playback({route,operation},document);
  document.hidden=true;
  assert.equal(control('startEpisode'),null);
  document.hidden=false;
  player.remote={state:'connected'};
  assert.equal(control('startEpisode'),null);
  player.remote=undefined;
  player.tagName='VIDEO';
  assert.equal(control('startEpisode'),null);
  player.tagName='AUDIO';
  players.push(player);
  assert.equal(control('startEpisode'),null);
  players.pop();
  assert.equal(plays,0);
  assert.equal(control('startEpisode').key,'');
  assert.equal(plays,1);
  events.playing({target:player});
  assert.equal(control('status').key,'synthetic-key');
  player.ended=true;
  assert.equal(control('status').endedKey,'synthetic-key');
  profile.pathname='/@other';
  assert.equal(control('status').endedKey,'');
  profile.pathname='/@synthetic';
  player.currentSrc='replacement';
  assert.equal(control('status').endedKey,'');
});

test('poll previews reject hidden or ambiguous choices and keep reply restrictions local', () => {
  const {pollPreview,replyBlocked} = runInNewContext(source.slice(source.indexOf('function pollPreview('),
    source.indexOf('function discussion(')) + '\n({pollPreview,replyBlocked})');
  const option = innerText=>({innerText,closest:()=>null,getClientRects:()=>[{}]});
  const choices = [option('A'),option('B')];
  const poll = {...option('Question'),querySelectorAll:()=>choices,matches:()=>true};
  const groups = [poll];
  const read = ()=>pollPreview({querySelectorAll:()=>groups});
  assert.equal(read().closed,true);
  assert.deepEqual(Array.from(read().options),['A','B']);
  choices[0].getClientRects=()=>[];
  assert.equal(read(),undefined);
  choices[0]=option('B');
  assert.equal(read(),undefined);
  choices[0]=option('A');
  groups.push(poll);
  assert.equal(read(),undefined);
  assert.equal(replyBlocked({matches:()=>true}),true);
  assert.equal(replyBlocked({matches:()=>false,querySelector:()=>null}),false);
  assert.equal(replyBlocked({matches:()=>false,querySelector:s=>s.includes('aria-disabled')}),true);
});

test('offline text needs a public article signal and never exports a hidden or blocked body', () => {
  const {articleSource,publicText} = runInNewContext(source.slice(source.indexOf('function publicationPost('),
    source.indexOf('function articleRows(')) + '\n({articleSource,publicText})');
  const canonical = 'https://sample.substack.com/p/synthetic';
  const links = [new URL(canonical+'?tracking=ignored')];
  let blocked=false, audience=null, visible=true;
  const article = {getAttribute:()=>audience,querySelector:selector=>selector.startsWith('header')?
    {querySelectorAll:()=>links}:blocked};
  const body = {closest:()=>article,innerText:'A public paragraph',getClientRects:()=>visible?[{}]:[]};
  const record = {'@type':'BlogPosting',url:canonical,isAccessibleForFree:false};
  const doc = {querySelectorAll:()=>[{textContent:JSON.stringify(record)}]};
  const read = ()=>publicText(doc,body,articleSource(body));
  assert.equal(articleSource(body),canonical);
  assert.equal(read(),'');
  record.isAccessibleForFree=true;
  assert.equal(read(),body.innerText);
  audience='only_paid';
  assert.equal(read(),'');
  audience=null;
  blocked=true;
  assert.equal(read(),'');
  blocked=false;
  visible=false;
  assert.equal(read(),'');
  visible=true;
  record.url=canonical+'-other';
  assert.equal(read(),'');
  audience='everyone';
  assert.equal(read(),body.innerText);
  links.push(new URL(canonical+'-different'));
  assert.equal(read(),'');
});

test('short and multi-patch documents preserve Unicode and encoded byte bounds', () => {
  const sections = runInNewContext(source.slice(source.indexOf('function sections('),
    source.indexOf('const editorSelector')) + '\nsections');
  for (const token of ['x','中','😀','\\"','\\\\']) {
    for (const size of [100,7298,7300,7301,10999,21996,21997,22001]) {
      const raw = JSON.stringify(token.repeat(size));
      const parts = sections(raw);
      assert.equal(parts.join(''),raw);
      for (const part of parts) {
        assert.ok(Buffer.byteLength(JSON.stringify(part)) <= 22000);
        assert.ok(!/^[\udc00-\udfff]|[\ud800-\udbff]$/.test(part));
      }
    }
  }
});
