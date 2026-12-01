// Infinite scroll + versioned cache logic (Timeline.md §3, TL-02/08/09/10/12). No DOM, no IndexedDB:
// a Map-backed store and a fake API stand in for them.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { TimelineFeed, VersionedCache } from '../../main/webapp/static/js/feed.js';

function memoryStore() {
  const m = new Map();
  return { m, get: async (k) => m.get(k), put: async (k, v) => { m.set(k, v); }, clear: async () => m.clear() };
}

// 7 cards in server order; chunk size 3 → chunks [1,2,3] [4,5,6] [7]
const CARDS = [
  { id: 1, anchorYear: -2879 }, { id: 2, anchorYear: -2793 }, { id: 3, anchorYear: 40 },
  { id: 4, anchorYear: 1225 }, { id: 5, anchorYear: 1225 }, { id: 6, anchorYear: 1300 }, { id: 7, anchorYear: 1945 },
];

function fakeApi(version = 1) {
  const api = {
    version, calls: [], failNext: false,
    async datasetVersion() { api.calls.push('version'); return api.version; },
    async chunk(after, limit) {
      api.calls.push(`chunk:${after ?? 'start'}`);
      if (api.failNext) { api.failNext = false; throw new Error('server down'); }
      const start = after ? CARDS.findIndex((c) => `${c.anchorYear}:${c.id}` === after) + 1 : 0;
      const items = CARDS.slice(start, start + limit);
      const last = items[items.length - 1];
      const next = start + limit < CARDS.length ? `${last.anchorYear}:${last.id}` : null;
      return { items, next };
    },
    async unknown() { api.calls.push('unknown'); return { items: [{ id: 99, anchorYear: null }] }; },
  };
  return api;
}

async function drain(feed) {
  while (!feed.done) await feed.loadNext();
}

test('TL-02 every card exactly once, in server order, then done', async () => {
  const feed = new TimelineFeed({ api: fakeApi(), cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  await drain(feed);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3, 4, 5, 6, 7]);
  assert.equal(await feed.loadNext(), null, 'no request after the end');
});

test('TL-08 reload with the same version renders cached chunks without refetching', async () => {
  const store = memoryStore();
  const first = new TimelineFeed({ api: fakeApi(), cache: new VersionedCache(store), chunkSize: 3 });
  await first.start();
  await first.loadNext();
  await first.loadNext();

  const api = fakeApi();
  const again = new TimelineFeed({ api, cache: new VersionedCache(store), chunkSize: 3 });
  await again.start();
  await again.loadNext();
  await again.loadNext();
  assert.deepEqual(api.calls, ['version'], 'only the version request');
  await again.loadNext();
  assert.deepEqual(api.calls, ['version', 'chunk:1300:6'], 'server only past the cached chunks');
  assert.deepEqual(again.items.map((c) => c.id), [1, 2, 3, 4, 5, 6, 7]);
});

test('TL-09 a new dataset version clears the cache and refetches', async () => {
  const store = memoryStore();
  const first = new TimelineFeed({ api: fakeApi(1), cache: new VersionedCache(store), chunkSize: 3 });
  await first.start();
  await first.loadNext();
  await first.unknownList();

  const api = fakeApi(2);
  const feed = new TimelineFeed({ api, cache: new VersionedCache(store), chunkSize: 3 });
  await feed.start();
  await feed.loadNext();
  await feed.unknownList();
  assert.deepEqual(api.calls, ['version', 'chunk:start', 'unknown']);
  assert.equal(await store.get('version'), 2);
});

test('TL-10 a failed chunk keeps shown cards; retry resumes from the same cursor without duplicates', async () => {
  const api = fakeApi();
  const feed = new TimelineFeed({ api, cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  await feed.loadNext();
  api.failNext = true;
  await assert.rejects(feed.loadNext(), /server down/);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3]);
  assert.equal(feed.done, false);
  await feed.loadNext();
  assert.deepEqual(api.calls.filter((c) => c.startsWith('chunk')), ['chunk:start', 'chunk:40:3', 'chunk:40:3']);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3, 4, 5, 6]);
});

test('concurrent loadNext calls share one request', async () => {
  const api = fakeApi();
  const feed = new TimelineFeed({ api, cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  await Promise.all([feed.loadNext(), feed.loadNext()]);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3]);
});

test('TL-12 ensureLoaded loads chunks until the card exists', async () => {
  const api = fakeApi();
  const feed = new TimelineFeed({ api, cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  assert.equal(await feed.ensureLoaded(5, 1225), true);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3, 4, 5, 6]);
  assert.equal(await feed.ensureLoaded(1, -2879), true, 'already loaded');
});

test('ensureLoaded stops once past the anchor year (missing id) instead of loading everything', async () => {
  const api = fakeApi();
  const feed = new TimelineFeed({ api, cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  assert.equal(await feed.ensureLoaded(42, 100), false);
  assert.deepEqual(feed.items.map((c) => c.id), [1, 2, 3, 4, 5, 6]);
});

test('detail record is fetched once per dataset version, then served from the cache', async () => {
  const store = memoryStore();
  const calls = [];
  const api = Object.assign(fakeApi(), { async figure(id) { calls.push(id); return { id, name: `P${id}` }; } });
  const feed = new TimelineFeed({ api, cache: new VersionedCache(store), chunkSize: 3 });
  await feed.start();
  assert.deepEqual(await feed.figure(5), { id: 5, name: 'P5' });
  assert.deepEqual(await feed.figure(5), { id: 5, name: 'P5' });
  assert.deepEqual(calls, [5]);
  api.version = 2; // new dataset → cache wiped, fetched again
  const next = new TimelineFeed({ api, cache: new VersionedCache(store), chunkSize: 3 });
  await next.start();
  await next.figure(5);
  assert.deepEqual(calls, [5, 5]);
});

test('a failed detail request is not cached', async () => {
  let fail = true;
  const api = Object.assign(fakeApi(), { async figure(id) { if (fail) throw new Error('down'); return { id }; } });
  const feed = new TimelineFeed({ api, cache: new VersionedCache(memoryStore()), chunkSize: 3 });
  await feed.start();
  await assert.rejects(feed.figure(5), /down/);
  fail = false;
  assert.deepEqual(await feed.figure(5), { id: 5 });
});
