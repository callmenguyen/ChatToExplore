// Year display rules (Timeline.md §4). Pure functions: no DOM, tested with node --test.

/** 1225 → "1225"; -2879 → "2879 TCN"; null → "?". */
export function formatYear(year) {
  if (year === null || year === undefined) return '?';
  return year < 0 ? `${-year} TCN` : String(year);
}

const ROMAN = [[1000, 'M'], [900, 'CM'], [500, 'D'], [400, 'CD'], [100, 'C'], [90, 'XC'], [50, 'L'], [40, 'XL'], [10, 'X'], [9, 'IX'], [5, 'V'], [4, 'IV'], [1, 'I']];

export function toRoman(n) {
  let out = '';
  for (const [value, symbol] of ROMAN) {
    while (n >= value) { out += symbol; n -= value; }
  }
  return out;
}

/** Inverse of the crawler's century estimate: c > 0 → (c-1)*100+30, c < 0 → c*100+30. */
export function centuryOfEstimate(estimate) {
  return estimate > 0 ? Math.floor((estimate - 30) / 100) + 1 : Math.round((estimate - 30) / 100);
}

function centuryLabel(century) {
  return century < 0 ? `Thế kỷ ${toRoman(-century)} TCN` : `Thế kỷ ${toRoman(century)}`;
}

function birthPart(p) {
  if (p.birthYear !== null && p.birthYear !== undefined) {
    return (p.yearPrecision === 'circa' ? 'khoảng ' : '') + formatYear(p.birthYear);
  }
  if (p.yearPrecision === 'century') {
    // A figure's anchor year is its birth estimate; a ruler's anchor is the reign start, so only the
    // detail payload (birthYearEstimated) can name a ruler's birth century.
    const estimate = p.birthYearEstimated ?? (p.kind === 'figure' ? p.anchorYear : null);
    if (estimate !== null && estimate !== undefined) return centuryLabel(centuryOfEstimate(estimate));
  }
  return '?';
}

/** "Sinh 1218 – mất 1277" (ruler) / "1228 – 1300" (figure); null when nothing is known. */
export function lifeText(p) {
  const birth = birthPart(p);
  const death = formatYear(p.deathYear);
  if (birth === '?' && death === '?') return null;
  return p.kind === 'ruler' ? `Sinh ${birth} – mất ${death}` : `${birth} – ${death}`;
}

/** "Trị vì: 1225 – 1258"; the source text is kept, only dashes get spaces. */
export function reignText(p) {
  if (!p.reignText) return null;
  return `Trị vì: ${p.reignText.replace(/\s*–\s*/g, ' – ')}`;
}
