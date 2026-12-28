import { definePageModule, feed, startAgent, value } from '@moksha/page';

const documentKey = crypto.randomUUID();
// A new watch document has no verified native playback request yet.
let blocked = true;
// Keep a refresh bounded even when a radio station loads dozens of entries.
const queueSize = 25;
let refreshQueue: ((pageIndex: number, held?: string) => boolean) | undefined;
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
    if (pending) retireQueue();
    pending = undefined;
    digest = null;
    return signed === false ? false : null;
  }
  if (pending !== id) {
    retireQueue();
    digest = null;
    pending = id;
    crypto.subtle.digest('SHA-256', new TextEncoder().encode(id)).then(bytes => {
      if (pending !== id) return;
      digest = Array.from(new Uint8Array(bytes), n => n.toString(16).padStart(2, '0')).join('');
      if (location.pathname !== '/watch') scheduleCatalog();
    }).catch(() => { if (pending === id) pending = undefined; });
  }
  return digest;
}

// A delayed play promise must not report success after Pause, navigation
// or a change of owner. Do not let an older promise cancel a newer gesture.
let playAttempt = 0;
async function playMedia(doc: Document, media: HTMLMediaElement, id: string) {
  const owner = principal();
  if (!owner || doc.hidden || media.error) return false;
  const attempt = ++playAttempt;
  blocked = false;
  try {
    await media.play();
    if (attempt !== playAttempt) {
      if (blocked) media.pause();
      return false;
    }
    if (blocked || doc.hidden || principal() !== owner || activeItem(doc) !== id ||
        media.error || doc.querySelector('video,audio') !== media) {
      blocked = true;
      media.pause();
      return false;
    }
    return !media.paused;
  } catch {
    if (attempt === playAttempt) blocked = true;
    return false;
  }
}

function pause(doc: Document) {
  playAttempt++;
  const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
  media.forEach(item => item.pause());
  return media.every(item => item.paused);
}

type Credit = { title: string; path: string };
type Row = {
  key: string;
  value: {
    episode?: Episode; scopes?: Credit[]; playlistDialog?: {label: string; token: string};
    kind?: string; buttons?: Switch[]; choosers?: Omit<Switch, 'on'>[]; wide?: boolean; sectionPath?: string;
    filters?: Filter[]; actions?: Credit[]; description?: string; number?: string; menu?: string;
    credits?: Credit[]; batch?: number; more?: boolean; continuation?: boolean;
    title: string; subtitle: string; path: string; image: string; section: string; route: string; documentKey: string;
  };
};
const clean = (n?: Element | null) => n?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 150) ?? '';

const menuButtons = new WeakMap<Element, string>();
const itemSelector = 'ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer, ytmusic-multi-row-list-item-renderer, ytmusic-navigation-button-renderer';
const menuSelector = 'ytmusic-menu-renderer button';

function itemLink(item: Element) {
  return item.querySelector<HTMLAnchorElement>('.title a[href]') ??
    item.querySelector<HTMLAnchorElement>('a[href^="watch?"], a[href^="/watch?"]') ??
    item.querySelector<HTMLAnchorElement>('a[href]');
}

// Never send a row index back to a virtualized list. A recycled row must
// still have this exact button, title and destination when the menu opens.
function menuFor(item: Element) {
  const buttons = item.querySelectorAll<HTMLButtonElement>(menuSelector);
  if (buttons.length !== 1 || !visibleControl(buttons[0])) return undefined;
  const button = buttons[0];
  const known = menuButtons.get(button);
  if (known) return known;
  const token = crypto.randomUUID();
  menuButtons.set(button, token);
  return token;
}

// A page header switch such as Subscribe. The title and the pressed state come
// from the rendered button, so a later press can be checked against both.
type Switch = { title: string; token: string; on: boolean };
const switches = new WeakMap<HTMLElement, string>();
function tokenFor(node: HTMLElement, tokens = switches) {
  const token = tokens.get(node) ?? crypto.randomUUID();
  tokens.set(node, token);
  return token;
}
const labelOf = (node: Element) => clean(node) || (node.getAttribute('aria-label') ?? '').trim().slice(0, 150);
const exposed = (node: HTMLElement | null): node is HTMLElement =>
  visibleControl(node) && !node!.closest('[aria-hidden=true],[inert]');

function headerSwitches(header: Element) {
  const found: { button: HTMLElement; value: Switch }[] = [];
  for (const button of header.querySelectorAll<HTMLElement>(
    'ytmusic-subscribe-button-renderer button, ytmusic-toggle-button-renderer button, yt-button-renderer button, yt-button-shape button')) {
    if (!exposed(button)) continue;
    const text = [clean(button), (button.getAttribute('aria-label') ?? '').trim()];
    const match = text.map(label => /^(subscribed?|unsubscribe|save to library|remove from library|edit playlist)\b/i.exec(label)?.[1].toLowerCase())
      .find(Boolean);
    if (!match) continue;
    const title = match.startsWith('subscri') || match === 'unsubscribe' ? 'Subscribe' : match === 'edit playlist' ? 'Edit playlist' : 'Save to library';
    if (found.some(item => item.value.title === title)) continue;
    found.push({button, value: {title, token: tokenFor(button),
      on: /^(?:subscribed|unsubscribe|remove)/.test(match) || button.getAttribute('aria-pressed') === 'true' && title !== 'Edit playlist'}});
  }
  return found;
}

function pageHeader(doc: Document) {
  return Array.from(doc.querySelectorAll('ytmusic-responsive-header-renderer, ytmusic-immersive-header-renderer, ytmusic-visual-header-renderer'))
    .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page'));
}

// The site's own drop-downs on a page: chart country, library order, episode order.
function pageChoosers(doc: Document) {
  const found: { button: HTMLElement; title: string; token: string }[] = [];
  for (const node of doc.querySelectorAll<HTMLElement>('ytmusic-sort-filter-button-renderer')) {
    if (!exposed(node) || node.closest('ytmusic-player-page')) continue;
    const button = node.querySelector<HTMLElement>('a,button,[role=button]') ?? node;
    const title = labelOf(node);
    if (title) found.push({button, title, token: tokenFor(button)});
    if (found.length === 4) break;
  }
  return found;
}

const pagePath = /^\/(watch|browse|channel|playlist|podcast|new_releases|charts|moods_and_genres|podcasts|library|history|@)/;
function localPath(link: HTMLAnchorElement | null | undefined) {
  if (!link?.href || link.origin !== origin || link.username || link.password || !pagePath.test(link.pathname)) return;
  const path = link.pathname + link.search;
  return path.length <= 1200 ? path : undefined;
}

// Menus, dialogs and messages the site has opened on top of its page. Each
// button carries a token for one press. Nothing here is pressed while reading.
type Choice = {
  kind: 'choice' | 'playlist' | 'credit' | 'setting' | 'option' | 'tab' | 'dialog' | 'button' | 'form' | 'notice' | 'rate';
  title: string; detail?: string; path?: string; token?: string; on?: boolean; section?: string; target?: string;
};
const pressable = new WeakMap<HTMLElement, string>();

// One thing a person asked for. What it is about is fixed when it begins and
// never grows from what a popup shows. Only its own reader sees the menu or
// dialog it opened, and a new one waits until the last has nothing left to open.
type Operation = {
  id: string; owner: string;
  /** The exact song, or the exact playlists when it is about a whole page. */
  video: string; lists: Set<string>;
  /** The playlist the song's row is in, and which of its rows it is. */
  from: string; place: string;
  /** The songs of a whole queue, in their order and with every repeat. */
  songs: string[];
  /** The playlist that was picked, also while the site asks about it. */
  target: string;
  /** The last button pressed. Questions and forms can only follow a press. */
  pressed: string; closed: boolean; before: string; until: number;
};
type Waiting = { id: string; until: number; video: string; target: string };
const operationId = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
let operation: Operation | undefined;
let unanswered: Waiting[] = [];
const notices = new Map<HTMLElement, { text: string; data: unknown; id: string; tied: boolean; list?: string }>();

// The site keeps the songs and playlists behind a menu on its elements. This is
// only compared with what was asked for, never followed.
const dataOf = (node: Element): any => {
  const part = node as Element & { data?: unknown; polymerController?: { data?: unknown } };
  return part.data ?? part.polymerController?.data;
};
function idsIn(value: unknown, names: string[], found = new Set<string>(), left = { count: 4000 }) {
  if (!value || typeof value !== 'object' || left.count-- <= 0) return found;
  for (const [name, part] of Object.entries(value)) {
    if (typeof part === 'string') { if (names.includes(name) && part.length <= 80) found.add(part); }
    else idsIn(part, names, found, left);
  }
  return found;
}
const videoId = /^[A-Za-z0-9_-]{11}$/;
const listOf = (id: string) => id.replace(/^VL(?=.{3})/, '');
const listsIn = (value: unknown) => new Set(Array.from(idsIn(value, ['playlistId', 'browseId']), listOf));
// Every object the site keeps under one name, such as one kind of action.
function under(value: unknown, name: string, found: any[] = [], left = { count: 4000 }) {
  if (!value || typeof value !== 'object' || left.count-- <= 0) return found;
  for (const [key, part] of Object.entries(value)) {
    if (!part || typeof part !== 'object') continue;
    if (key === name) found.push(part);
    under(part, name, found, left);
  }
  return found;
}
const sameOrder = (a: string[], b: string[]) => a.length > 0 && a.length === b.length && a.every((id, i) => id === b[i]);
const only = (found: Iterable<string>) => { const all = Array.from(new Set(found)); return all.length === 1 ? all[0] : ''; };
const videoNames = ['videoId', 'addedVideoId', 'removedVideoId'];

// A song's menu is the one whose own save, rating or queue action names that song and no other.
function ownMenu(data: unknown, asked: Operation) {
  if (asked.video) {
    const owners = ['addToPlaylistEndpoint', 'queueTarget', 'target', 'playlistEditEndpoint'].flatMap(name => under(data, name))
      .flatMap(part => Array.from(idsIn(part, ['videoId', 'removedVideoId'])));
    return only(owners.length ? owners : idsIn(data, ['videoId'])) === asked.video;
  }
  const lists = listsIn(data);
  if (asked.lists.size) return Array.from(asked.lists).some(id => lists.has(id));
  const videos = Array.from(idsIn(data, videoNames));
  return asked.songs.length ? videos.every(id => asked.songs.includes(id)) : !videos.length && !idsIn(data, ['playlistId']).size;
}

// What a button would change, taken from the action it carries. It is proven only
// when that action names exactly what was asked for. Its words and its age prove nothing.
type Deed = { effect: 'remove' | 'delete' | 'edit' | 'save' | 'create' | 'add' | ''; proven: boolean; target: string };
const createdSongs = (data: unknown) => under(data, 'createPlaylistEndpoint').map(part =>
  Array.isArray(part.videoIds) ? part.videoIds.filter((id: unknown) => typeof id === 'string') as string[] :
    typeof part.videoIds === 'string' ? [part.videoIds] : typeof part.videoId === 'string' ? [part.videoId] : []);
const wantedSongs = (asked: Operation) => asked.video ? [asked.video] : asked.songs;
function deedOf(data: unknown, asked: Operation, title: string): Deed {
  const listed = (found: any[]) => only(found.map(part => typeof part.playlistId === 'string' ? listOf(part.playlistId) : ''));
  const mine = (id: string) => !asked.video && asked.lists.size === 1 && asked.lists.has(id);
  const deletes = under(data, 'deletePlaylistEndpoint');
  if (deletes.length) { const target = listed(deletes); return {effect: 'delete', target, proven: mine(target)}; }
  const edits = under(data, 'playlistEditEndpoint');
  if (edits.length) {
    const target = listed(edits);
    const actions = edits.flatMap(part => Array.isArray(part.actions) ? part.actions : []);
    if (actions.some(action => action?.removedVideoId)) return {effect: 'remove', target, proven: !!asked.video && !!asked.place &&
      edits.length === 1 && actions.length === 1 && !!target && target === asked.from &&
      actions[0].removedVideoId === asked.video && actions[0].setVideoId === asked.place};
    const added = actions.map(action => typeof action?.addedVideoId === 'string' ? action.addedVideoId : '');
    return {effect: 'add', target, proven: edits.length === 1 && !!target && target === asked.target && sameOrder(added, wantedSongs(asked))};
  }
  const editors = under(data, 'playlistEditorEndpoint');
  if (editors.length) { const target = listed(editors); return {effect: 'edit', target, proven: mine(target)}; }
  const created = createdSongs(data);
  if (created.length) return {effect: 'create', target: '', proven: created.length === 1 && sameOrder(created[0], wantedSongs(asked))};
  const saves = under(data, 'addToPlaylistEndpoint');
  if (saves.length) {
    const songs = saves.flatMap(part => Array.isArray(part.videoIds) ? part.videoIds : part.videoId ? [part.videoId] : []);
    const list = listed(saves);
    return {effect: 'save', target: '', proven: songs.length ? sameOrder(songs, wantedSongs(asked)) : mine(list)};
  }
  const word = /^(?:remove|delete)\b(?!.*\b(?:library|queue|liked|likes|download)\b)|^edit playlist\b|^(?:save|add) to (?:a )?playlist\b|^(?:\+ )?new playlist\b/i.test(title);
  return {effect: word ? 'edit' : '', target: '', proven: false};
}
// The page never saw which song a form with no songs was for, so later ones are no proof either.
let songFormAsked = false;
function formDeed(form: Element, asked: Operation): Deed {
  const data = dataOf(form);
  const lists = Array.from(idsIn(data, ['playlistId']), listOf);
  if (lists.length || asked.lists.size) return {effect: 'edit', target: only(lists), proven: !asked.video && lists.length === 1 && asked.lists.size === 1 && asked.lists.has(lists[0])};
  const songs = Array.isArray(data?.videoIds) ? data.videoIds : typeof data?.videoIds === 'string' ? [data.videoIds] : createdSongs(data)[0] ?? [];
  const wanted = wantedSongs(asked);
  if (wanted.length) return {effect: 'create', target: '', proven: sameOrder(songs, wanted)};
  return {effect: 'create', target: '', proven: !!data && !songs.length && !idsIn(data, videoNames).size && !songFormAsked};
}
// Only an explicit answer counts. Anything else is unknown, not off.
const pressedState = (value?: string | null) => value === 'true' ? true : value === 'false' ? false : undefined;

