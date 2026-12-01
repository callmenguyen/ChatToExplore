// Timeline layout (Timeline.md §2, TL-17/18): grouping under rulers, reading position, axis fill.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { initialLayout, placeCard, lastAtOrAbove, axisFill } from '../../main/webapp/static/js/timeline-model.js';

const r = (id, year, name) => ({ id, kind: 'ruler', anchorYear: year, name });
const f = (id, year, name) => ({ id, kind: 'figure', anchorYear: year, name });

test('TL-17 figures after a ruler are in that ruler\'s reign; a new ruler starts a new group', () => {
  const layout = initialLayout();
  const placed = [f(1, -300, 'A'), r(2, 1225, 'Trần Thái Tông'), f(3, 1228, 'Trần Hưng Đạo'), f(4, 1228, 'Trần Quang Khải'),
    r(5, 1258, 'Trần Thánh Tông'), r(6, 1258, 'X'), f(7, 1260, 'B')].map((c) => placeCard(c, layout));
  assert.deepEqual(placed.map((p) => [p.kind, p.inReign]), [['figure', false], ['ruler', false], ['figure', true],
    ['figure', true], ['ruler', false], ['ruler', false], ['figure', true]]);
  assert.deepEqual(placed.map((p) => p.rulerName), [null, 'Trần Thái Tông', 'Trần Thái Tông', 'Trần Thái Tông',
    'Trần Thánh Tông', 'X', 'X']);
});

test('a year label starts each new anchor year, also across chunks (state carries over)', () => {
  const layout = initialLayout();
  const first = [r(1, -2879, 'Kinh Dương Vương'), f(2, -2879, 'A')].map((c) => placeCard(c, layout));
  const next = [f(3, -2879, 'B'), f(4, 40, 'C')].map((c) => placeCard(c, layout));
  assert.deepEqual([...first, ...next].map((p) => p.yearLabel), ['2879 TCN', null, null, '40']);
});

test('reading position: last offset at or above the line', () => {
  const offsets = [0, 120, 300, 300, 800];
  assert.equal(lastAtOrAbove(offsets, -5), -1);
  assert.equal(lastAtOrAbove(offsets, 0), 0);
  assert.equal(lastAtOrAbove(offsets, 299), 1);
  assert.equal(lastAtOrAbove(offsets, 300), 3);
  assert.equal(lastAtOrAbove(offsets, 5000), 4);
  assert.equal(lastAtOrAbove([], 10), -1);
});

test('axis fill stays inside the track', () => {
  assert.equal(axisFill(100, 1000, 50), 0);
  assert.equal(axisFill(100, 1000, 600), 500);
  assert.equal(axisFill(-5000, 1000, 400), 1000);
});
