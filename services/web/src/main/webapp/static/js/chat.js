// Chat panel (ChatAgent §2, §3.1): WebSocket /ws/chat, opened only for a logged-in user (CH-01).
// User text goes in through textContent; answers through renderMarkdown + DOMPurify (CH-16, CLAUDE.md).
import DOMPurify from '../vendor/dompurify/purify.es.js';
import { ALLOWED_TAGS, renderMarkdown } from './markdown.js';
import { initialState, ask, reduce, disconnected, actionOf, chatUrl, LOGIN_REQUIRED } from './chat-model.js';

const launcher = document.getElementById('chat-launcher');
const panel = document.getElementById('chat-panel');
const loggedIn = document.body.dataset.loggedIn === 'true';
const log = document.getElementById('chat-log');
const statusLine = document.getElementById('chat-status');
const form = document.getElementById('chat-form');
const input = document.getElementById('chat-input');
const sendButton = form?.querySelector('button[type="submit"]');
const retry = document.getElementById('chat-retry');

let state = initialState();
let socket = null;

function bubble(message) {
  const li = document.createElement('li');
  li.className = `chat__msg chat__msg--${message.role}`;
  if (message.role === 'assistant') {
    const body = document.createElement('div');
    body.className = 'chat__md';
    body.innerHTML = DOMPurify.sanitize(renderMarkdown(message.content), { ALLOWED_TAGS, ALLOWED_ATTR: [] });
    li.append(body);
    if (message.sources?.length) {
      const label = document.createElement('p');
      label.className = 'chat__sources-label';
      label.textContent = 'Nguồn trên web:';
      const list = document.createElement('ul');
      list.className = 'chat__sources';
      for (const s of message.sources) {
        const a = document.createElement('a');
        a.href = s.url;
        a.textContent = s.title;
        a.target = '_blank';
        a.rel = 'noopener noreferrer';
        const item = document.createElement('li');
        item.append(a);
        list.append(item);
      }
      li.append(label, list);
    }
  } else {
    li.textContent = message.content;
    if (message.role === 'error') li.setAttribute('role', 'alert');
  }
  return li;
}

function render() {
  log.replaceChildren(...state.messages.map(bubble));
  if (!state.messages.length) {
    const empty = document.createElement('li');
    empty.className = 'chat__empty';
    empty.textContent = 'Hỏi về một vị vua, chúa hay danh nhân. Ví dụ: “Trần Hưng Đạo là ai?”';
    log.append(empty);
  }
  statusLine.textContent = state.status ?? '';
  input.disabled = state.pending || !socket;
  sendButton.disabled = state.pending || !socket;
  log.scrollTop = log.scrollHeight;
}

function connect() {
  retry.hidden = true;
  const ws = new WebSocket(chatUrl(window.location, document.body.dataset.contextPath));
  ws.addEventListener('open', () => {
    socket = ws;
    render();
  });
  ws.addEventListener('message', (e) => {
    let event;
    try {
      event = JSON.parse(e.data);
    } catch {
      return;
    }
    state = reduce(state, event);
    const action = actionOf(event);
    if (action) window.chatToExplore?.scrollToFigure(action.figureId, action.anchorYear);
    render();
  });
  ws.addEventListener('close', (e) => {
    socket = null;
    state = disconnected(state);
    if (e.code === LOGIN_REQUIRED) {
      window.location.reload(); // the session expired: the page shows the login prompt again
      return;
    }
    retry.hidden = false;
    render();
  });
}

function openPanel() {
  panel.hidden = false;
  launcher.setAttribute('aria-expanded', 'true');
  if (loggedIn && !socket) {
    if (!log.hasChildNodes()) render();
    connect();
  }
  (input && !input.disabled ? input : panel.querySelector('a, button.chat__close')).focus();
}

function closePanel() {
  panel.hidden = true;
  launcher.setAttribute('aria-expanded', 'false');
  launcher.focus();
}

launcher.addEventListener('click', () => (panel.hidden ? openPanel() : closePanel()));
document.getElementById('chat-close').addEventListener('click', closePanel);
panel.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    e.stopPropagation();
    closePanel();
  }
});

if (loggedIn) {
  retry.addEventListener('click', connect);
  form.addEventListener('submit', (e) => {
    e.preventDefault();
    const next = ask(state, input.value);
    if (next === state || !socket) return;
    socket.send(JSON.stringify({ type: 'ask', text: next.messages.at(-1).content }));
    state = next;
    input.value = '';
    render();
  });
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      form.requestSubmit();
    }
  });
}