const messageSelector = 'yt-notification-action-renderer tp-yt-paper-toast, ytmusic-notification-action-renderer tp-yt-paper-toast';
function openMessages(doc: Document) {
  return Array.from(doc.querySelectorAll<HTMLElement>(messageSelector)).filter(note => exposed(note) &&
    (note.classList.contains('paper-toast-open') || note.hasAttribute('opened') || note.style?.opacity === '1'));
}
const messageData = (note: HTMLElement) => dataOf(note.closest('yt-notification-action-renderer, ytmusic-notification-action-renderer') ?? note);

// A new message is shown with the only press still waiting for one. It counts as
// the answer only when the site's own data names the same song or playlist.
function readMessages(doc: Document) {
  const now = Date.now();
  unanswered = unanswered.filter(item => item.until > now);
  const open = openMessages(doc);
  for (const note of notices.keys()) if (!open.includes(note)) notices.delete(note);
  for (const note of open) {
    const text = clean(note);
    const data = messageData(note);
    const known = notices.get(note);
    if (known && known.text === text && known.data === data) continue;
    const waiting = unanswered.length === 1 ? unanswered[0] : undefined;
    const videos = idsIn(data, videoNames);
    const lists = listsIn(data);
    const other = waiting && (waiting.video && videos.size && !videos.has(waiting.video) || waiting.target && lists.size && !lists.has(waiting.target));
    const id = waiting && !other ? waiting.id : '';
    // Naming the playlist alone could answer another song's change to it.
    const song = !!waiting?.video && only(videos) === waiting.video;
    const tied = !!id && (waiting?.target ? lists.has(waiting.target) && (song || !waiting.video) : song);
    notices.set(note, {text, data, id, tied, list: lists.size === 1 ? Array.from(lists)[0] : undefined});
    if (!id) continue;
    unanswered = [];
    if (operation?.id === id) operation.until = 0;
  }
}

const outline = (rows: Choice[]) => rows.map(row => row.kind + ':' + row.title).join('\n').slice(0, 4000);
// Something new is on screen, so the next request need not wait for it. This is no answer to any press.
function settle(rows: Choice[]) {
  if (!operation || !rows.length || outline(rows) === operation.before) return;
  operation.until = 0;
}

function popupRows(doc: Document, id: string) {
  readMessages(doc);
  const own = operation?.id === id;
  const {rows, targets} = own ? popupChoices(doc, operation) : {rows: [] as Choice[], targets: new Map<string, HTMLElement>()};
  if (own) settle(rows);
  for (const [note, known] of notices) {
    if (known.id !== id) continue;
    const button = Array.from(note.querySelectorAll<HTMLElement>('button, a')).find(exposed);
    const row: Choice = {kind: 'notice', title: clean(note.querySelector('#text, .text')) || known.text, detail: button ? labelOf(button) : '',
      path: button instanceof HTMLAnchorElement ? localPath(button) : undefined, section: known.tied ? 'tied' : '', target: known.list};
    if (!row.title) continue;
    if (button) { row.token = tokenFor(button, pressable); targets.set(row.token, button); }
    rows.push(row);
  }
  return {rows, targets};
}

function escapePopup(doc: Document) {
  doc.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', code: 'Escape', keyCode: 27, bubbles: true, composed: true} as KeyboardEventInit));
}

function beginOperation(args: Record<string, any>, doc: Document, owner: string) {
  if (typeof args.operation !== 'string' || !operationId.test(args.operation) || operation?.id === args.operation) return false;
  readMessages(doc);
  const {rows} = popupChoices(doc);
  settle(rows);
  if (rows.length) { escapePopup(doc); return false; }
  if (operation && operation.owner === owner && Date.now() < operation.until) return false;
  // The same words can answer two presses in a row. Without the site's own data they look like one message.
  if (args.quiet === true && Array.from(notices.values()).some(note => note.data === undefined)) return false;
  let video = '';
  let lists = new Set<string>();
  let from = '';
  let songs: string[] = [];
  if (typeof args.item === 'string' && args.item) {
    if (!args.item.startsWith('/')) return false;
    const query = new URL(args.item, origin).searchParams;
    video = query.get('v') ?? '';
    if (video && !videoId.test(video)) return false;
    if (!video) lists = listsFor(doc, args.item);
    else from = listOf(query.get('list') ?? '');
    if (!video && !lists.size) return false;
  } else if (args.queue === true) {
    songs = queueSongs(doc);
  }
  operation = {id: args.operation, owner, video, lists, from, place: '', songs, target: '', pressed: '', closed: false, before: '', until: Date.now() + 4000};
  return true;
}

// Every song of the queue in order. Empty when one of them has no ID.
function queueSongs(doc: Document) {
  const all = Array.from(doc.querySelectorAll('ytmusic-player-queue-item'), item => queueDetails(item).video ?? '');
  return all.every(Boolean) ? all : [];
}

// Which row of a playlist this is. The same song can be in it twice.
const placeOf = (item: Element) => only(idsIn(dataOf(item), ['playlistSetVideoId', 'setVideoId']));

// An album or artist has no playlist in its address. Its own row names the
// playlists its menu is about, and that is read before the menu opens.
function listsFor(doc: Document, path: string) {
  const address = new URL(path, origin);
  const list = address.searchParams.get('list');
  if (list) return new Set([listOf(list)]);
  const browse = address.pathname.split('/').pop() ?? '';
  const found = new Set(browse.length > 9 ? [listOf(browse)] : []);
  for (const item of doc.querySelectorAll(itemSelector)) {
    const link = itemLink(item);
    if (link?.origin !== origin || link.pathname + link.search !== path || !item.querySelector(menuSelector)) continue;
    for (const id of idsIn((dataOf(item) as any)?.menu, ['playlistId'])) found.add(listOf(id));
    break;
  }
  return found;
}

function popupChoices(doc: Document, asked?: Operation) {
  const rows: Choice[] = [];
  const targets = new Map<string, HTMLElement>();
  const add = (row: Choice, button?: HTMLElement | null) => {
    if (rows.length >= 90 || !row.title) return;
    if (button) { row.token = tokenFor(button, pressable); targets.set(row.token, button); }
    rows.push(row);
  };
  const all = (selector: string, root: ParentNode = doc) => Array.from(root.querySelectorAll<HTMLElement>(selector)).filter(exposed);
  for (const menu of all('ytmusic-menu-popup-renderer, ytmusic-multi-select-menu-renderer')) {
    const data = dataOf(menu);
    if (asked && !ownMenu(data, asked)) continue;
    for (const item of all('ytmusic-menu-navigation-item-renderer, ytmusic-menu-service-item-renderer, ytmusic-toggle-menu-service-item-renderer, ytmusic-multi-select-menu-item-renderer', menu)) {
      const checked = item.getAttribute('aria-checked') ?? item.getAttribute('aria-selected');
      const title = clean(item);
      const deed = asked ? deedOf(dataOf(item), asked, title) : undefined;
      // A change the site does not tie to this exact item is only shown. "site" says that it is finished there.
      const loose = !!deed?.effect && !deed.proven;
      add({kind: 'choice', title, path: loose ? undefined : localPath(item.querySelector<HTMLAnchorElement>('a[href]')), section: loose ? 'site' : deed?.effect, target: deed?.proven ? deed.target : undefined,
        on: checked === 'true' || item.hasAttribute('selected')}, loose ? undefined : item.querySelector<HTMLElement>('a') ?? item);
    }
    const rating = all('ytmusic-like-button-renderer', menu)[0];
    const mark = !rating || asked?.video && only(under(dataOf(rating), 'target').flatMap(part => Array.from(idsIn(part, ['videoId'])))) !== asked.video ? '' :
      rating.getAttribute('like-status');
    if (mark) {
      add({kind: 'credit', section: 'rating', title: mark.toLowerCase()});
      for (const button of all('ytmusic-like-button-renderer button', menu)) {
        const word = /^(?:remove )?(dislike|like)\b/i.exec((button.getAttribute('aria-label') ?? '').trim())?.[1].toLowerCase();
        const on = pressedState(button.getAttribute('aria-pressed'));
        if (word) add({kind: 'rate', title: word, on}, on === undefined ? undefined : button);
      }
    }
  }
  for (const box of all('ytmusic-add-to-playlist-renderer')) {
    if (asked && (asked.video || asked.lists.size) && !asked.pressed) continue;
    const wanted = asked ? wantedSongs(asked) : [];
    const songs = idsIn(dataOf(box), ['addedVideoId', 'removedVideoId']);
    if (wanted.length && songs.size && !wanted.some(id => songs.has(id))) continue;
    for (const item of all('ytmusic-playlist-add-to-option-renderer', box)) {
      // "section" says that the site names the same song. "target" is the playlist itself.
      // Without both, the row is shown but cannot be pressed here.
      const option = dataOf(item) as any;
      const target = only(Array.from(idsIn(option, ['playlistId']), listOf)) || undefined;
      const adds = under(option, 'playlistEditEndpoint').map(part => (Array.isArray(part.actions) ? part.actions : [])
        .map((action: any) => action?.addedVideoId ?? action?.removedVideoId ?? ''));
      const same = adds.length > 0 && adds.every(all => sameOrder(all, wanted));
      const mark = pressedState(item.getAttribute('aria-checked') ?? item.querySelector('[aria-checked]')?.getAttribute('aria-checked'));
      const holds = option?.containsSelectedVideos;
      const on = mark ?? (holds === 'ALL' ? true : holds === 'NONE' ? false : undefined);
      add({kind: 'playlist', section: same ? 'same' : '', target, title: clean(item.querySelector('#title, .title')) || clean(item), detail: clean(item.querySelector('#details, .details, .subtitle, .byline')),
        on}, same && target ? item.querySelector<HTMLElement>('button') ?? item : undefined);
    }
    for (const button of all('.actions button, #actions button, .new-playlist-button button', box))
      if (/^(?:\+ )?new playlist$/i.test(labelOf(button))) {
        // The button's own action, or else the chooser's, has to name the songs of this request.
        const data = dataOf(button.closest('yt-button-renderer') ?? button);
        const made = under(createdSongs(data).length ? data : dataOf(box), 'createPlaylistEndpoint');
        const deed = asked && deedOf(made.map(createPlaylistEndpoint => ({createPlaylistEndpoint})), asked, 'New playlist');
        const proven = deed?.effect === 'create' && deed.proven;
        add({kind: 'button', title: 'New playlist', section: proven ? 'create' : 'site'}, proven ? button : undefined);
      }
  }
  // An operation about one item sees a question, credits or a form only after its own press.
  const named = !!asked && (!!asked.video || asked.lists.size > 0);
  const answered = !named || !!asked?.pressed;
  if (answered) for (const box of all('ytmusic-dismissable-dialog-renderer, ytmusic-dialog'))
    for (const part of all('ytmusic-dismissable-dialog-content-section-renderer', box))
      add({kind: 'credit', section: clean(part.querySelector('.title, #title')), title: (part.querySelector<HTMLElement>('.subtitle, #subtitle')?.innerText ?? '').replace(/\s*\n\s*/g, '\n').trim().slice(0, 600)});
  if (answered) for (const box of all('yt-confirm-dialog-renderer, ytmusic-confirm-dialog-renderer')) {
    const data = dataOf(box) as any;
    const names = new Set([...idsIn(data, videoNames), ...listsIn(data)]);
    const ours = asked ? [...wantedSongs(asked), ...asked.lists, asked.target, asked.from].filter(Boolean) : [];
    if (asked && names.size && !ours.some(id => names.has(id))) continue;
    const deed = asked && deedOf(data?.confirmButton ?? data, asked, '');
    const proven = !!deed?.proven || !!asked && !named && !asked.songs.length && !names.size;
    add({kind: 'dialog', title: clean(box.querySelector('#title, .title')) || clean(box.querySelector('yt-formatted-string')),
      detail: clean(box.querySelector('#scroller, #content, .content')), section: proven ? deed?.effect : 'site', target: deed?.target || undefined});
    for (const button of all('button', box)) {
      const safe = proven || refusal.test(labelOf(button));
      add({kind: 'button', title: labelOf(button), section: safe ? '' : 'site'}, safe ? button : undefined);
    }
  }
  if (answered) for (const form of all('ytmusic-playlist-form')) {
    const deed = asked && formDeed(form, asked);
    // The form of another playlist is never shown for this one.
    if (deed?.effect === 'edit' && deed.target && !deed.proven) continue;
    const save = formParts(form);
    if (save) add({kind: 'form', title: save.name.value || 'New playlist', detail: save.about?.value ?? '', section: save.privacy, target: deed?.target || undefined,
      on: !!save.name.value}, deed?.proven ? save.button : undefined);
  }
  if (!named) for (const pane of all('ytmusic-settings-page')) {
    for (const tab of all('[role=tab], tp-yt-paper-item', pane))
      if (!tab.closest('ytmusic-setting-category-collection-renderer')) add({kind: 'tab', title: clean(tab), on: tab.getAttribute('aria-selected') === 'true' || tab.classList.contains('iron-selected')}, tab);
    for (const item of all('ytmusic-setting-boolean-renderer, ytmusic-setting-single-option-menu-renderer, ytmusic-setting-action-renderer', pane)) {
      const title = clean(item.querySelector('#title, .title')) || clean(item);
      const detail = clean(item.querySelector('#summary, .summary, .subtitle'));
      const flip = item.querySelector<HTMLElement>('[role=button][aria-pressed], [role=switch], tp-yt-paper-toggle-button, ytmusic-toggle-button-renderer button');
      if (flip && exposed(flip)) {
        const on = pressedState(flip.getAttribute('aria-pressed') ?? flip.getAttribute('aria-checked'));
        add({kind: 'setting', title, detail, on}, on === undefined ? undefined : flip);
      } else {
        const button = item.querySelector<HTMLElement>('tp-yt-paper-dropdown-menu, ytmusic-dropdown-renderer, button, [role=button]');
        if (button && exposed(button)) add({kind: 'option', title, detail: detail || clean(button)}, button);
      }
    }
  }
  return {rows, targets};
}

