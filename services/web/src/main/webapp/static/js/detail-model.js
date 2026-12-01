// What the detail pane shows (FigureDetail §2, §4). Pure functions over the FigureDTO: no DOM.
import { formatYear } from './years.js';

export function kindLine(p) {
  const kind = p.kind === 'ruler' ? 'Nguyên thủ' : 'Danh nhân';
  return p.title ? `${kind} · ${p.title}` : kind;
}

/** An estimated birth year is placement data: shown only as a labelled estimate (FD-06). */
export function estimateNote(p) {
  if (p.yearPrecision !== 'estimated' || p.birthYearEstimated === null || p.birthYearEstimated === undefined) return null;
  return `Năm sinh ước tính: khoảng ${formatYear(p.birthYearEstimated)} (dùng để xếp trên dòng thời gian)`;
}

export function safeHttpUrl(url) {
  if (typeof url !== 'string') return null;
  const u = url.trim();
  return /^https?:\/\/[^\s"'<>]+$/i.test(u) ? u : null;
}

/** "Ảnh: <author>, <license>, Wikimedia Commons" linking to the file page (FD-08). */
export function attribution(p) {
  if (!p.imageUrl) return null;
  return {
    text: `Ảnh: ${p.imageAuthor || 'Không rõ tác giả'}, ${p.imageLicense || 'Không rõ giấy phép'}, Wikimedia Commons`,
    href: safeHttpUrl(p.imageSourceUrl),
  };
}

const present = ([, value]) => value !== null && value !== undefined && String(value).trim() !== '';

/** Rows right under the name (spec order): other names, birth name. */
export function aliasRows(p) {
  return [['Tên khác', p.otherNames], ['Tên khai sinh', p.birthName]].filter(present);
}

/** Rows after the years and reign: dynasty, period, field, hometown. */
export function contextRows(p) {
  return [['Triều đại', p.dynasty], ['Thời kỳ', p.period], ['Lĩnh vực', p.category], ['Quê quán', p.hometown]].filter(present);
}

export function sourceLinks(p) {
  const links = [];
  const wiki = safeHttpUrl(p.wikiUrl);
  if (wiki) links.push({ label: 'Wikipedia', href: wiki });
  if (typeof p.wikidataId === 'string' && /^Q\d+$/.test(p.wikidataId)) {
    links.push({ label: 'Wikidata', href: `https://www.wikidata.org/wiki/${p.wikidataId}` });
  }
  return links;
}
