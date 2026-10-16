import { emptyStateNode } from './empty-state.js';

export function registerRecordForm(doc, dialog, spec) {
  const { fields, sensitiveFields, label, prefix, messages } = spec;
  const selector = name => '[data-' + prefix + '-' + name + ']';
  const root = doc.querySelector(selector('manager'));
  if (!root) return () => {};
  const modal = root.querySelector(selector('modal'));
  if (!modal) return () => {};
  const part = name => modal.querySelector(selector(name));
  const form = part('form');
  const list = root.querySelector(selector('list'));
  const feedback = root.querySelector(selector('feedback'));
  const fresh = root.querySelector(selector('new'));
  const pageReload = root.querySelector(selector('reload'));
  const title = part('form-title');
  const modalFeedback = part('modal-feedback');
  const closeButton = part('close');
  const modalReload = part('modal-reload');
  // The dialog lives outside the page container so the whole page can be made inert while it is open.
  doc.body.append(modal);
  const abort = new AbortController();
  let active = true;
  let busy = false;
  let dirty = false;
  let needsReload = false;
  let recordId = null;
  let revision = -1;
  let createKey = null;
  let modalOpen = false;
  let opener = null;
  let loadingId = null;
  let focusDone = false;
  let savedTimer = null;
  let inerted = [];
  let policy = { completeAvailable: root.dataset.completeAvailable === 'true',
    sensitiveAllowed: root.dataset.sensitiveAllowed === 'true', archiveAvailable: root.dataset.archiveAvailable === 'true',
    requiredFields: (root.dataset.requiredFields || '').split(',').filter(Boolean) };

  function controls() {
    const locked = busy || needsReload;
    form.setAttribute('aria-busy', String(busy));
    part('general').disabled = locked;
    part('sensitive').disabled = locked || !policy.sensitiveAllowed;
    for (const button of list.querySelectorAll('button')) button.disabled = needsReload;
    fresh.disabled = needsReload;
    pageReload.disabled = busy;
    part('draft').disabled = locked;
    part('complete').disabled = locked || !policy.completeAvailable;
    closeButton.disabled = busy;
    modalReload.hidden = !needsReload;
    modalReload.disabled = busy;
    const archive = part('archive');
    archive.hidden = !recordId;
    archive.disabled = locked || !recordId || !policy.archiveAvailable;
    part('sensitive-notice').hidden = policy.sensitiveAllowed;
    part('policy-notice').textContent = !policy.completeAvailable
      ? '작성완료는 운영 정책이 확정되면 이용할 수 있습니다. 임시저장은 이용할 수 있습니다.'
      : recordId && !policy.archiveAvailable ? '삭제는 운영 정책이 확정되면 이용할 수 있습니다.' : '';
    for (const label of modal.querySelectorAll('[data-required-for]')) {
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
    recordId = null; revision = -1; createKey = null; dirty = false; modalFeedback.textContent = '';
    title.textContent = '새 ' + label;
  }
  function fill(record) {
    recordId = record[spec.idKey]; revision = record.revision; createKey = null;
    for (const name of fields) { const control = form.elements[name]; if (spec.writeValue) spec.writeValue(name, control, record[name]); else control.value = record[name] ?? ''; }
    dirty = false;
    title.textContent = label + ' 수정 · ' + (record.writeStatus === 'COMPLETE' ? '작성완료' : '임시저장');
  }
  function make(tag, className, text) {
    const node = doc.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }
  function paintLoading(button, on) {
    if (!button) return;
    button.querySelector('.record-action-text').textContent = on ? '불러오는 중' : '수정';
    if (on) button.setAttribute('aria-busy', 'true'); else button.removeAttribute('aria-busy');
  }
  function cardButton(id) {
    return [...list.querySelectorAll(selector('id'))].find(button => button.getAttribute('data-' + prefix + '-id') === id) || null;
  }
  function showList(records) {
    list.replaceChildren();
    records.forEach((record, index) => {
      const id = record[spec.idKey], info = spec.card(record, index);
      const li = make('li', 'record-card');
      const body = make('div', 'record-card-body');
      const complete = record.writeStatus === 'COMPLETE';
      body.append(make('strong', 'record-card-title', info.title), make('span', 'record-card-meta', info.meta),
        make('span', 'krds-badge ' + (complete ? 'bg-light-success' : 'bg-light-gray'), complete ? '작성완료' : '임시저장'));
      const actions = make('div', 'record-card-actions');
      const button = make('button', 'krds-btn small secondary');
      button.setAttribute('type', 'button'); button.setAttribute('data-' + prefix + '-id', id);
      button.append(make('span', 'sr-only', spec.cardName(info.title, info)), make('span', 'record-action-text', '수정'));
      button.disabled = needsReload;
      if (id === loadingId) paintLoading(button, true);
      actions.append(button);
      const extra = spec.cardExtra ? spec.cardExtra(record, root) : null;
      if (extra) actions.append(extra);
      li.append(body, actions); list.append(li);
    });
    if (!records.length) {
      const empty = make('li', 'record-card-empty');
      empty.append(emptyStateNode(doc, { icon: prefix, message: '등록된 ' + label + '가 없습니다.' }));
      list.append(empty);
    }
  }

  const focusable = () => [...modal.querySelectorAll('button, input, select, textarea, a')].filter(node =>
    !node.disabled && !node.hidden && node.type !== 'hidden' && !node.closest('fieldset[disabled]') && !node.closest('[hidden]'));
  function showModal() {
    modalOpen = true;
    modal.classList.add('shown', 'in');
    modal.querySelector('.modal-back')?.classList.add('in');
    doc.body.classList.add('record-modal-open');
    inerted = [...doc.body.children].filter(node => node !== modal && !node.classList.contains('swal2-container') && !node.inert);
    for (const node of inerted) node.inert = true;
    title.focus();
  }
  function hideModal() {
    modalOpen = false;
    modal.classList.remove('shown', 'in');
    modal.querySelector('.modal-back')?.classList.remove('in');
    doc.body.classList.remove('record-modal-open');
    for (const node of inerted) node.inert = false;
    inerted = [];
  }
  function focusOpener() {
    focusDone = true;
    const found = opener?.id ? cardButton(opener.id) : opener?.reload ? pageReload : fresh;
    [found, fresh, pageReload].find(node => node && node.isConnected && !node.disabled)?.focus();
  }
  function highlight(id) {
    const button = cardButton(id);
    if (!button) return;
    const item = button.closest('li');
    item.classList.add('record-card-saved');
    clearTimeout(savedTimer);
    savedTimer = setTimeout(() => item.classList.remove('record-card-saved'), 3000);
    focusDone = true; button.focus();
  }
  function keydown(event) {
    if (event.key === 'Escape') { event.preventDefault(); if (!busy) closeModal(); return; }
    if (event.key !== 'Tab') return;
    const items = focusable();
    if (!items.length) { event.preventDefault(); title.focus(); return; }
    const first = items[0], last = items[items.length - 1], current = doc.activeElement;
    if (event.shiftKey ? (current === first || current === title || !modal.contains(current)) : (current === last || !modal.contains(current))) {
      event.preventDefault(); (event.shiftKey ? last : first).focus();
    }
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
    policy = nextPolicy; if (spec.applyPolicy) spec.applyPolicy(modal, policy);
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
    busy = true; focusDone = false; controls();
    try { await action(); }
    catch (error) {
      if (!active || error.name === 'AbortError') return;
      if ((error.status === 409 && error.code !== 'CHILD_IN_USE') || error.status === 412) needsReload = true;
      if (error.status === 403) for (const name of sensitiveFields) form.elements[name].value = '';
      feedback.textContent = error.userMessage || '처리 결과를 확인할 수 없습니다. 현재 정보를 다시 불러와 주세요.';
      if (modalOpen) modalFeedback.textContent = feedback.textContent;
      try { await dialog.fire({ icon: 'error', title: label + ' 확인', text: feedback.textContent }); }
      catch (_) { /* Inline feedback remains available without the dialog CDN. */ }
    } finally {
      busy = false;
      if (active) {
        controls();
        if (modalOpen) {
          if (trigger && modal.contains(trigger) && trigger.isConnected && !trigger.disabled && !trigger.hidden) trigger.focus();
          else title.focus();
        } else if (!focusDone) focusOpener();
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
      const savedId = recordId;
      await refresh();
      if (!active) return;
      clear(); hideModal();
      feedback.textContent = mode === 'COMPLETE' ? label + '를 작성완료했습니다.' : label + '를 임시저장했습니다.';
      highlight(savedId);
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
    modalFeedback.textContent = '';
    const button = event.submitter || part('draft');
    for (const name of fields) form.elements[name].required = button.value === 'COMPLETE' && policy.requiredFields.includes(name);
    if (!form.reportValidity()) return;
    if (spec.validate) { const problem = spec.validate(button.value, form, policy); if (problem) { feedback.textContent = problem; modalFeedback.textContent = problem; return; } }
    run(() => save(button.value), button);
  }
  function closeModal() {
    run(async () => {
      if (!(await discard()) || !active) return;
      clear(); hideModal(); focusOpener();
    }, closeButton);
  }
  function click(event) {
    if (event.target.closest(selector('close'))) { if (!busy) closeModal(); return; }
    const selected = event.target.closest(selector('id'));
    const open = event.target.closest(selector('new'));
    const reload = event.target.closest(selector('reload'));
    const inModalReload = event.target.closest(selector('modal-reload'));
    const archive = event.target.closest(selector('archive'));
    const trigger = selected || open || reload || inModalReload || archive;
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
          clear(); await refresh();
          if (!active) return;
          hideModal(); feedback.textContent = label + '를 현재 목록에서 삭제했습니다.'; focusOpener();
        } catch (error) {
          if (removed || !error.status || error.status >= 500) {
            needsReload = true;
            throw { userMessage: removed ? '목록에서 삭제했으나 현재 상태를 불러오지 못했습니다. 다시 확인해 주세요.'
              : error.userMessage || '삭제 결과를 확인하지 못했습니다. 현재 정보를 다시 불러와 주세요.' };
          }
          throw error;
        }
      } else if (selected) {
        const id = selected.getAttribute('data-' + prefix + '-id');
        opener = { id }; loadingId = id; paintLoading(selected, true);
        try {
          await refresh();
          const detail = await request(`${root.dataset.apiUrl}/${encodeURIComponent(id)}`);
          if (!active) return;
          clear(); fill(detail); needsReload = false; feedback.textContent = ''; showModal();
        } finally { loadingId = null; paintLoading(cardButton(id), false); }
      } else if (open) {
        opener = { fresh: true };
        clear(); needsReload = false; feedback.textContent = ''; showModal();
      } else if (inModalReload) {
        if (!(await discard()) || !active) return;
        await refresh();
        if (recordId) {
          const detail = await request(`${root.dataset.apiUrl}/${encodeURIComponent(recordId)}`);
          if (!active) return;
          fill(detail);
        } else clear();
        needsReload = false; modalFeedback.textContent = '현재 ' + label + '를 불러왔습니다.'; title.focus();
      } else {
        opener = { reload: true };
        await refresh();
        needsReload = false; feedback.textContent = '현재 ' + label + ' 목록을 불러왔습니다.';
      }
    }, trigger);
  }
  function input() { dirty = true; }
  form.addEventListener('submit', submit);
  form.addEventListener('input', input);
  root.addEventListener('click', click);
  modal.addEventListener('click', click);
  modal.addEventListener('keydown', keydown);
  if (spec.applyPolicy) spec.applyPolicy(modal, policy);
  controls();
  function cleanup() {
    active = false; abort.abort(); clear(); list.replaceChildren(); clearTimeout(savedTimer); hideModal();
    needsReload = true; busy = false; controls(); modal.remove();
    form.removeEventListener('submit', submit); form.removeEventListener('input', input); root.removeEventListener('click', click); modal.removeEventListener('click', click); modal.removeEventListener('keydown', keydown);
    window.removeEventListener('pagehide', cleanup); doc.removeEventListener('htmx:beforeCleanupElement', beforeCleanup);
  }
  function beforeCleanup(event) { if (event.detail?.elt === root || event.detail?.elt?.contains(root)) cleanup(); }
  window.addEventListener('pagehide', cleanup); doc.addEventListener('htmx:beforeCleanupElement', beforeCleanup);
  return cleanup;
}
