import { definePageModule, feed, startAgent, value } from '@moksha/page';

const documentKey = crypto.randomUUID();
// The address this document was asked for. The site often writes another one over it once it knows the page: an album
// opens as /browse/… and continues as /playlist?list=…. It may do that once, and only until something here is pressed.
const opened = location.pathname + location.search;
let pressed = false;
// The mood that was pressed here, so that the page it opens can be told from any other one.
let mood = '';
let rewritten = '';
// Whether the site went on from that address, also when it came back to it later. What was known about the page ends there.
let departed = false;

// An album is asked for by its own ID and answers with the ID of a list. Only the album's page itself can say that the two
// belong together. It does so in the answer to the request for this album ID, which the site served for this very document, or
// in its canonical address for as long as the document is still at the album's own address. A canonical address that is read
// after a move describes the page the site went to, and that one can't vouch for itself. A page opened by the address of such a
// list has named it already.
const albumPath = /^\/browse\/MPREb_[A-Za-z0-9_-]+$/;
const albumList = /^OLAK5uy_[A-Za-z0-9_-]+$/;
const albumId = albumPath.test(location.pathname) ? location.pathname.slice('/browse/'.length) : '';
const wantedList = listShown();
const named = new Set<string>();
// A channel is asked for by its ID and can answer by its handle. Only its own page can say that the two belong together, and by the same rules.
const channelId = /^\/(?:browse|channel)\/(UC[A-Za-z0-9_-]+)$/.exec(location.pathname)?.[1] ?? '';
const handles = new Set<string>();
let served = false;
let albumOwner = '';

// An album keeps its place when only the query behind it changes.
const here = () => albumId && location.pathname === '/browse/' + albumId ? opened : location.pathname + location.search;
function followAddress() {
  const now = here();
  if (now !== opened) rewritten ||= now;
  if (rewritten && now !== rewritten) departed = true;
}
function asked() {
  followAddress();
  if (pressed || departed || here() === opened) return;
  return opened;
}

// The album list that the address shows now.
function listShown() {
  const lists = location.pathname === '/playlist' ? new URLSearchParams(location.search).getAll('list')
    : location.pathname.startsWith('/browse/VL') ? [location.pathname.slice('/browse/VL'.length)] : [];
  return lists.length === 1 && albumList.test(lists[0]) ? lists[0] : '';
}
const showsAlbum = () => albumPath.test(location.pathname) || !!listShown();

function listNamed(address: unknown) {
  if (typeof address !== 'string') return '';
  try {
    const url = new URL(address, origin);
    const lists = url.searchParams.getAll('list');
    return url.origin === origin && url.pathname === '/playlist' && lists.length === 1 && albumList.test(lists[0]) ? lists[0] : '';
  } catch { return ''; }
}

// The text between two single quotes in a script, and the place behind it.
function quoted(text: string, from: number): [string, number] | undefined {
  if (text[from] !== "'") return;
  for (let end = text.indexOf("'", from + 1); end >= 0; end = text.indexOf("'", end + 1)) {
    let slashes = 0;
    while (text[end - 1 - slashes] === '\\') slashes++;
    // An odd number of them makes the quote a part of the text.
    if (slashes % 2 === 0) return [text.slice(from + 1, end), end + 1];
  }
}
const escapes: Record<string, string> = { n: '\n', r: '\r', t: '\t', b: '\b', f: '\f', v: '\v', '0': '\0' };
const unquoted = (text: string) => text.replace(/\\(?:x([0-9a-fA-F]{2})|u([0-9a-fA-F]{4})|([\s\S]))/g,
  (_, short, long, other) => short || long ? String.fromCharCode(parseInt(short || long, 16)) : escapes[other] ?? other);

