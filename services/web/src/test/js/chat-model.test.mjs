// Chat panel state (ChatAgent §2, §5): pure reducer over the WebSocket events.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { initialState, ask, reduce, disconnected, actionOf, safeSources, chatUrl, BUSY_TEXT, LOST_TEXT }
  from '../../main/webapp/static/js/chat-model.js';

test('CH-14 history fills the list', () => {
  const s = reduce(initialState(), { type: 'history', messages: [{ role: 'user', content: 'a' }, { role: 'assistant', content: 'b' }] });
  assert.deepEqual(s.messages, [{ role: 'user', content: 'a' }, { role: 'assistant', content: 'b' }]);
  assert.equal(s.pending, false);
});

test('ask locks the input until the answer; status shows progress, then clears', () => {
  let s = ask(initialState(), '  Trần Hưng Đạo là ai?  ');
  assert.deepEqual(s.messages.at(-1), { role: 'user', content: 'Trần Hưng Đạo là ai?' });
  assert.equal(s.pending, true);
  assert.equal(ask(s, 'nữa'), s, 'a second question while pending is ignored');
  assert.equal(ask(initialState(), '   ').messages.length, 0);
  s = reduce(s, { type: 'status', text: 'Đang tìm trong dữ liệu…' });
  assert.equal(s.status, 'Đang tìm trong dữ liệu…');
  s = reduce(s, { type: 'answer', markdown: '**Trần Hưng Đạo**', sources: [] });
  assert.deepEqual(s.messages.at(-1), { role: 'assistant', content: '**Trần Hưng Đạo**', sources: [] });
  assert.equal(s.status, null);
  assert.equal(s.pending, false);
});

test('CH-10/11 busy and errors become error bubbles and unlock the input', () => {
  const s1 = reduce(ask(initialState(), 'x'), { type: 'busy' });
  assert.deepEqual(s1.messages.at(-1), { role: 'error', content: BUSY_TEXT });
  assert.equal(BUSY_TEXT, 'Hệ thống đang bận, vui lòng thử lại');
  const s2 = reduce(ask(initialState(), 'x'), { type: 'error', code: 'unavailable', message: 'Chatbot tạm thời không khả dụng' });
  assert.deepEqual(s2.messages.at(-1), { role: 'error', content: 'Chatbot tạm thời không khả dụng' });
  assert.equal(s2.pending, false);
});

test('a dropped connection unlocks a pending question with a message', () => {
  const s = disconnected(ask(initialState(), 'x'));
  assert.deepEqual(s.messages.at(-1), { role: 'error', content: LOST_TEXT });
  assert.equal(disconnected(initialState()).messages.length, 0);
});

test('scroll_to actions are read only from well-formed action events', () => {
  assert.deepEqual(actionOf({ type: 'action', action: 'scroll_to', figureId: 42, anchorYear: 1228 }), { figureId: 42, anchorYear: 1228 });
  assert.deepEqual(actionOf({ type: 'action', action: 'scroll_to', figureId: 7, anchorYear: null }), { figureId: 7, anchorYear: null });
  assert.equal(actionOf({ type: 'action', action: 'delete', figureId: 7 }), null);
  assert.equal(actionOf({ type: 'action', action: 'scroll_to', figureId: '7' }), null);
  assert.equal(actionOf({ type: 'status', text: 'x' }), null);
});

test('only http(s) sources are kept', () => {
  assert.deepEqual(safeSources([{ title: 'W', url: 'https://vi.wikipedia.org/wiki/X' }, { title: 'bad', url: 'javascript:alert(1)' },
    { url: 'http://a.vn' }, { title: 'x', url: 'not a url' }]),
  [{ title: 'W', url: 'https://vi.wikipedia.org/wiki/X' }, { title: 'http://a.vn', url: 'http://a.vn' }]);
  assert.deepEqual(safeSources(undefined), []);
});

test('chat URL follows the page scheme and context path', () => {
  assert.equal(chatUrl({ protocol: 'http:', host: 'localhost:8080' }, ''), 'ws://localhost:8080/ws/chat');
  assert.equal(chatUrl({ protocol: 'https:', host: 'a.vn' }, '/app'), 'wss://a.vn/app/ws/chat');
});
