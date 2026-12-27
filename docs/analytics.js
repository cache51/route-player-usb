import {channel, excluded, sources} from './transfer.js?v=site1';

const profile = 'route-player:website';
const api = 'https://route-player-usb-downloads.cache501.chatgpt.site/v1/';
const keyPattern = /^[0-9a-f]{32}$/;

async function send(path, body) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 8000);
  try {
    const response = await fetch(api + path, {
      method:'POST', body, credentials:'omit', referrerPolicy:'no-referrer',
      cache:'no-store', redirect:'error', keepalive:true, signal:controller.signal
    });
    return response.status === 204;
  } finally { clearTimeout(timer); }
}

export function website(url, storage, nav) {
  const live = url.origin === 'https://cache51.github.io' && /^\/route-player-usb\/(index\.html)?$/.test(url.pathname);
  const test = ['qa','test','internal'].some(key => url.searchParams.has(key))
    || url.searchParams.getAll('from').some(tag => /^(qa|test|internal)$/i.test(tag));
  const first = channel(url);
  const enabled = () => {
    try {
      return Boolean(live && !test && !nav.webdriver && nav.doNotTrack !== '1'
        && !nav.globalPrivacyControl && storage && !storage.getItem(excluded));
    } catch { return false; }
  };
  function read() {
    const saved = JSON.parse(storage.getItem(profile) || 'null');
    if (saved && keyPattern.test(saved.key) && sources.has(saved.source)) return saved;
    return null;
  }
  function source() {
    try { return read()?.source || first; } catch { return first; }
  }
  // Commit the original tag before making any request. Reuse the same ID on
  // network failure and across tabs. The service also enforces uniqueness.
  async function record() {
    if (!enabled()) return null;
    let entry = read();
    if (!entry) {
      const bytes = crypto.getRandomValues(new Uint8Array(16));
      const key = Array.from(bytes, b => b.toString(16).padStart(2,'0')).join('');
      storage.setItem(profile,JSON.stringify({key,source:first}));
      entry = read();
    }
    if (!entry || !enabled()) return null;
    if (!entry.confirmed) {
      if (!await send('visit',entry.key + '|' + entry.source)) return null;
      if (!enabled() || read()?.key !== entry.key) return null;
      entry.confirmed = true;
      storage.setItem(profile,JSON.stringify(entry));
    }
    return entry;
  }
  let pending;
  async function visit() {
    if (!enabled()) return null;
    if (!pending) {
      pending = (async () => nav.locks ? nav.locks.request(profile,record) : record())()
        .catch(() => null).finally(() => { pending = null; });
    }
    const entry = await pending;
    return enabled() ? entry : null;
  }
  // A failed removal leaves the local opt-out in place and retries on return.
  async function exclude() {
    try {
      storage.setItem(excluded,'yes');
      const entry = read();
      if (entry) {
        if (!live || !await send('exclude',entry.key)) return false;
        storage.removeItem(profile);
      }
      return true;
    } catch { return false; }
  }
  return {enabled,source,visit,exclude};
}