// The page carries each answer of the site as text: the path of the request, what it asked for and what came back.
function* answers(script: string) {
  const start = 'initialData.push({';
  for (let at = script.indexOf(start); at >= 0; at = script.indexOf(start, at + 1)) {
    let place = at + start.length;
    const part = (before: RegExp) => {
      const gap = before.exec(script.slice(place, place + 60));
      const found = gap && quoted(script, place + gap[0].length);
      if (found) place = found[1];
      return found?.[0];
    };
    const path = part(/^\s*path:\s*(?=')/);
    const params = path === undefined ? undefined : part(/^\s*,\s*params:\s*JSON\.parse\(\s*(?=')/);
    const data = params === undefined ? undefined : part(/^\s*\)\s*,\s*data:\s*(?=')/);
    if (path !== undefined && params !== undefined && data !== undefined) yield { path: unquoted(path), params, data };
  }
}

// Reads the names of the list once per answer. The canonical address can come later, as long as the album's address still stands.
function readServed(doc: Document) {
  followAddress();
  if (channelId && !pressed && !rewritten) for (const link of doc.querySelectorAll<HTMLLinkElement>('link[rel=canonical]')) {
    try {
      const url = new URL(link.href, origin);
      if (url.origin === origin && /^\/@[^/]+$/.test(url.pathname)) handles.add(url.pathname);
    } catch { /* An address that can't be read names nothing. */ }
  }
  if (!albumId || pressed || departed) return;
  if (!rewritten) for (const link of doc.querySelectorAll<HTMLLinkElement>('link[rel=canonical]')) {
    const list = listNamed(link.href);
    if (list) named.add(list);
  }
  if (served || !doc.readyState || doc.readyState === 'loading') return;
  served = true;
  for (const script of doc.querySelectorAll('script')) for (const answer of answers(script.textContent ?? '')) {
    try {
      if (answer.path !== '/browse' || JSON.parse(unquoted(answer.params))?.browseId !== albumId) continue;
      // Only what this answer says about itself. An address deeper in it can belong to another album.
      const list = listNamed(JSON.parse(unquoted(answer.data))?.microformat?.microformatDataRenderer?.urlCanonical);
      if (list) named.add(list);
    } catch { /* An answer that can't be read names nothing. */ }
  }
}

// The album's list, as long as the page never left its address and one owner saw all of it. Without it nothing here is the album.
function albumOf(doc: Document) {
  readServed(doc);
  const list = wantedList || (named.size === 1 ? [...named][0] : '');
  if (!list || departed || pressed && !wantedList) return;
  const owner = principal();
  if (owner === null) return;
  albumOwner ||= owner || 'guest';
  if ((owner || 'guest') !== albumOwner || (listShown() || list) !== list || !showsAlbum()) return;
  // A header that plays another album is another album's header. A mix has a list of its own and says nothing about this one.
  const header = pageHeader(doc);
  for (const link of header ? playbackLinks(header) : []) {
    const other = new URL(link.path, origin).searchParams.get('list');
    if (other && other !== list && !other.startsWith('RD')) return;
  }
  return list;
}
// Whether a row is a song of that album: in a list of songs, not among covers, and with the album named in its own link.
function albumTrack(item: Element, path: string, list: string) {
  if (item.closest('ytmusic-carousel-shelf-renderer,ytmusic-grid-renderer') || !item.closest('ytmusic-shelf-renderer,ytmusic-playlist-shelf-renderer')) return false;
  const url = new URL(path, origin);
  const video = soleVideo(url.searchParams);
  const own = ownVideo(item);
  return url.pathname === '/watch' && !!video && url.searchParams.get('list') === list && (own === undefined || own === video);
}
const isMix = (path: string) => !!new URL(path, origin).searchParams.get('list')?.startsWith('RD');
const albumAction = ({title, path}: Credit, list: string) =>
  new URL(path, origin).searchParams.get('list') === list || /mix|radio/i.test(title) && isMix(path);
// A new watch document has no verified native playback request yet.
let blocked = true;
// Keep a refresh bounded even when a radio station loads dozens of entries.
const queueSize = 25;
let refreshQueue: ((pageIndex: number, held?: string) => boolean) | undefined;
const origin = 'https://music.youtube.com';
type Config = { ytcfg?: { get(key: string): unknown } };
let pending: string | undefined;
let digest: string | null = null;
// Names one unbroken proof of one account. The app gets it with what is playing and sends it back with every command.
let proof = '';

let lapsed = false;
// The song after which the listener wants quiet. Nothing may follow it by itself.
let restAt = '';
// Whether that song was in its last seconds at the last look, and the timer that stops it before its end.
let closing = false;
let cutoff = 0;

// Nothing may start for an account that is no longer certain, not even by itself.
// This runs inside the checks, so it only refuses. The next update, at most 350 ms later, pauses what still plays.
function lapse() {
  if (!digest) return;
  digest = null;
  proof = '';
  hold();
  lapsed = true;
  playAttempt++;
  scheduleCatalog();
}

function principal() {
  if (location.origin !== origin) return null;
  const config = (window as Window & Config).ytcfg;
  const signed = config?.get?.('LOGGED_IN');
  const id = config?.get?.('DATASYNC_ID');
  if (signed !== true || typeof id !== 'string' || !/^\d{5,40}\|\|\d{0,40}$/.test(id)) {
    if (pending) retireQueue();
    pending = undefined;
    lapse();
    return signed === false ? false : null;
  }
  if (pending !== id) {
    retireQueue();
    lapse();
    pending = id;
    crypto.subtle.digest('SHA-256', new TextEncoder().encode(id)).then(bytes => {
      if (pending !== id) return;
      digest = Array.from(new Uint8Array(bytes), n => n.toString(16).padStart(2, '0')).join('');
      proof = crypto.randomUUID();
      if (location.pathname !== '/watch') scheduleCatalog();
    }).catch(() => { if (pending === id) pending = undefined; });
  }
  return digest;
}

// The account can change between the app's own check and this moment.
const sameProof = (args: {proof?: string}) => !!principal() && (args.proof === undefined || args.proof === proof);

// One request for music from the app. The browser stays muted for all of it. It ends once: when the song that was asked for has moved on
// by a whole second in one piece, or when anything else happens first. Then the player rests, and nothing the request began can follow.
type Press = {
  token: string; wanted: string; until: number;
  /** Whether the song on screen has to give way first, and whether the player has let go of it. */
  leaves: boolean; back: boolean; turned: boolean;
  /** One unbroken piece of the song: whose it is, where it began, and the last look at it. */
  id: string; from: number; at: number; seen: number;
  /** The piece of sound that is measured, as {@link pieceNow} counts it. */
  piece: number;
  heard: string;
  /** The app has let the song out for a short while. From here on whatever is not that song, playing on, ends it. */
  open?: boolean;
};
let press: Press | undefined;
// The request that ended here before it was heard.
let lost = '';
// Which condition turned a control down last, by the name of the control and the state it met. It never names a song or a person.
let refused = '';
let tell = () => {};
function refuse(control: string, state: string) {
  refused = `${control}: ${state}`;
  tell();
  return false;
}
// Which piece of sound the player holds: its element, its source, and how often that began anew. The same song can come twice.
let piece = 0;
let pieceOf: {media: HTMLMediaElement; source: string} | undefined;
function pieceNow(media: HTMLMediaElement) {
  if (pieceOf?.media !== media || pieceOf.source !== media.currentSrc) {
    pieceOf = {media, source: media.currentSrc};
    piece++;
  }
  return piece;
}
const clock = () => globalThis.performance?.now() ?? Date.now();

/** Nothing may play any more, and a request that was under way is over. */
function hold() {
  blocked = true;
  if (press) lost = press.token;
  press = undefined;
}

/** Whether an ad covers the song. */
const inAd = (doc: Document) => !!doc.querySelector('.ad-showing');
function restAfter(id: string) {
  restAt = id;
  closing = false;
  if (cutoff) window.clearTimeout?.(cutoff);
  cutoff = 0;
}
/** Stops the music for that song. The page stays blocked, so nothing follows it. */
function restNow(doc: Document) { restAfter(''); hold(); pause(doc); }
/** How many real seconds are left at the present speed. */
const realLeft = (media: HTMLMediaElement) => (media.duration - media.currentTime) / Math.max(.1, media.playbackRate);
/**
 * Stops the music when the song is over or about to be, and sets the timer for that again. A seek, another speed and a rest all move
 * the end, so each of them calls this.
 */
function watchRest(doc: Document) {
  if (cutoff) window.clearTimeout?.(cutoff);
  cutoff = 0;
  const media = doc.querySelector<HTMLMediaElement>('video,audio');
  if (!restAt || blocked || !media || inAd(doc)) return;
  const id = activeItem(doc);
  // Another song is there, so the last one that was wanted is over. After its last seconds a player without a name or a length says
  // the same. Before them the site only loads.
  if (id ? id !== restAt : closing) return restNow(doc);
  if (!id) return;
  if (!Number.isFinite(media.duration)) return closing ? restNow(doc) : undefined;
  const left = realLeft(media);
  // The old name can stay on the player for a moment after the next song has begun.
  if (left <= .5 || closing && media.currentTime < 5) return restNow(doc);
  closing = left < 8 && media.currentTime >= 5;
  if (!media.paused) cutoff = window.setTimeout(() => { cutoff = 0; watchRest(doc); }, Math.max(50, (left - .5) * 1000));
}

type Asked = {press?: string; left?: number; wanted?: string; action?: string; piece?: number; document?: string};
/** Takes over a request. False when it is already too late for it. */
function begin(doc: Document, media: HTMLMediaElement, args: Asked, leaves: boolean) {
  press = undefined;
  lost = refused = '';
  if (args.press === undefined) return true;
  if (!args.press || !Number.isFinite(args.left) || args.left! <= 0 || args.left! > 90_000) return false;
  const mine: Press = press = {token: args.press, wanted: args.wanted ?? '', until: clock() + args.left!, leaves, back: args.action === 'previous',
    turned: !leaves, id: '', from: 0, at: media.currentTime, seen: clock(), piece: pieceNow(media), heard: ''};
  window.setTimeout(() => {
    if (press !== mine) return;
    hold();
    pause(doc);
  }, args.left!);
  return true;
}

/** Follows the song in fractions of a second. A pause, an ad, a wait, a jump or another piece of sound begins the second again. */
function measure(doc: Document, media: HTMLMediaElement) {
  const turn = press;
  if (!turn) return;
  const now = clock(), at = media.currentTime, step = at - turn.at, time = (now - turn.seen) / 1000 * media.playbackRate;
  turn.at = at;
  turn.seen = now;
  // The site plays its next song in the same element, so its clock falls back.
  if (step < -0.5) { turn.turned = true; piece++; }
  const id = now < turn.until ? activeItem(doc) : null;
  const off = now >= turn.until ? 'time' : !principal() ? 'account' : inAd(doc) ? 'ad' : !id || turn.wanted && turn.wanted !== id ? 'other song' :
    media.paused || media.ended ? 'paused' : media.seeking || media.readyState < 3 ? 'loading' : !turn.turned ? 'song before' : '';
  const held = pieceNow(media), jump = turn.piece !== held || turn.id !== id || step < 0 || Math.abs(step - time) > 0.5 * Math.max(1, media.playbackRate);
  if (turn.open) {
    const end = off || (stillThere(doc) ? 'site asks' : jump ? 'jump' : '');
    if (end) { refused = `run: ${end}`; hold(); pause(doc); }
    return;
  }
  turn.piece = held;
  if (off || !id) {
    turn.id = turn.heard = '';
    return;
  }
  if (jump) {
    turn.id = id;
    turn.from = at;
    turn.heard = '';
  }
  if (at - turn.from >= 1) turn.heard = id;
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
      hold();
      media.pause();
      return false;
    }
    return !media.paused;
  } catch {
    if (attempt === playAttempt) hold();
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
    kind?: string; buttons?: Switch[]; choosers?: {title: string; token: string; opens: boolean}[]; wide?: boolean; sectionPath?: string;
    filters?: Filter[]; answers?: boolean; actions?: Credit[]; description?: string; number?: string; menu?: string; opens?: boolean;
    credits?: Credit[]; batch?: number; skipped?: string[]; more?: boolean; continuation?: boolean; asked?: string; album?: string; track?: boolean; mood?: string;
    title: string; subtitle: string; path: string; image: string; section: string; route: string; documentKey: string;
  };
};
const clean = (n?: Element | null) => n?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 150) ?? '';

const menuButtons = new WeakMap<Element, string>();
const itemSelector = 'ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer, ytmusic-multi-row-list-item-renderer, ytmusic-navigation-button-renderer';
const menuSelector = 'ytmusic-menu-renderer button';

// An address with two songs or two lists contradicts itself. It is never read, played, shortened or handed on.
const unclear = (query: URLSearchParams) => query.getAll('v').length > 1 || query.getAll('list').length > 1;
// The song an address names. One that contradicts itself names none.
const soleVideo = (query: URLSearchParams) => unclear(query) ? null : query.get('v');
// The song that the site's own data gives this row, where it has any.
const ownVideo = (item: Element) => { const own = dataOf(item) as any; return own?.videoId ?? own?.playlistItemData?.videoId; };

function itemLink(item: Element) {
  return item.querySelector<HTMLAnchorElement>('.title a[href]') ??
    item.querySelector<HTMLAnchorElement>('a[href^="watch?"], a[href^="/watch?"]') ??
    item.querySelector<HTMLAnchorElement>('a[href]');
}

// Whether a control carries a menu of its own that is not the one around it. Then nobody can tell which of them it opens.
const otherMenu = (own: any, known: unknown) => !!own?.menu && Object.values(own.menu).some(part => !!part && typeof part === 'object' && part !== known);

// True only for a button that opens a menu. Its own popup role says so. Without
// a role it needs the name the site gives these buttons, and it has to belong to
// a menu that has lines. Any other role speaks against it, whatever its name is.
// So does a second menu, or an action of its own, whatever its role is.
const opener = /^(?:action menu|more actions|more options)$/i;
function opensMenu(button: HTMLElement) {
  const read = (name: string) => (button.getAttribute?.(name) ?? '').trim();
  if (read('aria-pressed') || read('aria-checked') || !apart(button) || button.closest('ytmusic-like-button-renderer')) return false;
  const role = read('aria-haspopup').toLowerCase();
  const menu = button.closest('ytmusic-menu-renderer');
  const around = menu && dataOf(menu);
  const own = dataOf(button);
  // The menu's own lines and the buttons beside them have actions, and those are not what this button does.
  const lines = own === around ? {items: undefined, topLevelButtons: undefined} : {};
  if (own && (otherMenu(own, around) || acts({...own, menu: undefined, ...lines}))) return false;
  if (role) return role === 'menu' || role === 'true';
  return around?.items?.length > 0 && opener.test(read('aria-label') || clean(button));
}
// Nothing here may send a form, follow a link or press what the site has put away.
const apart = (node: HTMLElement) => {
  const button = node as HTMLButtonElement;
  return !button.form && !button.disabled && button.getAttribute?.('type') !== 'submit' && !button.closest('form, [aria-hidden=true], [inert], a[href]');
};
// The app asks with "opens" set, so a button that proves nothing stays unpressed.
const mayOpen = (button: HTMLElement, args: Record<string, any>) => args.opens !== true || opensMenu(button);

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
function provenMenu(item: Element) {
  const buttons = item.querySelectorAll<HTMLButtonElement>(menuSelector);
  return buttons.length === 1 && opensMenu(buttons[0]) || undefined;
}

// A page header switch such as Subscribe. Its title and state are only shown.
type Switch = { title: string; on: boolean };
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
  const found: Switch[] = [];
  for (const button of header.querySelectorAll<HTMLElement>(
    'ytmusic-subscribe-button-renderer button, ytmusic-toggle-button-renderer button, yt-button-renderer button, yt-button-shape button')) {
    if (!exposed(button)) continue;
    const text = [clean(button), (button.getAttribute('aria-label') ?? '').trim()];
    const match = text.map(label => /^(subscribed?|unsubscribe|save to library|remove from library|edit playlist)\b/i.exec(label)?.[1].toLowerCase())
      .find(Boolean);
    if (!match) continue;
    const title = match.startsWith('subscri') || match === 'unsubscribe' ? 'Subscribe' : match === 'edit playlist' ? 'Edit playlist' : 'Save to library';
    if (found.some(item => item.title === title)) continue;
    found.push({title, on: /^(?:subscribed|unsubscribe|remove)/.test(match) || button.getAttribute('aria-pressed') === 'true' && title !== 'Edit playlist'});
  }
  return found;
}

function pageHeader(doc: Document) {
  return Array.from(doc.querySelectorAll('ytmusic-responsive-header-renderer, ytmusic-immersive-header-renderer, ytmusic-visual-header-renderer'))
    .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page'));
}

// The site's own drop-downs on a page: chart country, library order, episode order.
function pageChoosers(doc: Document) {
  const found: { button: HTMLElement; title: string; token: string; opens: boolean; choices: Map<string, string> }[] = [];
  for (const node of doc.querySelectorAll<HTMLElement>('ytmusic-sort-filter-button-renderer')) {
    if (!exposed(node) || node.closest('ytmusic-player-page')) continue;
    // With more than one control nobody can tell which of them opens the list.
    const controls = node.querySelectorAll<HTMLElement>('a,button,[role=button]');
    const button = controls[0] ?? node;
    const role = (button.getAttribute('aria-haspopup') ?? '').trim().toLowerCase();
    const title = labelOf(node);
    // What the site keeps on the element says which choices its own list has. A list kept anywhere else belongs to something else.
    const data = dataOf(node);
    const list = data?.menu?.musicMultiSelectMenuRenderer;
    const choices = under(data, 'musicMultiSelectMenuRenderer').length === 1 ? viewChoices(list) : new Map<string, string>();
    // One button inside it is the opener only if it says so or carries that very list. Neither of the two may do anything else.
    const own = button === node ? data : dataOf(button);
    const opener = controls.length < 2 && apart(button) && !otherMenu(data, list) && !otherMenu(own, list) && (role ? ['true', 'menu', 'listbox'].includes(role) : !!list && own?.menu?.musicMultiSelectMenuRenderer === list) &&
      !acts({...data, menu: undefined}) && !acts(own && {...own, menu: own.menu === data?.menu ? undefined : own.menu});
    if (title) found.push({button, title, token: tokenFor(button), opens: opener && choices.size > 0, choices});
    if (found.length === 4) break;
  }
  return found;
}

const pagePath = /^\/(watch|browse|channel|playlist|podcast|new_releases|charts|moods_and_genres|podcasts|library|history|@)/;
function localPath(link: HTMLAnchorElement | null | undefined) {
  if (!link?.href || link.origin !== origin || link.username || link.password || !pagePath.test(link.pathname) ||
      unclear(new URLSearchParams(link.search))) return;
  const path = link.pathname + link.search;
  return path.length <= 1200 ? path : undefined;
}

// Menus, credits and settings the site has open on top of its page. They are read
// and never used to change anything: a line that would change the account has no
// token, so nothing here can press it. A token exists only for a line that shows
// something, such as credits, a settings page or a sort order.
type Choice = {
  kind: 'choice' | 'credit' | 'setting' | 'option' | 'tab' | 'rate';
  title: string; detail?: string; path?: string; token?: string; on?: boolean; section?: string;
};
const pressable = new WeakMap<HTMLElement, string>();

// One thing a person asked to see. What it is about is fixed when it begins and
// never grows from what a popup shows. Only its own reader sees the menu it
// opened, and a new one waits until the last has nothing left to open.
type Operation = {
  id: string; owner: string;
  /** The exact song, or the exact playlists when it is about a whole page. */
  video: string; lists: Set<string>;
  /** Set by the control that was pressed for it: the site's settings, or the choices of one drop-down, each with what it reloads. */
  settings?: boolean; choices?: Map<string, string>;
  /** The last line pressed. Credits can only follow a press. */
  pressed: string; closed: boolean; before: string; until: number;
  /** The page it was asked on, what of it was seen open there with what each held, and how many more things may still open for it. */
  route: string; seen: Map<HTMLElement, Held>; due: number;
  /** Its one cleanup is over, with an Escape or without. */
  spent: boolean;
};
const routeNow = () => location.pathname + location.search;
const operationId = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
let operation: Operation | undefined;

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
// Where the site's own Settings line leads, as "aimOf" writes it. An address belongs here only once it was seen on the site and is
// recorded in docs/site.md. None is yet, so the settings open on the site until then.
const settingsAims = new Set<string>();
function leadsToSettings(item: HTMLElement) {
  const data = dataOf(item);
  return data?.icon?.iconType === 'SETTINGS' && settingsAims.has(aimOf(data.navigationEndpoint)) &&
    !acts({...data, navigationEndpoint: undefined}) && apart(item) && !item.getAttribute('aria-haspopup');
}
// A destination as text, always in the same order and without what the site adds for its own counting. Empty when there is none.
function aimOf(value: unknown): string {
  const plain = (part: any): any => Array.isArray(part) ? part.map(plain) : !part || typeof part !== 'object' ? part :
    Object.fromEntries(Object.keys(part).filter(name => !/tracking/i.test(name)).sort().map(name => [name, plain(part[name])]));
  const text = value && typeof value === 'object' ? JSON.stringify(plain(value)) : '';
  return /:"[^"]/.test(text) ? text : '';
}
// Whether something on the page does or opens anything besides what is named in [known].
function acts(value: unknown, known: string[] = [], left = { count: 4000 }): boolean {
  if (!value || typeof value !== 'object') return false;
  if (left.count-- <= 0) return true;
  return Object.entries(value).some(([name, part]) => !!part &&
    (/(?:Endpoint|Command|Action)s?$/.test(name) && !known.includes(name) || acts(part, known, left)));
}
const listOf = (id: string) => id.replace(/^VL(?=.{3})/, '');
// The choices of a drop-down that only load the page's list again in another order or for another country.
const textOf = (value: any) => (typeof value?.simpleText === 'string' ? value.simpleText :
  Array.isArray(value?.runs) ? value.runs.map((run: any) => run?.text ?? '').join('') : '').replace(/\s+/g, ' ').trim();
// What a choice reloads. Empty when it carries no reload, more than one, or anything besides it and its own check mark.
const reloadOf = (item: any) => {
  const found = under(item, 'browseSectionListReloadEndpoint');
  return found.length === 1 && !acts(item, ['selectedCommand', 'commandExecutorCommand', 'commands', 'musicCheckboxFormItemMutatedCommand',
    'browseSectionListReloadEndpoint']) ? aimOf(found[0]) : '';
};
// Every choice of a list with what it reloads. Two with the same name can't be told apart, so neither counts.
function viewChoices(list: unknown) {
  const items = under(list, 'musicMultiSelectMenuItemRenderer').map(item => [textOf(item.title), reloadOf(item)] as const);
  return new Map(items.filter(([name, aim]) => name && aim && items.filter(item => item[0] === name).length === 1));
}
// What to press for a line that carries its own destination: the line, or the one link inside it when that says nothing else.
function pressOf(item: HTMLElement) {
  const links = item.querySelectorAll<HTMLElement>('a, button, [role=button]');
  const target = links[0] ?? item;
  // A button inside that carries an action of its own could do that instead.
  if (target !== item && dataOf(target) !== dataOf(item) && acts(dataOf(target))) return undefined;
  return links.length < 2 && apart(target) && !target.getAttribute('aria-haspopup') ? target : undefined;
}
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
const only = (found: Iterable<string>) => { const all = Array.from(new Set(found)); return all.length === 1 ? all[0] : ''; };

// A song's menu is the one whose own save, rating or queue action names that song and no other.
function ownMenu(data: unknown, asked: Operation) {
  if (asked.video) {
    const owners = ['addToPlaylistEndpoint', 'queueTarget', 'target', 'playlistEditEndpoint'].flatMap(name => under(data, name))
      .flatMap(part => Array.from(idsIn(part, ['videoId', 'removedVideoId'])));
    return only(owners.length ? owners : idsIn(data, ['videoId'])) === asked.video;
  }
  const lists = new Set(Array.from(idsIn(data, ['playlistId', 'browseId']), listOf));
  if (asked.lists.size) return Array.from(asked.lists).some(id => lists.has(id));
  // The list of a drop-down holds exactly the choices that its button had, each with the same reload. A menu that says nothing is nobody's.
  const choices = viewChoices(data);
  return !!asked.choices?.size && choices.size === asked.choices.size && Array.from(choices).every(([name, aim]) => asked.choices?.get(name) === aim);
}
// Only an explicit answer counts. Anything else is unknown, not off.
const pressedState = (value?: string | null) => value === 'true' ? true : value === 'false' ? false : undefined;

const outline = (rows: Choice[]) => rows.map(row => row.kind + ':' + row.title).join('\n').slice(0, 4000);
// Something new is on screen, so the next request need not wait for it.
function settle(rows: Choice[]) {
  if (!operation || !rows.length || outline(rows) === operation.before) return;
  operation.until = 0;
}

function popupRows(doc: Document, id: string) {
  if (operation?.id !== id) return {rows: [] as Choice[], targets: new Map<string, HTMLElement>()};
  track(doc, operation);
  const found = popupChoices(doc, operation);
  settle(found.rows);
  return found;
}

// Everything the site can have open over the page. Questions and forms are never read here, but one that is open is in the way.
const popupSelector = 'ytmusic-menu-popup-renderer, ytmusic-multi-select-menu-renderer, ytmusic-dismissable-dialog-renderer, ytmusic-dialog, ' +
  'ytmusic-settings-page, ytmusic-add-to-playlist-renderer, yt-confirm-dialog-renderer, ytmusic-confirm-dialog-renderer, ytmusic-playlist-form';
const partOf = (popup: Element, selector: string) => popup.matches(selector) ? popup : popup.querySelector(selector);
// Each with the outermost element it stands in, so a dialog and its content are one thing.
function popups(doc: Document) {
  const open = Array.from(doc.querySelectorAll<HTMLElement>(popupSelector)).filter(exposed);
  return open.filter(popup => !popup.parentElement?.closest(popupSelector));
}
// Whether [popup] holds what [asked] opened, by what is in it.
function madeFor(popup: HTMLElement, asked: Operation) {
  if (partOf(popup, 'yt-confirm-dialog-renderer, ytmusic-confirm-dialog-renderer, ytmusic-playlist-form, ytmusic-add-to-playlist-renderer')) return false;
  const menu = partOf(popup, 'ytmusic-menu-popup-renderer, ytmusic-multi-select-menu-renderer');
  if (menu) return ownMenu(dataOf(menu), asked);
  if (partOf(popup, 'ytmusic-settings-page')) return !!asked.settings;
  return !!asked.pressed && !!partOf(popup, 'ytmusic-dismissable-dialog-content-section-renderer');
}
type Held = { data: unknown; text: string };
// What a popup holds: the site's object, and what is in it, because the site can fill the same object with something else.
function holds(popup: HTMLElement): Held {
  const data = dataOf(partOf(popup, 'ytmusic-menu-popup-renderer, ytmusic-multi-select-menu-renderer, ytmusic-dismissable-dialog-renderer') ?? popup);
  try { return {data, text: aimOf(data)}; } catch { return {data, text: ''}; }
}
// Forgets what was opened for [asked] and is gone or holds something else since then. This never takes anything in.
function check(doc: Document, asked: Operation) {
  const open = popups(doc);
  for (const [popup, held] of asked.seen) {
    const now = holds(popup);
    if (!open.includes(popup) || now.data !== held.data || now.text !== held.text) asked.seen.delete(popup);
  }
  return open;
}
// Notes what opened for [asked] while it is still wanted, once for each thing it may open. What says nothing about itself is not noted.
function track(doc: Document, asked: Operation) {
  const open = check(doc, asked);
  if (asked.closed || asked.route !== routeNow()) return;
  for (const popup of open) if (asked.due > 0 && !asked.seen.has(popup) && madeFor(popup, asked)) {
    const held = holds(popup);
    if (held.text) { asked.due--; asked.seen.set(popup, held); }
  }
}
// Closes what was noted for [asked], once, with one Escape at most. The whole page hears it, so nothing else may be open. False when
// something is open and nobody can tell that it is the same thing.
function dismiss(doc: Document, asked: Operation) {
  const open = check(doc, asked);
  const spent = asked.spent;
  asked.spent = true;
  if (!open.length) return true;
  if (spent || asked.route !== routeNow() || !open.every(popup => asked.seen.has(popup))) return false;
  doc.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', code: 'Escape', keyCode: 27, bubbles: true, composed: true} as KeyboardEventInit));
  return true;
}

function beginOperation(args: Record<string, any>, doc: Document, owner: string, player: boolean) {
  if (typeof args.operation !== 'string' || !operationId.test(args.operation) || operation?.id === args.operation) return false;
  settle(popupChoices(doc).rows);
  // What the last one left open is closed. Anything else is somebody else's, and nothing opens over it.
  if (popups(doc).length) { if (!player && operation?.owner === owner) dismiss(doc, operation); return false; }
  if (operation && operation.owner === owner && Date.now() < operation.until) return false;
  let video = '';
  let lists = new Set<string>();
  if (typeof args.item === 'string' && args.item) {
    if (!args.item.startsWith('/')) return false;
    const named = new URL(args.item, origin).searchParams;
    // An address with two songs or two lists stands for neither of them.
    if (unclear(named)) return false;
    video = soleVideo(named) ?? '';
    if (video && !videoId.test(video)) return false;
    if (!video) lists = listsFor(doc, args.item);
    if (!video && !lists.size) return false;
  }
  operation = {id: args.operation, owner, video, lists, pressed: '', closed: false, before: '', until: Date.now() + 4000,
    route: routeNow(), seen: new Map(), due: 1, spent: false};
  return true;
}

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
  const named = !!asked && (!!asked.video || asked.lists.size > 0);
  for (const menu of all('ytmusic-menu-popup-renderer, ytmusic-multi-select-menu-renderer')) {
    if (asked && !ownMenu(dataOf(menu), asked)) continue;
    for (const item of all('ytmusic-menu-navigation-item-renderer, ytmusic-menu-service-item-renderer, ytmusic-toggle-menu-service-item-renderer', menu)) {
      const title = clean(item);
      const path = localPath(item.querySelector<HTMLAnchorElement>('a[href]'));
      // The words are not enough: the line itself has to lead to the credits of the very song that was asked about.
      const target = !path && !!asked?.video && /^view (?:song |video |episode )?credits$/i.test(title) &&
        item.matches('ytmusic-menu-navigation-item-renderer') &&
        only(idsIn(dataOf(item)?.navigationEndpoint, ['browseId'])) === 'MPTC' + asked.video ? pressOf(item) : undefined;
      // "site" says that the line changes something, and that it is only shown here.
      add({kind: 'choice', title, path, section: path || target ? '' : 'site'}, target);
    }
    // A sort order or country changes what the page lists and nothing else.
    // Only the choices of the drop-down that was pressed can be pressed here, and each has to carry the reload itself.
    if (!asked || asked.choices) for (const item of all('ytmusic-multi-select-menu-item-renderer', menu)) {
      const own = dataOf(item);
      const aim = reloadOf(own);
      const view = aim && textOf(own.title) === clean(item) && asked?.choices?.get(clean(item)) === aim ? pressOf(item) : undefined;
      add({kind: 'choice', title: clean(item), section: view ? 'view' : 'site', on: (item.getAttribute('aria-checked') ?? item.getAttribute('aria-selected')) === 'true' ||
        item.hasAttribute('selected')}, view);
    }
    const ratings = all('ytmusic-like-button-renderer', menu);
    if (asked?.video && ratings.length === 1 && only(under(dataOf(ratings[0]), 'target').flatMap(part => Array.from(idsIn(part, ['videoId'])))) === asked.video)
      for (const button of all('button', ratings[0])) {
        const word = /^(?:remove )?(dislike|like)\b/i.exec((button.getAttribute('aria-label') ?? '').trim())?.[1].toLowerCase();
        if (word) add({kind: 'rate', title: word, section: 'site', on: pressedState(button.getAttribute('aria-pressed'))});
      }
  }
  // An operation about one item sees credits only after its own press.
  if (!asked || asked.pressed) for (const box of all('ytmusic-dismissable-dialog-renderer, ytmusic-dialog'))
    for (const part of all('ytmusic-dismissable-dialog-content-section-renderer', box))
      add({kind: 'credit', section: clean(part.querySelector('.title, #title')), title: (part.querySelector<HTMLElement>('.subtitle, #subtitle')?.innerText ?? '').replace(/\s*\n\s*/g, '\n').trim().slice(0, 600)});
  if (!asked || asked.settings) for (const pane of all('ytmusic-settings-page')) {
    // Only what the site itself calls a tab can be pressed. Any other item is shown, whatever its name is.
    for (const tab of all('[role=tab], tp-yt-paper-item', pane))
      if (!tab.closest('ytmusic-setting-category-collection-renderer, ytmusic-dropdown-renderer, tp-yt-paper-menu-button')) add({kind: 'tab', title: clean(tab), on: tab.getAttribute('aria-selected') === 'true' || tab.classList.contains('iron-selected')},
        tab.getAttribute('role') === 'tab' && apart(tab) && !tab.getAttribute('aria-haspopup') ? tab : undefined);
    for (const item of all('ytmusic-setting-boolean-renderer, ytmusic-setting-single-option-menu-renderer, ytmusic-setting-action-renderer', pane)) {
      const title = clean(item.querySelector('#title, .title')) || clean(item);
      const detail = clean(item.querySelector('#summary, .summary, .subtitle'));
      const flip = item.querySelector<HTMLElement>('[role=button][aria-pressed], [role=switch], tp-yt-paper-toggle-button, ytmusic-toggle-button-renderer button');
      if (flip && exposed(flip)) add({kind: 'setting', title, detail, section: 'site', on: pressedState(flip.getAttribute('aria-pressed') ?? flip.getAttribute('aria-checked'))});
      else {
        const button = item.querySelector<HTMLElement>('tp-yt-paper-dropdown-menu, ytmusic-dropdown-renderer, button, [role=button]');
        if (button && exposed(button)) add({kind: 'option', title, detail: detail || clean(button), section: 'site'});
      }
    }
  }
  return {rows, targets};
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

// One press for one gesture, and only on a line that shows something. A used token never presses twice. The [player] of the site listens
// for Escape itself, so none is ever sent there, and what is open stays open until the person or the site closes it.
function pressPopup(args: Record<string, any>, doc: Document, player = false) {
  const owner = principal();
  const leaves = args.action === 'end' || args.action === 'close';
  if (!owner || args.document !== documentKey) return leaves;
  if (args.action === 'begin') return beginOperation(args, doc, owner, player);
  if (args.action === 'blocked') return popups(doc).length > 0;
  // One that was replaced has nothing left to close. False says that something is in the way that this one can't answer for.
  if (!operation || operation.id !== args.operation || operation.owner !== owner) return leaves;
  if (leaves) {
    operation.closed = true;
    if (args.action === 'end') operation.until = 0;
    return player || dismiss(doc, operation);
  }
  if (args.action !== 'press' || operation.closed || !args.token) return false;
  const {rows, targets} = popupRows(doc, args.operation);
  const button = targets.get(args.token);
  const row = rows.find(item => item.token === args.token);
  if (!button || !row || row.title !== args.title || row.kind !== args.kind || (row.section ?? '') !== (args.section ?? '')) return false;
  pressable.delete(button);
  if (row.kind === 'choice') {
    operation.pressed = row.title;
    operation.before = outline(rows);
    operation.until = Date.now() + 4000;
    if (row.section !== 'view') operation.due = 1;
  }
  button.click();
  return true;
}

type Filter = { title: string; token: string; selected: boolean; known: boolean };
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

// A chip without any mark is off only when the site marks another chip of the same strip. Otherwise nobody knows, and neither does anybody
// when its own marks contradict each other.
function chipState(chip: HTMLElement, button: HTMLElement): boolean | undefined {
  const marks = [button.getAttribute('aria-pressed'), button.getAttribute('aria-selected'),
    chip.getAttribute('aria-pressed'), chip.getAttribute('aria-selected')];
  if (chip.hasAttribute('selected') || marks.includes('true')) return marks.includes('false') ? undefined : true;
  if (marks.includes('false')) return false;
  const marked = chip.closest('ytmusic-chip-cloud-renderer')?.querySelector?.(
    ':is(ytmusic-chip-cloud-chip-renderer,yt-chip-cloud-chip-renderer):is([selected],[aria-selected=true],[aria-pressed=true]),' +
    ':is(ytmusic-chip-cloud-chip-renderer,yt-chip-cloud-chip-renderer) :is([aria-selected=true],[aria-pressed=true])');
  return marked ? false : undefined;
}

// What the site can add to an address without a word about which page it is. Any other extra part, such as a mood, names another page.
const incidental = ['si', 'feature'];

// True on the page that [path] names, also at the address that the site itself writes for an album, a playlist or a channel. A channel's
// handle counts only when the channel's own page named exactly that one.
function standsAt(doc: Document, path: unknown): boolean {
  if (typeof path !== 'string' || !/^\/(?!\/)/.test(path)) return false;
  const want = new URL(path, origin);
  if (want.origin !== origin) return false;
  const now = new URLSearchParams(location.search);
  // A song is named by its ID. The list that the site plays it from can follow.
  const free = want.pathname === '/watch' && !want.searchParams.has('list') ? [...incidental, 'list'] : incidental;
  // At an address of the site's own only the part that stands for the asked page is used up. Everything else has to agree there as well.
  const agree = (used?: string) => [...new Set([...want.searchParams.keys(), ...now.keys()])].every(key =>
    !want.searchParams.has(key) && (key === used || free.includes(key)) ||
    JSON.stringify(want.searchParams.getAll(key)) === JSON.stringify(now.getAll(key)));
  if (want.pathname === location.pathname) return agree();
  if (asked() !== want.pathname + want.search) return false;
  const lists = location.pathname === '/playlist' ? now.getAll('list') : [];
  const list = lists.length === 1 ? lists[0] : '';
  if (albumPath.test(want.pathname)) return !!list && agree('list') && albumOf(doc) === list;
  if (/^\/browse\/(?:VL|MPSP)/.test(want.pathname)) return !!list && agree('list') && want.pathname.replace(/^\/browse\/(?:VL|MPSP)/, '') === list;
  if (!channelId || !agree()) return false;
  readServed(doc);
  return location.pathname === '/channel/' + channelId || handles.size === 1 && handles.has(location.pathname);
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
    const state = chipState(chip, button);
    list.push({title, token, selected: state === true, known: state !== undefined});
    if (list.length === 24) break;
  }
  return list;
}

