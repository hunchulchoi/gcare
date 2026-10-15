import { codeLabel } from './code-labels.js';

/**
 * Korean display labels for workflow codes (match status, cancel cause, actor role, dispatch result code).
 * Complements code-labels.js; unknown codes are shown as stored and an empty value as a dash.
 */
const groups = {
  matchStatus: { REQUESTED: '요청 중', APPROVED: '승인', CONFIRMED: '확정', CANCELLED: '취소', DECLINED: '거절' },
  cancelCause: {
    AUTO_CANCEL: '확정 기한 경과 자동 취소', ADMIN_CORRECTION: '관리자 정정', ADMIN_CANCEL: '관리자 취소',
    CAREGIVER_DECLINED: '돌보미 거절', CAREGIVER_CONFIRMED_CANCEL: '돌보미 확정 후 취소', USER_CONFIRMED_CANCEL: '이용자 확정 후 취소',
    MUTUAL_CANCEL: '상호 합의 취소',
  },
  actorRole: { USER: '이용자', CAREGIVER: '돌보미', ADMIN: '관리자', SYSTEM: '시스템' },
  eligibility: { APPROVED: '승인', DELETED: '삭제(보관)' },
  bank: { DEMO: '데모 은행' },
  resultCode: { DEMO: '데모(미발송)', SENT: '발송 성공', FAILED: '실패', NOT_SENT: '미발송' },
};

export function statusLabel(group, code) {
  if (code == null || code === '') return '—';
  return groups[group]?.[code] ?? String(code);
}

export function statusOptions(group) {
  return Object.entries(groups[group] || {}).map(([value, label]) => ({ value, label }));
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const KEY_PARTS = { NEXT_DAY: '익일 안내', MANUAL: '수동 발송' };

/** Readable form of a notification business send key ("KIND:id:audience"); the stored key itself is unchanged. */
export function businessKeyText(key) {
  if (key == null || key === '') return '-';
  const [kind, ...rest] = String(key).split(':');
  const kindLabel = codeLabel('notificationEvent', kind);
  if (kindLabel === kind) return String(key);
  const parts = [kindLabel];
  let reference = '';
  for (const part of rest) {
    if (UUID.test(part)) reference = reference || `참조 ${part.slice(0, 8)}`;
    else if (KEY_PARTS[part]) parts.push(KEY_PARTS[part]);
    else if (/^\d{8}$/.test(part)) parts.push(`${part.slice(0, 4)}-${part.slice(4, 6)}-${part.slice(6)}`);
    else parts.push(codeLabel('audience', part));
  }
  if (reference) parts.push(reference);
  return parts.join(' · ');
}
