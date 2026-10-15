/**
 * Korean display labels for the code values the app stores (gender, region, care type, age band, reasons,
 * notification events, audiences, channels). The official code tables are not agreed yet, so these lists
 * are interim demo decisions (docs/policy-consultation.md §10). Unknown codes are shown as stored.
 */
const groups = {
  gender: { FEMALE: '여성', MALE: '남성' },
  region: {
    'SEOUL-GN': '서울 강남구', 'SEOUL-SC': '서울 서초구', 'SEOUL-SP': '서울 송파구', 'SEOUL-MP': '서울 마포구',
    'GYEONGGI-SN': '경기 성남시', 'GYEONGGI-YI': '경기 용인시', 'GYEONGGI-GY': '경기 고양시', 'INCHEON-NAM': '인천 남동구',
  },
  careType: {
    ONE_TO_ONE: '시간제 1:1 돌봄', AFTER_SCHOOL: '방과후 돌봄', INFANT: '영아 종일제 돌봄', SICK_CHILD: '질병감염아동 돌봄',
  },
  ageBand: {
    INFANT: '영아(만 0~2세)', TODDLER: '유아(만 3~4세)', PRESCHOOL: '취학 전(만 5~6세)',
    ELEMENTARY_LOWER: '초등 저학년', ELEMENTARY_UPPER: '초등 고학년',
  },
  inactiveReason: {
    USER_NO_SHOW: '이용자 부재·연락두절', USER_REFUSAL: '현장 이용 거부', USER_PRE_CANCEL: '사전 취소 미반영',
    CAREGIVER_EMERGENCY: '돌보미 긴급 사정', CAREGIVER_ABSENT: '돌보미 미출석', WEATHER_DISASTER: '기상·재난', HEALTH_EPIDEMIC: '감염병',
  },
  unusedReason: {
    CAREGIVER_NO_SHOW: '돌보미 미방문', CAREGIVER_TARDY_REFUSAL: '돌보미 지각으로 이용 거절', USER_EMERGENCY: '이용자 긴급 사정',
    CHILD_ILLNESS: '자녀 질병', MUTUAL_CANCEL: '상호 합의 취소',
  },
  notificationEvent: {
    MATCH_REQUESTED: '매칭 요청', MATCH_APPROVED: '매칭 승인', MATCH_DECLINED: '매칭 거절', MATCH_CONFIRMED: '매칭 확정',
    MATCH_CONFIRM_REMINDER: '확정 기한 안내', MATCH_AUTO_CANCELLED: '매칭 자동 취소', MATCH_CONFIRMED_CANCELLED: '확정 후 취소',
    MATCH_ADMIN_CANCELLED: '관리자 취소', NEXT_DAY: '익일 돌봄 안내', ACTIVITY_REPORT_REMINDER: '활동 실적 등록 안내',
    SATISFACTION_REVIEW_REMINDER: '만족도·후기 작성 안내', REVIEW_EXPIRY_NOTICE: '심사 만료 예정 안내', REVIEW_ITEM_DECIDED: '심사 결과 안내',
    VOUCHER_CLAIM_APPROVED: '바우처 청구 승인', VOUCHER_CLAIM_REJECTED: '바우처 청구 반려', VOUCHER_CLAIM_PAID: '바우처 지급 완료',
  },
  audience: { USER: '이용자', CAREGIVER: '돌보미', ADMIN: '관리자', BOTH: '이용자·돌보미' },
  channel: { ALIMTALK: '알림톡', SMS: '문자', EMAIL: '이메일', DEMO: '데모 발송' },
  documentType: { QUALIFICATION: '자격증', CAREER: '경력 증명', CRIMINAL: '범죄경력 조회' },
};
const aliases = { gender: { F: 'FEMALE', M: 'MALE', 여: 'FEMALE', 남: 'MALE' } };

export function codeLabel(group, code) {
  if (code == null || code === '') return '-';
  const labels = groups[group];
  if (!labels) return String(code);
  return labels[code] || labels[aliases[group]?.[code]] || String(code);
}

export function codeOptions(group) {
  return Object.entries(groups[group] || {}).map(([value, label]) => ({ value, label }));
}

/** Relabels server-rendered elements marked with data-code-group and data-code; empty codes keep their fallback text. */
export function applyCodeLabels(root) {
  for (const element of root.querySelectorAll('[data-code-group]')) {
    if (element.dataset.code) element.textContent = codeLabel(element.dataset.codeGroup, element.dataset.code);
  }
}
