// Timeline layout (Timeline.md §2, TL-17/18): grouping under rulers, reading position, axis fill.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { initialLayout, placeCard, lastAtOrAbove, axisFill, yearToY, yToYear, reignsAt } from '../../main/webapp/static/js/timeline-model.js';

const r = (id, year, name, reignEnd = year) => ({ id, kind: 'ruler', anchorYear: year, name, reignEnd });
const f = (id, year, name) => ({ id, kind: 'figure', anchorYear: year, name });

test('TL-17 gap follows the years since the previous card, across chunks; no grouping under rulers', () => {
  const layout = initialLayout();
  const first = [f(1, -300, 'A'), r(2, 1225, 'Trần Thái Tông'), f(3, 1228, 'Trần Hưng Đạo')].map((c) => placeCard(c, layout));
  const next = [f(4, 1228, 'Trần Quang Khải'), r(5, 1258, 'Trần Thánh Tông'), f(6, 1260, 'B')].map((c) => placeCard(c, layout));
  const placed = [...first, ...next];
  assert.deepEqual(placed.map((p) => p.gapYears), [0, 1525, 3, 0, 30, 2]);
  assert.deepEqual(placed.map((p) => p.kind), ['figure', 'ruler', 'figure', 'figure', 'ruler', 'figure']);
  assert.ok(placed.every((p) => !('inReign' in p)));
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

test('reign lines: overlapping reigns get separate lanes; a lane is reused once its reign has ended', () => {
  const layout = initialLayout();
  const placed = [r(1, 1545, 'Trịnh Kiểm', 1570), r(2, 1546, 'Mạc Tuyên Tông', 1561), r(3, 1548, 'Lê Trung Tông', 1556),
    r(4, 1556, 'Lê Anh Tông', 1573), r(5, 1562, 'Mạc Mậu Hợp', 1592)].map((c) => placeCard(c, layout));
  assert.deepEqual(placed.map((p) => p.lane), [0, 1, 2, 3, 1]);
  assert.deepEqual(placed.map((p) => p.reignEnd), [1570, 1561, 1556, 1573, 1592]);
});

test('a figure is pinned to the latest reign that had begun and not yet ended at its birth year', () => {
  const layout = initialLayout();
  const placed = [f(1, 1200, 'before any reign'), r(2, 1225, 'Trần Thái Tông', 1258), f(3, 1228, 'Trần Hưng Đạo'),
    r(4, 1240, 'X', 1245), f(5, 1242, 'in both'), f(6, 1250, 'after X'), f(7, 1300, 'no reign')].map((c) => placeCard(c, layout));
  assert.deepEqual(placed.map((p) => p.hostId), [null, 2, 2, 4, 4, 2, null]);
  assert.deepEqual(placed.map((p) => p.lane), [null, 0, 0, 1, 1, 0, null]);
});

test('a ruler with no reign end gets a zero-length reign', () => {
  const layout = initialLayout();
  const p = placeCard({ id: 1, kind: 'ruler', anchorYear: 939, name: 'Ngô Quyền', reignEnd: null }, layout);
  assert.equal(p.reignEnd, 939);
  assert.equal(placeCard(f(2, 940, 'A'), layout).hostId, null);
});

test('yearToY interpolates inside gaps and clamps outside the loaded cards', () => {
  const pts = [{ year: 1225, top: 0, bottom: 60 }, { year: 1228, top: 100, bottom: 144 }, { year: 1258, top: 244, bottom: 304 }];
  assert.equal(yearToY(pts, 1225), 60);
  assert.equal(yearToY(pts, 1243), 144 + (15 / 30) * 100);
  assert.equal(yearToY(pts, 1258), 304);
  assert.equal(yearToY(pts, 1400), 304);
  assert.equal(yearToY(pts, 1000), 0);
  assert.equal(yearToY([], 5), 0);
});

test('yToYear inverts yearToY in gaps, gives the card year inside a card, and clamps outside', () => {
  const pts = [{ year: 1225, top: 0, bottom: 60 }, { year: 1228, top: 100, bottom: 144 }, { year: 1258, top: 244, bottom: 304 }];
  assert.equal(yToYear(pts, 30), 1225);
  assert.equal(yToYear(pts, 80), 1225 + 0.5 * 3);
  assert.equal(yToYear(pts, 194), 1243);
  assert.equal(yToYear(pts, yearToY(pts, 1250)), 1250);
  assert.equal(yToYear(pts, -50), 1225);
  assert.equal(yToYear(pts, 9999), 1258);
  assert.equal(yToYear([], 5), null);
});

test('TL-18 reigns in progress: none between reigns (no chip), all of them when reigns overlap', () => {
  const reigns = [{ name: 'Triệu Thuật Dương Vương', start: -124, end: -112 }, { name: 'Chúa Sãi', start: 1613, end: 1635 },
    { name: 'Lê Thần Tông', start: 1619, end: 1662 }, { name: 'Trịnh Tráng', start: 1623, end: 1657 }];
  assert.deepEqual(reignsAt(reigns, 112), []);
  assert.deepEqual(reignsAt(reigns, -112).map((r) => r.name), ['Triệu Thuật Dương Vương']);
  assert.deepEqual(reignsAt(reigns, 1630).map((r) => r.name), ['Chúa Sãi', 'Lê Thần Tông', 'Trịnh Tráng']);
  assert.deepEqual(reignsAt(reigns, null), []);
});
