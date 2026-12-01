// What the detail pane shows (FigureDetail §2, §4): pure functions over the FigureDTO, no DOM.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { kindLine, estimateNote, attribution, aliasRows, contextRows, sourceLinks, safeHttpUrl } from '../../main/webapp/static/js/detail-model.js';

const ruler = { kind: 'ruler', name: 'Trần Thái Tông', title: 'Hoàng đế', reignText: '1225–1258', birthYear: 1218, deathYear: 1277,
  yearPrecision: 'exact', dynasty: 'Nhà Trần', period: 'IV. Nhà Trần', hometown: 'Thái Bình', otherNames: 'Trần Cảnh',
  birthName: null, category: null, birthYearEstimated: 1218 };

test('FD-05 ruler: kind label with title, dynasty and period rows', () => {
  assert.equal(kindLine(ruler), 'Nguyên thủ · Hoàng đế');
  assert.deepEqual(aliasRows(ruler), [['Tên khác', 'Trần Cảnh']]);
  assert.deepEqual(contextRows(ruler), [['Triều đại', 'Nhà Trần'], ['Thời kỳ', 'IV. Nhà Trần'], ['Quê quán', 'Thái Bình']]);
  assert.deepEqual(contextRows({ ...ruler, dynasty: '  ', hometown: null, period: null }), []);
  assert.equal(kindLine({ kind: 'figure', title: null }), 'Danh nhân');
});

test('FD-06 an estimated birth year is labelled as an estimate, never as a fact', () => {
  const p = { kind: 'figure', yearPrecision: 'estimated', birthYear: null, birthYearEstimated: 1367, deathYear: 1427 };
  assert.equal(estimateNote(p), 'Năm sinh ước tính: khoảng 1367 (dùng để xếp trên dòng thời gian)');
  assert.equal(estimateNote({ ...p, birthYearEstimated: -258 }), 'Năm sinh ước tính: khoảng 258 TCN (dùng để xếp trên dòng thời gian)');
  assert.equal(estimateNote(ruler), null);
  assert.equal(estimateNote({ ...p, birthYearEstimated: null }), null);
});

test('FD-08 attribution names author, license and Wikimedia Commons, linking to the file page', () => {
  const p = { imageUrl: 'https://upload.wikimedia.org/a.jpg', imageAuthor: 'Amore Mio', imageLicense: 'CC BY-SA 4.0',
    imageSourceUrl: 'https://commons.wikimedia.org/wiki/File:A.jpg' };
  assert.deepEqual(attribution(p), { text: 'Ảnh: Amore Mio, CC BY-SA 4.0, Wikimedia Commons', href: 'https://commons.wikimedia.org/wiki/File:A.jpg' });
  assert.deepEqual(attribution({ ...p, imageAuthor: null, imageLicense: null }).text, 'Ảnh: Không rõ tác giả, Không rõ giấy phép, Wikimedia Commons');
  assert.equal(attribution({ imageUrl: null }), null);
});

test('sources: Wikipedia and Wikidata links, only http(s)', () => {
  assert.deepEqual(sourceLinks({ wikiUrl: 'https://vi.wikipedia.org/wiki/X', wikidataId: 'Q123' }), [
    { label: 'Wikipedia', href: 'https://vi.wikipedia.org/wiki/X' },
    { label: 'Wikidata', href: 'https://www.wikidata.org/wiki/Q123' },
  ]);
  assert.deepEqual(sourceLinks({ wikiUrl: 'javascript:alert(1)', wikidataId: 'Q1"><x' }), []);
  assert.equal(safeHttpUrl('http://a.b/c'), 'http://a.b/c');
  assert.equal(safeHttpUrl(' data:text/html,x'), null);
});
