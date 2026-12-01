// Timeline page bootstrap (Timeline.md §3, FigureDetail §3). Public API for the chat: window.chatToExplore.scrollToFigure().
import { createApi } from './api.js';
import { openStore } from './idb-store.js';
import { TimelineFeed, VersionedCache } from './feed.js';
import { appendCards, renderUnknown } from './view.js';
import { createDetailPane } from './detail.js';
import { initialLayout } from './timeline-model.js';
import { createTimelineFx } from './timeline-fx.js';

const body = document.body;
const track = document.getElementById('track');
const statusBox = document.getElementById('timeline-status');
const sentinel = document.getElementById('sentinel');
const unknownList = document.getElementById('unknown-list');
const unknownCount = document.getElementById('unknown-count');
const sidebar = document.getElementById('sidebar');
const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

const feed = new TimelineFeed({
  api: createApi(body.dataset.contextPath),
  cache: new VersionedCache(await openStore()),
  chunkSize: Number(body.dataset.chunkSize),
});
const renderState = initialLayout();
const fx = createTimelineFx({ track, chip: document.getElementById('reading-chip'), reduceMotion });
const layoutRoot = document.querySelector('.layout');
const mobile = window.matchMedia('(max-width: 768px)');
const UNKNOWN_HIDDEN_KEY = 'chatToExplore.unknownHidden';
let unknownItems = [];
const detail = createDetailPane({
  root: document.getElementById('detail'),
  body: document.getElementById('detail-body'),
  layout: document.querySelector('.layout'),
  closeButton: document.getElementById('detail-close'),
  loadFigure: (id) => feed.figure(id),
});
let observer;
let loading = false;
let failed = false; // after an error only "Thử lại" loads again (no automatic retry loop)

function showSkeletons(count) {
  statusBox.replaceChildren(...Array.from({ length: count }, () => {
    const s = document.createElement('div');
    s.className = 'skeleton';
    s.setAttribute('aria-hidden', 'true');
    return s;
  }));
  statusBox.setAttribute('aria-busy', 'true');
}

function showMessage(text, isError = false) {
  statusBox.removeAttribute('aria-busy');
  const p = document.createElement('p');
  p.className = isError ? 'status status--error' : 'status';
  p.setAttribute('role', isError ? 'alert' : 'status');
  p.textContent = text;
  if (isError) {
    const retry = document.createElement('button');
    retry.type = 'button';
    retry.className = 'btn';
    retry.textContent = 'Thử lại';
    retry.addEventListener('click', () => loadMore({ retry: true }));
    p.append(retry);
  }
  statusBox.replaceChildren(p);
}

function nearBottom() {
  return sentinel.getBoundingClientRect().top < window.innerHeight * 2;
}

async function loadMore({ retry = false } = {}) {
  if (feed.done || loading || (failed && !retry)) return;
  loading = true;
  failed = false;
  showSkeletons(feed.items.length === 0 ? 3 : 1);
  try {
    const items = await feed.loadNext();
    if (items) fx.added(appendCards(track, items, renderState));
    if (feed.done) {
      showMessage(feed.items.length === 0 ? 'Chưa có dữ liệu.' : 'Hết danh sách.');
      observer?.disconnect();
    } else {
      statusBox.replaceChildren();
      statusBox.removeAttribute('aria-busy');
    }
  } catch (error) {
    failed = true;
    showMessage(`Không tải được thêm nhân vật: ${error.message}.`, true);
  } finally {
    loading = false;
  }
  // a tall screen may still show the sentinel: the observer does not fire again for it
  if (!failed && !feed.done && nearBottom()) requestAnimationFrame(() => loadMore());
}

function highlight(node) {
  node.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'center' });
  node.classList.add('is-highlighted');
  setTimeout(() => node.classList.remove('is-highlighted'), 2000);
}

