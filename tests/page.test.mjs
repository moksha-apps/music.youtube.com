import { test } from 'node:test';
import assert from 'node:assert/strict';
import { makeAdapter, row } from './fixture.mjs';

const fixture = makeAdapter();
const track = 'ABCDEFGHIJK';
const playerPath = '/watch?v=' + track;

test('repeated songs keep distinct menu targets and refuse recycled rows', async () => {
  const a = row('Once'), b = row('Once');
  const page = await fixture('/', [a, b]);
  const [first, second] = page.refresh();
  assert.notEqual(first.key, second.key);
  assert.notEqual(first.value.menu, second.value.menu);
  assert.equal(first.value.subtitle, '3:12');
  const args = { ...second.value, document: page.documentKey, token: second.value.menu };
  assert.equal(page.act('openRowMenu', args), true);
  assert.deepEqual([a.clicks, b.clicks], [0, 1]);
  b.textContent = 'New title';
  assert.equal(page.act('openRowMenu', args), false);
  b.textContent = 'Once';
  for (const changed of [{document:'expired'}, {path:'/changed'}, {route:'/history'}, {token:''}]) {
    assert.equal(page.act('openRowMenu', {...args, ...changed}), false);
  }
  page.config.LOGGED_IN = false;
  assert.equal(page.act('openRowMenu', args), false);
  assert.deepEqual([a.clicks, b.clicks], [0, 1]);
});

test('hidden, ambiguous and foreign-source rows never grant a menu', async () => {
  const hidden = row('Invisible'), ambiguous = row('Two menus');
  hidden.buttons[0].hidden = true;
  ambiguous.buttons.push(ambiguous.buttons[0]);
  const page = await fixture('/', [hidden, ambiguous, row('Other', 'https://example.org/watch?v=ABCDEFGHIJK')]);
  const visible = page.refresh();
  assert.equal(visible.length, 2);
  assert.ok(visible.every(item => !item.value.menu));
});

test('catalog pages do not treat repeats as the same occurrence or page twice', async () => {
  const page = await fixture('/', Array.from({length: 51}, (_, i) => row('Track ' + i)));
  const first = page.refresh();
  assert.equal(first.length, 50);
  assert.equal(new Set(first.map(entry => entry.key)).size, 50);
  const request = { route:'/', document:page.documentKey, batch:0, direction:'next' };
  assert.equal(page.act('pageCatalog', request), true);
  assert.equal(page.act('pageCatalog', request), false);
  const last = page.refresh();
  assert.equal(last.length, 1);
  assert.ok(!first.some(entry => entry.key === last[0].key));
  assert.equal(last[0].value.title, 'Track 50');
  assert.equal(last[0].value.more, false);
});

test('recognize explicit empty search and history, never infer empty from an error', async () => {
  for (const [path, message] of [['/search?q=empty', 'No results found'], ['/history', 'Your history is empty']]) {
    const page = await fixture(path);
    assert.equal(page.refresh().length, 0);
    page.doc.message = { textContent:'Network unavailable', getClientRects:() => [1], closest:() => null };
    assert.equal(page.refresh().length, 0);
    page.doc.message.textContent = message;
    assert.equal(page.refresh()[0].key, 'empty');
  }
});

test('speed requires current episode proof, a supported rate and no advertisement', async () => {
  const page = await fixture(playerPath);
  const media = page.doc.media = { playbackRate: 1, paused: false, pause() { this.paused = true; } };
  const speed = (rate, id = track) => page.act('transport', { id, action:'speed', rate });
  assert.equal(await speed(1.25), false);
  page.doc.episode = true;
  assert.equal(await speed(1.25), true);
  assert.equal(await speed(1.5, 'not-current'), false);
  assert.equal(await speed(20), false);
  page.doc.ad = true;
  assert.equal(await speed(1.5), false);
  page.doc.ad = false;
  page.config.LOGGED_IN = false;
  assert.equal(await speed(1.5), false);
  assert.equal(media.playbackRate, 1.25);
  assert.equal(await page.act('transport', { action:'pause' }), true);
  assert.equal(media.paused, true);
});

test('seek clamps to the playable interval and rejects missing duration', async () => {
  const page = await fixture(playerPath);
  const media = page.doc.media = { duration: 40, currentTime: 3 };
  const seek = seconds => page.act('transport', { id:track, action:'seek', seconds });
  assert.equal(await seek(-12), true);
  assert.equal(media.currentTime, 0);
  assert.equal(await seek(52), true);
  assert.equal(media.currentTime, 40);
  media.duration = NaN;
  assert.equal(await seek(15), false);
  assert.equal(media.currentTime, 40);
});

