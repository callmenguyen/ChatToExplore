// Top-bar name search (Timeline.md §3.4): a button opens a combobox; choosing a result hands the card to onChoose.
// Text goes through textContent only.
import { latestOnly, moveIndex, normalizeQuery, resultMeta } from './search-model.js';

const TYPING_PAUSE_MS = 180; // wait for a pause in typing instead of one request per keystroke

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

export function createSearch({ toggle, panel, input, list, status, search, onChoose }) {
  const lookup = latestOnly(search);
  let results = [];
  let active = -1;
  let timer;

  function setStatus(text) {
    status.textContent = text;
    status.hidden = !text;
  }

  function setActive(index) {
    active = index;
    [...list.children].forEach((li, i) => li.setAttribute('aria-selected', String(i === active)));
    if (active < 0) {
      input.removeAttribute('aria-activedescendant');
      return;
    }
    const li = list.children[active];
    input.setAttribute('aria-activedescendant', li.id);
    li.scrollIntoView({ block: 'nearest' });
  }

  function render(items, query) {
    results = items;
    list.replaceChildren(...items.map((card, i) => {
      const li = el('li', `search__option search__option--${card.kind}`);
      li.id = `search-option-${card.id}`;
      li.setAttribute('role', 'option');
      li.dataset.index = i;
      if (card.imageThumbUrl) {
        const img = el('img', 'search__thumb');
        img.src = card.imageThumbUrl;
        img.alt = '';
        img.loading = 'lazy';
        img.addEventListener('error', () => img.replaceWith(el('span', 'search__thumb search__thumb--empty')), { once: true });
        li.append(img);
      } else {
        li.append(el('span', 'search__thumb search__thumb--empty'));
      }
      const text = el('span', 'search__text');
      text.append(el('span', 'search__name', card.name), el('span', 'search__meta', resultMeta(card)));
      li.append(text);
      return li;
    }));
    const expanded = items.length > 0;
    input.setAttribute('aria-expanded', String(expanded));
    list.hidden = !expanded;
    setActive(expanded ? 0 : -1);
    setStatus(expanded ? '' : `Không tìm thấy "${query}". Thử tên khác, gõ không dấu, hoặc hỏi chatbot.`);
  }

  async function run() {
    const query = normalizeQuery(input.value);
    if (!query) {
      results = [];
      list.replaceChildren();
      list.hidden = true;
      input.setAttribute('aria-expanded', 'false');
      setActive(-1);
      setStatus('');
      return;
    }
    setStatus('Đang tìm…');
    try {
      const answer = await lookup(query);
      if (!answer.stale) render(answer.value.items, query);
    } catch (error) {
      results = [];
      list.replaceChildren();
      list.hidden = true;
      input.setAttribute('aria-expanded', 'false');
      setStatus(`Không tìm được: ${error.message}`);
    }
  }

  function open() {
    panel.hidden = false;
    toggle.setAttribute('aria-expanded', 'true');
    input.focus();
    input.select();
  }

  function close({ restoreFocus = true } = {}) {
    if (panel.hidden) return;
    panel.hidden = true;
    toggle.setAttribute('aria-expanded', 'false');
    if (restoreFocus) toggle.focus();
  }

  function choose(index) {
    const card = results[index];
    if (!card) return;
    close({ restoreFocus: false });
    onChoose(card);
  }

  toggle.addEventListener('click', () => (panel.hidden ? open() : close()));
  input.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(run, TYPING_PAUSE_MS);
  });
  input.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      setActive(moveIndex(active, results.length, e.key === 'ArrowDown' ? 1 : -1));
    } else if (e.key === 'Enter') {
      e.preventDefault();
      choose(active);
    } else if (e.key === 'Escape') {
      e.stopPropagation(); // Escape here closes only the search, not the detail pane behind it
      close();
    }
  });
  list.addEventListener('mousedown', (e) => e.preventDefault()); // keep focus in the input
  list.addEventListener('click', (e) => {
    const li = e.target.closest('[role="option"]');
    if (li) choose(Number(li.dataset.index));
  });
  document.addEventListener('pointerdown', (e) => {
    if (!panel.hidden && !panel.contains(e.target) && !toggle.contains(e.target)) close({ restoreFocus: false });
  });
  document.addEventListener('keydown', (e) => {
    const typing = e.target.closest?.('input, textarea, select, [contenteditable="true"]');
    if (e.key === '/' && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) {
      e.preventDefault();
      open();
    }
  });

  return { open, close };
}