/** Chat action scroll_to (Timeline.md §3.3, TL-12/13). Resolves to whether the card was found. */
async function scrollToFigure(figureId, anchorYear) {
  const id = Number(figureId);
  if (anchorYear === null || anchorYear === undefined) {
    const entry = unknownList.querySelector(`[data-figure-id="${id}"]`);
    if (!entry) return false;
    openSidebar();
    highlight(entry);
    return true;
  }
  while (loading) await new Promise((r) => setTimeout(r, 50));
  loading = true;
  let found;
  try {
    found = await feed.ensureLoaded(id, Number(anchorYear));
  } finally {
    loading = false;
  }
  if (found) {
    const rendered = new Set([...track.querySelectorAll('[data-figure-id]')].map((n) => Number(n.dataset.figureId)));
    fx.added(appendCards(track, feed.items.filter((c) => !rendered.has(c.id)), renderState));
    const card = track.querySelector(`[data-figure-id="${id}"]`);
    fx.show(card);
    highlight(card);
  }
  if (feed.done) showMessage('Hết danh sách.');
  return found;
}

function openFigure(id, opener) {
  const figureId = Number(id);
  const card = feed.items.find((c) => c.id === figureId) ?? unknownItems.find((c) => c.id === figureId);
  if (window.matchMedia('(max-width: 768px)').matches) closeSidebar(); // the pane covers the screen there
  detail.open(figureId, card, opener);
  document.dispatchEvent(new CustomEvent('figure:open', { detail: { id: figureId } }));
}

/** "Chưa rõ thời điểm" (TL-19): a toggled stack on the page background; an overlay sheet on phones. */
function setSidebar(open, { remember = false } = {}) {
  sidebar.classList.toggle('is-open', open);
  layoutRoot.classList.toggle('layout--unknown-hidden', !open);
  document.getElementById('sidebar-toggle').setAttribute('aria-expanded', String(open));
  if (remember && !mobile.matches) localStorage.setItem(UNKNOWN_HIDDEN_KEY, open ? '0' : '1');
}

function openSidebar() {
  setSidebar(true);
}

function closeSidebar() {
  setSidebar(false);
}

setSidebar(!mobile.matches && localStorage.getItem(UNKNOWN_HIDDEN_KEY) !== '1');
mobile.addEventListener('change', (e) => setSidebar(!e.matches && localStorage.getItem(UNKNOWN_HIDDEN_KEY) !== '1'));

document.getElementById('sidebar-toggle').addEventListener('click', () =>
  setSidebar(!sidebar.classList.contains('is-open'), { remember: true }));
document.getElementById('sidebar-close').addEventListener('click', () => setSidebar(false, { remember: true }));
document.addEventListener('keydown', (e) => {
  if (e.key !== 'Escape') return;
  if (detail.isOpen()) detail.close(); else if (mobile.matches) closeSidebar();
});

track.addEventListener('click', (e) => {
  const card = e.target.closest('[data-figure-id]');
  if (card) openFigure(card.dataset.figureId, card);
});
track.addEventListener('keydown', (e) => {
  const card = e.target.closest('[data-figure-id]');
  if (card && (e.key === 'Enter' || e.key === ' ')) {
    e.preventDefault();
    openFigure(card.dataset.figureId, card);
  }
});
unknownList.addEventListener('click', (e) => {
  const item = e.target.closest('[data-figure-id]');
  if (item) openFigure(item.dataset.figureId, item);
});

window.chatToExplore = { scrollToFigure };

async function start() {
  showSkeletons(3);
  try {
    await feed.start();
  } catch (error) {
    statusBox.replaceChildren();
    const p = document.createElement('p');
    p.className = 'status status--error';
    p.setAttribute('role', 'alert');
    p.textContent = `Không kết nối được máy chủ: ${error.message}.`;
    const retry = document.createElement('button');
    retry.type = 'button';
    retry.className = 'btn';
    retry.textContent = 'Thử lại';
    retry.addEventListener('click', start);
    p.append(retry);
    statusBox.replaceChildren(p);
    return;
  }
  await loadMore();
  // next chunk when the last card comes within one viewport of the bottom (Timeline.md §3.2)
  observer = new IntersectionObserver((entries) => {
    if (entries.some((e) => e.isIntersecting)) loadMore();
  }, { rootMargin: '0px 0px 100% 0px' });
  observer.observe(sentinel);
  feed.unknownList().then((items) => {
    unknownItems = items;
    renderUnknown(unknownList, items);
    unknownCount.textContent = String(items.length);
  }).catch((error) => {
    unknownList.replaceChildren();
    const li = document.createElement('li');
    li.className = 'status status--error';
    li.textContent = `Không tải được danh sách: ${error.message}.`;
    unknownList.append(li);
  });
}

start();