// The list that was there when a filter was pressed. Without any press the page itself is the answer to its address.
let listBefore: { list: unknown } | undefined;
// The site answers a filter with one object that holds the strip with its mark and the shelves together. Undefined unless every filter
// stands in the same one.
function filterList(doc: Document) {
  const holders = new Set(Array.from(doc.querySelectorAll<HTMLElement>(homeChips)).filter(chip => visibleControl(chip) &&
    !chip.closest('ytmusic-player-page,ytmusic-player-bar,[inert],[aria-hidden=true]')).map(chip => chip.closest('ytmusic-section-list-renderer')));
  const [holder] = holders;
  return holders.size === 1 && holder ? dataOf(holder) : undefined;
}
// True when [shown] all come out of the very object that carries the marks of [chips], which can have grown since. A card of another list
// that the page shows as well doesn't. This is asked for every part of a list, the first one and all later ones.
function tiedToFilters(doc: Document, chips: Filter[], shown: Element[]) {
  const list = filterList(doc);
  if (!list || !shown.length) return false;
  const marks = under(list.header?.chipCloudRenderer?.chips, 'chipCloudChipRenderer').filter(chip => chip.isSelected === true).map(chip => textOf(chip.text));
  if (chips.some(chip => !chip.known) || JSON.stringify(marks) !== JSON.stringify(chips.filter(chip => chip.selected).map(chip => chip.title))) return false;
  const parts = new Set<unknown>();
  const collect = (value: any) => {
    if (!value || typeof value !== 'object' || parts.size > 4000) return;
    if (Array.isArray(value)) return value.forEach(collect);
    for (const [name, part] of Object.entries<any>(value)) if (/Renderer$/.test(name) && part && typeof part === 'object') {
      parts.add(part);
      collect(part.contents);
      collect(part.items);
    }
  };
  collect(list.contents);
  return shown.every(node => parts.has(dataOf(node)));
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
    const id = soleVideo(url.searchParams);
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
let batchChips = '';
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
    if (soleVideo(query) !== id) continue;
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

// The show of an episode, where a shelf mixes the episodes of several shows.
function showOf(item: Element, own: any): Credit[] | undefined {
  const title = wordsOf(own?.secondTitle).slice(0, 64);
  if (!title || location.pathname === '/playlist') return;
  const links = Array.from(item.querySelectorAll<HTMLAnchorElement>('a[href]')).filter(link => clean(link) === wordsOf(own.secondTitle).slice(0, 150));
  const paths = new Set(links.map(localPath));
  return [{title, path: paths.size === 1 ? [...paths][0] ?? '' : ''}];
}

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
  const episodeId = /^\/podcast\/([A-Za-z0-9_-]{11})$/.exec(url.pathname)?.[1];
  const own = episodeId ? dataOf(item) : undefined;
  const duration = clean(item.querySelector('.duration, .fixed-column')) ||
    wordsOf(own?.playbackProgress?.musicPlaybackProgressRenderer?.durationText).replace(/^[\s·•]+/, '');
  const explicit = item.querySelector('ytmusic-inline-badge-renderer[aria-label="Explicit"]');
  const episode = episodeId ? readEpisode(item, episodeId, byline) : undefined;
  const progress = episode?.progress;
  const subtitle = [byline, duration && !byline.includes(duration) ? duration : '',
    progress && !byline.includes(progress) ? progress : '',
    explicit?.getClientRects().length ? 'Explicit' : ''].filter(Boolean).join(' · ');
  const image = item.querySelector('img')?.src ?? '';
  const credits = path.startsWith('/watch?') ? creditsFor(item, path) : showOf(item, own);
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

// The place the site gives a song in a chart. It stands in the line's own data, apart from its name.
const rankOf = (item: Element) => wordsOf(dataOf(item)?.customIndexColumn?.musicCustomIndexColumnRenderer?.text);

function shelfPath(controls: Element | null) {
  const links = Array.from(controls?.querySelectorAll<HTMLAnchorElement>('a[href]') ?? []);
  return localPath(links.find(link => /^(?:more|see all|show all)$/i.test(clean(link))) ??
    links.find(link => link.closest('h2, .title')));
}

/** Why a loaded page gives no rows: the site says so itself, or it shows music links this reader cannot read. */
const regional = /\bnot available in your (?:area|country|region|location)\b/i;
const noSongs = /^No songs(?:$| (?:saved )?yet[.!]?$| (?:in|added to) your library[.!]?$)/i;

// A notice keeps its title apart from the sentence below it. Read together they match nothing.
const wordsOf = (part: any): string => (part?.simpleText ??
  (Array.isArray(part?.runs) ? part.runs.map((run: any) => run?.text ?? '').join('') : '')).replace(/\s+/g, ' ').trim().slice(0, 300);
function noticeOf(node: Element | undefined) {
  const data = node && dataOf(node);
  return {title: wordsOf(data?.text ?? data?.title), detail: wordsOf(data?.subtext?.messageSubtextRenderer?.text ?? data?.subtext)};
}

// [after] is how long it has to stay that way first, because rows can follow their links or their page by a moment.
type Doubt = { kind: 'region' | 'changed' | 'notice' | 'quiet' | 'album'; after: number; text?: string };
function unreadable(doc: Document, album: boolean): Doubt | undefined {
  const shown = (node: Element) => node.getClientRects().length > 0 && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]');
  const messages = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer')).filter(shown);
  if (messages.some(node => regional.test(clean(node)))) return { kind: 'region', after: 0 };
  if (doc.readyState !== 'complete') return;
  // The site keeps no title of its own for this notice. What it shows is still its answer.
  const text = messages.map(clean).find(Boolean);
  if (text) return { kind: 'notice', after: 1500, text };
  if (album) return { kind: 'album', after: 8000 };
  const links = Array.from(doc.querySelectorAll('ytmusic-browse-response a[href*="watch?"], ytmusic-browse-response a[href*="playlist?"], ytmusic-search-page a[href*="watch?"]'));
  if (links.filter(node => shown(node) && clean(node)).length > 2) return { kind: 'changed', after: 8000 };
  const busy = Array.from(doc.querySelectorAll('tp-yt-paper-spinner, tp-yt-paper-spinner-lite, yt-spinner, ytmusic-continuation-item-renderer')).some(shown);
  return busy ? undefined : { kind: 'quiet', after: 5000 };
}

