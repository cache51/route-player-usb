import {releaseFor, filename, excluded, allowed, channel, sources, verifiedFile, reportOnce} from './transfer.js?v=070r2';

const byId = id => document.getElementById(id);
const dialog = byId('download-choice');
const save = byId('manual');
const url = new URL(location.href);
const source = channel(url);
const internal = url.searchParams.get('internal') === '1';
let storage;
let busy;
let permanentlyExcluded = false;
try {
  storage = window.localStorage;
  if (internal) storage.setItem(excluded,'yes');
  permanentlyExcluded = storage.getItem(excluded) === 'yes';
} catch { storage = null; }

function showPrivacy() {
  byId('privacy').hidden = false;
  byId('exclude').hidden = !storage || permanentlyExcluded;
  byId('privacy-note').textContent = permanentlyExcluded
    ? 'This browser is excluded from Route Player download counts.'
    : !storage ? 'Optional counts are off. Browser storage is unavailable.'
    : 'Download counts are optional.';
}
byId('exclude').addEventListener('click', () => {
  try {
    storage.setItem(excluded,'yes');
    permanentlyExcluded = storage.getItem(excluded) === 'yes';
  } catch { storage = null; }
  showPrivacy();
});
window.addEventListener('storage', e => {
  if (e.key === excluded) {
    permanentlyExcluded = e.newValue === 'yes';
    showPrivacy();
  }
});
showPrivacy();
if (internal && permanentlyExcluded) {
  url.searchParams.delete('internal');
  url.hash = 'download';
  history.replaceState(null,'',url);
  byId('download').scrollIntoView();
}

const canCount = build => !internal && allowed(storage,navigator,build) && window.crypto?.subtle && window.AbortController;
byId('channel').textContent = sources.get(source);
const downloads = document.querySelectorAll('a[href$=".apk"]');
for (const link of downloads) {
  link.addEventListener('click', event => {
    const build = releaseFor(link.href);
    if (event.button || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey ||
        !build || !canCount(build) || !dialog.showModal) return;
    event.preventDefault();
    byId('download-title').textContent = 'Route Player USB ' + build.version;
    byId('fallback').href = byId('direct').href = link.href;
    dialog.showModal();
  });
}
byId('direct').addEventListener('click', () => dialog.close());
dialog.addEventListener('close', () => {
  busy?.abort();
  busy = null;
  if (save.hasAttribute('href')) {
    const previous = save.href;
    setTimeout(() => URL.revokeObjectURL(previous),60000);
    save.removeAttribute('href');
  }
  byId('download-options').hidden = byId('download-info').hidden = false;
  byId('fallback').hidden = save.hidden = true;
  byId('download-progress').textContent = '';
});

byId('measured').addEventListener('click', async () => {
  if (busy) return;
  const build = releaseFor(byId('direct').href);
  if (!build || !canCount(build)) { byId('direct').click(); return; }
  byId('download-options').hidden = byId('download-info').hidden = true;
  const message = byId('download-progress');
  message.textContent = 'Downloading and verifying ' + build.version + '…';
  const controller = busy = new AbortController();
  const timer = setTimeout(() => controller.abort(),90000);
  try {
    const {bytes,ticket} = await verifiedFile(controller.signal,build);
    if (busy !== controller || controller.signal.aborted) return;
    save.download = filename(build);
    save.href = URL.createObjectURL(new Blob([bytes],{type:'application/vnd.android.package-archive'}));
    save.hidden = false;
    message.textContent = 'APK verified. If the download didn’t start, use the button below.';
    save.click();
    void reportOnce({storage,nav:navigator,ticket,source,build});
  } catch {
    if (busy !== controller) return;
    message.textContent = 'The verified download couldn’t finish. You can still get the APK directly from GitHub.';
    byId('fallback').hidden = false;
  } finally { clearTimeout(timer); }
});
