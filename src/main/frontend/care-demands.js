import { registerRecordForm } from './record-form.js';
import { codeLabel } from './code-labels.js';
import { fillSelect } from './code-controls.js';

const codeGroups = { regionCode: 'region', careType: 'careType' };

const fields = ['addressDetail','regionCode','preferredPool','contactableTime','careType','careStartAt','careEndAt','multiChildCare','cctvPresent','childIds'];
const dates = ['careStartAt','careEndAt'];
const booleans = ['multiChildCare','cctvPresent'];

export function parseDemandTime(value, existingTimestamp) {
  if (value === '') return null;
  const parts = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,3}))?)?$/.exec(value);
  if (!parts || Number(parts[1]) === 0) return NaN;
  const expected = parts.slice(1, 7).map(part => Number(part || 0));
  const milliseconds = Number((parts[7] || '').padEnd(3, '0'));
  const date = new Date(value);
  const actual = [date.getFullYear(), date.getMonth() + 1, date.getDate(), date.getHours(), date.getMinutes(), date.getSeconds()];
  if (!Number.isFinite(date.getTime()) || expected.some((part, index) => part !== actual[index])
      || date.getMilliseconds() !== milliseconds) return NaN;
  // Preserve an existing instant when a DST overlap has two instants with the same local display.
  if (Number.isFinite(existingTimestamp) && formatDemandTime(existingTimestamp) === formatDemandTime(date.getTime())) return existingTimestamp;
  return date.getTime();
}

export function formatDemandTime(value) {
  if (value == null) return '';
  const date = new Date(value);
  const pad = (number, length = 2) => String(number).padStart(length, '0');
  return `${pad(date.getFullYear(), 4)}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}.${pad(date.getMilliseconds(), 3)}`;
}
const pad2 = number => String(number).padStart(2, '0');
const monthDay = date => `${date.getMonth() + 1}월 ${date.getDate()}일`;
const clock = date => `${pad2(date.getHours())}:${pad2(date.getMinutes())}`;

/**
 * Card text for one demand: title = care type label and date range, meta = region label, name = care type and start day
 * (the accessible name of the 수정 button). Times use the viewer's time zone. The server renders the same text
 * (CareDemandCards.java) so the list does not change when it is refreshed.
 */
export function demandCard(record) {
  const type = record.careType ? codeLabel('careType', record.careType) : '돌봄 유형 미입력';
  const start = record.careStartAt == null ? null : new Date(record.careStartAt);
  const end = record.careEndAt == null ? null : new Date(record.careEndAt);
  let range = '일정 미입력';
  if (start && end) {
    range = monthDay(start) === monthDay(end) && start.getFullYear() === end.getFullYear()
      ? `${monthDay(start)} ${clock(start)}–${clock(end)}`
      : `${monthDay(start)} ${clock(start)} – ${monthDay(end)} ${clock(end)}`;
  } else if (start) range = `${monthDay(start)} ${clock(start)} 시작`;
  else if (end) range = `${monthDay(end)} ${clock(end)} 종료`;
  return {
    title: `${type} · ${range}`,
    meta: record.regionCode ? codeLabel('region', record.regionCode) : '지역 미입력',
    name: start ? `${type} ${monthDay(start)}` : type,
  };
}

const messages = {
  REQUIRED_CONSENT_MISSING: '필수 동의를 확인해 주세요.',
  ADDRESS_CONSENT_MISSING: '주소 수집·이용 동의를 확인해 주세요.',
  ADDRESS_CONSENT_POLICY_UNAVAILABLE: '주소 입력은 운영 정책이 확정되면 이용할 수 있습니다.',
  DEMAND_FORM_POLICY_UNAVAILABLE: '작성완료는 운영 정책이 확정되면 이용할 수 있습니다. 임시저장을 이용해 주세요.',
  DEMAND_DELETION_POLICY_UNAVAILABLE: '삭제는 운영 정책이 확정되면 이용할 수 있습니다.',
  INVALID_DEMAND_TIME: '돌봄 시작·종료 시각을 확인해 주세요.',
  INVALID_COMPLETE_DEMAND: '일정·아이 선택·동시돌봄 여부를 확인해 주세요.',
  CHILD_NOT_COMPLETE: '선택한 아이정보를 먼저 작성완료해 주세요.',
  INVALID_DEMAND_CHILD: '선택한 아이정보를 다시 확인해 주세요.',
  REQUIRED_DEMAND_FIELD_MISSING: '작성완료 필수항목을 입력해 주세요.',
  SENSITIVE_DATA_UNAVAILABLE: '주소를 안전하게 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.',
};

