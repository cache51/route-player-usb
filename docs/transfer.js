// Pin the expected bytes independently of the counter. Keep GitHub as a fallback.
export const release = {
  version: '0.7.2',
  bytes: 6485886,
  sha256: '48983ca712ee8fb7b08a1e4e8fd6013dcee2d078e251437678af4c702dd292f1'
};
export const stable071 = {
  version: '0.7.1',
  bytes: 6482070,
  sha256: '24c2ac140cb4bf62779283b04507de983b85118688a50f64306a347b6e14be93'
};
export const refresh070 = {
  version: '0.7.0',
  revision: '-r2',
  bytes: 6463796,
  sha256: '9ac2e8413daa41e3e3473e10ea8f07a2f34bd3cf0de8c3ff3b92927816cc4bb0'
};
export const original070 = {
  version: '0.7.0',
  bytes: 6461196,
  sha256: '77b75abece14bab98b80553131fca1168fede7f3f1d86bae023355247cf28028'
};
export const priorStable = {
  version: '0.6.0',
  bytes: 5899457,
  sha256: '20f2de6efe49d212a55d7e90f53e2f80ee9ffc33ec209c6587425193ed684660'
};
export const previous = {
  version: '0.5.1',
  bytes: 5892889,
  sha256: 'd5c60f58a4929827bedd920380b8417faff082e39619f326cb953b9ed341a8d9'
};
export const beta = {
  version: '0.6.0-beta1',
  bytes: 5895241,
  sha256: '9cb4343289a903a5a6a5c92b5222b6b11c2d8afb7754b86a8a532a7e336ebb17'
};
const releases = [release, stable071, refresh070, original070, priorStable, previous, beta];
export const filename = build => 'Route-Player-' + build.version + (build.revision || '') + '.apk';
export function releaseFor(href) {
  return releases.find(build => href === 'https://github.com/cache51/route-player-usb/releases/download/v'
    + build.version + '/' + filename(build));
}
const endpoint = build => 'https://route-player-usb-downloads.cache501.chatgpt.site/v1/' + build.version;
const options = {credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store', redirect: 'error'};
export const excluded = 'route-player:exclude-my-browser';
// The existing 0.5.1 marker stays valid. The browser exclusion covers every version.
const marker = build => 'route-player:counted:' + build.version;
export const sources = new Map([
  ['roonlabs','r/roonlabs'], ['droidappshowcase','r/DroidAppShowcase'],
  ['asr','Audio Science Review'], ['readme','the GitHub README'],
  ['unattributed','an unknown source']
]);

export function channel(url) {
  const tags = new URL(url).searchParams.getAll('from');
  return tags.length === 1 && sources.has(tags[0]) ? tags[0] : 'unattributed';
}

export function allowed(storage, nav, build = release) {
  try {
    return Boolean(storage && nav.globalPrivacyControl !== true && nav.doNotTrack !== '1'
      && releases.includes(build) && !storage.getItem(excluded) && !storage.getItem(marker(build)));
  } catch { return false; }
}

export async function verifiedFile(signal, build = release) {
  if (!releases.includes(build)) throw Error('Unknown release');
  const response = await fetch(endpoint(build) + '/file' + (build.revision || ''), {...options, signal});
  if (response.status !== 200) throw Error('Transfer failed');
  const bytes = await response.arrayBuffer();
  if (bytes.byteLength !== build.bytes) throw Error('Incomplete file');
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256',bytes));
  if (Array.from(digest,b => b.toString(16).padStart(2,'0')).join('') !== build.sha256) {
    throw Error('File checksum mismatch');
  }
  return {bytes, ticket: response.headers.get('X-Transfer')};
}

// This runs only after an explicit opt-in and a complete, verified transfer.
// Prefer missing one count to double counting a retry after a network error.
export async function reportOnce({storage, nav, ticket, source, visitor, build = release}) {
  if (!ticket || !sources.has(source) || !releases.includes(build)) return false;
  if (visitor !== undefined && !/^[0-9a-f]{32}$/.test(visitor)) return false;
  const key = marker(build);
  const claim = () => {
    if (!allowed(storage,nav,build)) return false;
    storage.setItem(key,'yes');
    return storage.getItem(key) === 'yes';
  };
  try {
    const first = nav.locks ? await nav.locks.request(key,claim) : claim();
    if (!first) return false;
    const response = await fetch(endpoint(build) + '/complete',{
      ...options, method:'POST', body:ticket + '|' + source + (visitor ? '|' + visitor : ''), keepalive:true
    });
    return response.status === 204;
  } catch { return false; }
}