test('refresh reads the changed row and discards projections when a shelf is replaced', async () => {
  const first = row('One'), second = row('Two');
  const page = await fixture('/', [first, second]);
  const before = page.refresh();
  first.duration = '4:01';
  const updated = page.refresh(first);
  assert.equal(updated[0].value.subtitle, '4:01');
  assert.equal(updated[1].value.subtitle, '3:12');
  assert.equal(before[0].value.subtitle, '3:12');
  second.duration = '9:54';
  const replacement = page.refresh({nodeType: 1, closest: () => null});
  assert.equal(replacement[1].value.subtitle, '9:54');
});

test('guest browsing needs an explicit sign-out on the current document', async () => {
  const page = await fixture('/');
  const current = { document: page.documentKey };
  assert.equal(page.act('guest', current), false);
  delete page.config.LOGGED_IN;
  assert.equal(page.act('guest', current), false);
  page.config.LOGGED_IN = false;
  assert.equal(page.act('guest', {document: 'old'}), false);
  assert.equal(page.act('guest', current), true);
  page.config.LOGGED_IN = true;
  assert.equal(page.act('guest', current), false);
});

function selectedTab(name) {
  return {
    textContent:name,
    closest: () => null,
    getClientRects: () => [1],
    getAttribute: key => key === 'aria-selected' ? 'true' : key === 'aria-controls' ? 'pane' : null,
  };
}

function panelDocument(page, name, items) {
  page.doc.tabs = [selectedTab(name)];
  const panel = {
    getClientRects: () => [1],
    closest: selector => selector === 'ytmusic-player-page' ? panel : null,
    querySelectorAll: () => items,
  };
  page.doc.getElementById = id => id === 'pane' ? panel : null;
  const key = track + ':' + name + ':' + crypto.randomUUID();
  return { key, panel };
}

test('related rows keep public track IDs and hide when the player changes', async () => {
  const page = await fixture(playerPath);
  const safe = row('Related', playerPath + '&list=example&index=4');
  const offsite = row('Outside', 'https://example.org' + playerPath);
  const {key} = panelDocument(page, 'Related', [safe, offsite]);
  const view = page.panel(key);
  assert.equal(view.rows.length, 1);
  assert.equal(view.rows[0].value.path, playerPath);
  page.doc.ad = true;
  view.tick();
  assert.equal(view.rows.length, 0);
  view.close();
});

test('a selected line follows the site, and a dismissed watch stops reading', async () => {
  const page = await fixture(playerPath);
  const line = {
    textContent: 'Synthetic marker', closest: () => null, getClientRects: () => [1],
    getAttribute: () => 'true', hasAttribute: () => false,
  };
  const {key} = panelDocument(page, 'Lyrics', [line]);
  const view = page.panel(key);
  assert.equal(view.rows[0].value.current, true);
  line.getAttribute = () => 'false';
  view.tick();
  assert.equal(view.rows[0].value.current, false);
  view.close();
  assert.equal(view.pending(), false);
});

test('ambiguous tabs, hidden panels and lost accounts never expose comments', async () => {
  const page = await fixture(playerPath);
  const body = { textContent:'Synthetic comment', getClientRects: () => [1], closest: () => null };
  const item = { querySelector: () => body };
  const {key, panel} = panelDocument(page, 'Comments', [item]);
  const view = page.panel(key);
  assert.equal(view.rows.length, 1);
  page.doc.tabs.push(selectedTab('Comments'));
  view.tick();
  assert.equal(view.rows.length, 0);
  page.doc.tabs.pop();
  panel.hidden = true;
  view.tick();
  assert.equal(view.rows.length, 0);
  panel.hidden = false;
  view.tick();
  assert.equal(view.rows.length, 1);
  page.config.LOGGED_IN = false;
  view.tick();
  assert.equal(view.rows.length, 0);
  view.close();
});

test('panel watches reject stale tracks and malformed requests', async () => {
  const page = await fixture(playerPath);
  const {key} = panelDocument(page, 'Details', []);
  const malformed = page.panel('invalid');
  assert.equal(malformed.pending(), false);
  const stale = page.panel(key.replace(track, 'KJIHGFEDCBA'));
  assert.equal(stale.rows.length, 0);
  assert.equal(stale.pending(), false);
});

test('Home moods are bound to the current document and visible button', async () => {
  const page = await fixture('/', [row('One')]);
  const chip = {
    textContent: 'Focus', clicks: 0, querySelector: () => null, closest: () => null,
    getClientRects: () => [1], getAttribute: () => null, hasAttribute: name => name === 'selected',
    click() { this.clicks++; },
  };
  page.doc.chips = [chip];
  const choice = page.refresh()[0].value.filters[0];
  assert.equal(choice.selected, true);
  const request = { ...choice, document: page.documentKey };
  assert.equal(page.act('mood', request), true);
  chip.hidden = true;
  assert.equal(page.act('mood', request), false);
  chip.hidden = false;
  chip.textContent = 'Work';
  assert.equal(page.act('mood', request), false);
  assert.equal(chip.clicks, 1);
});

