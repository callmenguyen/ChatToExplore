// Chat panel state (ChatAgent §2, §5). Pure functions over the WebSocket events: no DOM, no network.
// Events from /ws/chat: history{messages}, status{text}, action{action, figureId, anchorYear}, answer{markdown, sources},
// busy{}, error{code, message}.

import { safeHttpUrl } from './detail-model.js';

export const BUSY_TEXT = 'Hệ thống đang bận, vui lòng thử lại';
export const LOST_TEXT = 'Mất kết nối với máy chủ trò chuyện.';
export const LOGIN_REQUIRED = 4401;

export function initialState() {
  return { messages: [], status: null, pending: false };
}

/** The browser sends {type:"ask", text}; the question appears at once and the input is locked. */
export function ask(state, text) {
  const question = text.trim();
  if (!question || state.pending) return state;
  return { messages: [...state.messages, { role: 'user', content: question }], status: null, pending: true };
}

/** Applies one server event. Returns the new state; side effects (scroll_to) are read with actionOf(). */
export function reduce(state, event) {
  switch (event?.type) {
    case 'history':
      return { ...state, messages: (event.messages ?? []).map((m) => ({ role: m.role, content: m.content })) };
    case 'status':
      return { ...state, status: event.text };
    case 'action':
      return state;
    case 'answer':
      return { messages: [...state.messages, { role: 'assistant', content: event.markdown, sources: safeSources(event.sources) }],
        status: null, pending: false };
    case 'busy':
      return { messages: [...state.messages, { role: 'error', content: BUSY_TEXT }], status: null, pending: false };
    case 'error':
      return { messages: [...state.messages, { role: 'error', content: event.message || 'Đã có lỗi xảy ra' }], status: null, pending: false };
    default:
      return state;
  }
}

/** The connection dropped: a pending question will not be answered on this socket. */
export function disconnected(state) {
  const messages = state.pending ? [...state.messages, { role: 'error', content: LOST_TEXT }] : state.messages;
  return { messages, status: null, pending: false };
}

/** {figureId, anchorYear} when the event asks the timeline to scroll, else null. */
export function actionOf(event) {
  if (event?.type !== 'action' || event.action !== 'scroll_to' || !Number.isInteger(event.figureId)) return null;
  return { figureId: event.figureId, anchorYear: Number.isInteger(event.anchorYear) ? event.anchorYear : null };
}

/** Only http(s) links with a title survive; anything else (javascript:, data:) is dropped. */
export function safeSources(sources) {
  if (!Array.isArray(sources)) return [];
  return sources.filter((s) => safeHttpUrl(s?.url)).map((s) => ({ title: String(s.title || s.url), url: safeHttpUrl(s.url) }));
}

/** ws:// or wss:// URL of the chat endpoint for the current page. */
export function chatUrl(location, contextPath) {
  const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${scheme}//${location.host}${contextPath}/ws/chat`;
}
