const fields = ['gender', 'relation', 'birthYearMonth', 'allergy', 'medication', 'disabilityDisease', 'notes'];
const messages = {
  REQUIRED_CONSENT_MISSING: '필수 동의를 확인한 뒤 이용해 주세요.',
  SENSITIVE_CONSENT_MISSING: '민감정보 동의를 확인한 뒤 이용해 주세요.',
  CHILD_FORM_POLICY_UNAVAILABLE: '작성완료 기준을 준비 중입니다. 임시저장을 이용해 주세요.',
  CHILD_DELETION_POLICY_UNAVAILABLE: '삭제 기준을 준비 중입니다.',
  SENSITIVE_CONSENT_POLICY_UNAVAILABLE: '민감정보 입력 서비스를 준비 중입니다.',
  SENSITIVE_DATA_UNAVAILABLE: '민감정보를 안전하게 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.',
  REQUIRED_CHILD_FIELD_MISSING: '작성완료 필수항목을 입력해 주세요.',
  INVALID_BIRTH_YEAR_MONTH: '생년월을 올바르게 입력해 주세요.',
  CHILD_IN_USE: '돌봄 수요에 연결된 아이정보는 현재 삭제할 수 없습니다.',
};

import { registerRecordForm } from './record-form.js';
import { fillSelect } from './code-controls.js';

export function registerChildren(doc, dialog) {
  const gender = doc.querySelector('[data-child-manager] [name=gender]');
  if (gender) fillSelect(doc, gender, 'gender', '선택해 주세요');
  return registerRecordForm(doc, dialog, {
    writeValue(name, control, value) {
      if (name === 'gender') fillSelect(doc, control, 'gender', '선택해 주세요', value);
      else control.value = value ?? '';
    },
    fields, sensitiveFields: fields.slice(3), label: '아이정보', prefix: 'child', idKey: 'childId', messages,
    listLabel: child => `${child.relation || '아이'} · ${child.birthYearMonth || '생년월 미입력'} · ${child.writeStatus === 'COMPLETE' ? '작성완료' : '임시저장'}`,
  });
}