test('release header preserves the supplied playlist context and rejects unrelated actions', async () => {
  const page = await fixture('/browse/release');
  const makeLink = (title, target) => Object.assign(new URL(target, 'https://music.youtube.com'), {
    textContent:title, getClientRects:() => [1], getAttribute: () => null, closest: () => null,
  });
  const target = playerPath + '&list=fixture';
  const links = [
    makeLink('Play all', target), makeLink('Play all', playerPath),
    makeLink('Shuffle', 'https://example.org' + playerPath), makeLink('Mix', '/watch?v=short'),
    makeLink('Save', target),
  ];
  const description = {innerText:'Fictional release', getClientRects:() => [1], closest:() => null};
  page.doc.headers = [{
    getClientRects:() => [1], closest:() => null,
    querySelector: name => name.startsWith('h1') ? {textContent:'Album'} : name.startsWith('.description') ? description : null,
    querySelectorAll: () => links,
  }];
  const detail = page.refresh()[0].value;
  assert.equal(detail.description, description.innerText);
  assert.equal(detail.actions.length, 1);
  assert.equal(detail.actions[0].path, target);
});

test('library emptiness requires a matching collection and an explicit empty notice', async () => {
  for (const [path, message] of [
    ['/library', 'Your library is empty'], ['/library/albums', 'No albums in your library'],
    ['/library/podcast_channels', 'No podcast channels yet'], ['/library/songs', 'No songs saved yet'],
  ]) {
    const page = await fixture(path);
    const marker = page.doc.message = {getClientRects:() => [1], closest:() => null};
    for (const text of ['No songs available offline', 'No playlists yet', 'Offline', message]) {
      marker.textContent = text;
      const rows = page.refresh();
      if (text === message) assert.equal(rows[0].value.title, message);
      else assert.equal(rows.length, 0);
    }
  }
});

test('playlist launchers open one current dialog and never edit automatic lists', async () => {
  for (const [route, label] of [
    ['/library/playlists', 'New playlist'],
    ['/playlist?list=PLabcdefghijk', 'Edit playlist'],
    ['/playlist?list=LM', null], ['/playlist?list=RDabcdefghijk', null],
  ]) {
    const page = await fixture(route, [row('Example')]);
    let clicks = 0;
    const button = {
      getClientRects: () => [1], closest: () => null, getAttribute: () => null,
      textContent: label || 'Edit playlist', click() { clicks++; },
    };
    const all = page.doc.querySelectorAll.bind(page.doc);
    let buttons = [button];
    page.doc.querySelectorAll = selector => selector.startsWith('ytmusic-browse-response button') ||
      selector.startsWith('ytmusic-responsive-header-renderer button') ? buttons : all(selector);
    const dialog = page.refresh()[0].value.playlistDialog;
    if (!label) {
      assert.equal(dialog, undefined);
      continue;
    }
    const request = { ...dialog, route, document:page.documentKey };
    assert.equal(dialog.label, label);
    const act = overrides => page.act('openPlaylistDialog', {...request, ...overrides});
    assert.equal(act({document:'stale'}), false);
    assert.equal(act({route:'/'}), false);
    button.form = {};
    assert.equal(act(), false);
    button.form = null;
    buttons.push(button);
    assert.equal(act(), false);
    buttons = [button];
    assert.equal(act(), true);
    assert.equal(act(), false);
    assert.equal(clicks, 1);
  }
});

test('ads reveal no song details and require a fresh site skip button after the countdown', async () => {
  const page = await fixture(playerPath);
  page.doc.media = { paused: false };
  const node = textContent => ({
    textContent, getClientRects: () => [1], closest: () => null, getAttribute: () => null,
  });
  let clicks = 0;
  const button = { ...node('Skip ad'), click() { clicks++; } };
  const ad = page.doc.ad = {
    buttons: [button], countdown: 'Skip in 4', sequence: 'Ad 1 of 2',
    contains: media => media === page.doc.media,
    querySelectorAll(selector) {
      if (selector.startsWith('button')) return this.buttons;
      if (selector.includes('countdown')) return this.previews ?? (this.countdown ? [node(this.countdown)] : []);
      if (selector.includes('advertiser')) return [node('Example sponsor')];
      return [node(this.sequence)];
    },
  };
  const state = () => {
    page.events.get('playing')();
    return page.publications.get('playback')[0].value;
  };
  const skip = token => page.act('transport', {action:'skipAd', id:track, token});
  const first = state();
  assert.equal(first.title, undefined);
  assert.equal(first.ad, true);
  assert.equal(first.promo.sequence, ad.sequence);
  assert.equal(first.promo.sponsor, 'Example sponsor');
  assert.equal(first.promo.countdown, ad.countdown);
  assert.equal(first.promo.token, '');
  ad.countdown = '';
  ad.previews = [node('Skip in 4'), node('Skip in 5')];
  assert.equal(state().promo.token, '');
  ad.previews = undefined;
  ad.buttons.push(button);
  assert.equal(state().promo.token, '');
  ad.buttons.pop();
  button.disabled = true;
  assert.equal(state().promo.token, '');
  button.disabled = false;
  const firstToken = state().promo.token;
  assert.ok(firstToken);
  ad.sequence = 'Ad 2 of 2';
  assert.equal(await skip(firstToken), false);
  const secondToken = state().promo.token;
  assert.equal(await skip(secondToken), true);
  assert.equal(await skip(secondToken), false);
  assert.equal(clicks, 1);
  page.doc.ad = null;
  assert.equal(await skip(secondToken), false);
});

