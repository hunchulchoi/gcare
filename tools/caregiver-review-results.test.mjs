import test from 'node:test';
import assert from 'node:assert/strict';
import {caregiverDecisionSnapshotText} from '../src/main/frontend/profile-history.js';
test('owner snapshot names latest item decision and submitted version without internal reviewer or reason',()=>{
  const text=caregiverDecisionSnapshotText({current:true,result:'SUPPLEMENT',categoryCode:'sample',categoryName:'합성 <literal>',submissionId:'source',decisionId:'decision',
    credentialId:'file',documentType:'QUALIFICATION',documentVersion:2,decidedAt:0,reviewerMemberId:'private-staff',reason:'private-reason',previousDecisionId:'private-previous'});
  assert.match(text,/최신 항목 판단/);assert.match(text,/보완/);assert.match(text,/<literal>/);assert.match(text,/버전 2/);
  for(const privateValue of ['private-staff','private-reason','private-previous'])assert.ok(!text.includes(privateValue));
});
test('owner snapshot clearly labels superseded approval as history and never implies member approval',()=>{
  const text=caregiverDecisionSnapshotText({current:false,result:'APPROVE',categoryCode:'sample',categoryName:'합성',submissionId:'source',decisionId:'decision',validFrom:'2026-10-01',validTo:'2027-09-30',decidedAt:0});
  assert.match(text,/과거 항목 판단/);assert.match(text,/2026-10-01 ~ 2027-09-30/);assert.match(text,/회원 승인·공개 자격/);assert.match(text,/사유 공개 정책/);
});
