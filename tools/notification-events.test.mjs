import test from 'node:test';
import assert from 'node:assert/strict';
import {notificationEventSnapshotText} from '../src/main/frontend/profile-history.js';
test('notification snapshot preserves literal event references and distinguishes events from delivery',()=>{
  const text=notificationEventSnapshotText({eventId:'event',eventKind:'REVIEW_ITEM_DECIDED',businessSendKey:'key <literal>',businessEventId:'decision',submissionId:'source',recipientMemberId:'member',createdAt:0});
  assert.match(text,/항목 심사 변경/);assert.match(text,/<literal>/);assert.match(text,/원본 결정 ID: decision/);assert.match(text,/실제 발송 성공을 의미하지 않습니다/);
});
test('notification snapshot never invents provider results or prints unrelated private fields',()=>{
  const text=notificationEventSnapshotText({eventKind:'constructor',createdAt:0,reason:'PRIVATE_REASON',phone:'PRIVATE_PHONE',status:'SENT'});
  assert.match(text,/종류 확인 필요/);for(const value of ['PRIVATE_REASON','PRIVATE_PHONE','SENT'])assert.ok(!text.includes(value));
});