test('episode details only link visible timestamps that match this track and exact time', async () => {
  const page = await fixture(playerPath);
  const make = (title, suffix, path = playerPath) => Object.assign(new URL(path + suffix, 'https://music.youtube.com'), {
    textContent:title, getClientRects:() => [1], closest:() => null,
  });
  const body = {
    innerText:'0:00 Start\n1:04 Second part\n1:05 Wrong item\n2:00 Mismatch\n3:00 No link',
    getClientRects: () => [1], closest: () => null,
    querySelectorAll: () => [
      make('0:00', '&t=0'), make('1:04', '&t=64s'), make('1:05', '&t=65', '/watch?v=KJIHGFEDCBA'),
      make('2:00', '&t=99'), make('3:00', '&t=180&t=181'),
    ],
  };
  const {key} = panelDocument(page, 'Details', [body]);
  const view = page.panel(key);
  assert.deepEqual(Array.from(view.rows, row => row.value.seconds), [0,64,undefined,undefined,undefined]);
  view.close();
});

test('podcast progress is supplied by the episode, never by a similar song', async () => {
  const episode = row('One', '/podcast/ABCDEFGHIJK');
  const song = row('One');
  for (const item of [episode, song]) {
    const all = item.querySelectorAll.bind(item);
    item.querySelectorAll = name => name.includes('playback-progress') ? [
      {getClientRects:() => [1], closest:() => null, getAttribute:() => '12 min left'},
    ] : all(name);
  }
  const [first, second] = (await fixture('/podcasts', [episode, song])).refresh();
  assert.match(first.value.subtitle, /12 min left/);
  assert.doesNotMatch(second.value.subtitle, /left/);
});

function queueFixture(page, items) {
  page.doc.media = {paused:false};
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.querySelectorAll = selector => selector === 'ytmusic-player-queue-item' ? items : all(selector);
  return async () => {
    const accepted = await page.act('transport', {action:'refreshQueue', id:track, page:-1});
    assert.equal(accepted, true);
    return page.publications.get('queue');
  };
}

function queueRow() {
  const item = {
    clicks: 0, plays: 0, selected: false, title: 'Repeated title', menus: [], buttons: [],
    hasAttribute: key => key === 'selected' && item.selected,
    querySelector: name => name === '.song-title' ? {textContent:item.title} : null,
    querySelectorAll: name => name.includes('menu') ? item.menus :
      name.startsWith('ytmusic-play-button') ? item.buttons : [],
  };
  item.buttons.push({
    getClientRects: () => [1],
    closest: selector => selector === 'ytmusic-player-queue-item' ? item : null,
    click() { item.plays++; },
  });
  item.menus.push({
    getClientRects: () => [1],
    closest: selector => selector === 'ytmusic-player-queue-item' ? item : null,
    click() { item.clicks++; },
  });
  return item;
}

test('queue play requires the original order even for swaps elsewhere and across pages', async () => {
  const page = await fixture(playerPath);
  const items = Array.from({length:28}, () => queueRow());
  const refresh = queueFixture(page, items);
  const act = row => page.act('transport', {...row, action:'queuePlay'});
  const first = (await refresh())[1].value;
  assert.ok(first.revision);
  [items[26], items[27]] = [items[27], items[26]];
  assert.equal(await act(first), false);
  const second = (await refresh())[1].value;
  assert.notEqual(first.revision, second.revision);
  items[0].title = 'Changed neighbor';
  assert.equal(await act(second), false);
  const fresh = (await refresh())[1].value;
  assert.equal(await act({...fresh, revision:first.revision}), false);
  assert.equal(await act({...fresh, index:2}), false);
  assert.equal(await act(fresh), true);
  assert.equal(await act(fresh), false);
  assert.deepEqual(items.slice(0,3).map(item => item.plays), [0,1,0]);
});

test('queue selection moves within a plan but retires prior gestures', async () => {
  const page = await fixture(playerPath);
  const items = [queueRow(), queueRow(), queueRow()];
  items[0].selected = true;
  const refresh = queueFixture(page, items);
  const play = row => page.act('transport', {...row, action:'queuePlay'});
  const previous = await refresh();
  assert.equal(await play(previous[0].value), false);
  assert.equal(await play(previous[1].value), true);
  items[0].selected = false;
  items[1].selected = true;
  const next = await refresh();
  assert.equal(next[2].value.revision, previous[2].value.revision);
  assert.equal(next[2].value.current, 1);
  assert.equal(await play(previous[2].value), false);
  items[0].selected = true;
  assert.equal(await play(next[2].value), false);
  const ambiguous = await refresh();
  assert.ok(ambiguous.every(row => !row.value.playable && !row.value.options));
  assert.equal(await play(ambiguous[2].value), false);
  assert.deepEqual(items.map(item => item.plays), [0,1,0]);
});

