import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const read=name=>readFileSync(new URL('../src/main/frontend/'+name,import.meta.url),'utf8');

for (const [file,done] of [['activity-reports.js','실적을 수정하고 저장된 내용을 조회했습니다'],['satisfaction-reviews.js','후기를 수정하고 저장된 내용을 조회했습니다']]) {
  test(`${file} edits within the window through a SweetAlert2 confirmation and live re-fetch`,()=>{
    const source=read(file);
    assert.match(source,/method:edit\?'PUT':'POST'/);
    assert.match(source,/input\.expectedRevision=revision/);
    assert.match(source,/editableUntil/);
    assert.match(source,/수정 가능 기한/);
    assert.match(source,/dialog\.fire\(\{title:edit\?/);
    for (const code of ['REPORT_EDIT_CLOSED','REPORT_EDIT_LOCKED','REPORT_REVISION_STALE']) assert.match(source,new RegExp(code));
    assert.doesNotMatch(source,/\balert\(|\bconfirm\(/);
    assert.ok(source.includes(done));
  });
}
