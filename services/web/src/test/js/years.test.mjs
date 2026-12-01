// Year formatting rules (Timeline.md §4). Run: node --test services/web/src/test/js/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { formatYear, centuryOfEstimate, lifeText, reignText, toRoman } from '../../main/webapp/static/js/years.js';

test('BCE years read "n TCN"', () => {
  assert.equal(formatYear(-2879), '2879 TCN');
  assert.equal(formatYear(1225), '1225');
  assert.equal(formatYear(null), '?');
});

test('roman numerals', () => {
  assert.deepEqual([1, 3, 4, 9, 14, 15, 19, 20, 21, 30].map(toRoman), ['I', 'III', 'IV', 'IX', 'XIV', 'XV', 'XIX', 'XX', 'XXI', 'XXX']);
});

test('century recovered from the crawler estimate ((c-1)*100+30 / c*100+30)', () => {
  assert.equal(centuryOfEstimate(1430), 15);
  assert.equal(centuryOfEstimate(30), 1);
  assert.equal(centuryOfEstimate(-270), -3);
  assert.equal(centuryOfEstimate(-70), -1);
});

test('TL-04 ruler life and reign text', () => {
  const ttt = { kind: 'ruler', birthYear: 1218, deathYear: 1277, yearPrecision: 'exact', reignText: '1225–1258' };
  assert.equal(lifeText(ttt), 'Sinh 1218 – mất 1277');
  assert.equal(reignText(ttt), 'Trị vì: 1225 – 1258');
});

test('multiple reigns are kept as given, with spaced dashes', () => {
  assert.equal(reignText({ reignText: '1619–1643, 1649–1662' }), 'Trị vì: 1619 – 1643, 1649 – 1662');
  assert.equal(reignText({ reignText: '2879–2794 TCN' }), 'Trị vì: 2879 – 2794 TCN');
  assert.equal(reignText({ reignText: null }), null);
});

test('TL-07 unknown birth shows "?"; the estimate is never shown as a fact', () => {
  const f = { kind: 'figure', birthYear: null, deathYear: 1427, yearPrecision: 'estimated', anchorYear: 1367 };
  assert.equal(lifeText(f), '? – 1427');
});

test('BCE and unknown parts', () => {
  assert.equal(lifeText({ kind: 'figure', birthYear: null, deathYear: -179, yearPrecision: 'estimated', anchorYear: -239 }), '? – 179 TCN');
  assert.equal(lifeText({ kind: 'figure', birthYear: 1900, deathYear: null, yearPrecision: 'exact' }), '1900 – ?');
});

test('century precision: figure cards use the anchor (= estimate); ruler cards cannot', () => {
  assert.equal(lifeText({ kind: 'figure', birthYear: null, deathYear: 1801, yearPrecision: 'century', anchorYear: 1730 }), 'Thế kỷ XVIII – 1801');
  assert.equal(lifeText({ kind: 'figure', birthYear: null, deathYear: -179, yearPrecision: 'century', anchorYear: -270 }), 'Thế kỷ III TCN – 179 TCN');
  assert.equal(lifeText({ kind: 'ruler', birthYear: null, deathYear: -179, yearPrecision: 'century', anchorYear: -257 }), 'Sinh ? – mất 179 TCN');
  assert.equal(lifeText({ kind: 'ruler', birthYear: null, deathYear: -179, yearPrecision: 'century', birthYearEstimated: -270 }), 'Sinh Thế kỷ III TCN – mất 179 TCN');
});

test('circa birth is prefixed with "khoảng"', () => {
  assert.equal(lifeText({ kind: 'figure', birthYear: 945, deathYear: 979, yearPrecision: 'circa' }), 'khoảng 945 – 979');
});

test('nothing known → null (legendary or unknown)', () => {
  assert.equal(lifeText({ kind: 'ruler', birthYear: null, deathYear: null, yearPrecision: 'legendary' }), null);
  assert.equal(lifeText({ kind: 'figure', birthYear: null, deathYear: null, yearPrecision: 'unknown' }), null);
});