test('queue playback refuses expired owners, replaced buttons and media changes', async () => {
  const page = await fixture(playerPath);
  const items = [queueRow(), queueRow()];
  const refresh = queueFixture(page, items);
  const play = row => page.act('transport', {...row, action:'queuePlay'});
  const first = (await refresh())[0].value;
  items[0].buttons[0] = {...items[0].buttons[0]};
  assert.equal(await play(first), false);
  const second = (await refresh())[0].value;
  page.doc.media = {paused:false};
  assert.equal(await play(second), false);
  const third = (await refresh())[0].value;
  page.config.LOGGED_IN = false;
  assert.equal(await play(third), false);
  assert.equal(items[0].plays, 0);
});

test('queue menus bind to one visible occurrence and reject button replacement', async () => {
  const page = await fixture(playerPath);
  const a = queueRow(), b = queueRow();
  const refresh = queueFixture(page, [a,b]);
  const [first, second] = await refresh();
  assert.notEqual(first.key, second.key);
  const act = row => page.act('transport', { ...row.value, action:'queueMenu' });
  assert.equal(await act(second), true);
  assert.equal(await act(second), false);
  assert.deepEqual([a.clicks, b.clicks], [0,1]);
  a.menus[0] = {...a.menus[0]};
  assert.equal(await act(first), false);
  a.menus.push({...a.menus[0]});
  assert.equal((await refresh())[0].value.options, false);
  a.menus[0].hidden = true;
  const updated = (await refresh())[0];
  assert.equal(updated.value.options, true);
  page.doc.hidden = true;
  assert.equal(await act(updated), false);
  assert.deepEqual([a.clicks, b.clicks], [0,1]);
});

test('queue status needs selected Up next and an explicit empty notice', async () => {
  const page = await fixture(playerPath);
  const items = [queueRow()];
  const refresh = queueFixture(page, items);
  assert.equal((await refresh())[0].value.summary, undefined);
  const {panel} = panelDocument(page, 'Up next', []);
  const status = {
    textContent:'Station', getClientRects: () => [1], closest: () => null,
    getAttribute: name => name === 'aria-checked' ? 'false' : null,
  };
  let message = 'Offline';
  panel.querySelectorAll = selector => selector.includes('message') ? [{...status,textContent:message}] :
    selector.includes('chip-cloud') ? [{...status,textContent:'Discover'}] : [status];
  const summary = (await refresh())[0].value.summary;
  assert.equal(summary.source, 'Station');
  assert.equal(summary.tuning, 'Discover');
  assert.equal(summary.autoplay, 'false');
  items.pop();
  assert.equal((await refresh()).length, 0);
  message = 'Your queue is empty';
  assert.equal((await refresh())[0].value.empty, true);
  panel.hidden = true;
  assert.equal((await refresh()).length, 0);
});

test('account navigation opens only a unique avatar or Settings, never a profile or toggle', async () => {
  const page = await fixture('/');
  const clicks = [];
  const button = textContent => ({
    textContent, closest: () => null, getClientRects: () => [1], getAttribute: () => null,
    querySelector: () => null, click() { clicks.push(textContent); },
  });
  const avatar = button('Account menu');
  const settings = button('Settings');
  const choices = [button('Switch account'), button('Sign out'), settings];
  const menu = {...button('Menu'), querySelectorAll: () => choices};
  const avatars = [avatar];
  const menus = [];
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.querySelectorAll = selector => selector.startsWith('ytmusic-nav-bar') ? avatars :
    selector.startsWith('ytmusic-multi-page-menu') ? menus : all(selector);
  const open = (section, document = page.documentKey) => page.act('accountMenu', {section, document});
  assert.equal(open('profile', 'expired'), false);
  avatars.push(avatar);
  assert.equal(open('profile'), false);
  avatars.pop();
  assert.equal(open('profile'), true);
  menus.push(menu);
  assert.equal(open('profile'), true);
  assert.equal(open('Switch account'), false);
  settings.querySelector = () => ({});
  assert.equal(open('settings'), false);
  settings.querySelector = () => null;
  assert.equal(open('settings'), true);
  page.config.LOGGED_IN = false;
  assert.equal(open('settings'), false);
  assert.deepEqual(clicks, ['Account menu', 'Settings']);
});

