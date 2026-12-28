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
  runInNewContext(source, {
    document, ...page,
    URLSearchParams, TextEncoder, URL, window:{setTimeout: fn => fn(),clearTimeout(){}},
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
  return {module,profile,document,link,load,batches,signal,update:()=>observer([])};
}

test('chat keeps valid thread links, drops duplicates and clears rows when proof changes', () => {
  const f = fixture('/chat');
  f.link('/chat/thread/2','Example','subscriber',true);
  f.link('/chat/thread/2','Duplicate');
  f.link('/chat/4','Direct example','direct');
  f.link('/chat/requests','Not a thread');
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

test('pagination reserves the next visible row without exposing it', () => {
  const f = fixture('/chat');
  for (let i=0;i<25;i++) f.link('/chat/'+i,'Example '+i);
  f.load();
  assert.equal(f.batches[0].more,true);
  assert.equal(f.batches[0].rows.length,24);
});

test('commands refuse an ambiguous or missing editor and discussion', () => {
  const f = fixture('/');
  const context={document:f.document};
  const args={target:'note-editor',submissionId:'test',attemptId:'test',text:'Synthetic'};
  assert.throws(()=>f.module.commands.prepareNote(context,args),/unavailable/);
  assert.throws(()=>f.module.commands.openComments(context,{target:'/'}),/unavailable/);
});
