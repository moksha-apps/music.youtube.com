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
