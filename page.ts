import { definePageModule, feed, startAgent, value } from '@moksha/page';

const origin = 'https://music.youtube.com';
type Config = { ytcfg?: { get(key: string): unknown } };
let pending: string | undefined;
let digest: string | null = null;

function principal() {
  if (location.origin !== origin) return null;
  const config = (window as Window & Config).ytcfg;
  const signed = config?.get?.('LOGGED_IN');
  const id = config?.get?.('DATASYNC_ID');
  if (signed !== true || typeof id !== 'string' || !/^\d{5,40}\|\|\d{0,40}$/.test(id)) {
    pending = undefined;
    digest = null;
    return signed === false ? false : null;
  }
  if (pending !== id) {
    digest = null;
    pending = id;
    crypto.subtle.digest('SHA-256', new TextEncoder().encode(id)).then(bytes => {
      if (pending === id) digest = Array.from(new Uint8Array(bytes), n => n.toString(16).padStart(2, '0')).join('');
    }).catch(() => { if (pending === id) pending = undefined; });
  }
  return digest;
}

function pause(doc: Document) {
  const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
  media.forEach(item => item.pause());
  return media.every(item => item.paused);
}

type Row = { key: string, value: { title: string, subtitle: string, path: string, image: string, section: string, route: string } };
const clean = (n?: Element | null) => n?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 150) ?? '';

function catalog(doc: Document) {
  const rows: Row[] = [];
  const route = location.pathname + location.search;
  const seen = new Map<string, number>();
  const items = doc.querySelectorAll('ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer, ytmusic-multi-row-list-item-renderer, ytmusic-navigation-button-renderer');
  for (const item of items) {
    if (rows.length === 100) break;
    if (!item.getClientRects().length || item.closest('[hidden],ytmusic-player-page,ytmusic-player-queue')) continue;
    const link = item.querySelector<HTMLAnchorElement>('.title a[href], a[href]');
    const title = clean(item.querySelector('.title')) || clean(link) || clean(item);
    const shortcuts: Record<string,string> = {'New releases':'/new_releases', Charts:'/charts', 'Moods & genres':'/moods_and_genres', Podcasts:'/podcasts'};
    const href = link?.href ?? shortcuts[title];
    if (!href || !title) continue;
    const url = new URL(href, origin);
    if (url.origin !== origin || !/^\/(watch|browse|channel|playlist|podcast|new_releases|charts|moods_and_genres|podcasts|@)/.test(url.pathname)) continue;
    const path = url.pathname + url.search;
    const shelf = item.closest('ytmusic-carousel-shelf-renderer,ytmusic-shelf-renderer,ytmusic-grid-renderer');
    const section = clean(shelf?.querySelector('h2, .header .title, #header .title'));
    const subtitle = clean(item.querySelector('.subtitle, .secondary-flex-columns, .flex-column:nth-child(2)'));
    const image = item.querySelector('img')?.src ?? '';
    const occurrence = seen.get(path) ?? 0;
    seen.set(path, occurrence + 1);
    rows.push({ key: `${keyFor(path)}-${occurrence}`, value: { title, subtitle, section, path, route, image: image.startsWith('https://') ? image : '' } });
  }
  return rows;
}

function keyFor(path: string) {
  let hash = 0;
  for (let i = 0; i < path.length; i++) hash = Math.imul(31, hash) + path.charCodeAt(i) | 0;
  return (hash >>> 0).toString(36);
}

startAgent(definePageModule({
  readers: {
    principal: value(principal),
    catalog: feed({ max: 100 }),
    playback: feed({ max: 1 }),
  },
  controls: { pause: (_, doc) => pause(doc) },
  start(page) {
    const doc = page.document;
    let timer = 0;
    let last = '';
    const schedule = () => {
      if (timer) return;
      timer = window.setTimeout(() => {
        timer = 0;
        if (!principal()) { last = ''; return; }
        const rows = catalog(doc);
        const data = JSON.stringify(rows);
        if (data !== last && rows.length) {
          page.feed('catalog').publish(rows, { complete: false });
          last = data;
        }
      }, 350);
    };
    const observer = new MutationObserver(schedule);
    observer.observe(doc, { childList: true, subtree: true, attributes: true, attributeFilter: ['src','href','hidden'] });
    schedule();
    window.setTimeout(schedule, 1500);
    page.onDocument(schedule);
    doc.addEventListener('visibilitychange', () => { if (doc.hidden) pause(doc); });
    doc.addEventListener('play', () => { if (doc.hidden) pause(doc); }, true);
  },
}));
