import { codeLabel } from './code-labels.js';
import { fillSelect, renderCheckGroup, readCheckGroup } from './code-controls.js';

const arrays = ['qualifications','experiences','availableAgeBands','careTypes','regionCodes'];
const codeArrays = { availableAgeBands:'ageBand', careTypes:'careType', regionCodes:'region' };
const scalar = ['activityTime','desiredHourlyRate','emergencyCareAvailable','selfIntroduction'];
const BIRTH_AGE_MIN = 18, BIRTH_AGE_MAX = 80;

/** Splits "YYYY-MM" into year and month strings; anything else yields empty parts. */
export function splitBirthYearMonth(value) {
  const match = /^(\d{4})-(\d{2})$/.exec(value || '');
  return match ? { year:match[1],month:String(Number(match[2])) } : { year:'',month:'' };
}
/** Combines year and month selects into the API value. `incomplete` is true when only one of them is chosen. */
export function joinBirthYearMonth(year, month) {
  if (!year && !month) return { value:null,incomplete:false };
  if (!year || !month) return { value:null,incomplete:true };
  return { value:`${year}-${String(month).padStart(2,'0')}`,incomplete:false };
}
export function birthYearChoices(currentYear = new Date().getFullYear()) {
  const years = [];
  for (let year = currentYear - BIRTH_AGE_MIN; year >= currentYear - BIRTH_AGE_MAX; year--) years.push(year);
  return years;
}
const labels = { gender:'성별',birthYearMonth:'생년월',qualifications:'자격',experiences:'경력',availableAgeBands:'돌봄 가능 연령대',careTypes:'돌봄 유형',regionCodes:'활동 지역',activityTime:'활동 시간',desiredHourlyRate:'희망시급',emergencyCareAvailable:'긴급돌봄',selfIntroduction:'자기소개' };

export function profileSnapshotText(detail) {
  const group = { gender:'gender',...codeArrays };
  return Object.keys(labels).map(name => {
    const value = detail[name];
    const text = item => group[name] ? codeLabel(group[name],item) : item;
    const display = Array.isArray(value) ? value.length ? value.map(text).join(', ') : '미입력'
      : value == null || value === '' ? '미입력' : name === 'emergencyCareAvailable' ? value ? '가능' : '불가' : text(value);
    return `${labels[name]}: ${display}`;
  }).join('\n');
}

export function validateProfileFields(payload, required = []) {
  for (const name of arrays) {
    const values = payload[name];
    if (!Array.isArray(values) || values.length > 50 || new Set(values).size !== values.length
        || values.some(value => typeof value !== 'string' || !value.trim() || value.length > 256)) return `${labels[name]} 항목을 확인해 주세요. 빈 항목·중복 항목은 저장할 수 없습니다.`;
  }
  for (const name of required) {
    const value = payload[name];
    if (value == null || typeof value === 'string' && !value.trim() || Array.isArray(value) && !value.length) return `${labels[name] || '필수'} 항목을 입력해 주세요.`;
  }
  return null;
}

