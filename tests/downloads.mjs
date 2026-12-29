import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { channel, allowed, verifiedFile, reportOnce, release, stable071, refresh070, original070, priorStable, previous, beta, releaseFor, filename, excluded } from '../docs/transfer.js';

const url = 'https://cache51.github.io/route-player-usb/?from=';
const profile = () => {
  const data = new Map();
  return {setItem:(k,v)=>data.set(k,v),getItem:k=>data.get(k)};
};
test('hero and footer both link to the same stable APK, even without JavaScript',()=>{
  const html = readFileSync(new URL('../docs/index.html',import.meta.url),'utf8');
  const links = [...html.matchAll(/href="([^"]+\.apk)"/g)].map(match=>match[1]);
  assert.deepEqual(links.map(releaseFor),[release,release]);
  assert.equal(releaseFor(links[1].replace('cache51','other')),undefined);
  assert.equal(releaseFor(links[1].replace('v0.7.2','v0.5.1')),undefined);
  assert.equal(releaseFor(links[1].replaceAll('0.7.2','0.7.1')),stable071);
  const older=links[1].replaceAll('0.7.2','0.7.0');
  assert.equal(releaseFor(older),original070);
  assert.equal(releaseFor(older.replace('.apk','-r2.apk')),refresh070);
  assert.equal(releaseFor(links[1].replaceAll('0.7.2','0.6.0')),priorStable);
  assert.equal(releaseFor(links[1].replace('.apk','-r2.apk')),undefined);
  assert.equal(filename(release),'Route-Player-0.7.2.apk');
  assert.equal(filename(beta),'Route-Player-0.6.0-beta1.apk');
});
test('old and new counts stay separate for the same browser, including the legacy marker',async t=>{
  const calls=[];
  t.mock.method(globalThis,'fetch',async (url,options)=>{
    calls.push([url,options.body]);
    return new Response(null,{status:204});
  });
  const storage=profile();
  const first={storage,nav:{},source:'asr',ticket:'original',build:previous};
  const second={...first,build:beta,source:'roonlabs',ticket:'new'};
  assert.equal(await reportOnce(first),true);
  assert.equal(storage.getItem('route-player:counted:0.5.1'),'yes');
  assert.equal(allowed(storage,{},beta),true);
  assert.deepEqual(await Promise.all([reportOnce(second),reportOnce({...second,source:'asr'})]),[true,false]);
  assert.equal(await reportOnce(first),false);
  assert.equal(await reportOnce({...first,build:release,ticket:'stable'}),true);
  assert.equal(await reportOnce({...first,build:release,ticket:'repeat'}),false);
  assert.deepEqual(calls.map(([url,body])=>[new URL(url).pathname,body]),[
    ['/v1/0.5.1/complete','original|asr'],['/v1/0.6.0-beta1/complete','new|roonlabs'],
    ['/v1/0.7.2/complete','stable|asr']
  ]);
  const excludedProfile=profile();
  excludedProfile.setItem(excluded,'yes');
  for (const build of [release,beta,previous]) {
    assert.equal(await reportOnce({...first,build,storage:excludedProfile}),false);
    assert.equal(allowed(profile(),{globalPrivacyControl:true},build),false);
    assert.equal(allowed(profile(),{doNotTrack:'1'},build),false);
  }
  assert.equal(calls.length,3);
});
test('beta delivery checks its own URL, byte count and SHA-256',{skip:!process.env.CHECK_BETA},async t=>{
  const bytes=readFileSync(process.env.CHECK_BETA);
  t.mock.method(globalThis,'fetch',async (url,opts)=>{
    assert.equal(new URL(url).pathname,'/v1/0.6.0-beta1/file');
    assert.equal(opts.credentials,'omit');
    return new Response(bytes,{headers:{'X-Transfer':'beta-proof'}});
  });
  const data=await verifiedFile(undefined,beta);
  assert.equal(data.ticket,'beta-proof');
  assert.deepEqual(Buffer.from(data.bytes),bytes);
  bytes[0]^=1;
  await assert.rejects(verifiedFile(undefined,beta),/checksum/);
  await assert.rejects(verifiedFile(undefined, {...beta,version:'0.6.1'}), /Unknown release/);
});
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
  t.mock.method(globalThis,'fetch',async url=>{
    assert.equal(new URL(url).pathname,'/v1/0.7.2/file');
    return new Response(apk,{headers:{'X-Transfer':'test'}});
  });
  const received=await verifiedFile();
  assert.deepEqual(Buffer.from(received.bytes),apk);
  assert.equal(received.ticket,'test');
});

test('coffee support is separate from the free download and does not preset an amount',()=>{
  const html = readFileSync(new URL('../docs/index.html',import.meta.url),'utf8');
  const readme = readFileSync(new URL('../README.md',import.meta.url),'utf8');
  for(const page of [html,readme]){
    assert.ok(page.includes('href="https://paypal.me/NChan778"'));
    assert.ok(page.includes('https://www.patreon.com/RoutePlayerUSB'));
    assert.ok(page.includes('Buy me a coffee'));
    assert.ok(page.includes('/download/v0.7.2/Route-Player-0.7.2.apk'));
    assert.ok(page.includes('/download/v0.7.2/SHA256SUMS'));
  }
  assert.ok(html.includes('id="support"'));
  assert.ok(html.includes('href="#support"'));
  assert.equal(releaseFor('https://paypal.me/NChan778'),undefined);
});

test('refresh keeps the existing counted marker for 0.7.0',()=>{
  const storage=profile();
  storage.setItem('route-player:counted:0.7.0','yes');
  assert.equal(allowed(storage,{},release),true);
  for (const build of [original070,refresh070]) assert.equal(allowed(storage,{},build),false);
});
