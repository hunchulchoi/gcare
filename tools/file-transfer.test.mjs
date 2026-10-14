import test from 'node:test';
import assert from 'node:assert/strict';
import {
  appendFileField,
  downloadBlob,
  fileSelectedLabel,
  parseContentDisposition,
} from '../src/main/frontend/file-transfer.js';

test('parseContentDisposition prefers filename* UTF-8 and strips path junk', () => {
  assert.equal(
    parseContentDisposition("attachment; filename=\"fallback.csv\"; filename*=UTF-8''%ED%86%B5%EA%B3%84.csv"),
    '통계.csv'
  );
  assert.equal(parseContentDisposition('attachment; filename="report.csv"'), 'report.csv');
  assert.equal(parseContentDisposition('attachment; filename="../evil.csv"'), 'evil.csv');
  assert.equal(parseContentDisposition(null), 'download');
});

test('fileSelectedLabel formats size and empty state', () => {
  assert.equal(fileSelectedLabel(null), '선택된 파일이 없습니다.');
  assert.equal(fileSelectedLabel({ name: '합성.pdf', size: 39 }), '합성.pdf · 39bytes');
});

test('appendFileField builds FormData with the file field', () => {
  const file = new Blob(['x'], { type: 'application/pdf' });
  file.name = 'a.pdf';
  const body = appendFileField(file, 'file');
  assert.equal(body.has('file'), true);
  assert.equal(body.get('file').size, 1);
});

test('downloadBlob creates object URL link click and revokes', () => {
  const clicks = [];
  const urls = [];
  const view = {
    URL: {
      createObjectURL(blob) { urls.push(blob); return 'blob:mock'; },
      revokeObjectURL(url) { urls.push(url); },
    },
  };
  const doc = {
    createElement() {
      return {
        set href(v) { this._href = v; },
        get href() { return this._href; },
        set download(v) { this._download = v; },
        get download() { return this._download; },
        click() { clicks.push({ href: this._href, download: this._download }); },
      };
    },
  };
  downloadBlob(doc, view, { size: 1 }, 'out.csv');
  assert.deepEqual(clicks, [{ href: 'blob:mock', download: 'out.csv' }]);
  assert.equal(urls[1], 'blob:mock');
});