const refusal = /^(?:cancel|close|no|not now)$/i;
const audienceOf = (item: Element) => /^(private|unlisted|public)\b/i.exec(clean(item))?.[1].toLowerCase() ?? '';
function formParts(form: HTMLElement) {
  const name = form.querySelector<HTMLInputElement>('#title-input input, input[aria-label="Title"], input');
  const about = form.querySelector<HTMLTextAreaElement>('#description-textarea textarea, textarea');
  const chooser = form.querySelector<HTMLElement>('ytmusic-dropdown-renderer');
  const owner = form.closest('tp-yt-paper-dialog, ytmusic-dialog') ?? form;
  const saves = Array.from(owner.querySelectorAll<HTMLButtonElement>('button')).filter(button =>
    exposed(button) && /^(?:create|save|done)$/i.test(labelOf(button)));
  if (!name || saves.length !== 1) return;
  // Only one explicit selection says who can see the playlist. A label or a list of every choice does not.
  const chosen = chooser && exposed(chooser) ? Array.from(chooser.querySelectorAll<HTMLElement>('tp-yt-paper-item, [role=option]'))
    .filter(item => item.getAttribute('aria-selected') === 'true' || item.classList.contains('iron-selected')) : [];
  const privacy = chosen.length === 1 ? audienceOf(chosen[0]) : '';
  return {name, about, chooser, privacy, button: saves[0]};
}

function watchPopup(key: string, signal: AbortSignal, publish: (rows: Choice[]) => void) {
  const id = key.startsWith('popup:') ? key.slice(6) : '';
  if (!operationId.test(id)) return;
  const owner = principal();
  let last = '';
  let timer = 0;
  const read = () => {
    if (signal.aborted) return;
    const rows = owner && principal() === owner ? popupRows(document, id).rows : [];
    const data = JSON.stringify(rows);
    if (data !== last) { last = data; publish(rows); }
    timer = window.setTimeout(read, 220);
  };
  signal.addEventListener('abort', () => window.clearTimeout(timer), {once: true});
  read();
}

// One press for one gesture. A used token never presses anything twice.
function pressPopup(args: Record<string, any>, doc: Document) {
  const owner = principal();
  if (!owner || args.document !== documentKey) return false;
  if (args.action === 'begin') return beginOperation(args, doc, owner);
  const own = operation?.id === args.operation && operation?.owner === owner ? operation : undefined;
  if (args.action === 'end' || args.action === 'close') {
    if (!own) return false;
    own.closed = true;
    if (args.action === 'end') own.until = 0;
    if (popupChoices(doc).rows.length) escapePopup(doc);
    return true;
  }
  if (args.action === 'escape') {
    if (!own || own.closed) return false;
    if (popupChoices(doc, own).rows.some(row => row.kind === 'dialog')) escapePopup(doc);
    return true;
  }
  const {rows, targets} = popupRows(doc, args.operation);
  const button = targets.get(args.token);
  const row = rows.find(item => item.token === args.token);
  if (!args.token || !button || !row || row.title !== args.title || row.kind !== 'notice' && (!own || own.closed)) return false;
  // What the line would do is read again here, together with the queue it was made for.
  if ((args.section ?? '') !== (row.section ?? '') || own?.songs.length && !sameOrder(own.songs, queueSongs(doc))) return false;
  const wait = () => {
    if (own && row.kind === 'playlist') own.target = row.target ?? '';
    const target = own?.target || row.target || '';
    unanswered = [...unanswered.filter(item => item.id !== args.operation), {id: args.operation, until: Date.now() + 10000, video: own?.video ?? '', target}];
    if (own) {
      own.pressed = row.title;
      if (row.section === 'create' && wantedSongs(own).length) songFormAsked = true;
      own.before = outline(rows.filter(item => item.kind !== 'notice'));
      own.until = Date.now() + 4000;
    }
  };
  if (args.action === 'press' && row.kind !== 'form') {
    // The same playlist, in the same state the person saw.
    if (row.kind === 'playlist' && (row.section !== 'same' || !row.target || row.target !== args.target)) return false;
    if (['playlist', 'setting', 'rate'].includes(row.kind) && row.on !== args.on) return false;
    pressable.delete(button);
    if (!/^(?:cancel|close|no)$/i.test(row.title) && !['setting', 'option', 'tab'].includes(row.kind)) wait();
    button.click();
    return true;
  }
  if (!own || args.action !== 'submit' || row.kind !== 'form') return false;
  const form = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-playlist-form')).find(exposed);
  const parts = form && formParts(form);
  const name = typeof args.name === 'string' ? args.name.trim() : '';
  if (!parts || parts.button !== button || !parts.privacy || !['private', 'unlisted', 'public'].includes(args.privacy) || !name || name.length > 150) return false;
  // Somebody else can have changed the playlist since. Only the values the person saw may be replaced.
  if (parts.name.value !== args.wasName || (parts.about?.value ?? '') !== args.wasAbout || parts.privacy !== args.section) return false;
  const write = (field: HTMLInputElement | HTMLTextAreaElement, text: string) => {
    field.value = text;
    field.dispatchEvent(new Event('input', {bubbles: true, composed: true}));
    field.dispatchEvent(new Event('change', {bubbles: true, composed: true}));
  };
  write(parts.name, name);
  if (parts.about && typeof args.about === 'string') write(parts.about, args.about.slice(0, 5000));
  if (args.privacy !== parts.privacy) {
    const choices = Array.from(parts.chooser?.querySelectorAll<HTMLElement>('tp-yt-paper-item, [role=option]') ?? [])
      .filter(item => audienceOf(item) === args.privacy);
    if (choices.length !== 1) return false;
    choices[0].click();
  }
  // Typing or choosing can change the form. Read all of it again and never send another audience than the one picked.
  const ready = formParts(form);
  if (!ready || ready.button !== button || ready.privacy !== args.privacy || ready.name.value !== name || button.disabled ||
      ready.about && typeof args.about === 'string' && ready.about.value !== args.about.slice(0, 5000)) return false;
  pressable.delete(button);
  wait();
  parts.button.click();
  return true;
}

type Filter = { title: string; token: string; selected: boolean };
const homeChips = 'ytmusic-chip-cloud-renderer ytmusic-chip-cloud-chip-renderer, ytmusic-chip-cloud-renderer yt-chip-cloud-chip-renderer';
const filters = new WeakMap<HTMLElement, string>();

function searchScopes(doc: Document) {
  const query = new URLSearchParams(location.search).getAll('q');
  if (query.length !== 1 || !query[0]) return [];
  const scopes = new Map<string, string | null>();
  for (const link of doc.querySelectorAll<HTMLAnchorElement>(
    'ytmusic-search-page [role="tablist"] a[href], ytmusic-search-page a[role="tab"][href]'
  )) {
    const title = clean(link);
    if (!['YouTube Music', 'Library', 'Uploads'].includes(title) || link.origin !== origin ||
        link.username || link.password || link.pathname !== '/search' || !visibleControl(link) ||
        link.closest('[aria-hidden=true],[inert]')) continue;
    const params = new URLSearchParams(link.search);
    if (params.getAll('q').length !== 1 || params.get('q') !== query[0] || link.search.length > 1200) continue;
    const path = link.pathname + link.search;
    scopes.set(title, scopes.has(title) && scopes.get(title) !== path ? null : path);
  }
  return Array.from(scopes, ([title, path]) => path ? [{title, path}] : []).flat();
}

function homeFilters(doc: Document) {
  const list: Filter[] = [];
  for (const chip of doc.querySelectorAll<HTMLElement>(homeChips)) {
    if (!visibleControl(chip) || chip.closest('ytmusic-player-page,ytmusic-player-bar,[inert],[aria-hidden=true]')) continue;
    const button = chip.querySelector<HTMLElement>('button,[role="button"],a') ?? chip;
    const title = clean(button);
    if (!visibleControl(button) || !title || title.length > 48) continue;
    if (button instanceof HTMLAnchorElement && button.hasAttribute('href') && button.origin !== origin) continue;
    const token = filters.get(button) ?? crypto.randomUUID();
    filters.set(button, token);
    const selected = chip.hasAttribute('selected') || button.getAttribute('aria-pressed') === 'true' ||
      button.getAttribute('aria-selected') === 'true';
    list.push({title, token, selected});
    if (list.length === 24) break;
  }
  return list;
}

// The site owns all playlist edits, including the privacy and collaboration
// controls. Only open a live dialog launcher, never a form or submit button.
const dialogLaunchers = new WeakMap<Element, string>();
function playlistMenu(doc: Document) {
  if (location.pathname !== '/playlist') return;
  const ids = new URLSearchParams(location.search).getAll('list');
  if (ids.length !== 1 || !/^[A-Za-z0-9_-]{2,110}$/.test(ids[0])) return;
  return menuLauncher(doc, 'ytmusic-responsive-header-renderer ytmusic-menu-renderer button',
    /^(?:action menu|more actions|playlist options|more options)$/i);
}

function playlistDialog(doc: Document) {
  const create = location.pathname === '/library/playlists';
  if (!create) {
    if (location.pathname !== '/playlist') return;
    const ids = new URL(location.href).searchParams.getAll('list');
    if (ids.length !== 1 || !/^PL[A-Za-z0-9_-]{8,100}$/.test(ids[0])) return;
  }
  const label = create ? 'New playlist' : 'Edit playlist';
  const selector = create ? 'ytmusic-browse-response button, ytmusic-library-page button'
    : 'ytmusic-responsive-header-renderer button, ytmusic-immersive-header-renderer button';
  const buttons = Array.from(doc.querySelectorAll<HTMLButtonElement>(selector)).filter(button =>
    (button.getAttribute('aria-label') || clean(button)).trim().toLowerCase() === label.toLowerCase() &&
    !button.form && !button.disabled && button.getAttribute('type') !== 'submit' &&
    !button.closest('form, [role="dialog"], [inert], [aria-hidden=true], ytmusic-player-page, ytmusic-player-bar') &&
    visibleControl(button));
  if (buttons.length !== 1) return;
  const button = buttons[0];
  const token = dialogLaunchers.get(button) ?? crypto.randomUUID();
  dialogLaunchers.set(button, token);
  return {button, label, token};
}