function catalog(doc: Document) {
  const rows: Row[] = [];
  const shown: Element[] = [];
  const pathname = location.pathname;
  const route = pathname + location.search;
  const album = albumOf(doc);
  const numbered = pathname === '/charts' || pathname === '/explore' || pathname.startsWith('/browse/') || pathname === '/playlist';
  const scope = principal() + ':' + route;
  if (scope !== batchScope) {
    entriesByRow = new WeakMap();
    batchScope = scope;
    batch = 0;
    batchChips = '';
    listBefore = undefined;
  }
  // Another filter makes another list at the same address, so its later rows never follow the earlier ones of the list before. Only the
  // marks tell the lists apart. A strip that is drawn again with the same marks, or is out of sight for a moment, changes nothing.
  const chips = pathname === '/' || pathname === '/search' ? homeFilters(doc) : [];
  const marks = JSON.stringify(chips.filter(chip => chip.selected || !chip.known).map(chip => [chip.title, chip.known]));
  if (chips.length && marks !== batchChips) {
    if (batchChips) batch = 0;
    batchChips = marks;
  }
  const seen = new Map<string, number>();
  const before = batch * batchSize;
  // The rows before this part, by name and in order. The app compares them with the ones it has, so that nothing goes missing in between.
  const skipped: string[] = [];
  const header = pageHeader(doc);
  const heading = clean(header?.querySelector('h1, .title'));
  if (!batch && header && heading && ['/playlist', '/browse/', '/channel/', '/podcast/', '/@'].some(prefix => location.pathname.startsWith(prefix))) {
    const subtitle = ['.subtitle-wrapper, .subtitle', '.second-subtitle-container, .subscriber-count'].map(selector => clean(header.querySelector(selector)))
      .filter(Boolean).join(' · ');
    const image = header.querySelector('img')?.src ?? '';
    const description = header.querySelector<HTMLElement>('.description, #description, ytmusic-description-shelf-renderer');
    rows.push({key: 'detail', value: {title: heading, subtitle, path: route, route, section: '', documentKey,
      menu: playlistMenu(doc)?.token, opens: proven(playlistMenu(doc)),
      description: description && visibleControl(description) ? description.innerText.trim().slice(0, 1600) : '',
      kind: headerKind(header), credits: headerCredits(header), buttons: headerSwitches(header),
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
      const token = moodButtons.get(button) ?? crypto.randomUUID();
      moodButtons.set(button, token);
      if (skipped.length < before) { skipped.push(token); continue; }
      const grid = item.closest('ytmusic-grid-renderer');
      const section = clean(grid?.querySelector('ytmusic-grid-header-renderer, #header .title, h2'));
      rows.push({key: token, value: { title, subtitle: '', path: 'mood:' + token, route, section, documentKey, image: '' }});
      continue;
    }
    const entry = readEntry(item, title, link, skipped.length < before);
    if (!entry) continue;
    const covers = item.closest('ytmusic-carousel-shelf-renderer,ytmusic-grid-renderer');
    const track = !!album && albumTrack(item, entry.path, album);
    // Beside its own songs an album page keeps only the ways to other pages, such as other releases, under a heading that says
    // so. A song that doesn't name the album is not shown at all, because nothing would tell it apart from the album's own.
    if (album && !track && (!covers || entry.path.startsWith('/watch') || !headingOf(covers))) continue;
    const occurrence = seen.get(entry.key) ?? 0;
    seen.set(entry.key, occurrence + 1);
    if (skipped.length < before) { skipped.push(`${entry.key}-${occurrence}`); continue; }
    const {path, key, subtitle, image, credits} = entry;
    const shelf = item.closest('ytmusic-carousel-shelf-renderer,ytmusic-shelf-renderer,ytmusic-grid-renderer');
    // An album keeps its songs in an ordinary shelf. It has no suggestions below them, as a playlist does.
    const section = track ? '' : album ? headingOf(shelf)
      : pathname === '/playlist'
      ? item.closest('ytmusic-playlist-shelf-renderer') ? 'In this playlist' : 'More from YouTube Music'
      : headingOf(shelf);
    let actions: Credit[] | undefined;
    let sectionPath: string | undefined;
    if (shelf && !offered.has(shelf)) {
      offered.add(shelf);
      const controls = shelf.querySelector('ytmusic-carousel-shelf-basic-header-renderer, #header, .header');
      if (controls) { actions = album ? undefined : playbackLinks(controls); sectionPath = shelfPath(controls); }
    }
    const number = numbered
      ? clean(item.querySelector('.index, .rank, .track-number')) || rankOf(item) : '';
    rows.push({ key: `${key}-${occurrence}`, value: { title, subtitle, section, path, route, documentKey, credits, episode: entry.episode, actions, sectionPath, track: track || undefined,
      wide: /16_9$/.test(item.getAttribute?.('aspect-ratio') ?? '') || undefined, number: /^\d{1,4}$/.test(number) ? number : undefined, menu: menuFor(item), opens: provenMenu(item), image } });
    shown.push(item);
  }
  // The row past the batch only tells that there are more. Nothing else follows from it, because it isn't shown.
  const full = rows.length > batchSize + fixed;
  if (full) {
    rows.pop();
    shown.pop();
  }
  // The songs of the album among the rows that are shown.
  const songs = new Set(rows.filter(row => row.value.track).map(row => soleVideo(new URL(row.value.path, origin).searchParams)));
  // Play of the album's own page counts when it starts one of the songs found below it, and a mix when it says that it is one.
  if (album && rows[0]?.key === 'detail') rows[0].value.actions = rows[0].value.actions?.filter(link =>
    albumAction(link, album) && (isMix(link.path) || songs.has(soleVideo(new URL(link.path, origin).searchParams) ?? '')));
  if (!rows.length && !batch) {
    const marker = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer'))
      .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]'));
    const {title: said, detail} = noticeOf(marker);
    if (marker) shown.push(marker);
    const text = said || clean(marker);
    const empty = location.pathname === '/search' && /^No results\b/i.test(text) ? 'No results for this search'
      : location.pathname === '/history' && /^(?:No (?:watch |listening )?history|Your history is empty)\b/i.test(text)
        ? 'Nothing in your listening history yet' : '';
    const collections = /^(?:\/library(?:\/(playlists|albums|artists|profiles|subscriptions|podcasts|podcast_channels))?)$/.exec(location.pathname);
    const label = collections?.[1]?.replace('_', ' ');
    // The site calls the people a listener follows by either name.
    const names = label === 'profiles' || label === 'subscriptions' ? '(?:profiles|subscriptions)' : label;
    const libraryEmpty = names ? new RegExp('^No ' + names + '(?:$| yet[.!]?$| (?:in|added to) your library[.!]?$)', 'i').test(text)
      : location.pathname === '/library' && /^(?:Your library is empty|No content yet)[.!]?$/i.test(text);
    const title = empty || (libraryEmpty ? text : '');
    if (title) rows.push({key:'empty', value: {title, subtitle:'', path:'', image:'', section:'', route, documentKey}});
    // Any other notice is an answer too. The listener reads it in the site's own words.
    else if (said && !regional.test(clean(marker)) && !(location.pathname === '/library/songs' && noSongs.test(said)))
      rows.push({key:'notice', value: {title: said, subtitle: detail, path:'', image:'', section:'', route, documentKey}});
  }
  if (!rows.length && !batch && location.pathname === '/library/songs') {
    const notice = Array.from(doc.querySelectorAll('ytmusic-message-renderer, ytmusic-background-promo-renderer, h2, h3'))
      .find(node => node.getClientRects().length && !node.closest('[hidden],ytmusic-player-page,[aria-hidden=true]') &&
        noSongs.test(noticeOf(node).title || clean(node)));
    if (notice) rows.push({ key: 'empty-songs', value: { title: 'No songs saved yet', subtitle: '', path: '',
      image: '', section: '', route, documentKey } });
  }
  if (!rows.length && batch) {
    batch = 0;
    return catalog(doc);
  }
  if (rows.length) {
    // Every part of the list says under which filter it stands.
    if (pathname === '/' || pathname === '/search') rows[0].value.filters = chips;
    if (chips.length) {
      const tied = rows[0].value.tied = tiedToFilters(doc, chips, shown);
      // The answer to a press is another list than the one that was there when it was pressed.
      if (!batch) rows[0].value.answers = tied && (!listBefore || !!listBefore.list && listBefore.list !== filterList(doc));
    }
    if (location.pathname === '/search') rows[0].value.scopes = searchScopes(doc);
    const choosers = batch ? [] : pageChoosers(doc);
    if (choosers.length) rows[0].value.choosers = choosers.map(({title, token, opens}) => ({title, token, opens}));
    const dialog = !batch && playlistDialog(doc);
    if (dialog) rows[0].value.playlistDialog = {label: dialog.label, token: dialog.token};
    // An album without a song so far has no next rows to ask for. It is still arriving, or it isn't the album.
    const going = !album || !!batch || songs.size > 0;
    const more = full && going;
    Object.assign(rows[0].value, {batch, skipped: batch ? skipped : undefined, more, continuation: !full && going && !!continuation(doc), asked: asked(), album, mood: mood && pathname.startsWith('/moods_and_genres') ? mood : undefined});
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
  const song = (address?: string) => {
    if (!address) return null;
    const url = new URL(address);
    const id = soleVideo(url.searchParams);
    return url.origin === origin && url.pathname === '/watch' && id && videoId.test(id) ? id : null;
  };
  const named = song(link?.href);
  const open = song(location.href);
  // While an ad covers the player its title can be the ad's own, and the address keeps the song.
  if (inAd(doc)) return open ?? named;
  // Two names mean that the site is between two songs. Until they agree it plays neither for certain.
  return named && open && named !== open ? null : named ?? open;
}

// At phone width the open player shows its own set of buttons, and those of the bar are hidden or have no size.
// Which set counts is decided by what is visible, never by where it stands.
const inPlayer = (...parts: string[]) =>
  parts.flatMap(part => ['ytmusic-player-bar ' + part, 'ytmusic-player-controls ' + part]).join(', ');
const selectors = {
  shuffle: inPlayer('.shuffle button', '.expand-shuffle button'),
  repeat: inPlayer('.repeat button'),
  next: inPlayer('.next-button button'),
  previous: inPlayer('.previous-button button'),
  rewind: inPlayer('.rewind-button button'),
  forward: inPlayer('.fast-forward-button button'),
  audio: 'ytmusic-av-toggle button.song-button',
  video: 'ytmusic-av-toggle button.video-button',
};

// After some quiet hours the site pauses and asks before it goes on.
const stillThere = (doc: Document) => {
  const asked = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-you-there-renderer button')).filter(exposed);
  // Its answer has to say that the listener is there. Any other button is left to the person, on the site.
  return asked.length === 1 && /^(?:yes|continue watching|continue listening|keep (?:watching|listening|playing))$/i.test(clean(asked[0]) || (asked[0].getAttribute('aria-label') ?? '').trim())
    ? asked[0] : undefined;
};

// Whether this player rests right now. Only then does its own button, a tap on the video or a media key mean Play.
function resting(doc: Document) {
  const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
  return media.length > 0 && media.every(item => item.paused);
}
// A press with another key or button held can open a tab or do something else.
const plainPress = (e: Event) => {
  const {ctrlKey, metaKey, shiftKey, altKey, button} = e as MouseEvent;
  return !ctrlKey && !metaKey && !shiftKey && !altKey && !button && !e.defaultPrevented;
};

// Whether a press asks this player to play: a control that means Play at this moment, or a line that carries a song to play.
// Everything else on the page is only a touch.
function asksToPlay(target: EventTarget | null) {
  if (!(target instanceof Element) || target.closest('[disabled],[aria-disabled=true],[inert]')) return false;
  // The browser follows the link around a control, whatever the control means. One that leaves this page plays nothing here.
  const link = target.closest<HTMLAnchorElement>('a[href]');
  if (link && (!['', '_self'].includes(link.target ?? '') || link.hasAttribute('download') || link.origin !== origin)) return false;
  const watch = link?.pathname === '/watch';
  const query = new URLSearchParams(link?.search ?? '');
  if (unclear(query)) return false;
  const linked = watch ? soleVideo(query) : null;
  // Without a song in its address nothing says what it would play.
  if (watch && !videoId.test(linked ?? '')) return false;
  // A control inside a link plays the song of that link or nothing.
  const playable = (aim: any) => !!(aim?.watchEndpoint || aim?.watchPlaylistEndpoint) &&
    (!linked || (aim.watchEndpoint?.videoId ?? linked) === linked);
  if (target.closest('ytmusic-you-there-renderer button')) return target.closest('button') === stillThere(target.ownerDocument);
  if (target.closest(inPlayer('#play-pause-button', '.play-pause-button', '.next-button', '.previous-button') +
      ', ytmusic-player .ytp-play-button, ytmusic-player .ytp-large-play-button')) return resting(target.ownerDocument);
  const round = target.closest<HTMLElement>('ytmusic-play-button-renderer');
  if (round) {
    // The same button pauses what already plays. It means Play only while it shows the name the site gives it for that.
    const data = dataOf(round);
    const name = data?.accessibilityPlayData?.accessibilityData?.label;
    const shown = round.getAttribute('aria-label') ?? round.querySelector('[aria-label]')?.getAttribute('aria-label');
    return playable(data?.playNavigationEndpoint) && !!name && shown === name;
  }
  const control = target.closest<HTMLElement>('a[href], button, [role=button], [role=menuitem], ytmusic-menu-navigation-item-renderer');
  if (!control) return !!target.closest('ytmusic-player .html5-video-container, ytmusic-player video') && resting(target.ownerDocument);
  if (watch && control === link) return true;
  // The control, or the line it belongs to, names the song or the list to play.
  const owner = control.closest<HTMLElement>('ytmusic-menu-navigation-item-renderer, ytmusic-button-renderer, yt-button-renderer') ?? control;
  return playable(dataOf(owner)?.navigationEndpoint);
}

const hostOf = (node: Element) => node.closest('ytmusic-player-bar') ?? node.closest('ytmusic-player-controls');
/** Whether a finger could press [button] where it stands: it has a size, can be seen, is on the screen and has nothing over it. */
function reachable(doc: Document, button: HTMLElement) {
  const box = Array.from(button.getClientRects()).find(box => box.width !== 0 && box.height !== 0);
  if (!box || button.closest('[hidden],[aria-hidden=true],[inert]') || getComputedStyle(button).visibility !== 'visible' ||
      button.checkVisibility?.({checkOpacity: true, checkVisibilityCSS: true}) === false) return false;
  // The applet itself lays the video over everything for the small picture.
  if (staged.size || !doc.elementFromPoint) return true;
  const hit = doc.elementFromPoint(box.left + box.width / 2, box.top + box.height / 2);
  if (!hit) return false;
  // The icon in the button can take the touch, and so can the space around it. Another button there is not this one.
  const taken = hit.closest('button');
  return taken ? taken === button : !!hostOf(button)?.contains(hit) || button.contains(hit);
}

/**
 * The buttons of the one set that is really there for the song [id]. While two sets can be pressed at once, or the set names another
 * song, there are none: a press could land in the player from before.
 */
function available(doc: Document, id = activeItem(doc)) {
  const found: [string, HTMLButtonElement][] = [];
  for (const [name, selector] of Object.entries(selectors))
    for (const button of doc.querySelectorAll<HTMLButtonElement>(selector)) if (reachable(doc, button)) found.push([name, button]);
  const buttons = new Map<string, HTMLButtonElement>();
  // A disabled button counts here as well, because it shows that its set is on the screen.
  const sets = new Set(found.filter(([name]) => name !== 'audio' && name !== 'video').map(([, button]) => hostOf(button)));
  const host = sets.size === 1 ? [...sets][0] : null;
  const named = Array.from(host?.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]') ?? []).filter(exposed);
  const clear = sets.size < 2 && (!id || named.every(link => matchesWatch(link.href, id)));
  for (const name of Object.keys(selectors)) {
    if (!clear && name !== 'audio' && name !== 'video') continue;
    const same = found.filter(([other]) => other === name);
    if (same.length === 1 && !same[0][1].disabled && exposed(same[0][1])) buttons.set(name, same[0][1]);
  }
  // The buttons to jump belong to an episode. Beside those of a song only a link to a podcast proves one.
  if ((buttons.has('rewind') || buttons.has('forward')) && found.some(([name]) => name === 'shuffle' || name === 'repeat') &&
      !headerLinks(host ?? doc.body)?.some(link => /^\/podcast\/|[?&]list=MPSP/.test(link.path))) {
    buttons.delete('rewind');
    buttons.delete('forward');
  }
  return buttons;
}

/** What Shuffle or Repeat is set to, in the site's own words. Empty while it does not say, or says two things. */
function modeOf(name: string, button?: HTMLElement) {
  if (!button) return '';
  const label = (button.getAttribute('aria-label') ?? '').trim();
  const pressed = button.getAttribute('aria-pressed');
  const said = /^(shuffle|repeat)\s*:?\s+(on|off|all|one)$/i.exec(label);
  if (said) return said[1].toLowerCase() !== name || pressed === 'true' && /off/i.test(said[2]) || pressed === 'false' && !/off/i.test(said[2]) ? '' : label;
  return label.toLowerCase() === name && (pressed === 'true' || pressed === 'false') ? `${name} ${pressed === 'true' ? 'on' : 'off'}` : '';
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

// The site keeps the Lyrics tab in its place for a song without lyrics, but it can't be pressed there.
function dimTabs(doc: Document) {
  const found = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-player-page [role="tab"]')).filter(node => clean(node) === 'Lyrics');
  return found.length === 1 && found[0].getClientRects().length && !found[0].closest('[hidden]') && found[0].closest('[disabled],[aria-disabled=true]') ? ['Lyrics'] : undefined;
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
    if (soleVideo(query) !== id || query.getAll('t').length !== 1) continue;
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
      const id = soleVideo(new URLSearchParams(link.search));
      if (!id || !videoId.test(id) || (ownVideo(item) ?? id) !== id) continue;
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
function menuLauncher(root: ParentNode, selector: string, label: RegExp, popups = ['', 'menu', 'true']): Launcher | undefined {
  const matches = Array.from(root.querySelectorAll<HTMLButtonElement>(selector)).filter(button =>
    !button.form && !button.disabled && button.getAttribute('type') !== 'submit' &&
    !button.closest('form,[aria-hidden=true],[inert],a[href],ytmusic-player-queue-item') &&
    popups.includes((button.getAttribute('aria-haspopup') ?? '').trim().toLowerCase()) &&
    visibleControl(button) && label.test((button.getAttribute('aria-label') || clean(button)).trim()));
  if (matches.length !== 1) return;
  const button = matches[0];
  const token = dialogLaunchers.get(button) ?? crypto.randomUUID();
  dialogLaunchers.set(button, token);
  return {button, token};
}

const proven = (launcher?: Launcher) => launcher && opensMenu(launcher.button) || undefined;

function openMenu(launcher: Launcher | undefined, token: unknown, args: Record<string, any> = {}) {
  if (!launcher || launcher.token !== token || !mayOpen(launcher.button, args)) return false;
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

function playerRating(doc: Document, id: string) {
  const visible = (node: HTMLElement) => visibleControl(node) && !node.closest('[aria-hidden=true],[inert]');
  const groups = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-player-bar ytmusic-like-button-renderer, ytmusic-player-page ytmusic-like-button-renderer'))
    .filter(group => visible(group) && !group.closest('ytmusic-player-queue-item'));
  if (groups.length !== 1) return;
  const group = groups[0];
  // The thumbs name their song themselves. Without that, the links beside them have to.
  const named = dataOf(group)?.target?.videoId;
  if (named !== undefined ? named !== id : !nearby(group)) return;
  function nearby(group: Element) {
    const bar = group.closest('ytmusic-player-bar');
    const links = Array.from(bar?.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]') ?? []).filter(visible);
    return links.length > 0 && links.every(link => matchesWatch(link.href, id));
  }
  const buttons = Array.from(group.querySelectorAll<HTMLButtonElement>('button[aria-pressed]')).filter(visible);
  function pressed(label: RegExp) {
    const matches = buttons.filter(button => label.test((button.getAttribute('aria-label') || '').trim()));
    if (matches.length !== 1) return;
    const value = matches[0].getAttribute('aria-pressed');
    if (value === 'true' || value === 'false') return value === 'true';
  }
  const liked = pressed(/^(?:remove )?like(?: this (?:song|video|episode))?$/i);
  const disliked = pressed(/^(?:remove )?dislike(?: this (?:song|video|episode))?$/i);
  if (liked === undefined || disliked === undefined || liked && disliked) return;
  return liked ? 'liked' : disliked ? 'disliked' : 'none';
}

function songMenu(doc: Document) {
  return menuLauncher(doc, inPlayer('ytmusic-menu-renderer button'),
    /^(?:action menu|more actions|more options)$/i);
}

function saveQueueMenu(panel: Element) {
  return menuLauncher(panel,
    'ytmusic-queue-header-renderer button[aria-haspopup="dialog"], ytmusic-queue-header-renderer button[aria-haspopup="menu"]',
    /^save(?: queue)? (?:as|to) (?:a )?playlist$/i, ['menu', 'dialog', '']);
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
  const video = queueVideo(item);
  return {title, artist, duration, target, video: video ?? '', clash: video === null};
}

// The song this row stands for. Empty means that the site does not say, and null that it contradicts itself:
// an address with two songs or two lists, or two places in the row that name different songs.
function queueVideo(item: Element) {
  const named = new Set<unknown>();
  for (const link of item.querySelectorAll<HTMLAnchorElement>('a[href*="watch"]')) {
    const query = new URL(link.href, origin).searchParams;
    if (unclear(query)) return null;
    if (query.has('v')) named.add(query.get('v'));
  }
  const own = (dataOf(item) as any)?.videoId;
  if (own != null) named.add(own);
  if (named.size > 1) return null;
  const [id] = named;
  return typeof id === 'string' && videoId.test(id) ? id : '';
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
  const {title, artist, duration, target, video, clash} = details;
  const selected = item.hasAttribute('selected');
  const play = queueControl(item, 'ytmusic-play-button-renderer[role=button]');
  const menu = queueControl(item, 'ytmusic-menu-renderer button');
  const signature = JSON.stringify([index, title, artist, duration, selected, target, video, clash]);
  const prior = entries.get(item);
  const token = prior?.signature === signature && prior.play === play && prior.menu === menu
    ? prior.token : crypto.randomUUID();
  entries.set(item, {signature, token, play, menu});
  // A row that contradicts itself is shown and does nothing. One that only lacks a name still answers.
  const playable = !!title && !selected && !!play && !clash;
  const options = !!title && !!menu && !clash;
  const opens = options && opensMenu(menu!);
  const cover = item.querySelector<HTMLImageElement>('yt-img-shadow img,img.image');
  const src = cover?.currentSrc || cover?.src || '';
  const image = src.startsWith('https://') && src.length <= 1024 ? src : '';
  return { index, title, artist, duration, selected, token, playable, options, opens, image, video };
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
    // Whether this document shows the page that was asked for, before it is put in front of anybody.
    stands: (args, doc) => args.document === documentKey && doc.readyState !== 'loading' && standsAt(doc, args.path),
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
          ['', 'menu', 'true'].includes((button.getAttribute('aria-haspopup') ?? '').trim().toLowerCase()) &&
          (button.id === 'avatar-btn' || /^(?:account|account menu|profile|profile menu)$/i.test(button.getAttribute('aria-label') || clean(button))));
        if (avatars.length !== 1) return false;
        avatars[0].click();
        return true;
      }
      if (menus.length !== 1) return false;
      const choices = Array.from(menus[0].querySelectorAll<HTMLElement>(
        '[role="menuitem"], ytmusic-compact-link-renderer, ytd-compact-link-renderer'
      )).filter(item => shown(item) && clean(item).toLowerCase() === 'settings' &&
        !item.closest('a[href], [role="switch"]') && !item.querySelector('a[href], [role="switch"]') &&
        // The app asks with "opens" set. Then the name is not enough, and the line itself has to lead to the settings.
        (args.opens !== true || leadsToSettings(item)));
      if (choices.length !== 1) return false;
      if (operation && !operation.closed && operation.owner === principal()) operation.settings = true;
      choices[0].click();
      return true;
    },
    popup: (args, doc) => pressPopup(args, doc),
    playerPopup: (args, doc) => !doc.hidden && pressPopup(args, doc, true),
    // Opens one of the page's drop-downs.
    pagePress: (args, doc) => {
      const route = location.pathname + location.search;
      const owner = principal();
      if (!owner || args.document !== documentKey || args.route !== route || batchScope !== owner + ':' + route || !args.token) return false;
      const chooser = pageChoosers(doc).find(item => item.token === args.token && item.title === args.title);
      if (!chooser?.opens) return false;
      if (operation && !operation.closed && operation.owner === owner) operation.choices = chooser.choices;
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
        const opened = openMenu(launcher, args.token, args);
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
        if (menuFor(item) !== args.token || !mayOpen(button, args)) return false;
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
          batchScope !== owner + ':' + route) return false;
      // The app passed over the part that is here now. It is read once more, and the count stays.
      if (args.direction === 'again' && (args.batch === batch - 1 || args.batch === batch)) {
        entriesByRow = new WeakMap();
        scheduleCatalog();
        return true;
      }
      if (args.batch !== batch) return false;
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
          // The press is a toggle, so it counts only when it leads to what was asked for.
          if (typeof args.on === 'boolean' && chipState(chip, button) !== !args.on) return false;
          // The next list starts at its first row, also when its rows come before the mark.
          batch = 0;
          pressed = true;
          listBefore = {list: filterList(doc)};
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
        pressed = true;
        mood = clean(button);
        button.click();
        return true;
      }
      return false;
    },
    pause: (_, doc) => { hold(); return pause(doc); },
    startItem: async (args, doc) => {
      const off = !sameProof(args) ? 'account' : args.document !== documentKey ? 'page' : !args.id || args.id !== activeItem(doc) ? 'other song' :
        doc.hidden ? 'hidden' : inAd(doc) ? 'ad' : '';
      if (off) return refuse('startItem', off);
      const item = doc.querySelector<HTMLMediaElement>('video,audio');
      if (!item || item.error || !begin(doc, item, args, false)) return refuse('startItem', item ? 'player' : 'no player');
      // Where the listener was. Before the first sound, so that nothing is heard from another place.
      if (args.seconds > 0 && Number.isFinite(item.duration) && args.seconds < item.duration) item.currentTime = args.seconds;
      return playMedia(doc, item, args.id);
    },
    transport: async (args, doc) => {
      if (args.action === 'pause') { hold(); return pause(doc); }
      const media = doc.querySelector<HTMLMediaElement>('video,audio');
      const id = activeItem(doc);
      if (!id || !media || media.error || !sameProof(args) || id !== args.id) return false;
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
        case 'restAt': {
          if (args.menu !== 'on') { restAfter(''); return true; }
          // Too close to its end nothing here can promise to stop it.
          if (!Number.isFinite(media.duration) || realLeft(media) < 2) return false;
          restAfter(id);
          watchRest(doc);
          return true;
        }
        case 'play': {
          if (restAt !== id) restAfter('');
          if (!begin(doc, media, args, false)) return false;
          if (!media.paused) { blocked = false; return true; }
          return playMedia(doc, media, id);
        }
        // The last look before the sound comes on. After it the request is over, and the song simply plays. With a time that is [left],
        // the page ends the song itself when that has passed, whatever becomes of the app.
        case 'confirm': {
          measure(doc, media);
          const off = !press || !args.press || press.token !== args.press ? 'press' : press.heard !== id ? 'not heard' : blocked || media.paused ? 'paused' :
            doc.hidden ? 'hidden' : args.document !== undefined && args.document !== documentKey ? 'page' :
            args.piece !== undefined && args.piece !== pieceNow(media) ? 'other piece' : stillThere(doc) ? 'site asks' : '';
          if (off) return refuse('confirm', off);
          if (args.left === undefined) { press = undefined; return true; }
          const mine = press!;
          if (mine.open || !(args.left > 0)) return refuse('confirm', 'time');
          mine.open = true;
          mine.until = Math.min(mine.until, clock() + args.left);
          window.setTimeout(() => {
            if (press !== mine) return;
            refused = 'run: time';
            hold();
            pause(doc);
            tell();
          }, mine.until - clock());
          return true;
        }
        case 'checkItem': {
          const links = doc.querySelectorAll<HTMLAnchorElement>('ytmusic-player a.ytp-title-link[href]');
          return !doc.hidden && (links.length === 0 ? matchesWatch(location.href, id) :
            links.length === 1 && matchesWatch(links[0].href, id));
        }
        case 'stage':
          return media instanceof HTMLVideoElement && stage(media, args.menu === 'on');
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
          if (!button || doc.hidden || !args.token || tokenFor(button) !== args.token || !begin(doc, media, args, false)) return false;
          switches.delete(button);
          blocked = false;
          button.click();
          break;
        }
        case 'videoMenu':
          return !doc.hidden && openMenu(videoMenu(doc, media), args.menu, args);
        case 'songMenu':
          return !doc.hidden && openMenu(songMenu(doc), args.menu, args);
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
          if (!button || doc.hidden || !play && !mayOpen(button, args)) return false;
          if (play && !begin(doc, media, args, true)) return false;
          entries.delete(item);
          if (play) { blocked = false; restAfter(''); }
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
          // A step back from the end is no new song.
          closing = false;
          watchRest(doc);
          break;
        default: {
          const button = available(doc).get(args.action);
          if (!button) return false;
          if (args.action === 'shuffle' || args.action === 'repeat') {
            if (!args.label || modeOf(args.action, button) !== args.label) return false;
          } else if (button.getAttribute('aria-pressed') === 'true') return false;
          if (args.action === 'next' || args.action === 'previous') {
            if (doc.hidden || !begin(doc, media, args, true)) return false;
            blocked = false;
            restAfter('');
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
      if (media) measure(doc, media);
      if (lapsed) {
        lapsed = false;
        // A person who pressed Play on the visible site since then, with the account proven again, keeps their choice.
        if (blocked) pause(doc);
      }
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
          page.feed('playback').publish([{key:'current', value:{id:'', playing:!media.paused, refused: doc.querySelector('ytmusic-player a.ytp-title-link[href]') ? 'item: names differ' : 'item: no name'}}], {complete:true});
          page.feed('queue').publish([], {complete:true});
        }
        return;
      }
      if (media.error) {
        hold();
        skipTarget = undefined;
        const failure = {id, playing: false, failed: true, proof};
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
        const info = {id, ad: true, playing: !media.paused && !media.ended, promo, proof, ...(lost && {lost}), ...(refused && {refused})};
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
      const buttons = available(doc, id);
      const bars = Array.from(doc.querySelectorAll<HTMLElement>('ytmusic-player-bar'));
      const host = Array.from(buttons.values(), hostOf).find(set => set);
      // The words belong to the same set as the buttons. Of several bars only the one on the screen can speak for this song.
      const seen = bars.filter(exposed);
      const bar = bars.length < 2 ? doc.querySelector('ytmusic-player-bar') : bars.find(one => one === host) ?? (seen.length === 1 ? seen[0] : null);
      const modes = {shuffle: modeOf('shuffle', buttons.get('shuffle')), repeat: modeOf('repeat', buttons.get('repeat'))};
      // Without a state nobody can tell what a press would do, so the app shows the button as unknown.
      const controls = Array.from(buttons.keys()).filter(name => name !== 'shuffle' && name !== 'repeat' || modes[name]);
      const mode = ['audio', 'video'].find(name => buttons.get(name)?.getAttribute('aria-pressed') === 'true') ?? '';
      const cover = bar?.querySelector<HTMLImageElement>('img.image, .image img, yt-img-shadow img');
      const image = cover?.currentSrc || cover?.src || '';
      if (coverId !== id) {
        oldCover = lastCover;
        coverId = id;
      }
      lastCover = image;
      const asked = stillThere(doc);
      const info = { proof, ...(restAt === id && {rests: true}), ...(press?.heard === id && press.piece === pieceNow(media) && {heard: press.token, piece: press.piece}), ...(refused && {refused}), ...(lost && {lost}), controls, mode, ...(asked && {still: tokenFor(asked)}),
        videoMenu: videoMenu(doc, media)?.token, songMenu: songMenu(doc)?.token,
        rating: playerRating(doc, id),
        image: image !== oldCover && image.length <= 2048 && image.startsWith('https://') ? image : '',
        ...modes,
        tabs: Array.from(playerTabs(doc).keys()), dim: dimTabs(doc), volume: Math.round(media.volume * 100), muted: media.muted,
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
    tell = state;
    let lastTick = -1;
    doc.addEventListener('timeupdate', event => {
      if (restAt) watchRest(doc);
      if (press && event.target === doc.querySelector('video,audio')) {
        const heard = press.heard;
        measure(doc, event.target as HTMLMediaElement);
        // The account can turn out to be another one just now, and that ends the request.
        if (press?.heard !== heard) state();
      }
      const second = Math.floor((event.target as HTMLMediaElement).currentTime);
      if (lastTick !== second) { lastTick = second; state(); }
    }, true);
    // The player lets go of the song from before. Previous can also send that song back to its start.
    for (const event of ['emptied','loadedmetadata','seeked']) doc.addEventListener(event, e => {
      const media = e?.target as HTMLMediaElement | undefined;
      if (event === 'emptied') piece++;
      if (press && media && media === doc.querySelector('video,audio') && (event !== 'seeked' || press.back && media.currentTime < 1)) press.turned = true;
      // What was measured, or is out, belonged to the sound that was just let go.
      const current = event === 'emptied' && doc.querySelector<HTMLMediaElement>('video,audio');
      if (current) measure(doc, current);
      // The player has let go of the song to stop after, so whatever loads now comes after it.
      if (restAt && event === 'emptied' && closing && !blocked && !inAd(doc)) restNow(doc);
      else if (restAt) watchRest(doc);
      state();
    }, true);
    for (const event of ['ratechange','durationchange']) doc.addEventListener(event, () => { if (restAt) watchRest(doc); state(); }, true);
    for (const event of ['volumechange','waiting','stalled','canplay','playing','ended']) doc.addEventListener(event, state, true);
    // The site can ask if anyone is still listening just after the music stops.
    doc.addEventListener('pause', () => {
      // The song had begun, and nothing here paused it. What starts it again is a new choice.
      if (press?.id) hold();
      state();
      schedule();
    }, true);
    // The player opens, closes and turns with styles alone, and then another set of buttons is the one on the screen.
    window.addEventListener?.('resize', () => schedule());
    for (const event of ['transitionend','animationend']) doc.addEventListener(event, e => {
      if ((e.target as Element | null)?.closest?.('ytmusic-player-bar,ytmusic-player-page,ytmusic-player-controls')) schedule();
    }, true);
    let timer = 0;
    let last = '';
    let lastGuest = '';
    let doubt = { about: '', since: 0 };
    // Where the rows that the app has now were read, and whose album they are.
    let shown = { path: '', address: '', album: '' };
    const note = (rows: { value: { album?: unknown } }[]) => {
      shown = { path: location.pathname, address: location.pathname + location.search, album: String(rows[0]?.value.album || '') };
    };
    // The next page can need seconds until it is readable. The rows of the one before go as soon as the site leaves it, not then.
    const leave = () => {
      if (!last && !lastGuest || location.pathname + location.search === shown.address) return;
      // A filter or mood that was pressed here, and the one address the site may write over the first, keep the page.
      const stays = shown.album ? albumOf(doc) === shown.album
        : (pressed || !departed) && (location.pathname === shown.path || !pressed && /^\/(?:browse|channel|playlist|@)/.test(opened));
      if (stays) return;
      if (last) page.feed('catalog').publish([], { complete: true });
      if (lastGuest) page.feed('guestCatalog').publish([], { complete: true });
      last = lastGuest = '';
    };
    const trouble = (title: string) => [{ key: 'trouble', value: { title, subtitle: '', path: '', image: '', section: '',
      route: location.pathname + location.search, documentKey, asked: asked(), album: albumOf(doc) } }];
    const unread = (album = false) => {
      const found = unreadable(doc, album);
      if (!found) { doubt = { about: '', since: 0 }; return []; }
      const { kind, after, text } = found;
      const about = [kind, text, location.pathname + location.search].join(' ');
      if (doubt.about !== about) {
        doubt = { about, since: Date.now() };
        if (after) window.setTimeout(schedule, after + 100);
      }
      if (Date.now() - doubt.since < after) return [];
      const rows = trouble(kind);
      return text ? [{ key: 'notice', value: { ...rows[0].value, title: text } }] : rows;
    };
    // A page that breaks this reader says so at once. Waiting would look as if the site were slow.
    const reading = () => {
      try {
        if (showsAlbum() && !albumOf(doc)) return unread(true);
        const read = catalog(doc);
        // The header alone is not the album. Its songs may still be on their way, but not for ever.
        if (showsAlbum() && !batch && !read.some(row => row.value.track)) {
          const found = unread(true);
          return found.length ? found : read;
        }
        if (read.length) doubt = { about: '', since: 0 };
        return read.length ? read : unread();
      } catch { return trouble('changed'); }
    };
    const schedule = () => {
      if (timer) return;
      timer = window.setTimeout(() => {
        timer = 0;
        if (lapsed || lastState || activeItem(doc)) state();
        if (principal() === false && location.pathname !== '/watch') {
          const rows = reading();
          const data = JSON.stringify(rows);
          if (rows.length && data !== lastGuest) { lastGuest = data; note(rows); page.feed('guestCatalog').publish(rows, {complete: true}); }
        } else if (lastGuest && principal()) { lastGuest = ''; page.feed('guestCatalog').publish([], {complete: true}); }
        if (!principal()) { last = ''; entriesByRow = new WeakMap(); return; }
        if (location.pathname === '/watch') return;
        const rows = reading();
        const data = JSON.stringify(rows);
        if (data !== last && (rows.length || doc.querySelector('ytmusic-message-renderer, ytmusic-background-promo-renderer'))) {
          page.feed('catalog').publish(rows, { complete: rows.length === 0, truncated: rows[0]?.value.more === true });
          last = data;
          note(rows);
        }
      // The first rows are worth a quick look. After that the page is read in calmer steps.
      }, last || lastGuest ? 350 : 120);
    };
    scheduleCatalog = schedule;
    readServed(doc);
    doc.addEventListener('DOMContentLoaded', () => { readServed(doc); schedule(); });
    // The site can go to another page and come back between two looks.
    (window as Window & { navigation?: EventTarget }).navigation?.addEventListener('currententrychange', () => { followAddress(); leave(); schedule(); });
    const observer = new MutationObserver(changes => {
      // The canonical address has to be read before the site moves on, so it can't wait for the next look.
      if ((albumId || channelId) && !rewritten) readServed(doc); else followAddress();
      leave();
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
      attributeFilter: ['src','href','datetime','hidden','aria-hidden','aria-pressed','aria-selected','aria-label','disabled','selected'] });
    schedule();
    window.setTimeout(schedule, 1500);
    page.onDocument(() => {
      entriesByRow = new WeakMap();
      entries = new WeakMap();
      lastQueue = '';
      state();
      schedule();
    });
    // The end can come before an update does. What the site starts then is paused by the listener for `play`.
    doc.addEventListener('ended', event => {
      if (restAt && !inAd(doc) && event.target === doc.querySelector('video,audio')) restNow(doc);
    }, true);
    const userPlayback = (e: Event) => {
      // On the visible site the person chooses for themselves.
      if (e.isTrusted) restAfter('');
      // The account has to be certain at this very moment as well.
      if (e.isTrusted && !doc.hidden && principal()) { blocked = false; press = undefined; }
    };
    doc.addEventListener('click', e => { if (plainPress(e) && asksToPlay(e.target)) userPlayback(e); }, true);
    doc.addEventListener('keydown', e => {
      // A key on a control arrives as its click. Of the others only the media keys mean Play, and only while the player rests.
      if ((e.key === 'MediaPlayPause' || e.key === 'MediaPlay') && !e.repeat && plainPress(e) && resting(doc)) userPlayback(e);
    }, true);
    doc.addEventListener('visibilitychange', () => {
      if (doc.hidden) { hold(); pause(doc); }
    });
    doc.addEventListener('play', () => {
      if (restAt) watchRest(doc);
      if (doc.hidden || blocked) pause(doc);
    }, true);
  },
}));
