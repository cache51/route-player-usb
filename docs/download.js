import {releaseFor, filename, excluded, allowed, sources, verifiedFile, reportOnce} from './transfer.js?v=site1';
import {website} from './analytics.js?v=site1';

const byId = id => document.getElementById(id);
const dialog = byId('download-choice');
const save = byId('manual');
const url = new URL(location.href);
const internal = url.searchParams.getAll('internal').includes('1');
let storage;
let busy;
let permanentlyExcluded = false;
try {
  storage = window.localStorage;
  if (internal) storage.setItem(excluded,'yes');
  permanentlyExcluded = storage.getItem(excluded) === 'yes';
} catch { storage = null; }

const analytics = website(url,storage,navigator);

function showPrivacy() {
  byId('privacy').hidden = false;
  byId('exclude').hidden = !storage || permanentlyExcluded;
  byId('privacy-note').textContent = permanentlyExcluded
    ? 'This browser is excluded from website visits and APK download counts.'
    : !analytics.enabled() ? 'Website and download counting is off for this visit.'
    : 'We count this browser once using a random ID and the first link source. Counting verified APK downloads is optional.';
}
async function excludeBrowser() {
  const removal = analytics.exclude();
  try { permanentlyExcluded = storage.getItem(excluded) === 'yes'; }
  catch { storage = null; }
  showPrivacy();
  if (!await removal) {
    byId('privacy-note').textContent = permanentlyExcluded
      ? 'This browser is excluded. We’ll retry removing past website activity on your next visit.'
      : 'Unable to save the exclusion. Check your browser storage settings.';
  }
}
byId('exclude').addEventListener('click',excludeBrowser);
window.addEventListener('storage', e => {
  if (e.key === excluded) {
    permanentlyExcluded = e.newValue === 'yes';
    showPrivacy();
  }
});
showPrivacy();
if (permanentlyExcluded) void excludeBrowser();
function recordVisibleVisit() {
  if (document.visibilityState === 'visible' && !document.prerendering) void analytics.visit();
}
document.addEventListener('visibilitychange',recordVisibleVisit);
document.addEventListener('prerenderingchange',recordVisibleVisit);
recordVisibleVisit();
if (internal && permanentlyExcluded) {
  url.searchParams.delete('internal');
  url.hash = 'download';
  history.replaceState(null,'',url);
  byId('download').scrollIntoView();
}

const canCount = build => analytics.enabled() && allowed(storage,navigator,build) && window.crypto?.subtle && window.AbortController;
const downloads = document.querySelectorAll('a[href$=".apk"]');
for (const link of downloads) {
  link.addEventListener('click', event => {
    const build = releaseFor(link.href);
    if (event.button || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey ||
        !build || !canCount(build) || !dialog.showModal) return;
    event.preventDefault();
    byId('download-title').textContent = 'Route Player USB ' + build.version;
    byId('fallback').href = byId('direct').href = link.href;
    byId('channel').textContent = sources.get(analytics.source());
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
    const visit = analytics.visit();
    const {bytes,ticket} = await verifiedFile(controller.signal,build);
    if (busy !== controller || controller.signal.aborted) return;
    save.download = filename(build);
    save.href = URL.createObjectURL(new Blob([bytes],{type:'application/vnd.android.package-archive'}));
    save.hidden = false;
    message.textContent = 'APK verified. If the download didn’t start, use the button below.';
    save.click();
    const entry = await visit || await analytics.visit();
    if (entry && analytics.enabled()) {
      void reportOnce({storage,nav:navigator,ticket,source:entry.source,visitor:entry.key,build});
    }
  } catch {
    if (busy !== controller) return;
    message.textContent = 'The verified download couldn’t finish. You can still get the APK directly from GitHub.';
    byId('fallback').hidden = false;
  } finally { clearTimeout(timer); }
});
