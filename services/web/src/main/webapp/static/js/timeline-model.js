// Timeline layout decisions (Timeline.md §2): pure functions, no DOM.
import { formatYear } from './years.js';

export function initialLayout() {
  return { lastYear: undefined, lanes: [], reigns: [] };
}

/** First lane free before `start` (its last reign ended earlier); the lane then holds the reign until `end`. */
function takeLane(lanes, start, end) {
  let lane = lanes.findIndex((busyUntil) => busyUntil < start);
  if (lane === -1) lane = lanes.length;
  lanes[lane] = end;
  return lane;
}

/**
 * Where a card goes, in server order. Every card stands alone; the vertical gap above it follows time
 * (gapYears = years since the previous card, 0 for the first). A year label starts each new anchor year.
 * Each ruler gets a reign line (sub-timeline) in a lane, from reign start to reign end; overlapping reigns get
 * different lanes. A figure born during a reign is pinned to that reign's line (the latest reign to have begun
 * when several overlap).
 * Returns { kind, yearLabel, gapYears, lane, hostId, reignEnd } and advances the layout state.
 */
export function placeCard(card, layout) {
  const ruler = card.kind === 'ruler';
  const year = card.anchorYear;
  const yearLabel = year !== layout.lastYear ? formatYear(year) : null;
  const gapYears = layout.lastYear === undefined ? 0 : year - layout.lastYear;
  layout.lastYear = year;
  layout.reigns = layout.reigns.filter((r) => r.end >= year);
  let lane = null;
  let hostId = null;
  let reignEnd = null;
  if (ruler) {
    reignEnd = Math.max(card.reignEnd ?? year, year);
    lane = takeLane(layout.lanes, year, reignEnd);
    hostId = card.id;
    layout.reigns.push({ id: card.id, start: year, end: reignEnd, lane });
  } else {
    const host = layout.reigns.filter((r) => r.start <= year).at(-1);
    if (host) ({ lane, id: hostId } = host);
  }
  return { kind: ruler ? 'ruler' : 'figure', yearLabel, gapYears, lane, hostId, reignEnd };
}

/**
 * Vertical position of a year, from the cards' boxes [{ year, top, bottom }] in order: inside the gap between two
 * cards it is interpolated (gaps are proportional to years); past the last loaded card it stays at its bottom.
 */
export function yearToY(points, year) {
  if (!points.length) return 0;
  const i = lastAtOrAbove(points.map((p) => p.year), year);
  if (i < 0) return points[0].top;
  const a = points[i];
  const b = points[i + 1];
  if (!b) return a.bottom;
  return a.bottom + ((year - a.year) / (b.year - a.year)) * (b.top - a.bottom);
}

/** Inverse of yearToY: the year at a vertical position (inside a card: that card's year; in a gap: interpolated). */
export function yToYear(points, y) {
  if (!points.length) return null;
  const i = lastAtOrAbove(points.map((p) => p.top), y);
  if (i < 0) return points[0].year;
  const a = points[i];
  const b = points[i + 1];
  if (y <= a.bottom || !b) return a.year;
  return a.year + ((y - a.bottom) / (b.top - a.bottom)) * (b.year - a.year);
}

/** Reigns in progress in a year ([{ name, start, end }]), oldest first; empty between reigns. */
export function reignsAt(reigns, year) {
  if (year === null) return [];
  return reigns.filter((r) => r.start <= year && year <= r.end).sort((x, y) => x.start - y.start);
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