function playbackLinks(root: Element) {
  const links: Credit[] = [];
  const names = new Set<string>();
  for (const link of root.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]')) {
    if (link.origin !== origin || link.username || link.password || link.pathname !== '/watch' ||
        !visibleControl(link) || link.closest('[aria-hidden=true],[inert]')) continue;
    const url = new URL(link.href);
    const id = url.searchParams.get('v');
    if (!id || !/^[A-Za-z0-9_-]{11}$/.test(id) || url.searchParams.getAll('v').length !== 1) continue;
    const label = (link.getAttribute('aria-label') || clean(link)).trim();
    if (!/^(?:play all|play|shuffle|shuffle play|mix|start mix|radio)$/i.test(label) || names.has(label.toLowerCase())) continue;
    names.add(label.toLowerCase());
    links.push({title: label, path: url.pathname + url.search});
    if (links.length === 4) break;
  }
  return links;
}

const moodButtons = new WeakMap<HTMLButtonElement, string>();

const batchSize = 50;
let batch = 0;
let batchScope = '';
let scheduleCatalog = () => {};
const continuationSelector = 'ytmusic-continuation-item-renderer, ytmusic-continuation-renderer, ytd-continuation-item-renderer';

function continuation(doc: Document) {
  return Array.from(doc.querySelectorAll(continuationSelector)).find(node => node.getClientRects().length &&
    !node.closest('[hidden],ytmusic-player-page,ytmusic-player-queue') && node.closest('ytmusic-browse-response,ytmusic-search-page'));
}

// Follow links supplied by the result itself. A subtitle can contain several
// artists, a release, or unlinked text such as the number of plays.
function creditsFor(item: Element, target: string): Credit[] {
  const result: Credit[] = [];
  const seen = new Set([target]);
  for (const link of item.querySelectorAll<HTMLAnchorElement>('a[href]')) {
    if (link.origin !== origin || link.username || link.password ||
        link.closest('[hidden],[inert],[aria-hidden=true]') || !link.getClientRects().length) continue;
    if (!/^\/(?:channel\/|browse\/|@|playlist\b)/.test(link.pathname)) continue;
    const path = link.pathname + link.search;
    const title = clean(link).slice(0, 64);
    if (!title || seen.has(path) || path.length > 200) continue;
    result.push({ title, path });
    seen.add(path);
    if (result.length === 3) break;
  }
  return result;
}

type Episode = { state: string; progress: string; date: string; resume?: string };

function episodeLink(root: Document | Element, id: string) {
  let play: string | undefined;
  const resume = new Set<string>();
  for (const link of root.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]')) {
    if (link.origin !== origin || link.username || link.password || link.pathname !== '/watch' ||
        !visibleControl(link) || link.closest('[inert],[aria-hidden=true],ytmusic-player-page,ytmusic-player-bar')) continue;
    const query = new URLSearchParams(link.search);
    if (query.get('v') !== id || query.getAll('v').length !== 1) continue;
    const path = link.pathname + link.search;
    const label = (link.getAttribute('aria-label') || clean(link)).trim();
    // A timestamp alone can be a chapter, even on the right episode.
    if (/^(?:resume(?: episode| playback)?|continue listening)$/i.test(label)) {
      const starts = [...query.getAll('t'), ...query.getAll('start')];
      if (!link.hash && (starts.length === 0 || starts.length === 1 && /^[1-9]\d{0,5}s?$/.test(starts[0]))) resume.add(path);
    } else if (!query.has('t') && !query.has('start') && !link.hash) play ??= path;
  }
  return {play, resume: resume.size === 1 ? [...resume][0] : undefined};
}

// Only compare calendar dates. Relative labels and localized numeric dates
// do not establish an ordering between two episodes.
function episodeDate(item: Element, parts: string[]) {
  const dates = new Set<string>();
  for (const time of item.querySelectorAll<HTMLElement>('time[datetime]')) {
    if (!visibleControl(time) || time.closest('[aria-hidden=true],[inert]')) continue;
    const stamp = time.getAttribute('datetime') ?? '';
    if (/^\d{4}-\d\d-\d\d(?:T|$)/.test(stamp) && Number.isFinite(Date.parse(stamp))) dates.add(stamp.slice(0, 10));
  }
  for (const part of parts) {
    if (/^\d{4}-\d\d-\d\d$/.test(part)) dates.add(part);
    const match = /^(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) (\d{1,2}), (\d{4})$/.exec(part);
    if (match) {
      const month = 'JanFebMarAprMayJunJulAugSepOctNovDec'.indexOf(match[1]) / 3 + 1;
      dates.add(match[3] + '-' + String(month).padStart(2, '0') + '-' + match[2].padStart(2, '0'));
    }
  }
  if (dates.size !== 1) return '';
  const [date] = dates;
  const parsed = new Date(date);
  return Number.isFinite(parsed.valueOf()) && parsed.toISOString().startsWith(date) ? date : '';
}

function readEpisode(item: Element, id: string, byline: string): Episode {
  const parts = byline.split(/\s*[·•]\s*/);
  const labels = new Set<string>();
  function collect(text: string) {
    if (text.length > 50) return;
    if (/^played$/i.test(text)) labels.add('Played');
    else if (/^unplayed$/i.test(text)) labels.add('Unplayed');
    else if (/^(?:(?:\d{1,3}:)?\d{1,2}:[0-5]\d|(?:\d{1,3}\s*(?:hrs?|hours?|min(?:ute)?s?|sec(?:ond)?s?|[hms])\s*){1,3})\s+left$/i.test(text)) labels.add(text);
  }
  for (const node of item.querySelectorAll<HTMLElement>(
    'ytmusic-playback-progress-renderer, .playback-progress, [aria-label="Played"], [aria-label="Unplayed"]'
  )) {
    if (visibleControl(node) && !node.closest('[aria-hidden=true],[inert]')) collect((node.getAttribute('aria-label') || clean(node)).trim());
  }
  for (const part of parts) collect(part);
  const progress = labels.size === 1 ? [...labels][0] : '';
  const state = / left$/i.test(progress) ? 'In progress' : progress;
  const resume = labels.size > 1 || state === 'Played' || state === 'Unplayed' ? undefined : episodeLink(item, id).resume;
  return {state: state || (resume ? 'In progress' : ''), progress, date: episodeDate(item, parts), resume};
}

// Only row-local display fields survive a refresh. Re-read visibility, shelf,
// occurrence, menu eligibility and account on every pass.
type Entry = { episode?: Episode; href: string; key: string; path: string; subtitle: string; image: string; credits?: Credit[] };
let entriesByRow = new WeakMap<Element, Entry>();
const shortcuts: Record<string, string> = {
  'New releases': '/new_releases', Charts: '/charts', 'Moods & genres': '/moods_and_genres', Podcasts: '/podcasts'
};

function readEntry(item: Element, title: string, link: HTMLAnchorElement | null, skipping: boolean): Entry | undefined {
  const href = link?.href ?? (Object.hasOwn(shortcuts, title) ? shortcuts[title] : undefined);
  if (!title || !href) return;
  const prior = entriesByRow.get(item);
  if (prior?.href === href) return prior;
  const url = link ?? new URL(href, origin);
  if (url.origin !== origin || url.username || url.password ||
      !/^\/(watch|browse|channel|playlist|podcast|new_releases|charts|moods_and_genres|podcasts|@)/.test(url.pathname)) return;
  const path = url.pathname + url.search;
  const key = keyFor(path);
  // Count skipped occurrences without reading images, collaborators, progress or duration.
  if (skipping) return {href, key, path, subtitle: '', image: '', credits: undefined};
  const byline = clean(item.querySelector('.subtitle, .secondary-flex-columns, .flex-column:nth-child(2)'));
  const duration = clean(item.querySelector('.duration, .fixed-column'));
  const explicit = item.querySelector('ytmusic-inline-badge-renderer[aria-label="Explicit"]');
  const episodeId = /^\/podcast\/([A-Za-z0-9_-]{11})$/.exec(url.pathname)?.[1];
  const episode = episodeId ? readEpisode(item, episodeId, byline) : undefined;
  const progress = episode?.progress;
  const subtitle = [byline, duration && !byline.includes(duration) ? duration : '',
    progress && !byline.includes(progress) ? progress : '',
    explicit?.getClientRects().length ? 'Explicit' : ''].filter(Boolean).join(' · ');
  const image = item.querySelector('img')?.src ?? '';
  const credits = path.startsWith('/watch?') ? creditsFor(item, path) : undefined;
  const entry = { href, key, path, subtitle, episode, image: image.startsWith('https://') ? image : '', credits };
  entriesByRow.set(item, entry);
  return entry;
}

const kinds = /^(album|single|ep|playlist|podcast|audiobook|artist|profile|your playlist|collaborative playlist|auto playlist|mix)\b/i;
function headerKind(header: Element) {
  const text = clean(header.querySelector('.strapline-text')) + '|' + clean(header.querySelector('.subtitle-wrapper, .subtitle'));
  if (header.querySelector('ytmusic-editable-playlist-detail-header-renderer, button[aria-label="Edit playlist"]')) return 'Your playlist';
  return text.split('|').map(part => kinds.exec(part)?.[1]).find(Boolean) ?? '';
}

function headerCredits(header: Element) {
  const found = new Map<string, string>();
  for (const link of header.querySelectorAll<HTMLAnchorElement>('.strapline a[href], .strapline-text a[href], .subtitle a[href]')) {
    const path = localPath(link);
    const title = clean(link);
    if (title && path && /^\/(?:channel\/|@|browse\/|podcast\/|playlist)/.test(path)) found.set(path, title);
    if (found.size === 6) break;
  }
  return Array.from(found, ([path, title]) => ({title, path}));
}

function headerLinks(bar: Element) {
  const links = Array.from(bar.querySelectorAll?.<HTMLAnchorElement>('.byline a[href]') ?? []).flatMap(link => {
    const path = localPath(link);
    const title = clean(link);
    return title && path && !path.startsWith('/watch') ? [{title, path}] : [];
  }).slice(0, 6);
  return links.length ? links : undefined;
}

function shelfPath(controls: Element | null) {
  const links = Array.from(controls?.querySelectorAll<HTMLAnchorElement>('a[href]') ?? []);
  return localPath(links.find(link => /^(?:more|see all|show all)$/i.test(clean(link))) ??
    links.find(link => link.closest('h2, .title')));
}

/** Why a loaded page gives no rows: the site says so itself, or it shows music links this reader cannot read. */
function unreadable(doc: Document): 'region' | 'changed' | '' {
  const shown = (node: Element) => node.getClientRects().length > 0 && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]');
  const messages = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer')).filter(shown);
  if (messages.some(node => /\bnot available in your (?:area|country|region|location)\b/i.test(clean(node)))) return 'region';
  if (messages.length || doc.readyState !== 'complete') return '';
  const links = Array.from(doc.querySelectorAll('ytmusic-browse-response a[href*="watch?"], ytmusic-browse-response a[href*="playlist?"], ytmusic-search-page a[href*="watch?"]'));
  return links.filter(node => shown(node) && clean(node)).length > 2 ? 'changed' : '';
}

