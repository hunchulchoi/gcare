import test from 'node:test';
import assert from 'node:assert/strict';
import { adminSubmissionSnapshotText, registerProfileHistory } from '../src/main/frontend/profile-history.js';

test('administrator snapshot retains literal profile and submitted evidence text', () => {
  const text=adminSubmissionSnapshotText({memberId:'member',submissionId:'submission',policyVersion:'v1',selfIntroduction:'<script>literal</script>',
    credentials:[{documentType:'QUALIFICATION',documentVersion:2,filename:'<img>.pdf',byteSize:39,scanStatus:'QUARANTINED',archivedAt:1}]});
  assert.match(text,/회원 ID: member/);assert.match(text,/<script>literal<\/script>/);assert.match(text,/<img>\.pdf/);
  assert.match(text,/파일 버전 2/);assert.match(text,/검사 미완료 · 보관 삭제됨/);assert.match(text,/심사 결과는 별도/);
});
test('administrator snapshot does not imply files exist for an empty submission', () => {
  assert.match(adminSubmissionSnapshotText({credentials:[]}),/연결된 증빙이 없습니다/);
});
test('history registration ignores unrelated pages', () => {
  assert.equal(typeof registerProfileHistory({querySelector:()=>null},{}),'function');
});