test('search scope links preserve a single matching query and reject conflicting destinations', async () => {
  const page = await fixture('/search?q=input', [row('Example')]);
  const link = (title, url) => Object.assign(new URL(url, 'https://music.youtube.com'), {
    textContent:title, closest:() => null, getClientRects:() => [1],
  });
  const all = page.doc.querySelectorAll.bind(page.doc);
  const library = '/search?q=input&mode=library';
  page.doc.querySelectorAll = name => name.startsWith('ytmusic-search-page [role=') ? [
    link('Library', library), link('Library', '/search?q=other'),
    link('Library', 'https://example.org/search?q=input'), link('Library', '/search?q=input&q=other'),
    link('Uploads', '/search?q=input&mode=uploads'), link('Uploads', '/search?q=input&mode=unverified'),
    link('Play', '/watch?v=ABCDEFGHIJK'), link('Settings', '/search?q=input'),
  ] : all(name);
  const scopes = page.refresh()[0].value.scopes;
  assert.equal(scopes.length, 1);
  assert.equal(scopes[0].path, library);
});

test('a full shelf update invalidates every duration, and paging skips retired row details', async () => {
  const rows = Array.from({length:100}, (_, i) => row('Track ' + i));
  const page = await fixture('/', rows);
  const first = page.refresh();
  rows.forEach((item, index) => { item.duration = 'Updated ' + index; });
  const updated = page.refresh(...rows);
  assert.ok(updated.every((entry,index) => entry.value.subtitle === 'Updated ' + index));
  assert.equal(page.act('pageCatalog', {route:'/', document:page.documentKey, batch:0, direction:'next'}), true);
  for (const item of rows.slice(0,50)) {
    const query = item.querySelector.bind(item);
    item.querySelector = selector => {
      assert.ok(!selector.includes('duration'));
      return query(selector);
    };
  }
  const next = page.refresh(...rows);
  assert.equal(next.length, 50);
  assert.equal(next[0].value.title, 'Track 50');
  assert.equal(new Set([...first,...next].map(entry => entry.key)).size, 100);
});

test('a late play result cannot undo Pause, document replacement or lost proof', async () => {
  for (const reason of ['pause', 'proof', 'replacement']) {
    const page = await fixture(playerPath);
    let finish;
    const media = page.doc.media = {
      paused:true, pause() { this.paused = true; },
      play() { return new Promise(resolve => { finish = () => { this.paused = false; resolve(); }; }); },
    };
    const playing = page.act('startItem', {document:page.documentKey, id:track});
    if (reason === 'pause') assert.equal(await page.act('transport', {action:'pause'}), true);
    if (reason === 'proof') page.config.LOGGED_IN = false;
    if (reason === 'replacement') page.doc.media = {paused:true};
    finish();
    assert.equal(await playing, false);
    assert.equal(media.paused, true);
  }
});

test('buffering preserves control state, while media errors retire the queue and allow Pause', async () => {
  const page = await fixture(playerPath);
  const media = page.doc.media = {
    paused:false, duration:50, currentTime:12, readyState:1, pause() { this.paused = true; },
  };
  const current = () => page.publications.get('playback')[0].value;
  page.events.get('stalled')();
  assert.equal(current().buffering, true);
  assert.equal(current().playing, true);
  media.error = { code:2, message:'Do not publish a provider error' };
  page.events.get('error')({target:media});
  assert.equal(current().failed, true);
  assert.equal(current().controls, undefined);
  assert.equal(current().title, undefined);
  assert.equal(page.publications.get('queue').length, 0);
  assert.equal(await page.act('startItem', {document:page.documentKey, id:track}), false);
  for (const action of ['play', 'seek', 'next', 'tab', 'refreshQueue']) {
    assert.equal(await page.act('transport', {action, id:track, seconds:30, page:0}), false);
  }
  assert.equal(media.currentTime, 12);
  assert.equal(await page.act('transport', {action:'pause'}), true);
  media.error = null;
  media.readyState = 4;
  page.events.get('canplay')();
  assert.equal(current().failed, undefined);
  assert.equal(current().playing, false);
});

function menuButton(textContent) {
  return {
    textContent, clicks:0, getClientRects:() => [1], closest:() => null,
    getAttribute:() => null, click() { this.clicks++; },
  };
}

test('video and song menus refuse replacement buttons, ads, other tracks and duplicate gestures', async () => {
  const page = await fixture(playerPath);
  const settings = menuButton('Settings'), song = menuButton('More actions');
  let buttons = [settings];
  const player = {querySelectorAll: () => buttons};
  page.doc.media = {paused:true, closest:() => player};
  page.doc.contains = target => target === player;
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.querySelectorAll = name => name.startsWith('ytmusic-player-bar ytmusic-menu') ? [song] : all(name);
  const state = () => {
    page.events.get('playing')();
    return page.publications.get('playback')[0].value;
  };
  const initial = state();
  const open = (action, menu, id = track) => page.act('transport', {action, id, menu});
  assert.ok(initial.videoMenu && initial.songMenu);
  assert.equal(await open('songMenu', initial.songMenu, 'KJIHGFEDCBA'), false);
  assert.equal(await open('songMenu', initial.songMenu), true);
  assert.equal(await open('songMenu', initial.songMenu), false);
  buttons = [menuButton('Settings')];
  assert.equal(await open('videoMenu', initial.videoMenu), false);
  buttons.push(settings);
  assert.equal(state().videoMenu, undefined);
  buttons = [settings];
  const target = state().videoMenu;
  page.doc.ad = true;
  assert.equal(await open('videoMenu', target), false);
  page.doc.ad = null;
  assert.equal(await open('videoMenu', target), true);
  assert.equal(settings.clicks, 1);
  assert.equal(song.clicks, 1);
});

