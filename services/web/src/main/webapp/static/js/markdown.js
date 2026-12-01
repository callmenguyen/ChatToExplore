// Markdown subset used by the dataset's detail text (headings, paragraphs, lists, bold, italic) → HTML.
// Every character of the source is escaped; only the tags below are emitted, without attributes (FD-07).
// The caller still passes the result through DOMPurify (CLAUDE.md: every Markdown render goes through it).

export const ALLOWED_TAGS = ['h3', 'h4', 'h5', 'h6', 'p', 'ul', 'ol', 'li', 'strong', 'em'];

const ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

export function escapeHtml(text) {
  return text.replace(/[&<>"']/g, (c) => ESCAPES[c]);
}

function inline(text) {
  return escapeHtml(text)
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/(^|[^*])\*([^*\s][^*]*?)\*(?!\*)/g, '$1<em>$2</em>');
}

export function renderMarkdown(source) {
  if (!source) return '';
  const out = [];
  let paragraph = [];
  let list = null; // { tag, items }
  const flush = () => {
    if (paragraph.length) out.push(`<p>${inline(paragraph.join(' '))}</p>`);
    if (list) out.push(`<${list.tag}>${list.items.map((i) => `<li>${inline(i)}</li>`).join('')}</${list.tag}>`);
    paragraph = [];
    list = null;
  };
  for (const raw of source.split(/\r?\n/)) {
    const line = raw.trim();
    let m;
    if (!line) {
      flush();
    } else if ((m = /^(#{1,5})\s+(.*)$/.exec(line))) {
      flush();
      const level = Math.min(Math.max(m[1].length + 1, 3), 6); // the pane's name is the h2
      out.push(`<h${level}>${inline(m[2])}</h${level}>`);
    } else if ((m = /^(?:[-*]|(\d+)\.)\s+(.*)$/.exec(line))) {
      const tag = m[1] ? 'ol' : 'ul';
      if (paragraph.length || (list && list.tag !== tag)) flush();
      list ??= { tag, items: [] };
      list.items.push(m[2]);
    } else {
      if (list) flush();
      paragraph.push(line);
    }
  }
  flush();
  return out.join('\n');
}
