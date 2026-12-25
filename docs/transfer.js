// This marker is local to a browser profile. It is never sent to the server.
export const release = {
  version: '0.5.1',
  bytes: 5892889,
  sha256: 'd5c60f58a4929827bedd920380b8417faff082e39619f326cb953b9ed341a8d9'
};
const endpoint = 'https://route-player-usb-downloads.cache501.chatgpt.site/v1/' + release.version;
const options = {credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store', redirect: 'error'};
export const excluded = 'route-player:exclude-my-browser';
const marker = 'route-player:counted:' + release.version;
export const sources = new Map([
  ['roonlabs','r/roonlabs'], ['droidappshowcase','r/DroidAppShowcase'],
  ['asr','Audio Science Review'], ['readme','the GitHub README'],
  ['unattributed','an unknown source']
]);

export function channel(url) {
  const tags = new URL(url).searchParams.getAll('from');
  return tags.length === 1 && sources.has(tags[0]) ? tags[0] : 'unattributed';
}

export function allowed(storage, nav) {
  try {
    return Boolean(storage && nav.globalPrivacyControl !== true && nav.doNotTrack !== '1'
      && !storage.getItem(excluded) && !storage.getItem(marker));
  } catch { return false; }
}

export async function verifiedFile(signal) {
  const response = await fetch(endpoint + '/file', {...options, signal});
  if (response.status !== 200) throw Error('Transfer failed');
  const bytes = await response.arrayBuffer();
  if (bytes.byteLength !== release.bytes) throw Error('Incomplete file');
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256',bytes));
  if (Array.from(digest,b => b.toString(16).padStart(2,'0')).join('') !== release.sha256) {
    throw Error('File checksum mismatch');
  }
  return {bytes, ticket: response.headers.get('X-Transfer')};
}

// This runs only after an explicit opt-in and a complete, verified transfer.
// Prefer missing one count to double counting a retry after a network error.
export async function reportOnce({storage, nav, ticket, source}) {
  if (!ticket || !sources.has(source)) return false;
  const claim = () => {
    if (!allowed(storage,nav)) return false;
    storage.setItem(marker,'yes');
    return storage.getItem(marker) === 'yes';
  };
  try {
    const first = nav.locks ? await nav.locks.request(marker,claim) : claim();
    if (!first) return false;
    const response = await fetch(endpoint + '/complete',{
      ...options, method:'POST', body:ticket + '|' + source, keepalive:true
    });
    return response.status === 204;
  } catch { return false; }
}
