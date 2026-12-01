// Timeline data flow (Timeline.md §3): keyset chunks, a cache keyed by dataset version, scroll-to support.
// No DOM here; the store is IndexedDB in the browser and a Map in tests.

/** Chunks and the unknown list for one dataset version; a different version wipes everything (ADR 0008). */
export class VersionedCache {
  constructor(store) {
    this.store = store;
  }

  async open(version) {
    if ((await this.store.get('version')) !== version) {
      await this.store.clear();
      await this.store.put('version', version);
    }
  }

  chunk(after, limit) { return this.store.get(`chunk:${after ?? 'start'}:${limit}`); }
  putChunk(after, limit, data) { return this.store.put(`chunk:${after ?? 'start'}:${limit}`, data); }
  unknown() { return this.store.get('unknown'); }
  putUnknown(data) { return this.store.put('unknown', data); }
  figure(id) { return this.store.get(`figure:${id}`); }
  putFigure(id, data) { return this.store.put(`figure:${id}`, data); }
}

export class TimelineFeed {
  /** api: { datasetVersion(), chunk(after, limit), unknown(), figure(id) } */
  constructor({ api, cache, chunkSize }) {
    this.api = api;
    this.cache = cache;
    this.chunkSize = chunkSize;
    this.items = [];
    this.cursor = null;
    this.done = false;
    this.pending = null;
  }

  async start() {
    this.version = await this.api.datasetVersion();
    await this.cache.open(this.version);
    return this.version;
  }

  /** Appends the next chunk and returns its items; null once the end was reached. Throws on failure. */
  loadNext() {
    if (this.done) return Promise.resolve(null);
    if (!this.pending) {
      this.pending = this.fetchChunk(this.cursor).finally(() => { this.pending = null; });
    }
    return this.pending;
  }

  /** Detail record for the pane (FigureDetail §3): cached per dataset version; failures are not cached. */
  async figure(id) {
    let data = await this.cache.figure(id);
    if (!data) {
      data = await this.api.figure(id);
      await this.cache.putFigure(id, data);
    }
    return data;
  }

  async fetchChunk(after) {
    let data = await this.cache.chunk(after, this.chunkSize);
    if (!data) {
      data = await this.api.chunk(after, this.chunkSize);
      await this.cache.putChunk(after, this.chunkSize, data);
    }
    this.items.push(...data.items);
    this.cursor = data.next;
    this.done = data.next === null;
    return data.items;
  }

  async unknownList() {
    let data = await this.cache.unknown();
    if (!data) {
      data = await this.api.unknown();
      await this.cache.putUnknown(data);
    }
    return data.items;
  }

  /**
   * Loads chunks until the card is present (chat `scroll_to`). Order is by anchor year, so loading stops
   * once the last loaded card is past the target year; returns whether the card is loaded.
   */
  async ensureLoaded(id, anchorYear) {
    const has = () => this.items.some((c) => c.id === id);
    while (!has() && !this.done) {
      const last = this.items[this.items.length - 1];
      if (last && last.anchorYear > anchorYear) break;
      await this.loadNext();
    }
    return has();
  }
}
