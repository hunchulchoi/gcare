import test from 'node:test';
import assert from 'node:assert/strict';
import {reasonExcerpt} from '../src/main/frontend/profile-history.js';
import {decisionInputError,decisionFormFields,decisionControlsState,registerReviewDecisionEditor,savedPreviews} from '../src/main/frontend/review-decisions.js';
const id='aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb';
const criteria={code:'profile',publicationId:id,targetKind:'PROFILE'};
const policy={decisionAvailable:true,policyVersion:'policy-v1',approvalValidityMode:'EXPLICIT_RANGE'};
const fields=()=>({result:'APPROVE',reason:'합성 사유 <literal>',credentialId:null,validFrom:'2026-10-01',validTo:'2027-09-30'});
test('explicit policy and valid saved criteria allow approval and non-approval preserves multiline reason',()=>{
  assert.equal(decisionInputError(fields(),criteria,policy,[]),null);
  assert.equal(decisionInputError({...fields(),result:'SUPPLEMENT',reason:'첫째\n둘째',validFrom:null,validTo:null},criteria,policy,[]),null);
});
test('unready policy, invalid criteria, empty reason, control characters and lone surrogates are rejected',()=>{
  assert.ok(decisionInputError(fields(),criteria,{...policy,decisionAvailable:false},[]));
  assert.ok(decisionInputError(fields(),{...criteria,targetKind:'OTHER'},policy,[]));
  for(const reason of [' ','\u0000','\ud800','x'.repeat(4001)])assert.ok(decisionInputError({...fields(),reason},criteria,policy,[]));
});
test('real ISO date range and explicit no-expiry mode are enforced',()=>{
  for(const validFrom of ['2026-02-30','2026-1-01','0000-01-01','2028-01-01'])assert.ok(decisionInputError({...fields(),validFrom},criteria,policy,[]));
  assert.ok(decisionInputError({...fields(),validTo:null},criteria,policy,[]));
  assert.ok(decisionInputError({...fields(),result:'REJECT'},criteria,policy,[]));
  const noExpiry={...policy,approvalValidityMode:'NO_EXPIRY'};
  assert.ok(decisionInputError(fields(),criteria,noExpiry,[]));
  assert.equal(decisionInputError({...fields(),validFrom:null,validTo:null},criteria,noExpiry,[]),null);
});
test('credential target requires a linked clean version for approval and quarantine still permits rejection',()=>{
  const file={credentialId:id,scanStatus:'QUARANTINED',archivedAt:null};
  const target={...criteria,targetKind:'CREDENTIAL'};
  assert.ok(decisionInputError({...fields(),credentialId:id},target,policy,[file]));
  assert.ok(decisionInputError(fields(),target,policy,[file]));
  assert.ok(decisionInputError(fields(),criteria,policy,[file]));
  assert.equal(decisionInputError({...fields(),credentialId:id,result:'REJECT',validFrom:null,validTo:null},target,policy,[file]),null);
  assert.equal(decisionInputError({...fields(),credentialId:id},target,policy,[{...file,scanStatus:'CLEAN'}]),null);
  assert.ok(decisionInputError({...fields(),credentialId:id},target,policy,[{...file,scanStatus:'CLEAN',archivedAt:1}]));
});
test('editor ignores unrelated pages',()=>assert.equal(typeof registerReviewDecisionEditor({querySelector:()=>null},{}),'function'));
test('busy disabled controls preserve explicit approval dates in the request snapshot',()=>{
  const elements=Object.fromEntries(Object.entries(fields()).map(([name,value])=>[name,{value:value||'',disabled:true}]));
  assert.deepEqual(decisionFormFields(elements,criteria,policy),fields());
});
test('credential selection is enabled before its first decision lookup while judgment fields stay locked',()=>{
  assert.deepEqual(decisionControlsState(true,{...criteria,targetKind:'CREDENTIAL'},'profile',policy,false),{fieldsEditable:false,credentialSelectable:true});
  assert.deepEqual(decisionControlsState(true,criteria,'profile',policy,true),{fieldsEditable:true,credentialSelectable:false});
  assert.deepEqual(decisionControlsState(false,{...criteria,targetKind:'CREDENTIAL'},'profile',policy,false),{fieldsEditable:false,credentialSelectable:false});
});
test('demo notification previews of a saved decision are filtered and shown through the shared demo dialog',async()=>{
  assert.deepEqual(savedPreviews({}),[]);assert.deepEqual(savedPreviews({notificationPreviews:'x'}),[]);
  assert.equal(savedPreviews({notificationPreviews:[null,{title:1},{title:'[데모] 프로필 항목 심사 결과'},{title:'b'},{title:'c'}]}).length,2);
  const {readFileSync}=await import('node:fs');
  const source=readFileSync(new URL('../src/main/frontend/review-decisions.js',import.meta.url),'utf8');
  assert.match(source,/showDemoNotification\(preview,dialog,doc\)/);assert.doesNotMatch(source,/innerHTML|\balert\(|\bconfirm\(/);
});

test('decision history table shows an excerpt of the decision reason but not for the caregiver result view',async()=>{
  const {readFileSync}=await import('node:fs');
  const source=readFileSync(new URL('../src/main/frontend/profile-history.js',import.meta.url),'utf8');
  assert.match(source,/accessorKey:'reason',header:'판단 사유'/);
  assert.match(source,/column\.accessorKey==='reason'\),1\)/);
  assert.equal(reasonExcerpt(' 첫째\n둘째 '),'첫째 둘째');
  assert.equal(reasonExcerpt('x'.repeat(61)),'x'.repeat(60)+'…');
  assert.equal(reasonExcerpt(null),'-');assert.equal(reasonExcerpt('  '),'-');
});