function catalog(doc: Document) {
  const rows: Row[] = [];
  const pathname = location.pathname;
  const route = pathname + location.search;
  const numbered = pathname === '/charts' || pathname.startsWith('/browse/') || pathname === '/playlist';
  const scope = principal() + ':' + route;
  if (scope !== batchScope) {
    entriesByRow = new WeakMap();
    batchScope = scope;
    batch = 0;
  }
  const seen = new Map<string, number>();
  let skip = batch * batchSize;
  const header = pageHeader(doc);
  const heading = clean(header?.querySelector('h1, .title'));
  if (!batch && header && heading && ['/playlist', '/browse/', '/channel/', '/podcast/', '/@'].some(prefix => location.pathname.startsWith(prefix))) {
    const subtitle = ['.subtitle-wrapper, .subtitle', '.second-subtitle-container, .subscriber-count'].map(selector => clean(header.querySelector(selector)))
      .filter(Boolean).join(' · ');
    const image = header.querySelector('img')?.src ?? '';
    const description = header.querySelector<HTMLElement>('.description, #description, ytmusic-description-shelf-renderer');
    rows.push({key: 'detail', value: {title: heading, subtitle, path: route, route, section: '', documentKey,
      menu: playlistMenu(doc)?.token,
      description: description && visibleControl(description) ? description.innerText.trim().slice(0, 1600) : '',
      kind: headerKind(header), credits: headerCredits(header), buttons: headerSwitches(header).map(item => item.value),
      actions: playbackLinks(header), image: image.startsWith('https://') ? image : ''}});
  }
  const episode = /^\/podcast\/([A-Za-z0-9_-]{11})$/.exec(location.pathname)?.[1];
  if (!batch && episode) {
    const {play, resume} = episodeLink(doc, episode);
    const path = resume ?? play;
    if (path) {
      rows.push({ key: 'episode', value: { title: resume ? 'Resume episode' : 'Play episode', subtitle: clean(doc.querySelector('h1')),
        section: 'Episode', path, route, documentKey, image: '' } });
      seen.set(path, 1);
    }
  }
  const items = doc.querySelectorAll(itemSelector);
  const fixed = rows.length;
  // Several visible cards share the same heading. Cache only for this read.
  const headings = new Map<Element, string>();
  const offered = new Set<Element>();
  function headingOf(shelf: Element | null) {
    if (!shelf) return '';
    let text = headings.get(shelf);
    if (text === undefined) {
      text = clean(shelf.querySelector('h2, .header .title, #header .title'));
      headings.set(shelf, text);
    }
    return text;
  }
  for (const item of items) {
    if (rows.length > batchSize + fixed) break;
    if (!item.getClientRects().length || item.closest('[hidden],ytmusic-player-page,ytmusic-player-queue')) continue;
    const link = itemLink(item);
    const title = clean(item.querySelector('.title')) || clean(link) || clean(item);
    if (pathname === '/moods_and_genres' && title && item.matches('ytmusic-navigation-button-renderer')) {
      const button = item.querySelector('button');
      if (!button || button.disabled || !button.getClientRects().length) continue;
      if (skip > 0) { skip--; continue; }
      const token = moodButtons.get(button) ?? crypto.randomUUID();
      moodButtons.set(button, token);
      const grid = item.closest('ytmusic-grid-renderer');
      const section = clean(grid?.querySelector('ytmusic-grid-header-renderer, #header .title, h2'));
      rows.push({key: token, value: { title, subtitle: '', path: 'mood:' + token, route, section, documentKey, image: '' }});
      continue;
    }
    const entry = readEntry(item, title, link, skip > 0);
    if (!entry) continue;
    const occurrence = seen.get(entry.key) ?? 0;
    seen.set(entry.key, occurrence + 1);
    if (skip > 0) { skip--; continue; }
    const {path, key, subtitle, image, credits} = entry;
    const shelf = item.closest('ytmusic-carousel-shelf-renderer,ytmusic-shelf-renderer,ytmusic-grid-renderer');
    const section = pathname === '/playlist'
      ? item.closest('ytmusic-playlist-shelf-renderer') ? 'In this playlist' : 'More from YouTube Music'
      : headingOf(shelf);
    let actions: Credit[] | undefined;
    let sectionPath: string | undefined;
    if (shelf && !offered.has(shelf)) {
      offered.add(shelf);
      const controls = shelf.querySelector('ytmusic-carousel-shelf-basic-header-renderer, #header, .header');
      if (controls) { actions = playbackLinks(controls); sectionPath = shelfPath(controls); }
    }
    const number = numbered
      ? clean(item.querySelector('.index, .rank, .track-number')) : '';
    rows.push({ key: `${key}-${occurrence}`, value: { title, subtitle, section, path, route, documentKey, credits, episode: entry.episode, actions, sectionPath,
      wide: /16_9$/.test(item.getAttribute?.('aspect-ratio') ?? '') || undefined, number: /^\d{1,4}$/.test(number) ? number : undefined, menu: menuFor(item), image } });
  }
  if (!rows.length && !batch) {
    const marker = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer'))
      .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]'));
    const text = clean(marker);
    const empty = location.pathname === '/search' && /^No results\b/i.test(text) ? 'No results for this search'
      : location.pathname === '/history' && /^(?:No (?:watch |listening )?history|Your history is empty)\b/i.test(text)
        ? 'Nothing in your listening history yet' : '';
    const collections = /^(?:\/library(?:\/(playlists|albums|artists|profiles|subscriptions|podcasts|podcast_channels))?)$/.exec(location.pathname);
    const label = collections?.[1]?.replace('_', ' ');
    const libraryEmpty = label ? new RegExp('^No ' + label + '(?:$| yet[.!]?$| (?:in|added to) your library[.!]?$)', 'i').test(text)
      : location.pathname === '/library' && /^Your library is empty[.!]?$/i.test(text);
    const title = empty || (libraryEmpty ? text : '');
    if (title) rows.push({key:'empty', value: {title, subtitle:'', path:'', image:'', section:'', route, documentKey}});
  }
  if (!rows.length && !batch && location.pathname === '/library/songs') {
    const notice = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer, h2, h3'))
      .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]') &&
        /^No songs(?:$| (?:saved )?yet[.!]?$| (?:in|added to) your library[.!]?$)/i.test(clean(node)));
    if (notice) rows.push({ key: 'empty-songs', value: { title: 'No songs saved yet', subtitle: '', path: '',
      image: '', section: '', route, documentKey } });
  }
  if (!rows.length && batch) {
    batch = 0;
    return catalog(doc);
  }
  if (rows.length) {
    if ((location.pathname === '/' || location.pathname === '/search') && !batch) rows[0].value.filters = homeFilters(doc);
    if (location.pathname === '/search') rows[0].value.scopes = searchScopes(doc);
    const choosers = batch ? [] : pageChoosers(doc);
    if (choosers.length) rows[0].value.choosers = choosers.map(({title, token}) => ({title, token}));
    const dialog = !batch && playlistDialog(doc);
    if (dialog) rows[0].value.playlistDialog = {label: dialog.label, token: dialog.token};
    const more = rows.length > batchSize + fixed;
    if (more) rows.pop();
    Object.assign(rows[0].value, {batch, more, continuation: !more && !!continuation(doc)});
  }
  return rows;
}

function keyFor(path: string) {
  let hash = 0;
  for (let i = 0; i < path.length; i++) hash = Math.imul(31, hash) + path.charCodeAt(i) | 0;
  return (hash >>> 0).toString(36);
}

function activeItem(doc: Document) {
  const link = doc.querySelector<HTMLAnchorElement>('ytmusic-player a.ytp-title-link[href]');
  for (const address of [link?.href, location.href]) {
    if (!address) continue;
    const url = new URL(address);
    const id = url.searchParams.get('v');
    if (url.origin === origin && url.pathname === '/watch' && id && /^[A-Za-z0-9_-]{11}$/.test(id)) return id;
  }
  return null;
}

const selectors = {
  shuffle: 'ytmusic-player-bar .shuffle button, ytmusic-player-bar .expand-shuffle button',
  repeat: 'ytmusic-player-bar .repeat button',
  next: 'ytmusic-player-bar .next-button button',
  previous: 'ytmusic-player-bar .previous-button button',
  rewind: 'ytmusic-player-bar .rewind-button button',
  forward: 'ytmusic-player-bar .fast-forward-button button',
  audio: 'ytmusic-av-toggle button.song-button',
  video: 'ytmusic-av-toggle button.video-button',
};

// After some quiet hours the site pauses and asks before it goes on.
const stillThere = (doc: Document) => {
  const asked = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-you-there-renderer button')).filter(exposed);
  return asked.length === 1 ? asked[0] : undefined;
};

function available(doc: Document) {
  const buttons = new Map<string, HTMLButtonElement>();
  for (const [name, selector] of Object.entries(selectors)) {
    const visible = Array.from(doc.querySelectorAll<HTMLButtonElement>(selector)).filter(b =>
      b.getClientRects().length && !b.disabled && !b.closest('[hidden],[disabled],[aria-disabled=true]') &&
      getComputedStyle(b).visibility === 'visible');
    if (visible.length === 1) buttons.set(name, visible[0]);
  }
  return buttons;
}

function playerTabs(doc: Document) {
  const ambiguous = new Set<string>();
  const tabs = new Map<string, HTMLElement>();
  for (const node of doc.querySelectorAll<HTMLElement>('ytmusic-player-page [role="tab"]')) {
    if (!node.getClientRects().length || node.closest('[hidden],[disabled],[aria-disabled=true]')) continue;
    const name = clean(node);
    if (!['Up next', 'Lyrics', 'Related', 'Details', 'Comments'].includes(name) ||
        node.closest('[aria-hidden=true],[inert]') || !visibleControl(node)) continue;
    if (tabs.has(name)) { tabs.delete(name); ambiguous.add(name); }
    else if (!ambiguous.has(name)) tabs.set(name, node);
  }
  return tabs;
}

// A tab label alone does not establish which content belongs to it.
// Require a unique, selected tab and its live, visible panel.
function selectedPanel(doc: Document, name: string) {
  const tab = playerTabs(doc).get(name);
  if (!tab || tab.getAttribute('aria-selected') !== 'true') return;
  const reference = tab.getAttribute('aria-controls');
  const panels = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-player-page [role="tabpanel"], ytmusic-player-page #tab-renderer'))
    .filter(node => visibleControl(node) && !node.closest('[aria-hidden=true],[inert]'));
  if (reference) {
    const target = doc.getElementById(reference);
    return target?.closest('ytmusic-player-page') && visibleControl(target) &&
      !target.closest('[aria-hidden=true],[inert]') ? target : undefined;
  }
  const matches = panels.filter(node => !node.getAttribute('aria-labelledby') ||
    node.getAttribute('aria-labelledby') === tab.id);
  return matches.length === 1 ? matches[0] : undefined;
}

type PanelEntry = { text: string; seconds?: number; current?: boolean; path?: string; detail?: string;
  image?: string; section?: string; count?: string };
const picture = (root: Element) => {
  const src = root.querySelector?.('img')?.src ?? '';
  return src.startsWith('https://') && src.length <= 1024 ? src : undefined;
};

function chapterLinks(body: HTMLElement, id: string) {
  const times = new Map<string, number>();
  for (const link of body.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]')) {
    if (link.origin !== origin || link.username || link.password || link.pathname !== '/watch' ||
        !visibleControl(link) || link.closest('[inert],[aria-hidden=true]')) continue;
    const query = new URLSearchParams(link.search);
    if (query.get('v') !== id || query.getAll('v').length !== 1 || query.getAll('t').length !== 1) continue;
    const time = /^(\d{1,6})s?$/.exec(query.get('t') ?? '');
    const text = clean(link);
    if (!time || !/^(?:\d{1,2}:)?\d{1,2}:[0-5]\d$/.test(text)) continue;
    const seconds = text.split(':').reduce((value, part) => value * 60 + Number(part), 0);
    if (seconds === Number(time[1])) times.set(text, seconds);
    if (times.size === 80) break;
  }
  return times;
}

function panelEntries(panel: Element, name: string, id: string): PanelEntry[] {
  const result: PanelEntry[] = [];
  if (name === 'Related') {
    for (const item of panel.querySelectorAll<HTMLElement>(itemSelector)) {
      if (!exposed(item)) continue;
      const link = itemLink(item);
      const text = clean(item.querySelector('.title')) || clean(link);
      if (!text || !link || link.origin !== origin || link.username || link.password) continue;
      const section = clean(item.closest('ytmusic-carousel-shelf-renderer')?.querySelector('h2, .title')) || undefined;
      if (/^\/(?:channel\/|@)/.test(link.pathname)) {
        result.push({text, detail: clean(item.querySelector('.subtitle')), path: link.pathname, image: picture(item), section});
        continue;
      }
      if (link.pathname !== '/watch') continue;
      const id = new URLSearchParams(link.search).get('v');
      if (!id || !/^[A-Za-z0-9_-]{11}$/.test(id)) continue;
      result.push({text, detail: clean(item.querySelector('.subtitle, .secondary-flex-columns')), path: '/watch?v=' + id,
        image: picture(item), section});
      if (result.length === 40) break;
    }
    const about = panel.querySelector?.<HTMLElement>('ytmusic-description-shelf-renderer .description, ytmusic-description-shelf-renderer #description');
    if (about && exposed(about)) result.push({text: about.innerText.trim().slice(0, 1600), section: 'About the artist'});
  } else if (name === 'Comments') {
    for (const comment of panel.querySelectorAll<HTMLElement>('yt-comment-view-model, ytmusic-comment-renderer, ytd-comment-renderer')) {
      const body = comment.querySelector<HTMLElement>('#content-text, .comment-text');
      if (!body || !exposed(body)) continue;
      const text = body.textContent?.trim().slice(0, 500);
      if (text) result.push({text, detail: clean(comment.querySelector('#author-text, .author')),
        image: picture(comment), section: clean(comment.querySelector('#published-time-text, .published-time')) || undefined,
        count: clean(comment.querySelector('#vote-count-middle, .vote-count')) || undefined});
      if (result.length === 40) break;
    }
  } else {
    const lines = panel.querySelectorAll<HTMLElement>('ytmusic-lyrics-line-renderer, [data-lyric-line]');
    if (name === 'Lyrics' && lines.length) {
      for (const line of lines) {
        const text = clean(line);
        if (text && exposed(line)) result.push({text, current: line.getAttribute('aria-current') === 'true' ||
          line.hasAttribute('active')});
        if (result.length === 100) break;
      }
    } else {
      const body = Array.from(panel.querySelectorAll<HTMLElement>('ytmusic-description-shelf-renderer #description, ytmusic-description-shelf-renderer .description'))
        .find(exposed);
      if (body) {
        const chapters = name === 'Details' ? chapterLinks(body, id) : null;
        for (const paragraph of body.innerText.slice(0, 16000).split(/\r?\n/)) {
          const text = paragraph.trim();
          if (text) {
            const stamp = text.split(/\s+/, 1)[0];
            result.push({text: text.slice(0, 320), seconds: chapters?.get(stamp)});
          }
          if (result.length === 100) break;
        }
      }
    }
  }
  return result;
}

