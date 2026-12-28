import {test} from 'node:test';
import assert from 'node:assert/strict';
import {website} from '../docs/analytics.js';
import {excluded,reportOnce} from '../docs/transfer.js';

const page = q => new URL('https://cache51.github.io/route-player-usb/?' + q);
const browser = () => {
  const data = new Map();
  return {getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)};
};
function capture(t) {
  const calls=[];
  t.mock.method(globalThis,'fetch', async (url,options) => {
    calls.push([new URL(url).pathname,options.body]);
    assert.equal(options.referrerPolicy,'no-referrer');
    assert.equal(options.credentials,'omit');
    return new Response(null,{status:204});
  });
  return calls;
}
test('the first link stays with a browser across tabs and the opt-in receipt', async t=>{
  const calls=capture(t),storage=browser();
  const site=website(page('from=asr&name=private'),storage,{});
  const [entry,again]=await Promise.all([site.visit(),site.visit()]);
  assert.match(entry.key,/^[0-9a-f]{32}$/);
  assert.deepEqual(entry,again);
  const other=website(page('from=roonlabs'),storage,{});
  assert.equal(other.source(),'asr');
  assert.deepEqual(await other.visit(),entry);
  const transfer={storage,nav:{},ticket:'proof',visitor:entry.key,source:entry.source};
  assert.equal(await reportOnce(transfer),true);
  assert.equal(await reportOnce(transfer),false);
  assert.equal(await other.exclude(),true);
  assert.equal(await site.visit(),null);
  assert.equal(site.enabled(),false);
  assert.deepEqual(calls,[['/v1/visit',entry.key+'|asr'],['/v1/0.7.1/complete','proof|asr|'+entry.key],['/v1/exclude',entry.key]]);
});
test('blocked, excluded, development and QA visits send nothing', async t=>{
  const calls=capture(t),owner=browser();
  owner.setItem(excluded,'yes');
  const sites=['qa=1','test=1','internal=1','from=test','from=internal','from=qa&from=asr'].map(q=>website(page(q),browser(),{}));
  sites.push(website(page(''),owner,{}),website(page(''),null,{}),
    website(new URL('http://localhost/route-player-usb/'),browser(),{}),
    website(page(''),{getItem(){throw Error('disabled')}},{}));
  for (const nav of [{doNotTrack:'1'},{globalPrivacyControl:true},{webdriver:true}]) sites.push(website(page(''),browser(),nav));
  for (const site of sites) {
    assert.equal(site.enabled(),false);
    assert.equal(await site.visit(),null);
  }
  assert.equal(calls.length,0);
});
test('a failed visit retries with the same key and exclusion survives a network failure', async t=>{
  let online=false;
  const calls=[];
  t.mock.method(globalThis,'fetch', async (url,{body})=>{
    calls.push(body);
    if(!online) throw Error('offline');
    return new Response(null,{status:204});
  });
  const storage=browser();
  const site=website(page('from=malformed'),storage,{});
  assert.equal(await site.visit(),null);
  online=true;
  const entry=await website(page('from=asr'),storage,{}).visit();
  assert.equal(entry.source,'unattributed');
  online=false;
  assert.equal(await site.exclude(),false);
  assert.equal(site.enabled(),false);
  online=true;
  assert.equal(await website(page(''),storage,{}).exclude(),true);
  assert.deepEqual(calls,[entry.key+'|unattributed',entry.key+'|unattributed',entry.key,entry.key]);
});
