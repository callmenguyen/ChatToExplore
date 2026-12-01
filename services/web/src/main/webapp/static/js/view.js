// DOM rendering for timeline cards and the unknown list. Text goes through textContent only.
// Layout decisions (reign groups, year labels) come from timeline-model.js.
import { lifeText, reignText } from './years.js';
import { placeCard } from './timeline-model.js';

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

/** Round portrait, or nothing at all when there is no image (TL-15): the name takes the space. */
function portrait(card, host) {
  if (!card.imageThumbUrl) {
    host.classList.add('has-no-image');
    return null;
  }
  const img = el('img', 'portrait');
  img.src = card.imageThumbUrl;
  img.alt = card.name;
  img.loading = 'lazy';
  img.decoding = 'async';
  img.addEventListener('error', () => {
    img.remove();
    host.classList.add('has-no-image');
  }, { once: true });
  return img;
}

function openable(node, card) {
  node.tabIndex = 0;
  node.dataset.figureId = card.id;
  node.setAttribute('role', 'button');
  node.setAttribute('aria-label', `${card.name}, mở chi tiết`);
}

function rulerCard(card) {
  const article = el('article', 'card card--ruler');
  openable(article, card);
  const body = el('div', 'card__body');
  body.append(el('span', 'card__kind', `Nguyên thủ · ${card.title ?? ''}`.replace(/ · $/, '')));
  const name = el('h3', 'card__name', card.name);
  if (card.legendary) name.append(el('span', 'badge-legendary', 'Truyền thuyết'));
  body.append(name);
  const reign = reignText(card);
  if (reign) body.append(el('p', 'card__reign', reign));
  const life = lifeText(card);
  if (life) body.append(el('p', 'card__years', life));
  if (card.shortInfo) body.append(el('p', 'card__info', card.shortInfo));
  const img = portrait(card, article);
  if (img) article.append(img);
  article.append(body);
  return article;
}

/** Minimal figure card: portrait + name; years and short info are revealed on hover/focus (TL-16). */
function figureCard(card) {
  const article = el('article', 'card card--figure');
  openable(article, card);
  const img = portrait(card, article);
  if (img) article.append(img);
  const name = el('h3', 'card__name', card.name);
  if (card.legendary) name.append(el('span', 'badge-legendary', 'Truyền thuyết'));
  const more = el('div', 'card__more');
  const inner = el('div', 'card__more-inner');
  const life = lifeText(card);
  if (life) inner.append(el('p', 'card__years', life));
  if (card.shortInfo) inner.append(el('p', 'card__info', card.shortInfo));
  more.append(inner);
  article.append(name, more);
  return article;
}

export function renderCard(card) {
  return card.kind === 'ruler' ? rulerCard(card) : figureCard(card);
}

/** Appends cards to the track in server order; returns the new entries (for the reveal effect). */
export function appendCards(track, cards, layout) {
  const fragment = document.createDocumentFragment();
  const added = [];
  for (const card of cards) {
    const place = placeCard(card, layout);
    const entry = el('li', `entry entry--${place.kind}${place.inReign ? ' entry--in-reign' : ''}`);
    entry.dataset.year = card.anchorYear;
    if (place.rulerName) entry.dataset.ruler = place.rulerName;
    if (place.yearLabel) {
      entry.classList.add('entry--new-year');
      entry.append(el('span', 'entry__year', place.yearLabel));
    }
    entry.append(renderCard(card));
    fragment.append(entry);
    added.push(entry);
  }
  track.append(fragment);
  return added;
}

/** "Chưa rõ thời điểm": small cards joined like a stack of notifications (TL-19). */
export function renderUnknown(list, cards) {
  list.replaceChildren(...cards.map((card, i) => {
    const li = el('li');
    li.style.setProperty('--i', Math.min(i, 12)); // stack cascade order
    const button = el('button', 'unknown-item');
    button.type = 'button';
    button.dataset.figureId = card.id;
    button.setAttribute('aria-label', `${card.name}, mở chi tiết`);
    const img = portrait(card, button);
    if (img) button.append(img);
    const text = el('span', 'unknown-item__text');
    text.append(el('span', 'unknown-item__name', card.name));
    const meta = card.kind === 'ruler' ? card.title : card.shortInfo;
    if (meta) text.append(el('span', 'unknown-item__meta', meta));
    button.append(text);
    li.append(button);
    return li;
  }));
}
