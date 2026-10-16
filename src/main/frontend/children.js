const fields = ['gender', 'relation', 'birthYearMonth', 'allergy', 'medication', 'disabilityDisease', 'notes'];
const messages = {
  REQUIRED_CONSENT_MISSING: '필수 동의를 확인한 뒤 이용해 주세요.',
  SENSITIVE_CONSENT_MISSING: '민감정보 동의를 확인한 뒤 이용해 주세요.',
  CHILD_FORM_POLICY_UNAVAILABLE: '작성 완료는 운영 정책이 확정되면 이용할 수 있습니다. 임시저장을 이용해 주세요.',
  CHILD_DELETION_POLICY_UNAVAILABLE: '삭제는 운영 정책이 확정되면 이용할 수 있습니다.',
  SENSITIVE_CONSENT_POLICY_UNAVAILABLE: '민감정보 입력은 운영 정책이 확정되면 이용할 수 있습니다.',
  SENSITIVE_DATA_UNAVAILABLE: '민감정보를 안전하게 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.',
  REQUIRED_CHILD_FIELD_MISSING: '작성완료 필수항목을 입력해 주세요.',
  INVALID_BIRTH_YEAR_MONTH: '생년월을 올바르게 입력해 주세요.',
  CHILD_IN_USE: '돌봄 수요에 연결된 아이정보는 현재 삭제할 수 없습니다.',
};

import { registerRecordForm } from './record-form.js';
import { fillSelect } from './code-controls.js';
import { splitBirthYearMonth, joinBirthYearMonth } from './caregiver-profile.js';

const CHILD_MAX_AGE = 18;

function fillBirth(doc, year, month, value) {
  const birth = splitBirthYearMonth(value);
  const current = new Date().getFullYear(), years = [];
  for (let y = current; y >= current - CHILD_MAX_AGE; y--) years.push(String(y));
  if (birth.year && !years.includes(birth.year)) years.push(birth.year);
  const option = (v, t) => Object.assign(doc.createElement('option'), { value: v, textContent: t });
  year.replaceChildren(option('', '연도'), ...years.map(y => option(y, `${y}년`)));
  month.replaceChildren(option('', '월'), ...Array.from({ length: 12 }, (_, i) => option(String(i + 1), `${i + 1}월`)));
  year.value = birth.year; month.value = birth.month;
}

export function registerChildren(doc, dialog) {
  const gender = doc.querySelector('[data-child-manager] [name=gender]');
  if (gender) fillSelect(doc, gender, 'gender', '선택해 주세요');
  const year = doc.querySelector('[data-child-manager] [data-birth-year]');
  const month = doc.querySelector('[data-child-manager] [data-birth-month]');
  if (year && month) {
    fillBirth(doc, year, month, null);
    const check = () => month.setCustomValidity(joinBirthYearMonth(year.value, month.value).incomplete ? '생년과 월을 모두 선택하거나 모두 비워 주세요.' : '');
    year.addEventListener('change', check); month.addEventListener('change', check);
  }
  return registerRecordForm(doc, dialog, {
    writeValue(name, control, value) {
      if (name === 'gender') fillSelect(doc, control, 'gender', '선택해 주세요', value);
      else if (name === 'birthYearMonth' && year && month) { control.value = value ?? ''; fillBirth(doc, year, month, value); }
      else control.value = value ?? '';
    },
    readValue(name, control) {
      if (name === 'birthYearMonth' && year && month) {
        return joinBirthYearMonth(year.value, month.value).value;
      }
      return control.value === '' ? null : control.value;
    },
    fields, sensitiveFields: fields.slice(3), label: '아이정보', prefix: 'child', idKey: 'childId', messages,
    card: child => ({ title: child.relation || '아이', meta: child.birthYearMonth || '생년월 미입력' }),
    cardName: title => `${title} 아이정보 `,
  });
}