let entries = new WeakMap<Element, {
  signature: string; token: string; play?: HTMLElement; menu?: HTMLElement;
}>();

function visibleControl(node: HTMLElement | null) {
  return !!node && !!node.getClientRects().length && !node.closest('[hidden],[disabled],[aria-disabled=true]') &&
    getComputedStyle(node).visibility === 'visible';
}

// Use only the current player’s rendered ad controls. Never derive a skip
// time from media duration or inspect the advertiser’s destination.
let skipTarget: {button: HTMLButtonElement; fingerprint: string; token: string} | undefined;
function advertisement(root: Element) {
  const visible = (node: HTMLElement) => visibleControl(node) && !node.closest('[aria-hidden=true],[inert]');
  const read = (selector: string) => {
    const matches = Array.from(root.querySelectorAll<HTMLElement>(selector)).filter(visible);
    return matches.length === 1 ? clean(matches[0]) : '';
  };
  const sponsor = read('.ytp-advertiser-name, .ytp-ad-visit-advertiser-button .ytp-advertiser-name-text');
  const sequence = read('.ytp-ad-simple-ad-badge, .ytp-ad-pod-position');
  const previews = Array.from(root.querySelectorAll<HTMLElement>('.ytp-ad-preview-text, .ytp-ad-skip-button-countdown')).filter(visible);
  const countdown = previews.length === 1 ? clean(previews[0]) : '';
  const candidates = Array.from(root.querySelectorAll<HTMLButtonElement>(
    'button.ytp-skip-ad-button, button.ytp-ad-skip-button, button.ytp-ad-skip-button-modern'
  )).filter(button => visible(button) && !button.disabled && /^skip(?: ads?)?$/i.test(clean(button) || button.getAttribute('aria-label') || ''));
  const button = !previews.length && candidates.length === 1 ? candidates[0] : null;
  const fingerprint = JSON.stringify([sponsor, sequence]);
  let token = '';
  if (button) {
    token = skipTarget?.button === button && skipTarget.fingerprint === fingerprint ? skipTarget.token : crypto.randomUUID();
    skipTarget = {button, fingerprint, token};
  } else skipTarget = undefined;
  return { button, info: {sponsor, sequence, countdown, token} };
}

// Only hand off to a visible menu or dialog. Saving a queue and changing
// playback preferences are separate gestures on the website.
type Launcher = {button: HTMLButtonElement; token: string};
function menuLauncher(root: ParentNode, selector: string, label: RegExp): Launcher | undefined {
  const matches = Array.from(root.querySelectorAll<HTMLButtonElement>(selector)).filter(button =>
    !button.form && !button.disabled && button.getAttribute('type') !== 'submit' &&
    !button.closest('form,[aria-hidden=true],[inert],a[href],ytmusic-player-queue-item') &&
    visibleControl(button) && label.test((button.getAttribute('aria-label') || clean(button)).trim()));
  if (matches.length !== 1) return;
  const button = matches[0];
  const token = dialogLaunchers.get(button) ?? crypto.randomUUID();
  dialogLaunchers.set(button, token);
  return {button, token};
}

function openMenu(launcher: Launcher | undefined, token: unknown) {
  if (!launcher || launcher.token !== token) return false;
  const {button} = launcher;
  dialogLaunchers.delete(button);
  if (button.getAttribute('aria-expanded') !== 'true') button.click();
  return true;
}

function videoMenu(doc: Document, media: HTMLMediaElement) {
  const player = media.closest?.('ytmusic-player');
  if (!player || !doc.contains(player)) return;
  return menuLauncher(player, 'button.ytp-settings-button', /^(?:settings|player settings|quality)$/i);
}

function matchesWatch(address: string, id: string) {
  try {
    const url = new URL(address);
    const keys = url.searchParams.getAll('v');
    return url.origin === origin && !url.username && !url.password && url.pathname === '/watch' &&
      keys.length === 1 && keys[0] === id;
  } catch { return false; }
}

// A title can be repeated. Show a rating only if the player bar itself
// identifies this item and both controls expose unambiguous pressed states.
function bufferedAhead(media: HTMLMediaElement) {
  const ranges = media.buffered;
  for (let i = 0; i < (ranges?.length ?? 0); i++)
    if (ranges.start(i) <= media.currentTime && media.currentTime <= ranges.end(i)) return Math.floor(ranges.end(i) - media.currentTime);
  return 0;
}

function playerRating(doc: Document, id: string) { return ratingButtons(doc, id)?.value; }
function ratingButtons(doc: Document, id: string) {
  const visible = (node: HTMLElement) => visibleControl(node) && !node.closest('[aria-hidden=true],[inert]');
  const groups = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-player-bar ytmusic-like-button-renderer')).filter(visible);
  if (groups.length !== 1) return;
  const group = groups[0];
  const bar = group.closest('ytmusic-player-bar');
  if (!bar) return;
  const links = Array.from(bar.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]')).filter(visible);
  if (!links.length || !links.every(link => matchesWatch(link.href, id))) return;
  const buttons = Array.from(group.querySelectorAll<HTMLButtonElement>('button[aria-pressed]')).filter(visible);
  function pressed(label: RegExp) {
    const matches = buttons.filter(button => label.test((button.getAttribute('aria-label') || '').trim()));
    if (matches.length !== 1) return;
    const value = matches[0].getAttribute('aria-pressed');
    if (value === 'true' || value === 'false') return {on: value === 'true', button: matches[0]};
  }
  const liked = pressed(/^(?:remove )?like(?: this (?:song|video|episode))?$/i);
  const disliked = pressed(/^(?:remove )?dislike(?: this (?:song|video|episode))?$/i);
  if (!liked || !disliked || liked.on && disliked.on) return;
  return {value: liked.on ? 'liked' : disliked.on ? 'disliked' : 'none', like: liked.button, dislike: disliked.button};
}

function songMenu(doc: Document) {
  return menuLauncher(doc, 'ytmusic-player-bar ytmusic-menu-renderer button',
    /^(?:action menu|more actions|more options)$/i);
}

function saveQueueMenu(panel: Element) {
  return menuLauncher(panel,
    'ytmusic-queue-header-renderer button[aria-haspopup="dialog"], ytmusic-queue-header-renderer button[aria-haspopup="menu"]',
    /^save(?: queue)? (?:as|to) (?:a )?playlist$/i);
}

// The applet shows this page in a small frame while a video plays. Only the
// picture belongs there, so the video and everything around it fill the frame.
// The page gets its own styles back afterwards.
const staged = new Map<HTMLElement, string | null>();
function stage(media: HTMLVideoElement, on: boolean) {
  for (const [node, style] of staged) {
    if (style === null) node.removeAttribute('style');
    else node.setAttribute('style', style);
  }
  staged.clear();
  if (!on) return true;
  for (let node: HTMLElement | null = media; node && node !== document.body; node = node.parentElement) {
    staged.set(node, node.getAttribute('style'));
    const rules: Record<string, string> = {position: 'fixed', inset: '0', width: '100%', height: '100%', margin: '0', padding: '0',
      'max-width': 'none', 'max-height': 'none', transform: 'none', opacity: '1', 'z-index': '2147483647', background: '#231a1d'};
    if (node === media) rules['object-fit'] = 'contain';
    for (const [name, value] of Object.entries(rules)) node.style.setProperty(name, value, 'important');
  }
  return true;
}

function queueChips(panel: Element) {
  return Array.from(panel.querySelectorAll<HTMLElement>('ytmusic-chip-cloud-chip-renderer, yt-chip-cloud-chip-renderer'))
    .filter(node => exposed(node) && clean(node)).slice(0, 12)
    .map(node => ({node, title: clean(node), token: tokenFor(node), on: node.hasAttribute?.('selected') ?? false}));
}

function queueSwitch(panel: Element) {
  const found = Array.from(panel.querySelectorAll<HTMLElement>('[role="switch"][aria-label="Autoplay"], [role="checkbox"][aria-label="Autoplay"]')).filter(exposed);
  return found.length === 1 ? found[0] : undefined;
}

function queueSummary(doc: Document) {
  const panel = selectedPanel(doc, 'Up next');
  if (!panel) return;
  const unique = (selector: string) => {
    const list = Array.from(panel.querySelectorAll<HTMLElement>(selector)).filter(node =>
      visibleControl(node) && !node.closest('ytmusic-player-queue-item,[aria-hidden=true],[inert]'));
    return list.length === 1 ? list[0] : undefined;
  };
  const source = clean(unique('ytmusic-queue-header-renderer .title, ytmusic-player-queue .automix-title, .queue-source'));
  const autoplay = unique('[role="switch"][aria-label="Autoplay"], [role="checkbox"][aria-label="Autoplay"]')?.getAttribute('aria-checked');
  const tuning = clean(unique('ytmusic-chip-cloud-chip-renderer[selected], yt-chip-cloud-chip-renderer[selected]'));
  const message = clean(unique('ytmusic-message-renderer, .empty-queue'));
  const chips = queueChips(panel).map(({title, token, on}) => ({title, token, on}));
  return {source, tuning, chips: chips.length ? chips : undefined, save: saveQueueMenu(panel)?.token, autoplay: autoplay === 'true' || autoplay === 'false' ? autoplay : '',
    empty: /^(?:no items in (?:the |your )?queue|(?:your )?queue is empty)[.!]?$/i.test(message)};
}

function queueControl(item: Element, selector: string) {
  const visible = Array.from(item.querySelectorAll<HTMLElement>(selector)).filter(button =>
    visibleControl(button) && !button.closest('[aria-hidden=true],[inert],form,[type=submit]') &&
    button.closest('ytmusic-player-queue-item') === item);
  return visible.length === 1 ? visible[0] : undefined;
}

// A plan can survive moving the playhead within the same loaded page.
// A gesture cannot. Keep the page revision separate from single-use buttons.
type QueueWindow = {
  owner: string; revision: string; media: Element; id: string; current: number;
  requested: number; start: number; size: number; positions: WeakMap<Element, number>;
  content: string; queue: string;
};
let queueWindow: QueueWindow | undefined;

function retireQueue() {
  if (!queueWindow) return;
  queueWindow = undefined;
  entries = new WeakMap();
}

function queueSelection(items: NodeListOf<Element>) {
  let current = -1;
  for (let i = 0; i < items.length; i++) {
    if (!items[i].hasAttribute('selected')) continue;
    if (current !== -1) return -2;
    current = i;
  }
  return current;
}

function queueDetails(item: Element) {
  const title = clean(item.querySelector('.song-title'));
  const artist = clean(item.querySelector('.byline'));
  const duration = clean(item.querySelector('.duration'));
  const target = item.querySelector<HTMLAnchorElement>('a[href*="watch"]')?.href;
  return {title, artist, duration, target, video: queueVideo(item, target)};
}

// The song this row stands for, or nothing when the site does not say or contradicts itself.
function queueVideo(item: Element, target?: string) {
  const own = (dataOf(item) as any)?.videoId;
  const linked = target ? new URL(target, origin).searchParams.get('v') : undefined;
  const id = own ?? linked;
  return typeof id === 'string' && videoId.test(id) && (!linked || linked === id) ? id : '';
}

// The whole queue, whichever page of it is loaded. It stays the same while songs
// only join at the end, so an edited order can continue on the next page. The songs
// themselves decide that, because the site reuses its rows and builds them again.
type QueueOrder = { id: string; owner: string; media: Element; songs: string[] };
let queueOrder: QueueOrder | undefined;
function orderOf(items: NodeListOf<Element>, owner: string, media: Element) {
  const known = queueOrder;
  const songs = Array.from(items, item => {
    const {video, title, artist, duration} = queueDetails(item);
    return video || JSON.stringify([title, artist, duration]);
  });
  const same = !!known && known.owner === owner && known.media === media &&
    known.songs.length > 0 && known.songs.length <= songs.length && known.songs.every((song, i) => song === songs[i]);
  queueOrder = {id: same ? known.id : crypto.randomUUID(), owner, media, songs};
  return queueOrder.id;
}

function queuePage(items: NodeListOf<Element>, start: number) {
  const details = [];
  for (let i = start; i < Math.min(items.length, start + queueSize); i++) details.push(queueDetails(items[i]));
  return details;
}

function sameQueue(view: QueueWindow, items: NodeListOf<Element>, content: string) {
  if (view.size !== items.length || view.content !== content) return false;
  // A swap elsewhere, even between identical songs, invalidates the order.
  for (let i = 0; i < items.length; i++) if (view.positions.get(items[i]) !== i) return false;
  return true;
}

