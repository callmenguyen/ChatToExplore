// FD-07: detail text is Markdown from the dataset; raw HTML in it must come out inert. renderMarkdown escapes
// everything and only emits its own tags; DOMPurify then runs on the result in the browser (defense in depth).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { renderMarkdown, ALLOWED_TAGS } from '../../main/webapp/static/js/markdown.js';

const tagsIn = (html) => [...html.matchAll(/<\/?([a-zA-Z0-9]+)/g)].map((m) => m[1].toLowerCase());

test('FD-07 script tags and inline event handlers are escaped, never emitted', () => {
  const html = renderMarkdown('Mở đầu <script>alert(1)</script>\n\n<img src=x onerror="alert(2)">\n\n## Tiêu đề <b onmouseover=x>đậm</b>');
  assert.ok(!/<script/i.test(html) && !/<img/i.test(html) && !/<b /i.test(html), html);
  assert.ok(html.includes('&lt;script&gt;alert(1)&lt;/script&gt;'));
  assert.ok(html.includes('&lt;img src=x onerror=&quot;alert(2)&quot;&gt;'));
  assert.ok(tagsIn(html).every((t) => ALLOWED_TAGS.includes(t)), tagsIn(html).join(','));
  assert.ok(!/<[^>]+\s[a-z]+=/i.test(html), 'no attributes on any emitted tag');
});

test('headings shift one level down inside the pane (the name is the h2)', () => {
  assert.equal(renderMarkdown('## Thân thế\n\n### Tuổi trẻ'), '<h3>Thân thế</h3>\n<h4>Tuổi trẻ</h4>');
});

test('paragraphs join wrapped lines; blank lines split them', () => {
  assert.equal(renderMarkdown('Dòng một\ndòng hai\n\nĐoạn mới'), '<p>Dòng một dòng hai</p>\n<p>Đoạn mới</p>');
});

test('bullet and numbered lists', () => {
  assert.equal(renderMarkdown('- Một\n* Hai\n\n1. Đầu\n2. Sau'),
    '<ul><li>Một</li><li>Hai</li></ul>\n<ol><li>Đầu</li><li>Sau</li></ol>');
});

test('bold and italic; ampersands and quotes stay text', () => {
  assert.equal(renderMarkdown('**Lý** & *Trần* "x"'), '<p><strong>Lý</strong> &amp; <em>Trần</em> &quot;x&quot;</p>');
});

test('empty or missing text renders nothing', () => {
  assert.equal(renderMarkdown(''), '');
  assert.equal(renderMarkdown(null), '');
});
