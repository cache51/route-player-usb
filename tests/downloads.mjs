import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { channel, allowed, verifiedFile, reportOnce, release, excluded } from '../docs/transfer.js';

const url = 'https://cache51.github.io/route-player-usb/?from=';
const profile = () => {
  const data = new Map();
  return {setItem:(k,v)=>data.set(k,v),getItem:k=>data.get(k)};
};
test('only explicitly tagged channels, with a safe fallback', () => {
  for (const tag of ['asr','droidappshowcase','roonlabs','readme']) {
    assert.equal(channel(url+tag+'#download'),tag);
  }
  for (const arg of ['asr&from=readme','qa','other','']) {
    assert.equal(channel(url+arg),'unattributed');
  }
});
test('private profiles and internal visits are never counted', async t => {
  const store = profile();
  store.setItem(excluded,'yes');
  assert.equal(allowed(store,{}),false);
  assert.equal(allowed(profile(),{globalPrivacyControl:true}),false);
  assert.equal(allowed(profile(),{doNotTrack:'1'}),false);
  assert.equal(allowed({getItem(){throw Error('blocked')}},{}),false);
  const send = t.mock.method(globalThis,'fetch',()=>new Response());
  for (const storage of [store,null]) {
    assert.equal(await reportOnce({storage,nav:{},source:'asr',ticket:'test'}),false);
  }
  assert.equal(send.mock.callCount(),0);
});
test('one receipt per browser and version even if the source changes',async t=>{
  const calls = [];
  t.mock.method(globalThis,'fetch',async (endpoint,options)=>{
    calls.push([endpoint,options.body]);
    assert.equal(options.credentials,'omit');
    assert.equal(options.referrerPolicy,'no-referrer');
    return new Response(null,{status:204});
  });
  const details = {storage:profile(),nav:{},ticket:'receipt',source:'roonlabs'};
  assert.deepEqual(await Promise.all([reportOnce(details),reportOnce({...details,source:'asr'})]),[true,false]);
  assert.equal(await reportOnce({...details,storage:profile(),source:'droidappshowcase'}),true);
  assert.equal(await reportOnce({...details,storage:profile(),source:'untrusted'}),false);
  assert.deepEqual(calls.map(x=>x[1]),['receipt|roonlabs','receipt|droidappshowcase']);
});
test('failed and incomplete transfers fail closed, telemetry errors are nonfatal',async t=>{
  t.mock.method(globalThis,'fetch',async()=>new Response('partial'));
  await assert.rejects(verifiedFile(),/Incomplete/);
  globalThis.fetch=async()=>new Response(new Uint8Array(release.bytes));
  await assert.rejects(verifiedFile(),/checksum/);
  globalThis.fetch=async()=>{throw Error('offline')};
  assert.equal(await reportOnce({storage:profile(),nav:{},source:'asr',ticket:'x'}),false);
});
test('release bytes are verified before the browser can save them',{skip:!process.env.CHECK_APK},async t=>{
  const apk=readFileSync(process.env.CHECK_APK);
  t.mock.method(globalThis,'fetch',async()=>new Response(apk,{headers:{'X-Transfer':'test'}}));
  const received=await verifiedFile();
  assert.deepEqual(Buffer.from(received.bytes),apk);
  assert.equal(received.ticket,'test');
});