test('save queue opens a single playlist dialog only for the current queue and never submits', async () => {
  const page = await fixture(playerPath);
  const items = [queueRow()];
  const refresh = queueFixture(page, items);
  const {panel} = panelDocument(page, 'Up next', []);
  const save = menuButton('Save queue to playlist');
  panel.querySelectorAll = selector => selector.includes('aria-haspopup') ? [save] : [];
  const first = (await refresh())[0].value;
  const open = row => page.act('transport', {...row, action:'saveQueueMenu', menu:row.summary.save});
  assert.ok(first.summary.save);
  items[0] = queueRow();
  assert.equal(await open(first), false);
  const fresh = (await refresh())[0].value;
  save.form = {};
  assert.equal(await open(fresh), false);
  save.form = null;
  save.textContent = 'Save';
  assert.equal(await open(fresh), false);
  save.textContent = 'Save queue to playlist';
  assert.equal(await open(fresh), true);
  assert.equal(await open(fresh), false);
  assert.equal(save.clicks, 1);
});

test('playlist options stay distinct from the first track menu', async () => {
  const item = row('Example');
  const page = await fixture('/playlist?list=PL1234567890', [item]);
  const title = {textContent:'Playlist'};
  const header = {getClientRects:() => [1], closest:() => null,
    querySelector: name => name.startsWith('h1') ? title : null, querySelectorAll: () => []};
  const button = menuButton('Action menu');
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.headers = [header];
  page.doc.querySelectorAll = selector => selector.startsWith('ytmusic-responsive-header-renderer ytmusic-menu') ?
    [button] : all(selector);
  const [detail, entry] = page.refresh();
  const open = token => page.act('openRowMenu', {...detail.value, document:page.documentKey, token});
  assert.equal(await open(entry.value.menu), false);
  assert.equal(await open(detail.value.menu), true);
  assert.equal(button.clicks, 1);
  assert.equal(item.clicks, 0);
});

test('the player reports only an exact current rating and never clicks either button', async () => {
  const page = await fixture(playerPath);
  page.doc.media = {paused:true};
  const visible = { getClientRects: () => [1], closest: () => null };
  const link = {...visible, href:'https://music.youtube.com' + playerPath};
  const bar = {querySelectorAll: () => [link]};
  let clicks = 0;
  const button = label => ({
    ...visible, pressed:'false', click() { clicks++; },
    getAttribute(key) { return key === 'aria-label' ? label : this.pressed; },
  });
  const like = button('Like this song'), dislike = button('Dislike');
  const buttons = [like,dislike];
  const group = {...visible, closest: key => key === 'ytmusic-player-bar' ? bar : null,
    querySelectorAll: () => buttons};
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.querySelectorAll = s => s.endsWith('ytmusic-like-button-renderer') ? [group] : all(s);
  function rating() {
    page.events.get('pause')();
    return page.publications.get('playback')[0].value.rating;
  }
  assert.equal(rating(), 'none');
  like.pressed = 'true';
  assert.equal(rating(), 'liked');
  dislike.pressed = 'true';
  assert.equal(rating(), undefined);
  like.pressed = 'false';
  assert.equal(rating(), 'disliked');
  like.hidden = true;
  assert.equal(rating(), undefined);
  like.hidden = false;
  buttons.push(button('Dislike'));
  assert.equal(rating(), undefined);
  buttons.pop();
  link.href += '&v=BBBBBBBBBBB';
  assert.equal(rating(), undefined);
  link.href = 'https://music.youtube.com/watch?v=BBBBBBBBBBB';
  assert.equal(rating(), undefined);
  link.href = 'https://music.youtube.com' + playerPath;
  page.doc.media.error = {code:2};
  assert.equal(rating(), undefined);
  assert.equal(clicks, 0);
});

