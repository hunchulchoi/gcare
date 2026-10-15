import test from 'node:test';
import assert from 'node:assert/strict';
import { validateCredentialUpload, inspectionLabel, registerCredentials } from '../src/main/frontend/credentials.js';
const policy = { documentTypes:['QUALIFICATION'],maxBytes:4096 };
test('file selection and configured type are required', () => {
  assert.match(validateCredentialUpload(null,'QUALIFICATION',policy),/파일/);
  assert.match(validateCredentialUpload({ size:1 },'other',policy),/유형/);
});
test('empty and over-limit file are rejected; exact limit is allowed', () => {
  assert.match(validateCredentialUpload({ size:0 },'QUALIFICATION',policy),/파일/);
  assert.match(validateCredentialUpload({ size:4097 },'QUALIFICATION',policy),/용량/);
  assert.equal(validateCredentialUpload({ size:4096 },'QUALIFICATION',policy),null);
});
test('AV passed tells user the file moved to inspection complete; failures keep quarantine', () => {
  assert.match(inspectionLabel('AV_PASSED'),/검사 완료/);assert.doesNotMatch(inspectionLabel('AV_PASSED'),/사용할 수 없습니다/);
  assert.match(inspectionLabel('MALWARE_FOUND'),/차단/);
  assert.match(inspectionLabel('SCANNER_UNAVAILABLE'),/격리/);
});
test('unknown outcomes and unrelated pages are handled safely', () => {
  assert.match(inspectionLabel('<script>'),/확인/);assert.match(inspectionLabel('constructor'),/확인/);
  assert.equal(typeof registerCredentials({ querySelector:() => null },{}),'function');
});
test('image policy caption and inspection failure identify pixel budget and keep quarantine explicit',async()=>{
 const {credentialUploadPolicyText}=await import('../src/main/frontend/credentials.js');
 assert.match(credentialUploadPolicyText({workingAvailable:true,uploadAvailable:true,formats:['PNG'],maxBytes:4096,maxImagePixels:4}),/4픽셀/);
 assert.match(inspectionLabel('FILE_VALIDATION_FAILED'),/파일.*검증/);
 assert.match(inspectionLabel('FILE_VALIDATION_FAILED'),/격리/);
});
test('thumbnail URL only for CLEAN unarchived images and keeps the context path',async()=>{
 const {credentialThumbnailUrl}=await import('../src/main/frontend/credentials.js');
 const row={credentialId:'a-b',mediaType:'image/png',scanStatus:'CLEAN',archived:false};
 assert.equal(credentialThumbnailUrl('/app/api/caregiver/credentials',row),'/app/api/caregiver/credentials/versions/a-b/content?variant=thumbnail');
 for(const change of [{mediaType:'application/pdf'},{scanStatus:'QUARANTINED'},{scanStatus:'REJECTED'},{archived:true}])assert.equal(credentialThumbnailUrl('/x',{...row,...change}),null);
 assert.equal(credentialThumbnailUrl('',row),null);
});