function queueTarget(doc: Document, id: string, index: number, revision: string, token: string) {
  const view = queueWindow;
  if (doc.hidden || !view || view.revision !== revision || view.owner !== principal() || view.id !== id ||
      view.media !== doc.querySelector('video,audio') || !Number.isSafeInteger(index) ||
      index < view.start || index >= view.start + queueSize || view.current === -2) return;
  const items = doc.querySelectorAll('ytmusic-player-queue-item');
  const item = items[index];
  if (!item || !entries.has(item)) return;
  if (queueSelection(items) !== view.current ||
      !sameQueue(view, items, JSON.stringify(queuePage(items, view.start)))) {
    retireQueue();
    return;
  }
  const entry = queueEntry(item, index);
  if (entry.token !== token) return;
  return {item, entry};
}

function queueEntry(item: Element, index: number, details = queueDetails(item)) {
  const {title, artist, duration, target, video} = details;
  const selected = item.hasAttribute('selected');
  const play = queueControl(item, 'ytmusic-play-button-renderer[role=button]');
  const menu = queueControl(item, 'ytmusic-menu-renderer button');
  const signature = JSON.stringify([index, title, artist, duration, selected, target, video]);
  const prior = entries.get(item);
  const token = prior?.signature === signature && prior.play === play && prior.menu === menu
    ? prior.token : crypto.randomUUID();
  entries.set(item, {signature, token, play, menu});
  const playable = !!title && !selected && !!play;
  const options = !!title && !!menu;
  const cover = item.querySelector<HTMLImageElement>('yt-img-shadow img,img.image');
  const src = cover?.currentSrc || cover?.src || '';
  const image = src.startsWith('https://') && src.length <= 1024 ? src : '';
  return { index, title, artist, duration, selected, token, playable, options, image, video };
}