export function registerCareDemands(doc, dialog) {
  const root = doc.querySelector('[data-demand-manager]');
  if (!root) return () => {};
  for (const [name, group] of Object.entries(codeGroups)) fillSelect(doc, root.querySelector(`[name=${name}]`), group, '선택해 주세요');
  root.querySelector('[data-demand-time-zone]').textContent = `입력 시각은 기기 시간대(${Intl.DateTimeFormat().resolvedOptions().timeZone})를 기준으로 표시합니다.`;
  return registerRecordForm(doc, dialog, {
    fields, sensitiveFields: ['addressDetail'], label: '돌봄 수요', prefix: 'demand', idKey: 'demandId', messages,
    card: record => demandCard(record),
    cardName: (title, info) => `${info.name} `,
    cardExtra(record, manager) {
      const link = doc.createElement('a');
      link.className = 'krds-btn small tertiary'; link.textContent = '사본 이력';
      link.setAttribute('href', `${manager.dataset.snapshotsBase}/${encodeURIComponent(record.demandId)}/snapshots`);
      link.setAttribute('data-snapshots-link', record.demandId);
      return link;
    },
    readValue(name, control) {
      if (name === 'childIds') return [...control.selectedOptions].map(option => option.value);
      if (control.value === '') return null;
      if (dates.includes(name)) return parseDemandTime(control.value, control.dataset.timestamp === undefined ? undefined : Number(control.dataset.timestamp));
      if (booleans.includes(name)) return control.value === 'true';
      return control.value;
    },
    writeValue(name, control, value) {
      if (name === 'childIds') { for (const option of control.options) option.selected = (value || []).includes(option.value); }
      else if (codeGroups[name]) fillSelect(doc, control, codeGroups[name], '선택해 주세요', value);
      else if (dates.includes(name)) {
        control.value = formatDemandTime(value);
        if (value == null) delete control.dataset.timestamp;
        else control.dataset.timestamp = String(value);
      } else control.value = value == null ? '' : String(value);
    },
    applyPolicy(scope, policy) {
      if (!Array.isArray(policy.children)) return;
      const select = scope.querySelector('[name=childIds]');
      const selected = new Set([...select.selectedOptions].map(option => option.value));
      select.replaceChildren();
      policy.children.forEach((child, index) => {
        const option = doc.createElement('option'); option.value = child.childId; option.dataset.status = child.writeStatus;
        option.textContent = `아이정보 ${index + 1} · ${child.relation || '관계 미입력'} · ${child.birthYearMonth || '생년월 미입력'} · ${child.writeStatus === 'COMPLETE' ? '작성완료' : '임시저장'}`;
        option.selected = selected.has(child.childId); select.append(option);
      });
    },
    validate(mode, form) {
      for (const name of dates) if (form.elements[name].value && !Number.isFinite(parseDemandTime(form.elements[name].value))) return '시각을 올바르게 입력해 주세요.';
      if (mode !== 'COMPLETE') return null;
      const children = [...form.elements.childIds.selectedOptions];
      if (children.some(option => option.dataset.status !== 'COMPLETE')) return '선택한 아이정보를 먼저 작성완료해 주세요.';
      if ((children.length >= 2) !== (form.elements.multiChildCare.value === 'true')) return '선택한 아이 수와 동시돌봄 여부를 확인해 주세요.';
      return null;
    },
  });
}
