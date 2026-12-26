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

startAgent(definePageModule({
  readers: {
    principal: value(principal),
    catalog: feed({ max: 100 }),
    playback: feed({ max: 1 }),
  },
  controls: { pause: (_, doc) => pause(doc) },
  start(page) {
    page.onDocument(doc => {
      doc.addEventListener('visibilitychange', () => { if (doc.hidden) pause(doc); });
      doc.addEventListener('play', () => { if (doc.hidden) pause(doc); }, true);
    });
  },
}));
