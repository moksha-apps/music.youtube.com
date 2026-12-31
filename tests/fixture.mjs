import { readFileSync } from 'node:fs';
import { stripTypeScriptTypes } from 'node:module';
import { runInNewContext } from 'node:vm';

// Load the real reader and controls with synthetic page inputs. No network,
// cookies, persisted profiles or Android processes participate in these tests.
export function makeAdapter(source = readFileSync(new URL('../page.ts', import.meta.url), 'utf8')) {
  const adapter = stripTypeScriptTypes(source).replace(/^import .* from '@moksha\/page';/m, '');
  return async function fixture(path, rows = []) {
    let module, update;
    const origin = 'https://music.youtube.com';
    const location = new URL(path, origin);
    const config = { LOGGED_IN: true, DATASYNC_ID: '12345||67890' };
    const publications = new Map();
    const events = new Map();
    const pending = [];
    const doc = {
      hidden: false,
      querySelector(selector) {
        if (selector === 'video,audio') return this.media;
        if (selector === '.ad-showing') return this.ad;
        return null;
      },
      querySelectorAll(selector) {
        if (selector === 'ytmusic-player-page [role="tab"]') return this.tabs ?? [];
        if (selector.startsWith('ytmusic-chip-cloud-renderer')) return this.chips ?? [];
        if (selector.startsWith('ytmusic-responsive-header-renderer,')) return this.headers ?? [];
        if (selector.startsWith('ytmusic-responsive-list-item-renderer')) return rows;
        if (selector === 'ytmusic-menu-renderer button') return rows.flatMap(item => item.buttons);
        if (selector === 'audio,video') return this.media ? [this.media] : [];
        if (selector.includes('rewind-button')) return this.episode ? [visible()] : [];
        if (selector.includes('ytmusic-message-renderer')) return this.message ? [this.message] : [];
        return [];
      },
      addEventListener(name, listener) { events.set(name, listener); },
    };
    const window = {
      ytcfg: { get: name => config[name] },
      setTimeout(callback) { pending.push(callback); return pending.length; },
    };
    const context = {
      crypto, URL, URLSearchParams, TextEncoder, window, location, document:doc, HTMLVideoElement: class {}, HTMLAnchorElement: class {},
      getComputedStyle: item => ({ visibility: item.hidden ? 'hidden' : 'visible' }),
      definePageModule: options => options, startAgent: options => { module = options; },
      value: read => read, feed: options => options,
      MutationObserver: class {
        constructor(callback) { update = callback; }
        observe() {}
      },
    };
    runInNewContext(adapter, context);
    module.start({
      document: doc, onDocument() {},
      feed: name => ({ publish: items => publications.set(name, items) }),
    });
    module.readers.principal();
    // The owner becomes usable only when the asynchronous digest completes.
    for (let attempt = 0; !module.readers.principal() && attempt < 100; attempt++) {
      await new Promise(resolve => setTimeout(resolve, 1));
    }
    if (!module.readers.principal()) throw new Error('Fixture owner not ready');
    const refresh = (...changed) => {
      update(changed.map(target => ({ target, type: 'childList' })));
      while (pending.length) pending.shift()();
      return publications.get('catalog') ?? [];
    };
    return {
      doc, config, refresh, publications, events,
      panel(key) {
        const controller = new AbortController();
        let timer;
        window.setTimeout = callback => { timer = callback; return 1; };
        window.clearTimeout = () => { timer = undefined; };
        const view = {
          rows: [],
          close: () => controller.abort(),
          pending: () => !!timer,
          tick() { const next = timer; timer = undefined; next?.(); },
        };
        module.readers.panel.load(key, controller.signal, {publish: rows => { view.rows = rows; }});
        return view;
      },
      act: (name, args) => module.controls[name](args, doc),
      documentKey: module.readers.browseDocument(),
    };
  };
}

function visible() {
  return { getClientRects: () => [1], closest: () => null, getAttribute: () => null };
}

export function row(title, path = '/watch?v=ABCDEFGHIJK') {
  const link = new URL(path, 'https://music.youtube.com');
  const item = {
    ...visible(), nodeType: 1, textContent: title, clicks: 0, duration: '3:12',
    closest(selector) { return selector.startsWith('ytmusic-responsive-list-item-renderer') ? this : null; },
    querySelector(selector) {
      if (selector === '.title a[href]') return link;
      if (selector === '.title') return this;
      if (selector.startsWith('.duration')) return {textContent: this.duration};
      return null;
    },
    querySelectorAll(selector) { return selector === 'ytmusic-menu-renderer button' ? this.buttons : []; },
    buttons: [{
      ...visible(),
      closest: selector => selector.startsWith('ytmusic-responsive-list-item-renderer') ? item : null,
      scrollIntoView() {},
      click() { item.clicks++; },
    }],
  };
  return item;
}