export function registerCaregiverProfile(doc, dialog) {
  const root = doc.querySelector('[data-profile-manager]');
  if (!root) return () => {};
  const find = name => root.querySelector(`[data-profile-${name}]`);
  const form = find('form'), feedback = find('feedback'), title = find('title');
  const abort = new AbortController();
  let active = true, busy = false, dirty = false, needsReload = true, exists = false, revision = -1, submissionKey = null, recent = null;
  let policy = { submissionAvailable:false,clearAvailable:false,requiredFields:[] };
  let itemNumber = 0;
  let ownsDialog = false;
  async function showDialog(options) {
    if (!active) return { isConfirmed:false };
    ownsDialog = true;
    try { return await dialog.fire(options); } finally { ownsDialog = false; }
  }
  function controls() {
    find('fields').disabled = busy || needsReload;
    find('save').disabled = busy || needsReload;
    find('submit').disabled = busy || needsReload || !exists || !policy.submissionAvailable;
    find('clear').disabled = busy || needsReload || !exists || !policy.clearAvailable;
    find('reload').disabled = busy;
    find('submission').hidden = !recent;
    find('submission').disabled = busy || needsReload;
    find('policy-notice').textContent = policy.credentialsConsentMissing ? '선택한 증빙 사용에 필요한 동의를 확인해 주세요. 임시저장은 이용할 수 있습니다.'
      : policy.credentialsBlocked ? '선택한 증빙 파일의 검사가 완료되지 않았습니다. 임시저장은 이용할 수 있습니다.'
      : policy.submissionAvailable ? '제출 전 필수항목을 확인합니다.' : '제출은 운영 정책이 확정되면 이용할 수 있습니다. 임시저장은 이용할 수 있습니다.';
    form.setAttribute('aria-busy',String(busy));
    for (const label of root.querySelectorAll('[data-required-for]')) label.textContent = policy.requiredFields.includes(label.dataset.requiredFor) ? '(제출 시 필수)' : '';
  }
  function addItem(name, value = '') {
    const container = root.querySelector(`[data-profile-array="${name}"] [data-profile-items]`);
    if (container.children.length >= 50) { feedback.textContent = '항목은 최대 50개까지 입력할 수 있습니다.'; return; }
    const row = doc.createElement('div'), label = doc.createElement('label'), input = doc.createElement('textarea'), remove = doc.createElement('button');
    input.id = `profile-item-${++itemNumber}`; input.maxLength = 256; input.rows = 2; input.className = 'krds-input medium'; input.value = value; input.autocomplete = 'off';
    label.htmlFor = input.id; label.textContent = `${labels[name]} 항목`;
    remove.type = 'button'; remove.className = 'krds-btn small tertiary'; remove.textContent = '항목 삭제';
    remove.addEventListener('click', () => { if (busy || needsReload) return; row.remove(); inputChanged(); root.querySelector(`[data-profile-add="${name}"]`).focus(); });
    row.append(label,input,remove); container.append(row); return input;
  }
  const codeBox = name => root.querySelector(`[data-profile-codes="${name}"]`);
  function renderChoices(record = {}) {
    fillSelect(doc,form.elements.gender,'gender','선택해 주세요',record.gender);
    const birth = splitBirthYearMonth(record.birthYearMonth);
    const year = form.elements.birthYear, month = form.elements.birthMonth;
    const years = birthYearChoices().map(String);
    if (birth.year && !years.includes(birth.year)) years.push(birth.year);
    year.replaceChildren(...[['','연도'],...years.map(item => [item,`${item}년`])].map(([value,text]) => { const option = doc.createElement('option'); option.value = value; option.textContent = text; return option; }));
    month.replaceChildren(...[['','월'],...Array.from({ length:12 },(_,i) => [String(i + 1),`${i + 1}월`])].map(([value,text]) => { const option = doc.createElement('option'); option.value = value; option.textContent = text; return option; }));
    year.value = birth.year; month.value = birth.month;
    for (const [name,group] of Object.entries(codeArrays)) renderCheckGroup(doc,codeBox(name),group,record[name] || []);
  }
  function clearInputs() {
    form.reset();
    for (const name of scalar) form.elements[name].value = '';
    for (const name of arrays) if (!codeArrays[name]) root.querySelector(`[data-profile-array="${name}"] [data-profile-items]`).replaceChildren();
    renderChoices();
  }
  function fill(record) {
    clearInputs();
    renderChoices(record);
    for (const name of scalar) form.elements[name].value = record[name] == null ? '' : String(record[name]);
    for (const name of arrays) if (!codeArrays[name]) for (const value of record[name] || []) addItem(name,value);
    exists = record.exists; revision = record.revision; dirty = false; submissionKey = null;
    find('state').textContent = !exists ? '작성본이 없습니다.' : record.writeStatus === 'SUBMITTED' ? '현재 작성본은 제출된 내용과 같습니다.' : '임시저장 작성본입니다. 아직 제출되지 않았습니다.';
  }
  const birth = () => joinBirthYearMonth(form.elements.birthYear.value,form.elements.birthMonth.value);
  const birthMessage = '생년과 월을 모두 선택하거나 모두 비워 주세요.';
  function payload() {
    const result = { expectedRevision:revision };
    for (const name of scalar) {
      const value = form.elements[name].value;
      result[name] = value === '' ? null : name === 'emergencyCareAvailable' ? value === 'true' : name === 'desiredHourlyRate' ? Number(value) : value;
    }
    for (const name of arrays) result[name] = codeArrays[name] ? readCheckGroup(codeBox(name)) : [...root.querySelectorAll(`[data-profile-array="${name}"] textarea`)].map(input => input.value);
    result.gender = form.elements.gender.value || null;
    result.birthYearMonth = birth().value;
    return result;
  }
  const errors = { PROFILE_CREDENTIAL_NOT_READY:'선택한 증빙 파일의 검사가 완료되지 않았습니다.', REQUIRED_CONSENT_MISSING:'필수 동의를 확인해 주세요.',REQUIRED_PROFILE_FIELD_MISSING:'제출 필수항목을 확인해 주세요.',PROFILE_SUBMISSION_POLICY_UNAVAILABLE:'제출은 운영 정책이 확정되면 이용할 수 있습니다.',PROFILE_ALREADY_SUBMITTED:'이미 제출한 작성본입니다. 현재 상태를 다시 불러와 주세요.',PROFILE_DELETION_POLICY_UNAVAILABLE:'작성본 삭제는 운영 정책이 확정되면 이용할 수 있습니다.' };
  async function request(url, options = {}) {
    const headers = { Accept:'application/json',...options.headers };
    if (options.method) {
      const token = doc.querySelector('meta[name="csrf-token"]')?.content, name = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !name) throw { userMessage:'보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.' };
      headers[name] = token;
    }
    const response = await fetch(url,{ credentials:'same-origin',cache:'no-store',...options,headers,signal:abort.signal });
    if (!active) throw { name:'AbortError' };
    if (response.status === 401) { window.location.assign(root.dataset.loginUrl); throw { userMessage:'다시 로그인해 주세요.' }; }
    if (!response.ok) {
      let code; try { code = (await response.json()).code; } catch (_) { /* Use safe status feedback. */ }
      throw { status:response.status,userMessage:errors[code] || (response.status === 409 || response.status === 412 ? '작성본이 변경되었습니다. 현재 정보를 다시 불러와 주세요.' : response.status === 403 ? '권한과 동의를 확인해 주세요.' : response.status === 400 ? '입력값을 확인해 주세요.' : '사전정보를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.') };
    }
const value=response.status === 204 ? null : await response.json();if(!active)throw new DOMException('Disposed','AbortError');return value;
  }
  async function refresh() {
    const nextPolicy = await request(`${root.dataset.apiUrl}/form-policy`);
    const record = await request(root.dataset.apiUrl);
    const history = await request(`${root.dataset.apiUrl}/submissions?size=1`);
    if (!active) return;
    policy = nextPolicy; fill(record); recent = history.items[0]?.submissionId || null; needsReload = false;
  }
  async function run(action,trigger) {
    if (busy || !active) return; busy = true; controls();
    try { await action(); }
    catch (error) {
      if (!active || error.name === 'AbortError') return;
      if (error.status === 409 || error.status === 412) needsReload = true;
      if (error.status === 403) { clearInputs(); recent = null; needsReload = true; }
      feedback.textContent = error.userMessage || '처리 결과를 확인하지 못했습니다. 다시 불러와 확인해 주세요.';
      try { await showDialog({ icon:'error',title:'사전정보 확인',text:feedback.textContent }); } catch (_) { /* Inline feedback remains available. */ }
    } finally {
      busy = false;
      if (active) { controls(); if (trigger?.isConnected && !trigger.disabled && !trigger.hidden) trigger.focus(); else title.focus(); }
    }
  }
  async function mutate(kind) {
    let data;
    if (kind === 'submit') {
      if (dirty) { feedback.textContent = '변경 내용을 먼저 임시저장한 뒤 제출해 주세요.'; return; }
      policy = await request(`${root.dataset.apiUrl}/form-policy`);
      if (!policy.submissionAvailable || !exists) return;
      const problem = birth().incomplete ? birthMessage : validateProfileFields(payload(),policy.requiredFields);
      if (problem) { feedback.textContent = problem; return; }
    } else if (kind === 'save') {
      data = payload(); const problem = birth().incomplete ? birthMessage : validateProfileFields(data);
      if (problem) { feedback.textContent = problem; return; }
    } else if (!policy.clearAvailable || !exists) return;
    const confirmed = await showDialog({ title:kind === 'save' ? '작성본을 임시저장하시겠습니까?' : kind === 'submit' ? '현재 작성본을 심사에 제출하시겠습니까?' : '현재 작성본을 삭제하시겠습니까?',
      text:kind === 'clear' ? '이미 제출한 사본은 유지됩니다.' : kind === 'submit' ? '제출 후 수정한 내용은 이 제출 사본에 반영되지 않습니다.' : '',showCancelButton:true,confirmButtonText:kind === 'submit' ? '제출' : kind === 'clear' ? '작성본 삭제' : '저장' });
    if (!active || !confirmed?.isConfirmed) return;
    if (kind === 'submit' && !submissionKey) submissionKey = window.crypto.randomUUID();
    let applied = false;
    try {
      await request(root.dataset.apiUrl + (kind === 'submit' ? '/submissions' : ''),{
        method:kind === 'save' ? 'PUT' : kind === 'submit' ? 'POST' : 'DELETE',
        headers:kind === 'clear' ? { 'If-Match':`"${revision}"` } : { 'Content-Type':'application/json',...(kind === 'submit' ? { 'Idempotency-Key':submissionKey } : {}) },
        ...(kind === 'clear' ? {} : { body:JSON.stringify(kind === 'save' ? data : { expectedRevision:revision }) }) });
      applied = true; await refresh();
      feedback.textContent = kind === 'save' ? '작성본을 임시저장했습니다.' : kind === 'submit' ? '사전정보를 제출했습니다. 제출은 승인을 의미하지 않습니다.' : '현재 작성본을 삭제했습니다.';
    } catch (error) {
      if (applied || !error.status || error.status >= 500) { needsReload = true; throw { userMessage:applied ? '처리는 완료했으나 현재 정보를 불러오지 못했습니다. 다시 불러와 확인해 주세요.' : error.userMessage || '처리 결과가 불명확합니다. 현재 정보를 다시 불러와 확인해 주세요.' }; }
      throw error;
    }
  }
  function submit(event) { event.preventDefault(); if (busy || needsReload || !form.reportValidity()) return; run(() => mutate('save'),find('save')); }
  function inputChanged() { dirty = true; find('state').textContent = '저장하지 않은 변경이 있습니다.'; }
  function click(event) {
    const add = event.target.closest('[data-profile-add]');
    if (add && !busy && !needsReload) { const control = addItem(add.dataset.profileAdd); if (control) { inputChanged(); control.focus(); } return; }
    const trigger = event.target.closest('[data-profile-submit],[data-profile-clear],[data-profile-reload],[data-profile-submission]');
    if (!trigger || busy || needsReload && trigger !== find('reload')) return;
    run(async () => {
      if (trigger === find('reload')) {
        if (dirty && !(await showDialog({ title:'저장하지 않은 입력을 닫고 다시 불러오시겠습니까?',showCancelButton:true }))?.isConfirmed) return;
        await refresh(); feedback.textContent = '현재 작성본을 불러왔습니다.';
      } else if (trigger === find('submission')) {
        const detail = await request(`${root.dataset.apiUrl}/submissions/${encodeURIComponent(recent)}`);
        if (!active) return;
        await showDialog({ title:`제출 사본 ${detail.submissionNo}`,text:profileSnapshotText(detail),
          customClass:{ htmlContainer:'profile-snapshot',confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary' } });
      } else await mutate(trigger === find('submit') ? 'submit' : 'clear');
    },trigger);
  }
  form.addEventListener('submit',submit); form.addEventListener('input',inputChanged); root.addEventListener('click',click);
  renderChoices();
  run(async () => { await refresh(); if (active) feedback.textContent = '현재 작성본을 불러왔습니다.'; },find('reload'));
  function cleanup() { active = false; abort.abort(); if (ownsDialog) { const content = dialog.getHtmlContainer?.(); if (content) content.textContent = ''; dialog.close?.(); } clearInputs(); recent = null; needsReload = true; controls(); form.removeEventListener('submit',submit); form.removeEventListener('input',inputChanged); root.removeEventListener('click',click); window.removeEventListener('pagehide',cleanup); doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup); }
  function beforeCleanup(event) { if (event.detail?.elt === root || event.detail?.elt?.contains(root)) cleanup(); }
  window.addEventListener('pagehide',cleanup); doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);
  return cleanup;
}
