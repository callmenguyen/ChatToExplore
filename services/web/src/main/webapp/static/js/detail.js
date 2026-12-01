// Detail pane (FigureDetail §2–3): opens at once with the card data, then fills from GET /api/figures/{id}.
// Text goes in through textContent; the Markdown detail through renderMarkdown + DOMPurify (FD-07).
import DOMPurify from '../vendor/dompurify/purify.es.js';
import { lifeText, reignText } from './years.js';
import { ALLOWED_TAGS, renderMarkdown } from './markdown.js';
import { aliasRows, attribution, contextRows, estimateNote, kindLine, safeHttpUrl, sourceLinks } from './detail-model.js';

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

function rows(list) {
  const dl = el('dl', 'detail__facts');
  for (const [label, value] of list) dl.append(el('dt', null, label), el('dd', null, value));
  return dl;
}

function link(text, href) {
  const a = el('a', 'detail__link', text);
  a.href = href;
  a.target = '_blank';
  a.rel = 'noopener noreferrer';
  return a;
}

function image(p, full) {
  const src = safeHttpUrl(full ? (p.imageUrl || p.imageThumbUrl) : p.imageThumbUrl);
  if (!src) return null;
  const figure = el('figure', 'detail__figure');
  const img = el('img', 'detail__image');
  img.src = src;
  img.alt = `Ảnh ${p.name}`;
  img.addEventListener('error', () => figure.remove());
  figure.append(img);
  const credit = full ? attribution(p) : null;
  if (credit) {
    const caption = el('figcaption', 'detail__credit');
    caption.append(credit.href ? link(credit.text, credit.href) : credit.text);
    figure.append(caption);
  }
  return figure;
}

/** stage: 'loading' (card data only), 'full', 'error' (card data + retry). */
function content(p, stage, retry) {
  const nodes = [];
  const figure = image(p, stage === 'full');
  if (figure) nodes.push(figure);
  const name = el('h2', 'detail__name', p.name);
  name.id = 'detail-name';
  name.tabIndex = -1;
  nodes.push(name);
  if (p.legendary) nodes.push(el('span', 'badge-legendary', 'Truyền thuyết'));
  const aliases = aliasRows(p);
  if (aliases.length) nodes.push(rows(aliases));
  nodes.push(el('p', p.kind === 'ruler' ? 'detail__kind detail__kind--ruler' : 'detail__kind', kindLine(p)));
  const life = lifeText(p);
  if (life) nodes.push(el('p', 'detail__years', life));
  const estimate = estimateNote(p);
  if (estimate) nodes.push(el('p', 'detail__note', estimate));
  const reign = reignText(p);
  if (reign) nodes.push(el('p', 'detail__reign', reign));
  const context = contextRows(p);
  if (context.length) nodes.push(rows(context));

  if (stage === 'loading') {
    if (p.shortInfo) nodes.push(el('p', 'detail__lead', p.shortInfo));
    const skeleton = el('div', 'detail__skeleton');
    skeleton.setAttribute('aria-hidden', 'true');
    nodes.push(skeleton);
  } else if (stage === 'error') {
    if (p.shortInfo) nodes.push(el('p', 'detail__lead', p.shortInfo));
    const box = el('p', 'status status--error detail__error', 'Không tải được thông tin.');
    box.setAttribute('role', 'alert');
    const button = el('button', 'btn', 'Thử lại');
    button.type = 'button';
    button.addEventListener('click', retry);
    box.append(button);
    nodes.push(box);
  } else {
    const prose = el('div', 'detail__prose');
    const html = renderMarkdown(p.detailMd);
    if (html) {
      prose.innerHTML = DOMPurify.sanitize(html, { ALLOWED_TAGS, ALLOWED_ATTR: [] });
    } else if (p.shortInfo) {
      prose.append(el('p', null, p.shortInfo));
    }
    nodes.push(prose);
    const sources = sourceLinks(p);
    if (sources.length) {
      const section = el('section', 'detail__sources');
      section.append(el('h3', null, 'Nguồn'));
      const list = el('ul');
      for (const s of sources) {
        const li = el('li');
        li.append(link(s.label, s.href));
        list.append(li);
      }
      section.append(list);
      nodes.push(section);
    }
  }
  return nodes;
}

/**
 * root: the pane; body: where content goes; layout: gets `layout--detail` while open.
 * loadFigure(id) → Promise<FigureDTO>, rejecting with error.status 404 for an unknown id.
 */
export function createDetailPane({ root, body, layout, closeButton, loadFigure }) {
  let current = null; // { id, card, opener }
  let request = 0;
  let pushedHistory = false;

  function show(nodes, { focus }) {
    const hadFocus = root.contains(document.activeElement);
    body.replaceChildren(...nodes);
    body.scrollTop = 0;
    if (focus || (hadFocus && !root.contains(document.activeElement))) {
      (body.querySelector('#detail-name') || body).focus();
    }
  }

  async function fill(id, card, focus) {
    const mine = ++request;
    show(card ? content(card, 'loading') : [el('div', 'detail__skeleton')], { focus });
    body.setAttribute('aria-busy', 'true');
    try {
      const figure = await loadFigure(id);
      if (mine !== request) return; // another card was opened meanwhile
      show(content(figure, 'full'), { focus: false });
    } catch (error) {
      if (mine !== request) return;
      if (error.status === 404) {
        show([el('p', 'status', 'Không tìm thấy danh nhân.')], { focus: false });
      } else if (card) {
        show(content(card, 'error', () => fill(id, card, false)), { focus: false });
      } else {
        show([el('p', 'status status--error', 'Không tải được thông tin.')], { focus: false });
      }
    } finally {
      if (mine === request) body.removeAttribute('aria-busy');
    }
  }

  function open(id, card, opener) {
    const wasOpen = isOpen();
    current = { id, card, opener: opener ?? current?.opener ?? null };
    root.hidden = false;
    layout.classList.add('layout--detail');
    if (!wasOpen) {
      history.pushState({ cteDetail: id }, '');
      pushedHistory = true;
    }
    fill(id, card, true);
  }

  function close({ fromHistory = false } = {}) {
    if (!isOpen()) return;
    request++;
    root.hidden = true;
    layout.classList.remove('layout--detail');
    const opener = current?.opener;
    current = null;
    if (pushedHistory && !fromHistory) history.back();
    pushedHistory = false;
    if (opener && opener.isConnected) opener.focus();
  }

  function isOpen() { return !root.hidden; }

  closeButton.addEventListener('click', () => close());
  window.addEventListener('popstate', () => { if (isOpen()) { pushedHistory = false; close({ fromHistory: true }); } });

  return { open, close, isOpen };
}
