// Top-bar name search (Timeline.md §3.4): pure helpers, no DOM, tested with node --test.
import { lifeText, reignText } from './years.js';

/** What the server matches: NFC (macOS may type NFD), trimmed, single spaces. */
export function normalizeQuery(raw) {
  return raw.normalize('NFC').trim().replace(/\s+/g, ' ');
}

/** Second line of a result: kind, then the same years the card shows (an estimated year is never shown). */
export function resultMeta(card) {
  const kind = card.kind === 'ruler' ? 'Nguyên thủ' : 'Danh nhân';
  let when = card.kind === 'ruler' ? reignText(card) : lifeText(card);
  if (!when && card.legendary) when = 'Truyền thuyết';
  if (!when && (card.anchorYear === null || card.anchorYear === undefined)) when = 'Chưa rõ thời điểm';
  return when ? `${kind} · ${when}` : kind;
}

/** Arrow-key move through `count` options; -1 means none is active. */
export function moveIndex(current, count, delta) {
  if (!count) return -1;
  if (current < 0) return delta > 0 ? 0 : count - 1;
  return (current + delta + count) % count;
}

/** Wraps an async lookup so only the answer to the newest call counts; older answers resolve as { stale: true }. */
export function latestOnly(lookup) {
  let latest = 0;
  return async (query) => {
    const ticket = ++latest;
    const value = await lookup(query);
    return ticket === latest ? { stale: false, value } : { stale: true };
  };
}
