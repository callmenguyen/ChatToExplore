import { test } from 'node:test';
import assert from 'node:assert/strict';
import { normalizeQuery, resultMeta, moveIndex, latestOnly } from '../../main/webapp/static/js/search-model.js';

test('normalizeQuery trims, collapses spaces and composes Vietnamese marks', () => {
  assert.equal(normalizeQuery('  trần   hưng  đạo '), 'trần hưng đạo');
  assert.equal(normalizeQuery('Hưng Đạo'.normalize('NFD')), 'Hưng Đạo');
  assert.equal(normalizeQuery('   '), '');
});

test('resultMeta names the kind and the years shown on the card, never an estimated year', () => {
  assert.equal(resultMeta({ kind: 'ruler', reignText: '1225–1258', anchorYear: 1225 }), 'Nguyên thủ · Trị vì: 1225 – 1258');
  assert.equal(resultMeta({ kind: 'figure', birthYear: 1228, deathYear: 1300, yearPrecision: 'exact', anchorYear: 1228 }),
    'Danh nhân · 1228 – 1300');
  assert.equal(resultMeta({ kind: 'figure', birthYear: null, deathYear: null, yearPrecision: 'estimated', anchorYear: 1500 }),
    'Danh nhân', 'the anchor of an estimated year is placement only');
  assert.equal(resultMeta({ kind: 'figure', birthYear: null, deathYear: null, yearPrecision: 'unknown', anchorYear: null }),
    'Danh nhân · Chưa rõ thời điểm');
  assert.equal(resultMeta({ kind: 'ruler', reignText: null, anchorYear: -2524, legendary: true }), 'Nguyên thủ · Truyền thuyết');
});

test('moveIndex wraps around and starts from either end', () => {
  assert.equal(moveIndex(-1, 3, 1), 0);
  assert.equal(moveIndex(-1, 3, -1), 2);
  assert.equal(moveIndex(2, 3, 1), 0);
  assert.equal(moveIndex(0, 3, -1), 2);
  assert.equal(moveIndex(1, 0, 1), -1);
});

test('latestOnly drops answers to queries that were replaced while in flight', async () => {
  let release;
  const slow = new Promise((r) => { release = r; });
  const calls = { a: () => slow, b: async () => ['b'] };
  const run = latestOnly((q) => calls[q]());
  const first = run('a');
  const second = run('b');
  release(['a']);
  assert.deepEqual(await first, { stale: true });
  assert.deepEqual(await second, { stale: false, value: ['b'] });
  await assert.rejects(latestOnly(async () => { throw new Error('boom'); })('x'), /boom/);
});
