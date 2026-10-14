import test from 'node:test';
import assert from 'node:assert/strict';
import { validateProfileFields, registerCaregiverProfile, profileSnapshotText } from '../src/main/frontend/caregiver-profile.js';

const valid = () => ({ qualifications:[],experiences:[],availableAgeBands:[],careTypes:[],regionCodes:[],emergencyCareAvailable:false,desiredHourlyRate:0 });
test('optional draft fields allow empty arrays and absent scalar values', () => {
  assert.equal(validateProfileFields(valid()),null);
});
test('required fields accept explicit false and zero', () => {
  assert.equal(validateProfileFields(valid(),['emergencyCareAvailable','desiredHourlyRate']),null);
});
test('required empty collection and whitespace text are rejected', () => {
  assert.match(validateProfileFields(valid(),['qualifications']),/자격/);
  assert.match(validateProfileFields({ ...valid(),gender:'  ' },['gender']),/성별/);
});
test('blank and duplicate items are rejected rather than silently removed', () => {
  assert.match(validateProfileFields({ ...valid(),qualifications:[''] }),/자격/);
  assert.match(validateProfileFields({ ...valid(),experiences:['same','same'] }),/경력/);
});
test('array entry text preserves multiline content and checks bounds', () => {
  assert.equal(validateProfileFields({ ...valid(),experiences:['first\nsecond'] }),null);
  assert.match(validateProfileFields({ ...valid(),regionCodes:Array.from({ length:51 },(_,i) => String(i)) }),/지역/);
  assert.match(validateProfileFields({ ...valid(),careTypes:['x'.repeat(257)] }),/유형/);
});
test('module ignores unrelated pages', () => {
  assert.equal(typeof registerCaregiverProfile({ querySelector:() => null },{}),'function');
});
test('snapshot text labels empty items, zero and false while preserving literal user text', () => {
  const text = profileSnapshotText({ ...valid(),selfIntroduction:'<script>literal</script>\nsecond' });
  assert.match(text,/자격: 미입력/); assert.match(text,/희망시급: 0/); assert.match(text,/긴급돌봄: 불가/);
  assert.match(text,/<script>literal<\/script>\nsecond/);
});