startAgent(definePageModule({
  readers: {
    principal: value(principal),
    // Start the asynchronous digest while the host observes this new document.
    // The public result carries only the document nonce. Account proof stays separate.
    browseDocument: value(() => { principal(); return documentKey; }),
    playerDocument: value(() => documentKey),
    catalog: feed({ max: 100 }),
    // What the site shows everyone. It is published only while nobody is signed in.
    guestCatalog: feed({ max: 100 }),
    popup: feed({ max: 100, keyed: true, load(key, signal, dest) {
      watchPopup(key, signal, rows => dest.publish(rows.map((value, i) => ({key: String(i), value})), {complete: true}));
    }}),
    playerPopup: feed({ max: 100, keyed: true, load(key, signal, dest) {
      watchPopup(key, signal, rows => dest.publish(rows.map((value, i) => ({key: String(i), value})), {complete: true}));
    }}),
    playback: feed({ max: 1 }),
    queue: feed({ max: queueSize }),
    panel: feed({
      max: 100,
      keyed: true,
      load(key, signal, dest) {
        const match = /^([A-Za-z0-9_-]{11}):(Lyrics|Related|Details|Comments):[0-9a-f-]{36}$/.exec(key);
        if (!match) return;
        const [, id, name] = match;
        const owner = principal();
        let last = '';
        let timer = 0;
        const read = () => {
          if (signal.aborted) return;
          if (!owner || principal() !== owner || activeItem(document) !== id || document.querySelector('.ad-showing') ||
              document.querySelector<HTMLMediaElement>('video,audio')?.error) {
            dest.publish([], {complete: true});
            return;
          }
          const panel = selectedPanel(document, name);
          const rows = panel ? panelEntries(panel, name, id) : [];
          const data = JSON.stringify(rows);
          if (last !== data) {
            dest.publish(rows.map((value, i) => ({key: String(i), value: {...value, id, name}})), {complete: false});
            last = data;
          }
          timer = window.setTimeout(read, name === 'Lyrics' ? 500 : 1800);
        };
        signal.addEventListener('abort', () => window.clearTimeout(timer), {once:true});
        read();
      },
    }),
  },
  controls: {
    guest: args => args.document === documentKey && principal() === false,
    accountMenu: (args, doc) => {
      if (!principal() || args.document !== documentKey || !['profile', 'settings'].includes(args.section)) return false;
      const shown = (node: HTMLElement) => visibleControl(node) && !node.closest(
        'form, [inert], [aria-hidden=true], ytmusic-player-page, ytmusic-player-bar'
      );
      const menus = Array.from(doc.querySelectorAll<HTMLElement>(
        'ytmusic-multi-page-menu-renderer, ytd-multi-page-menu-renderer'
      )).filter(shown);
      if (args.section === 'profile') {
        if (menus.length) return menus.length === 1;
        const avatars = Array.from(doc.querySelectorAll<HTMLButtonElement>(
          'ytmusic-nav-bar #avatar-btn, ytmusic-nav-bar ytmusic-settings-button button, ytmusic-nav-bar button[aria-label="Account menu"]'
        )).filter(button => shown(button) && !button.disabled && !button.form &&
          button.getAttribute('type') !== 'submit' && button.getAttribute('aria-expanded') !== 'true' &&
          (button.id === 'avatar-btn' || /^(?:account|account menu|profile|profile menu)$/i.test(button.getAttribute('aria-label') || clean(button))));
        if (avatars.length !== 1) return false;
        avatars[0].click();
        return true;
      }
      if (menus.length !== 1) return false;
      const choices = Array.from(menus[0].querySelectorAll<HTMLElement>(
        '[role="menuitem"], ytmusic-compact-link-renderer, ytd-compact-link-renderer'
      )).filter(item => shown(item) && clean(item).toLowerCase() === 'settings' &&
        !item.closest('a[href], [role="switch"]') && !item.querySelector('a[href], [role="switch"]'));
      if (choices.length !== 1) return false;
      choices[0].click();
      return true;
    },
    popup: (args, doc) => pressPopup(args, doc),
    playerPopup: (args, doc) => !doc.hidden && pressPopup(args, doc),
    // Presses a page header switch or opens one of the page's drop-downs. The
    // caller names the state it saw, so a stale page never flips it back.
    pagePress: (args, doc) => {
      const route = location.pathname + location.search;
      const owner = principal();
      if (!owner || args.document !== documentKey || args.route !== route || batchScope !== owner + ':' + route || !args.token) return false;
      const header = pageHeader(doc);
      const flip = header && headerSwitches(header).find(item => item.value.token === args.token);
      if (flip) {
        if (flip.value.title !== args.title || flip.value.on !== args.on) return false;
        switches.delete(flip.button);
        flip.button.click();
        scheduleCatalog();
        return true;
      }
      const chooser = pageChoosers(doc).find(item => item.token === args.token && item.title === args.title);
      if (!chooser) return false;
      switches.delete(chooser.button);
      chooser.button.click();
      return true;
    },
    openPlaylistDialog: (args, doc) => {
      const owner = principal();
      const route = location.pathname + location.search;
      if (!owner || args.document !== documentKey || args.route !== route || batchScope !== owner + ':' + route || batch) return false;
      const target = playlistDialog(doc);
      if (!target || target.label !== args.label || target.token !== args.token) return false;
      dialogLaunchers.delete(target.button);
      target.button.click();
      return true;
    },
    openRowMenu: (args, doc) => {
      const route = location.pathname + location.search;
      const owner = principal();
      if (!owner || args.document !== documentKey || args.route !== route || batchScope !== owner + ':' + route ||
          typeof args.token !== 'string' || !args.token) return false;
      if (args.path === route && location.pathname === '/playlist') {
        const launcher = playlistMenu(doc);
        const opened = openMenu(launcher, args.token);
        // The button gets a new token, so the same page can be read again after a change.
        if (opened) scheduleCatalog();
        return opened;
      }
      for (const button of doc.querySelectorAll<HTMLButtonElement>(menuSelector)) {
        if (menuButtons.get(button) !== args.token || !visibleControl(button)) continue;
        const item = button.closest(itemSelector);
        if (!item || item.closest('[hidden], [inert], ytmusic-player-page, ytmusic-player-queue')) return false;
        const link = itemLink(item);
        if (!link || link.origin !== origin || link.pathname + link.search !== args.path ||
            (clean(item.querySelector('.title')) || clean(link) || clean(item)) !== args.title) return false;
        if (menuFor(item) !== args.token) return false;
        // Its menu may only take out this row, not the same song further down.
        if (operation?.owner === owner && operation.video && operation.video === link.searchParams.get('v')) operation.place = placeOf(item);
        button.scrollIntoView({block: 'center'});
        button.click();
        return true;
      }
      return false;
    },
    pageCatalog: (args, doc) => {
      const route = location.pathname + location.search;
      const owner = principal();
      if (!owner || args.document !== documentKey || args.route !== route ||
          batchScope !== owner + ':' + route || args.batch !== batch) return false;
      if (args.direction === 'more') {
        const marker = continuation(doc);
        if (!marker) return false;
        marker.scrollIntoView({block: 'center'});
      } else if (args.direction === 'next' && catalog(doc)[0]?.value.more) batch++;
      else if (args.direction === 'back' && batch > 0) batch--;
      else return false;
      scheduleCatalog();
      return true;
    },
    mood: (args, doc) => {
      const owner = principal();
      const route = location.pathname + location.search;
      if (!owner || args.document !== documentKey || batchScope !== owner + ':' + route) return false;
      if (location.pathname === '/' || location.pathname === '/search') {
        for (const chip of doc.querySelectorAll<HTMLElement>(homeChips)) {
          const button = chip.querySelector<HTMLElement>('button,[role="button"],a') ?? chip;
          if (filters.get(button) !== args.token || !args.token || clean(button) !== args.title ||
              !visibleControl(button) || !visibleControl(chip) ||
              chip.closest('ytmusic-player-page,ytmusic-player-bar,[inert],[aria-hidden=true]')) continue;
          if (button instanceof HTMLAnchorElement && button.hasAttribute('href') && button.origin !== origin) return false;
          button.click();
          scheduleCatalog();
          return true;
        }
        return false;
      }
      if (location.pathname !== '/moods_and_genres') return false;
      for (const button of doc.querySelectorAll<HTMLButtonElement>('ytmusic-navigation-button-renderer button')) {
        if (moodButtons.get(button) !== args.token || !button.getClientRects().length || button.disabled ||
            button.closest('[hidden],[aria-disabled=true]') || clean(button) !== args.title) continue;
        button.click();
        return true;
      }
      return false;
    },
    pause: (_, doc) => { blocked = true; return pause(doc); },
    startItem: async (args, doc) => {
      if (!principal() || args.document !== documentKey || !args.id || args.id !== activeItem(doc) ||
          doc.hidden || doc.querySelector('.ad-showing')) return false;
      const item = doc.querySelector<HTMLMediaElement>('video,audio');
      return item ? playMedia(doc, item, args.id) : false;
    },
    transport: async (args, doc) => {
      if (args.action === 'pause') { blocked = true; return pause(doc); }
      const media = doc.querySelector<HTMLMediaElement>('video,audio');
      const id = activeItem(doc);
      if (!id || !media || media.error || !principal() || id !== args.id) return false;
      const ad = doc.querySelector('.ad-showing');
      if (ad) {
        if (args.action !== 'skipAd' || doc.hidden || !args.token || !ad.contains(media)) return false;
        const {button, info} = advertisement(ad);
        if (!button || info.token !== args.token) return false;
        skipTarget = undefined;
        button.click();
        return true;
      }
      switch (args.action) {
        case 'play': {
          if (!media.paused) return true;
          return playMedia(doc, media, id);
        }
        case 'checkItem': {
          const links = doc.querySelectorAll<HTMLAnchorElement>('ytmusic-player a.ytp-title-link[href]');
          return !doc.hidden && (links.length === 0 ? matchesWatch(location.href, id) :
            links.length === 1 && matchesWatch(links[0].href, id));
        }
        case 'rate': {
          const rating = ratingButtons(doc, id);
          if (!rating || rating.value !== args.from || doc.hidden) return false;
          const button = args.menu === 'like' ? rating.like : args.menu === 'dislike' ? rating.dislike : undefined;
          if (!button) return false;
          button.click();
          break;
        }
        case 'stage':
          return media instanceof HTMLVideoElement && stage(media, args.menu === 'on');
        case 'autoplay': {
          const panel = selectedPanel(doc, 'Up next');
          const flip = panel && queueSwitch(panel);
          if (!flip || flip.getAttribute('aria-checked') !== args.from) return false;
          flip.click();
          break;
        }
        case 'tune': {
          const panel = selectedPanel(doc, 'Up next');
          const chip = panel && queueChips(panel).find(item => item.token === args.token);
          if (!chip || chip.title !== args.menu) return false;
          switches.delete(chip.node);
          (chip.node.querySelector<HTMLElement>('a,button') ?? chip.node).click();
          break;
        }
        case 'still': {
          const button = stillThere(doc);
          if (!button || doc.hidden || !args.token || tokenFor(button) !== args.token) return false;
          switches.delete(button);
          blocked = false;
          button.click();
          break;
        }
        case 'videoMenu':
          return !doc.hidden && openMenu(videoMenu(doc, media), args.menu);
        case 'songMenu':
          return !doc.hidden && openMenu(songMenu(doc), args.menu);
        case 'saveQueueMenu': {
          const panel = selectedPanel(doc, 'Up next');
          if (!panel || !queueTarget(doc, id, args.index, args.revision, args.token)) return false;
          return openMenu(saveQueueMenu(panel), args.menu);
        }
        case 'refreshQueue':
          if (!Number.isSafeInteger(args.page) || args.page < -1) return false;
          return !!refreshQueue?.(args.page, args.held);
        case 'queuePlay':
        case 'queueMenu': {
          const target = queueTarget(doc, id, args.index, args.revision, args.token);
          if (!target) return false;
          const {item, entry} = target;
          const play = args.action === 'queuePlay';
          if (!(play ? entry.playable : entry.options)) return false;
          const button = play ? entries.get(item)?.play : entries.get(item)?.menu;
          if (!button || doc.hidden) return false;
          entries.delete(item);
          if (play) blocked = false;
          button.click();
          break;
        }
        case 'volume':
          if (!Number.isInteger(args.percent) || args.percent < 0 || args.percent > 100) return false;
          media.volume = args.percent / 100;
          break;
        case 'mute': media.muted = true; break;
        case 'unmute': media.muted = false; break;
        case 'tab': {
          const tab = playerTabs(doc).get(args.tab);
          if (!tab) return false;
          if (tab.getAttribute('aria-selected') !== 'true') tab.click();
          break;
        }
        case 'speed': {
          if (![0.5, 0.75, 0.8, 1, 1.2, 1.25, 1.5, 1.75, 2].includes(args.rate)) return false;
          const buttons = available(doc);
          if (!buttons.has('rewind') && !buttons.has('forward')) return false;
          media.playbackRate = args.rate;
          return media.playbackRate === args.rate;
        }
        case 'seek':
          if (!Number.isFinite(args.seconds) || !Number.isFinite(media.duration)) return false;
          media.currentTime = Math.max(0, Math.min(media.duration, args.seconds));
          break;
        default: {
          const button = available(doc).get(args.action);
          if (!button) return false;
          if (args.action === 'shuffle' || args.action === 'repeat') {
            if (!args.label || button.getAttribute('aria-label') !== args.label) return false;
          } else if (button.getAttribute('aria-pressed') === 'true') return false;
          if (args.action === 'next' || args.action === 'previous') {
            if (doc.hidden) return false;
            blocked = false;
          }
          button.click();
        }
      }
      return true;
    },
  },
  start(page) {
    const doc = page.document;
    let lastState = '';
    let coverId = '', oldCover = '', lastCover = '';
    let lastQueue = '', queueStamp = '';
    // True when the app already holds these very lines. [held] is the mark of the ones it has. When
    // they are older, the lines are sent again, because an update can get lost on its way.
    refreshQueue = (requested, held) => {
      const id = activeItem(doc);
      const owner = principal();
      const media = doc.querySelector('video,audio');
      if (!id || !owner || !media) return false;
      const items = doc.querySelectorAll('ytmusic-player-queue-item');
      // -1 follows the active entry. A plan can also pin a loaded page.
      const current = queueSelection(items);
      const last = Math.max(0, Math.ceil(items.length / queueSize) - 1);
      const index = requested < 0 ? Math.floor(Math.max(0, current) / queueSize) : Math.min(requested, last);
      const start = index * queueSize;
      const details = queuePage(items, start);
      const content = JSON.stringify(details);
      const previous = queueWindow;
      const queue = orderOf(items, owner, media);
      const same = previous && previous.owner === owner && previous.media === media && previous.start === start &&
        previous.content === content && previous.queue === queue && previous.size <= items.length &&
        // A swap between identical songs keeps the queue, but no button from before it.
        Array.from(items).slice(0, previous.size).every((item, i) => previous.positions.get(item) === i);
      const revision = same ? previous.revision : crypto.randomUUID();
      const positions = same ? previous.positions : new WeakMap<Element, number>();
      if (!same || previous.size !== items.length) items.forEach((item, i) => positions.set(item, i));
      if (!same || previous.current !== current || previous.id !== id || previous.requested !== requested)
        entries = new WeakMap();
      queueWindow = {owner, revision, media, id, current, requested, start, size: items.length, positions, content, queue};
      const rows = [];
      for (const [offset, detail] of details.entries()) {
        const i = start + offset;
        const entry = queueEntry(items[i], i, detail);
        if (current === -2) entry.playable = entry.options = false;
        rows.push({ key: entry.token, value: { id, ...entry, requested, page: index, last, current, revision, queue } });
      }
      const summary = queueSummary(doc);
      if (rows.length && summary) Object.assign(rows[0].value, {summary});
      else if (!items.length && summary?.empty) {
        rows.push({key: 'empty', value: {id, requested, empty: true, summary}});
      }
      const next = JSON.stringify(rows);
      if (next === lastQueue && (held === undefined || held === queueStamp)) return true;
      queueStamp = rows.length ? crypto.randomUUID() : '';
      if (rows.length) Object.assign(rows[0].value, {stamp: queueStamp});
      page.feed('queue').publish(rows, { complete: false, truncated: items.length > queueSize });
      lastQueue = next;
      return held === undefined || held === queueStamp;
    };
    const state = () => {
      const media = doc.querySelector<HTMLMediaElement>('video,audio');
      const id = activeItem(doc);
      const owner = principal();
      const ad = doc.querySelector('.ad-showing');
      if (!media || !owner || !id || media.error || ad) retireQueue();
      if (!media || !owner) {
        skipTarget = undefined;
        if (lastState) {
          lastState = '';
          lastQueue = '';
          page.feed('playback').publish([], {complete: true});
          page.feed('queue').publish([], {complete: true});
        }
        return;
      }
      if (!id) {
        skipTarget = undefined;
        const pendingState = media.paused ? 'unknown-paused' : 'unknown-playing';
        if (lastState !== pendingState) {
          lastState = pendingState;
          lastQueue = '';
          page.feed('playback').publish([{key:'current', value:{id:'', playing:!media.paused}}], {complete:true});
          page.feed('queue').publish([], {complete:true});
        }
        return;
      }
      if (media.error) {
        blocked = true;
        skipTarget = undefined;
        const failure = {id, playing: false, failed: true};
        const next = JSON.stringify(failure);
        if (next !== lastState) {
          page.feed('playback').publish([{key:'current', value:failure}], {complete:true});
          page.feed('queue').publish([], {complete:true});
          lastQueue = '';
          lastState = next;
        }
        return;
      }
      if (ad) {
        const promo = ad.contains(media) ? advertisement(ad).info : undefined;
        const info = {id, ad: true, playing: !media.paused && !media.ended, promo};
        const next = JSON.stringify(info);
        if (next !== lastState) {
          page.feed('playback').publish([{key:'current', value:info}], {complete:true});
          page.feed('queue').publish([], {complete:true});
          lastQueue = '';
          lastState = next;
        }
        return;
      }
      skipTarget = undefined;
      const bar = doc.querySelector('ytmusic-player-bar');
      const buttons = available(doc);
      const mode = ['audio', 'video'].find(name => buttons.get(name)?.getAttribute('aria-pressed') === 'true') ?? '';
      const cover = bar?.querySelector<HTMLImageElement>('img.image, .image img, yt-img-shadow img');
      const image = cover?.currentSrc || cover?.src || '';
      if (coverId !== id) {
        oldCover = lastCover;
        coverId = id;
      }
      lastCover = image;
      const asked = stillThere(doc);
      const info = { controls: Array.from(buttons.keys()), mode, ...(asked && {still: tokenFor(asked)}),
        videoMenu: videoMenu(doc, media)?.token, songMenu: songMenu(doc)?.token,
        rating: playerRating(doc, id),
        image: image !== oldCover && image.length <= 2048 && image.startsWith('https://') ? image : '',
        repeat: buttons.get('repeat')?.getAttribute('aria-label') ?? '',
        shuffle: buttons.get('shuffle')?.getAttribute('aria-label') ?? '',
        tabs: Array.from(playerTabs(doc).keys()), volume: Math.round(media.volume * 100), muted: media.muted,
        links: bar ? headerLinks(bar) : undefined, speed: media.playbackRate,
        videoWidth: media instanceof HTMLVideoElement ? media.videoWidth : 0,
        videoHeight: media instanceof HTMLVideoElement ? media.videoHeight : 0,
        buffering: !media.paused && media.readyState < 3, id, ahead: bufferedAhead(media), title: clean(bar?.querySelector('.title')), artist: clean(bar?.querySelector('.byline')),
        playing: !media.paused && !media.ended, ended: media.ended, position: Math.floor(media.currentTime || 0),
        duration: Number.isFinite(media.duration) ? Math.floor(media.duration) : 0, ad: false };
      const next = JSON.stringify(info);
      if (next !== lastState) {
        page.feed('playback').publish([{key:'current', value:info}], {complete:true});
        lastState = next;
      }
    };
    doc.addEventListener('error', event => {
      if (event.target === doc.querySelector('video,audio')) state();
    }, true);
    let lastTick = -1;
    doc.addEventListener('timeupdate', event => {
      const second = Math.floor((event.target as HTMLMediaElement).currentTime);
      if (lastTick !== second) { lastTick = second; state(); }
    }, true);
    for (const event of ['volumechange','ratechange','waiting','stalled','emptied','canplay','playing','ended','seeked','loadedmetadata']) doc.addEventListener(event, state, true);
    // The site can ask if anyone is still listening just after the music stops.
    doc.addEventListener('pause', () => { state(); schedule(); }, true);
    let timer = 0;
    let last = '';
    let lastGuest = '';
    let doubt = { route: '', since: 0 };
    // Rows can follow their links by a moment, so a changed page has to stay unreadable for a while.
    const unread = () => {
      const kind = unreadable(doc);
      const route = location.pathname + location.search;
      if (kind !== 'changed') doubt = { route: '', since: 0 };
      else if (doubt.route !== route) doubt = { route, since: Date.now() };
      if (!kind) return [];
      if (kind === 'changed' && Date.now() - doubt.since < 8000) { window.setTimeout(schedule, 8100); return []; }
      return [{ key: 'trouble', value: { title: kind, subtitle: '', path: '', image: '', section: '', route, documentKey } }];
    };
    const schedule = () => {
      if (timer) return;
      timer = window.setTimeout(() => {
        timer = 0;
        if (lastState || activeItem(doc)) state();
        if (principal() === false && location.pathname !== '/watch') {
          const read = catalog(doc);
          const rows = read.length ? read : unread();
          const data = JSON.stringify(rows);
          if (rows.length && data !== lastGuest) { lastGuest = data; page.feed('guestCatalog').publish(rows, {complete: true}); }
        } else if (lastGuest && principal()) { lastGuest = ''; page.feed('guestCatalog').publish([], {complete: true}); }
        if (!principal()) { last = ''; entriesByRow = new WeakMap(); return; }
        if (location.pathname === '/watch') return;
        const read = catalog(doc);
        const rows = read.length ? read : unread();
        const data = JSON.stringify(rows);
        if (data !== last && (rows.length || doc.querySelector('ytmusic-message-renderer, ytmusic-background-promo-renderer'))) {
          page.feed('catalog').publish(rows, { complete: rows.length === 0, truncated: rows[0]?.value.more === true });
          last = data;
        }
      }, 350);
    };
    scheduleCatalog = schedule;
    const observer = new MutationObserver(changes => {
      if (location.pathname !== '/watch') {
        // For a batch-sized mutation burst, discard the map once. Walking
        // every changed descendant costs more than reading the window again.
        if (changes.length >= batchSize) entriesByRow = new WeakMap();
        else for (const change of changes) {
          const element = change.target.nodeType === 1 ? change.target as Element : change.target.parentElement;
          const row = element?.closest(itemSelector);
          if (row) entriesByRow.delete(row);
          else if (change.type === 'childList' || change.attributeName === 'hidden') {
            // A shelf may have been detached, modified and reattached.
            entriesByRow = new WeakMap();
            break;
          }
        }
      }
      schedule();
    });
    observer.observe(doc, { childList: true, characterData: true, subtree: true, attributes: true,
      attributeFilter: ['src','href','datetime','hidden','aria-hidden','aria-pressed','aria-label','disabled','selected'] });
    schedule();
    window.setTimeout(schedule, 1500);
    page.onDocument(() => {
      entriesByRow = new WeakMap();
      entries = new WeakMap();
      lastQueue = '';
      state();
      schedule();
    });
    const userPlayback = (e: Event) => {
      if (e.isTrusted && !doc.hidden) blocked = false;
    };
    doc.addEventListener('pointerdown', userPlayback, true);
    doc.addEventListener('click', userPlayback, true);
    doc.addEventListener('keydown', e => {
      if (e.key === 'Enter' || e.key === ' ' || e.key === 'MediaPlayPause') userPlayback(e);
    }, true);
    doc.addEventListener('visibilitychange', () => {
      if (doc.hidden) { blocked = true; pause(doc); }
    });
    doc.addEventListener('play', () => { if (doc.hidden || blocked) pause(doc); }, true);
  },
}));
