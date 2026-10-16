/** Match request status display (ICARE-25): a KRDS badge and a compact 요청 → 승인 → 확정 progress list. Codes and labels follow status-labels.js. */
const STEPS = ['요청', '승인', '확정'];
const ACTIVE_STEP = { REQUESTED: 0, APPROVED: 1, CONFIRMED: 2 };

export function matchBadge(row) {
  switch (row.status) {
    case 'REQUESTED': return { label: '요청 중', tone: 'bg-light-information' };
    case 'APPROVED': return { label: '승인', tone: 'bg-light-warning' };
    case 'CONFIRMED': return { label: '확정', tone: 'bg-light-success' };
    case 'CANCELLED':
      if (row.cancelCause === 'CAREGIVER_DECLINED') return { label: '거절', tone: 'bg-light-danger' };
      if (row.cancelCause === 'AUTO_CANCEL') return { label: '자동취소', tone: 'bg-light-gray' };
      return { label: '취소', tone: 'bg-light-gray' };
    default: return { label: String(row.status ?? '-'), tone: 'bg-light-gray' };
  }
}

/** Steps with a state each: done, current, upcoming, or ended for every step of a cancelled request. */
export function matchSteps(row) {
  const current = ACTIVE_STEP[row.status];
  return STEPS.map((label, index) => ({
    label,
    state: current === undefined ? 'ended' : index < current ? 'done' : index === current ? 'current' : 'upcoming',
  }));
}

/** Fills a table cell with the badge and the progress list (text nodes only). */
export function fillStatusCell(doc, td, row) {
  const badge = doc.createElement('span');
  const { label, tone } = matchBadge(row);
  badge.className = `krds-badge ${tone}`;
  badge.textContent = label;
  const list = doc.createElement('ol');
  list.className = 'match-steps';
  const steps = matchSteps(row);
  const current = steps.find(step => step.state === 'current');
  list.setAttribute('aria-label', current ? `진행 단계: ${current.label} 단계` : `진행 단계: ${label}로 종료`);
  for (const step of steps) {
    const item = doc.createElement('li');
    item.className = `match-step is-${step.state}`;
    item.textContent = step.label;
    if (step.state === 'current') item.setAttribute('aria-current', 'step');
    list.append(item);
  }
  td.append(badge, list);
  return td;
}