test('sharing checks the live watch identity and rejects ads, errors and stale documents', async () => {
  const page = await fixture(playerPath);
  page.doc.media = {paused:true};
  const verify = () => page.act('transport', {id:track,action:'checkItem'});
  assert.equal(await verify(), true);
  page.doc.ad = {};
  assert.equal(await verify(), false);
  page.doc.ad = undefined;
  page.doc.hidden = true;
  assert.equal(await verify(), false);
  page.doc.hidden = false;
  const all = page.doc.querySelectorAll.bind(page.doc);
  const link = {href:'https://music.youtube.com/watch?v=BBBBBBBBBBB'};
  page.doc.querySelectorAll = s => s.includes('ytp-title-link') ? [link] : all(s);
  assert.equal(await verify(), false);
  link.href = 'https://music.youtube.com' + playerPath + '&v=' + track;
  assert.equal(await verify(), false);
  link.href = 'https://music.youtube.com' + playerPath + '&list=test';
  assert.equal(await verify(), true);
  page.doc.media.error = {code:2};
  assert.equal(await verify(), false);
  page.doc.media.error = null;
  page.config.LOGGED_IN = false;
  assert.equal(await verify(), false);
});

function podcastItem(labels, dates, links = []) {
  const item = row('Show', '/podcast/' + track);
  const all = item.querySelectorAll.bind(item);
  const tag = text => ({getClientRects: () => [1], closest: () => null, getAttribute: () => text});
  item.querySelectorAll = selector => {
    if (selector.includes('playback-progress')) return labels.map(tag);
    if (selector === 'time[datetime]') return dates.map(tag);
    if (selector === 'a[href*="watch"]') return links;
    return all(selector);
  };
  return item;
}

function episodeAnchor(path, label = 'Resume') {
  return Object.assign(new URL(path, 'https://music.youtube.com'), {
    getClientRects: () => [1], closest: () => null, getAttribute: () => label,
  });
}

test('episode labels and publication days refresh without guessing missing progress', async () => {
  const labels = ['Unplayed'], dates = ['2025-02-28T12:00:00Z'];
  const item = podcastItem(labels, dates);
  const page = await fixture('/playlist?list=PLabcdefghijk', [item]);
  const episode = () => page.refresh(item)[0].value.episode;
  assert.equal(episode().state, 'Unplayed');
  assert.equal(episode().date, '2025-02-28');
  for (const label of ['1 hr 5 min left', '12:34 left', '1:04:15 left']) {
    labels[0] = label;
    assert.equal(episode().state, 'In progress');
    assert.equal(episode().progress, label);
  }
  labels[0] = 'Played';
  dates[0] = '2025-02-29';
  assert.equal(episode().state, 'Played');
  assert.equal(episode().date, '');
  labels.push('Unplayed');
  assert.equal(episode().state, '');
  labels.length = 0;
  dates.length = 0;
  assert.equal(episode().state, '');
  const query = item.querySelector.bind(item);
  item.querySelector = selector => selector.startsWith('.subtitle') ? {textContent:'Mar 1, 2025 · Unplayed'} : query(selector);
  assert.equal(episode().date, '2025-03-01');
  assert.equal(episode().state, 'Unplayed');
  dates.push('2025-03-02');
  assert.equal(episode().date, '');
});

test('resume requires a visible, unique action on the exact episode', async () => {
  const links = [
    episodeAnchor(playerPath + '&t=15', '0:15'),
    episodeAnchor(playerPath + '&v=' + track), episodeAnchor(playerPath + '&t=0'),
    episodeAnchor(playerPath + '&t=3&t=4'), episodeAnchor('/watch?v=ZZZZZZZZZZZ'),
    episodeAnchor('https://example.org' + playerPath), episodeAnchor('https://u@music.youtube.com' + playerPath),
    Object.assign(episodeAnchor(playerPath), {hidden:true}),
  ];
  const labels = ['5 min left'];
  const item = podcastItem(labels, [], links);
  const page = await fixture('/podcasts', [item]);
  const resume = () => page.refresh(item)[0].value.episode.resume;
  assert.equal(resume(), undefined);
  const target = playerPath + '&list=fixture&t=45s';
  links.push(episodeAnchor(target, 'Continue listening'));
  assert.equal(resume(), target);
  labels[0] = 'Played';
  assert.equal(resume(), undefined);
  labels[0] = 'Unplayed';
  assert.equal(resume(), undefined);
  labels.length = 0;
  assert.equal(resume(), target);
  links.push(episodeAnchor(playerPath + '&t=65'));
  assert.equal(resume(), undefined);
});

test('episode detail prefers resume and never starts a chapter as the main action', async () => {
  const page = await fixture('/podcast/' + track);
  const links = [episodeAnchor(playerPath + '&t=25', '0:25'), episodeAnchor(playerPath + '&v=ZZZZZZZZZZZ')];
  const all = page.doc.querySelectorAll.bind(page.doc);
  page.doc.querySelectorAll = selector => selector === 'a[href*="watch"]' ? links : all(selector);
  assert.equal(page.refresh().length, 0);
  links.push(episodeAnchor(playerPath, 'Play'));
  assert.equal(page.refresh()[0].value.title, 'Play episode');
  links.push(episodeAnchor(playerPath + '&t=43', 'Resume episode'));
  const action = page.refresh()[0].value;
  assert.equal(action.path, playerPath + '&t=43');
  assert.equal(action.title, 'Resume episode');
});
