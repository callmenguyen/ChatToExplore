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

/**
 * A card is a portrait and a name, for rulers and figures alike; a ruler card is larger and ringed in lacquer.
 * Title, reign, life years and short info open on hover or focus (TL-16); click/Enter opens the detail pane.
 */
export function renderCard(card) {
  const ruler = card.kind === 'ruler';
  const article = el('article', ruler ? 'card card--ruler' : 'card card--figure');
  openable(article, card);
  const img = portrait(card, article);
  if (img) article.append(img);
  article.append(el('h3', 'card__name', card.name));
  if (card.legendary) article.append(el('span', 'badge-legendary', 'Truyền thuyết'));
  const inner = el('div', 'card__more-inner');
  if (ruler) inner.append(el('span', 'card__kind', `Nguyên thủ · ${card.title ?? ''}`.replace(/ · $/, '')));
  const reign = ruler ? reignText(card) : null;
  if (reign) inner.append(el('p', 'card__reign', reign));
  const life = lifeText(card);
  if (life) inner.append(el('p', 'card__years', life));
  if (card.shortInfo) inner.append(el('p', 'card__info', card.shortInfo));
  const more = el('div', 'card__more');
  more.append(inner);
  article.append(more);
  return article;
}

/** Appends cards to the track in server order; returns the new entries (for the reveal effect). */
export function appendCards(track, cards, layout) {
  const fragment = document.createDocumentFragment();
  const added = [];
  for (const card of cards) {
    const place = placeCard(card, layout);
    const entry = el('li', `entry entry--${place.kind}`);
    entry.dataset.year = card.anchorYear;
    entry.style.setProperty('--gap-years', place.gapYears); // gap above follows time (TL-17)
    if (place.lane !== null) { // pinned to a reign line (sub-timeline)
      entry.classList.add('entry--on-reign');
      entry.style.setProperty('--lane', place.lane);
      entry.dataset.reignId = place.hostId;
    }
    if (place.kind === 'ruler') entry.dataset.reignEnd = place.reignEnd;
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

/** "Chưa rõ thời điểm" (TL-19): the same cards, as children of the "Chưa rõ thời điểm" card. */
export function renderUnknown(list, cards) {
  list.replaceChildren(...cards.map((card, i) => {
    const li = el('li', `unknown-node unknown-node--${card.kind}`);
    li.style.setProperty('--i', Math.min(i, 12)); // cascade order when the children open
    li.append(renderCard(card));
    return li;
  }));
}
