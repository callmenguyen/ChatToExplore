// DOM rendering for timeline cards and the unknown list. Text goes through textContent only.
import { formatYear, lifeText, reignText } from './years.js';

const SVG_NS = 'http://www.w3.org/2000/svg';

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

function placeholder() {
  // neutral bust silhouette for cards without a Commons image (TL-15)
  const box = el('div', 'card__thumb card__thumb--empty');
  box.setAttribute('aria-hidden', 'true');
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('fill', 'currentColor');
  const path = document.createElementNS(SVG_NS, 'path');
  path.setAttribute('d', 'M12 12a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9Zm0 2c-4.4 0-8 2.5-8 5.6V21h16v-1.4c0-3.1-3.6-5.6-8-5.6Z');
  svg.append(path);
  box.append(svg);
  return box;
}

function thumb(card) {
  if (!card.imageThumbUrl) return placeholder();
  const img = el('img', 'card__thumb');
  img.src = card.imageThumbUrl;
  img.alt = card.name;
  img.loading = 'lazy';
  img.decoding = 'async';
  img.addEventListener('error', () => img.replaceWith(placeholder()), { once: true });
  return img;
}

export function renderCard(card) {
  const ruler = card.kind === 'ruler';
  const article = el('article', ruler ? 'card card--ruler' : 'card card--figure');
  article.tabIndex = 0;
  article.dataset.figureId = card.id;
  article.setAttribute('role', 'button');
  article.setAttribute('aria-label', `${card.name}, mở chi tiết`);

  const body = el('div', 'card__body');
  body.append(el('span', 'card__kind', ruler ? `Nguyên thủ · ${card.title ?? ''}`.replace(/ · $/, '') : 'Danh nhân'));
  const name = el('h3', 'card__name', card.name);
  if (card.legendary) name.append(el('span', 'badge-legendary', 'Truyền thuyết'));
  body.append(name);
  const reign = ruler ? reignText(card) : null;
  if (reign) body.append(el('p', 'card__reign', reign));
  const life = lifeText(card);
  if (life) body.append(el('p', 'card__years', life));
  if (card.shortInfo) body.append(el('p', 'card__info', card.shortInfo));

  article.append(thumb(card), body);
  return article;
}

/** Appends cards to the track; a year label (and axis dot) starts each new anchor year. */
export function appendCards(track, cards, state) {
  const fragment = document.createDocumentFragment();
  for (const card of cards) {
    const entry = el('li', 'entry');
    if (card.anchorYear !== state.lastYear) {
      entry.append(el('span', 'entry__year', formatYear(card.anchorYear)));
      state.lastYear = card.anchorYear;
    }
    entry.append(renderCard(card));
    fragment.append(entry);
  }
  track.append(fragment);
}

export function renderUnknown(list, cards) {
  list.replaceChildren(...cards.map((card) => {
    const li = el('li');
    const button = el('button', 'unknown-item');
    button.type = 'button';
    button.dataset.figureId = card.id;
    button.append(el('span', 'unknown-item__name', card.name));
    const meta = card.kind === 'ruler' ? card.title : card.shortInfo;
    if (meta) button.append(el('span', 'unknown-item__meta', meta));
    li.append(button);
    return li;
  }));
}
