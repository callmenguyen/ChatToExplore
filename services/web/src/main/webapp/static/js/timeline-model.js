// Timeline layout decisions (Timeline.md §2): pure functions, no DOM.
import { formatYear } from './years.js';

export function initialLayout() {
  return { lastYear: undefined, ruler: null };
}

/**
 * Where a card goes, in server order. A figure after a ruler card is drawn inside that ruler's reign group
 * (smaller, indented, on the reign rail); a year label starts each new anchor year.
 * Returns { kind, inReign, yearLabel, rulerName } and advances the layout state.
 */
export function placeCard(card, layout) {
  const ruler = card.kind === 'ruler';
  const yearLabel = card.anchorYear !== layout.lastYear ? formatYear(card.anchorYear) : null;
  layout.lastYear = card.anchorYear;
  if (ruler) layout.ruler = { id: card.id, name: card.name };
  return {
    kind: ruler ? 'ruler' : 'figure',
    inReign: !ruler && layout.ruler !== null,
    yearLabel,
    rulerName: layout.ruler?.name ?? null,
  };
}

/** Index of the last offset ≤ y in an ascending list (−1 when y is above all of them). Binary search. */
export function lastAtOrAbove(offsets, y) {
  let lo = 0;
  let hi = offsets.length - 1;
  let found = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (offsets[mid] <= y) {
      found = mid;
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return found;
}

/** How far the filled axis reaches: the reading line relative to the track, clamped to the track. */
export function axisFill(trackTop, trackHeight, readingLine) {
  return Math.min(Math.max(readingLine - trackTop, 0), trackHeight);
}
