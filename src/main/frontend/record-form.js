export function registerRecordForm(doc, dialog, spec) {
  const { fields, sensitiveFields, label, prefix, messages } = spec;
  const selector = name => '[data-' + prefix + '-' + name + ']';
  const root = doc.querySelector(selector('manager'));
  if (!root) return () => {};
  const form = root.querySelector(selector('form'));
  const list = root.querySelector(selector('list'));
  const feedback = root.querySelector(selector('feedback'));
  const title = root.querySelector(selector('form-title'));
  const abort = new AbortController();
  let active = true;
  let busy = false;
  let dirty = false;
  let needsReload = false;
  let recordId = null;
  let revision = -1;
  let createKey = null;
  let policy = { completeAvailable: root.dataset.completeAvailable === 'true',
    sensitiveAllowed: root.dataset.sensitiveAllowed === 'true', archiveAvailable: root.dataset.archiveAvailable === 'true',
    requiredFields: (root.dataset.requiredFields || '').split(',').filter(Boolean) };

  function controls() {
    const locked = busy || needsReload;
    form.setAttribute('aria-busy', String(busy));
    root.querySelector(selector('general')).disabled = locked;
    root.querySelector(selector('sensitive')).disabled = locked || !policy.sensitiveAllowed;
    for (const button of root.querySelectorAll('button')) button.disabled = locked;
    root.querySelector(selector('reload')).disabled = busy;
    root.querySelector(selector('complete')).disabled = locked || !policy.completeAvailable;
    const archive = root.querySelector(selector('archive'));
    archive.hidden = !recordId;
    archive.disabled = locked || !recordId || !policy.archiveAvailable;
    root.querySelector(selector('sensitive-notice')).hidden = policy.sensitiveAllowed;
    root.querySelector(selector('policy-notice')).textContent = !policy.completeAvailable
      ? '작성완료 기준을 준비 중입니다. 임시저장은 이용할 수 있습니다.'
      : recordId && !policy.archiveAvailable ? '현재 삭제 기준을 준비 중입니다.' : '';
    for (const label of root.querySelectorAll('[data-required-for]')) {
      label.textContent = policy.requiredFields.includes(label.dataset.requiredFor) ? '(작성완료 시 필수)' : '';
    }
  }

  function clear() {
    form.reset();
    for (const name of fields) {
      const control = form.elements[name];
      if (spec.writeValue) spec.writeValue(name, control, null);
      else control.value = '';
      control.required = false;
    }
    recordId = null; revision = -1; createKey = null; dirty = false;
    title.textContent = '새 ' + label;
  }
  function fill(record) {
    recordId = record[spec.idKey]; revision = record.revision; createKey = null;
    for (const name of fields) { const control = form.elements[name]; if (spec.writeValue) spec.writeValue(name, control, record[name]); else control.value = record[name] ?? ''; }
    dirty = false;
    title.textContent = label + ' 수정 · ' + (record.writeStatus === 'COMPLETE' ? '작성완료' : '임시저장');
  }
  function showList(children) {
    list.replaceChildren();
    for (const record of children) {
      const li = doc.createElement('li');
      const button = doc.createElement('button');
      button.type = 'button'; button.className = 'krds-btn medium secondary'; button.setAttribute('data-' + prefix + '-id', record[spec.idKey]);
      button.textContent = spec.listLabel(record);
      button.setAttribute('aria-pressed', String(record[spec.idKey] === recordId));
      li.append(button); list.append(li);
    }
    if (!children.length) { const li = doc.createElement('li'); li.textContent = '등록된 ' + label + '가 없습니다.'; list.append(li); }
  }

  async function request(url, options = {}) {
    const headers = { Accept: 'application/json', ...options.headers };
    if (options.method && options.method !== 'GET') {
      const token = doc.querySelector('meta[name="csrf-token"]')?.content;
      const name = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !name) throw { userMessage: '보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.' };
      headers[name] = token;
    }
    const response = await fetch(url, { credentials: 'same-origin', cache: 'no-store', ...options, headers, signal: abort.signal });
    if (!active) throw { name: 'AbortError' };
    if (response.status === 401) { window.location.assign(root.dataset.loginUrl); throw { userMessage: '다시 로그인해 주세요.' }; }
    if (!response.ok) {
      let code;
      try { code = (await response.json()).code; } catch (_) { /* Use a safe status message. */ }
      throw { status: response.status, code, userMessage: messages[code]
        || (response.status === 409 || response.status === 412 ? '다른 화면에서 정보가 변경되었습니다. 현재 정보를 다시 불러와 주세요.'
          : response.status === 404 ? label + '를 찾을 수 없습니다. 현재 목록을 다시 불러와 주세요.'
          : response.status === 403 ? '계정 권한과 동의를 확인해 주세요.'
          : response.status === 400 ? '입력값을 확인해 주세요.' : label + '를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.') };
    }
const value=response.status === 204 ? null : await response.json();if(!active)throw new DOMException('Disposed','AbortError');return value;
  }
  async function refresh() {
    const nextPolicy = await request(`${root.dataset.apiUrl}/form-policy`);
    const children = await request(root.dataset.apiUrl);
    if (!active) return;
    policy = nextPolicy; if (spec.applyPolicy) spec.applyPolicy(root, policy);
    if (!policy.sensitiveAllowed) for (const name of sensitiveFields) form.elements[name].value = '';
    showList(children);
  }
  async function discard() {
    if (!dirty) return true;
    return (await dialog.fire({ title: '입력 내용을 닫으시겠습니까?', text: '저장하지 않은 입력 내용이 지워집니다.',
      showCancelButton: true, confirmButtonText: '입력 닫기' }))?.isConfirmed === true;
  }
  async function run(action, trigger) {
    if (busy || !active) return;
    busy = true; controls();
    try { await action(); }
    catch (error) {
      if (!active || error.name === 'AbortError') return;
      if ((error.status === 409 && error.code !== 'CHILD_IN_USE') || error.status === 412) needsReload = true;
      if (error.status === 403) for (const name of sensitiveFields) form.elements[name].value = '';
      feedback.textContent = error.userMessage || '처리 결과를 확인할 수 없습니다. 현재 정보를 다시 불러와 주세요.';
      try { await dialog.fire({ icon: 'error', title: label + ' 확인', text: feedback.textContent }); }
      catch (_) { /* Inline feedback remains available without the dialog CDN. */ }
    } finally {
      busy = false;
      if (active) {
        controls();
        if (trigger?.isConnected && !trigger.disabled && !trigger.hidden) trigger.focus();
        else title.focus();
      }
    }
  }
  async function save(mode) {
    if (needsReload || !(mode === 'DRAFT' || mode === 'COMPLETE')) return;
    if (mode === 'COMPLETE' && !policy.completeAvailable) return;
    const confirmed = await dialog.fire({ title: mode === 'COMPLETE' ? label + '를 작성완료하시겠습니까?' : label + '를 임시저장하시겠습니까?',
      showCancelButton: true, confirmButtonText: '저장' });
    if (!active || confirmed?.isConfirmed !== true) return;
    const payload = { writeStatus: mode, expectedRevision: revision };
    for (const name of fields) { const control = form.elements[name]; payload[name] = spec.readValue ? spec.readValue(name, control) : control.value === '' ? null : control.value; }
    if (!recordId && !createKey) {
      if (window.crypto.randomUUID) createKey = window.crypto.randomUUID();
      else {
        const bytes = window.crypto.getRandomValues(new Uint8Array(16));
        bytes[6] = (bytes[6] & 15) | 64; bytes[8] = (bytes[8] & 63) | 128;
        const hex = [...bytes].map(byte => byte.toString(16).padStart(2, '0')).join('');
        createKey = `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
      }
    }
    let saved = false;
    try {
      const result = await request(recordId ? `${root.dataset.apiUrl}/${encodeURIComponent(recordId)}` : root.dataset.apiUrl, {
        method: recordId ? 'PUT' : 'POST', headers: { 'Content-Type': 'application/json', ...(!recordId ? { 'Idempotency-Key': createKey } : {}) },
        body: JSON.stringify(payload),
      });
      saved = true;
      if (!active) return;
      recordId = result[spec.idKey]; revision = result.revision; dirty = false; createKey = null;
      await refresh();
      const detail = await request(`${root.dataset.apiUrl}/${encodeURIComponent(recordId)}`);
      if (!active) return;
      fill(detail);
      feedback.textContent = mode === 'COMPLETE' ? label + '를 작성완료했습니다.' : label + '를 임시저장했습니다.';
    } catch (error) {
      if (saved || !error.status || error.status >= 500) {
        needsReload = true;
        throw { userMessage: saved ? '저장은 완료했으나 현재 정보를 표시하지 못했습니다. 다시 불러와 확인해 주세요.'
          : error.userMessage || '저장 결과를 확인하지 못했습니다. 현재 정보를 다시 불러와 확인해 주세요.' };
      }
      throw error;
    }
  }
  function submit(event) {
    event.preventDefault();
    if (busy || needsReload) return;
    const button = event.submitter || root.querySelector(selector('draft'));
    for (const name of fields) form.elements[name].required = button.value === 'COMPLETE' && policy.requiredFields.includes(name);
    if (!form.reportValidity()) return;
    if (spec.validate) { const problem = spec.validate(button.value, form, policy); if (problem) { feedback.textContent = problem; return; } }
    run(() => save(button.value), button);
  }
  function click(event) {
    const selected = event.target.closest(selector('id'));
    const fresh = event.target.closest(selector('new'));
    const reload = event.target.closest(selector('reload'));
    const archive = event.target.closest(selector('archive'));
    const trigger = selected || fresh || reload || archive;
    if (!trigger) return;
    run(async () => {
      if (archive) {
        if (!recordId || !policy.archiveAvailable || needsReload) return;
        const confirmed = await dialog.fire({ title: label + '를 목록에서 삭제하시겠습니까?',
          text: '현재 관리 목록에서 제거하고 원천 기록은 보관합니다.', showCancelButton: true, confirmButtonText: '목록에서 삭제' });
        if (!active || confirmed?.isConfirmed !== true) return;
        let removed = false;
        try {
          await request(`${root.dataset.apiUrl}/${encodeURIComponent(recordId)}`, { method: 'DELETE', headers: { 'If-Match': `"${revision}"` } });
          removed = true;
          if (!active) return;
          clear(); await refresh(); feedback.textContent = label + '를 현재 목록에서 삭제했습니다.';
        } catch (error) {
          if (removed || !error.status || error.status >= 500) {
            needsReload = true;
            throw { userMessage: removed ? '목록에서 삭제했으나 현재 상태를 불러오지 못했습니다. 다시 확인해 주세요.'
              : error.userMessage || '삭제 결과를 확인하지 못했습니다. 현재 정보를 다시 불러와 주세요.' };
          }
          throw error;
        }
      } else {
        if (!(await discard()) || !active) return;
        if (fresh) {
          clear(); needsReload = false; feedback.textContent = '새 ' + label + '를 입력해 주세요.';
        } else {
          await refresh();
          const id = selected?.getAttribute('data-' + prefix + '-id') || recordId;
          if (id) {
            const detail = await request(`${root.dataset.apiUrl}/${encodeURIComponent(id)}`);
            if (!active) return;
            fill(detail);
          } else clear();
          needsReload = false; feedback.textContent = '현재 ' + label + '를 불러왔습니다.';
        }
        if (active) title.focus();
      }
    }, trigger);
  }
  function input() { dirty = true; }
  form.addEventListener('submit', submit);
  form.addEventListener('input', input);
  root.addEventListener('click', click);
  if (spec.applyPolicy) spec.applyPolicy(root, policy);
  controls();
  function cleanup() {
    active = false; abort.abort(); clear(); list.replaceChildren();
    needsReload = true; busy = false; controls();
    form.removeEventListener('submit', submit); form.removeEventListener('input', input); root.removeEventListener('click', click);
    window.removeEventListener('pagehide', cleanup); doc.removeEventListener('htmx:beforeCleanupElement', beforeCleanup);
  }
  function beforeCleanup(event) { if (event.detail?.elt === root || event.detail?.elt?.contains(root)) cleanup(); }
  window.addEventListener('pagehide', cleanup); doc.addEventListener('htmx:beforeCleanupElement', beforeCleanup);
  return cleanup;
}
