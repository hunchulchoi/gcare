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

import { readFileSync } from 'node:fs';
import { splitBirthYearMonth, joinBirthYearMonth, birthYearChoices } from '../src/main/frontend/caregiver-profile.js';
const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/caregiver-profile.html', import.meta.url), 'utf8');

test('birth year-month is two selects that combine into the API value', () => {
  assert.doesNotMatch(template, /type="month"/);
  assert.match(template, /<select[^>]*name="birthYear"/); assert.match(template, /<select[^>]*name="birthMonth"/);
  assert.deepEqual(splitBirthYearMonth('1958-02'), { year:'1958', month:'2' });
  assert.deepEqual(splitBirthYearMonth(null), { year:'', month:'' });
  assert.deepEqual(joinBirthYearMonth('1958', '2'), { value:'1958-02', incomplete:false });
  assert.deepEqual(joinBirthYearMonth('', ''), { value:null, incomplete:false });
  assert.deepEqual(joinBirthYearMonth('1958', ''), { value:null, incomplete:true });
  const years = birthYearChoices(2026);
  assert.equal(years[0], 2008); assert.equal(years.at(-1), 1946);
});

test('code fields are selects or KRDS checkbox groups, never free text', () => {
  assert.match(template, /<select[^>]*name="gender"/);
  for (const name of ['careTypes', 'regionCodes', 'availableAgeBands']) {
    assert.match(template, new RegExp('data-profile-codes="' + name + '"'));
    assert.doesNotMatch(template, new RegExp('data-profile-array="' + name + '"'));
  }
  for (const name of ['qualifications', 'experiences']) assert.match(template, new RegExp('data-profile-array="' + name + '"'));
  assert.match(template, /name="desiredHourlyRate"[^>]*step="100"/); assert.match(template, /<span[^>]*>원<\/span>/);
  for (const section of ['기본 정보', '활동 조건', '자격·경력', '자기소개']) assert.ok(template.includes('>' + section + '</h3>'), section);
});

test('snapshot text shows Korean labels for coded values', () => {
  const text = profileSnapshotText({ ...valid(), gender:'F', careTypes:['AFTER_SCHOOL', 'LEGACY'], regionCodes:['SEOUL-GN'], availableAgeBands:['INFANT'] });
  assert.match(text, /성별: 여성/); assert.match(text, /방과후 돌봄, LEGACY/); assert.match(text, /서울 강남구/); assert.match(text, /영아\(만 0~2세\)/);
});
