import { downloadResponse, fileSelectedLabel } from './file-transfer.js';
import { statusLabel, statusOptions } from './status-labels.js';

const messages = {
  ACCESS_DENIED: '이용 권한을 확인해 주세요.',
  VOUCHER_ACCOUNT_NOT_ELIGIBLE: '바우처 지원 대상자로 승인된 이용자만 입금계좌를 관리할 수 있습니다.',
  VOUCHER_ACCOUNT_CONSENT_REQUIRED: '입금계좌 수집·이용 동의 후 이용해 주세요.',
  VOUCHER_ACCOUNT_CONSENT_POLICY_UNAVAILABLE: '입금계좌 등록은 운영 정책이 확정되면 이용할 수 있습니다.',
  REQUIRED_CONSENT_MISSING: '필수 동의를 확인한 뒤 이용해 주세요.',
  INVALID_VOUCHER_BANK_CODE: '은행 코드는 영문·숫자 2~8자로 입력해 주세요.',
  INVALID_VOUCHER_ACCOUNT_NUMBER: '계좌번호는 숫자 8~20자로 입력해 주세요. 하이픈은 사용할 수 있습니다.',
  INVALID_VOUCHER_HOLDER_NAME: '예금주를 올바르게 입력해 주세요.',
  VOUCHER_ACCOUNT_REVISION_CONFLICT: '다른 화면에서 계좌가 변경되었습니다. 현재 정보를 다시 불러와 주세요.',
  VOUCHER_ACCOUNT_WRITE_CONFLICT: '다른 화면에서 계좌가 변경되었습니다. 현재 정보를 다시 불러와 주세요.',
  VOUCHER_ACCOUNT_REQUIRED: '입금계좌를 먼저 저장해 주세요.',
  VOUCHER_PROOF_STORAGE_POLICY_UNAVAILABLE: '계좌사본 등록은 운영 정책이 확정되면 이용할 수 있습니다.',
  INVALID_CREDENTIAL_FORMAT: '허용되지 않는 파일 형식입니다.',
  INVALID_CREDENTIAL_FILENAME: '파일 이름을 확인해 주세요.',
  INVALID_CREDENTIAL_IMAGE: '이미지를 읽을 수 없습니다. 다른 파일을 선택해 주세요.',
  CREDENTIAL_IMAGE_TOO_LARGE: '이미지 크기가 허용 한도를 넘었습니다.',
  CREDENTIAL_FILE_TOO_LARGE: '파일 용량이 허용 한도를 넘었습니다.',
  EMPTY_CREDENTIAL_FILE: '파일을 선택해 주세요.',
  CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE: '계좌사본 업로드는 운영 정책이 확정되면 이용할 수 있습니다.',
  CREDENTIAL_SCANNER_UNAVAILABLE: '검사 서비스를 이용하지 못했습니다. 파일은 계속 격리 상태입니다. 잠시 후 다시 검사해 주세요.',
  CREDENTIAL_SCANNER_POLICY_UNAVAILABLE: '파일 검사가 끝나지 않았습니다. 파일은 검사가 끝날 때까지 보관만 됩니다.',
  CREDENTIAL_SCANNER_BUSY: '다른 검사가 진행 중입니다. 잠시 후 다시 검사해 주세요.',
  VOUCHER_PROOF_INSPECTION_CLOSED: '이미 차단된 파일입니다. 다른 파일을 올려 주세요.',
  VOUCHER_PROOF_REJECTED: '악성파일이 탐지되어 차단된 파일입니다.',
  VOUCHER_PROOF_QUARANTINED: '검사가 끝난 뒤 내려받을 수 있습니다.',
  SENSITIVE_DATA_UNAVAILABLE: '계좌 정보를 안전하게 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.',
};
const bankText = code => (statusOptions('bank').some(option => option.value === code) ? `은행 ${statusLabel('bank', code)}` : `은행 코드 ${code}`);
const statusLabels = { QUARANTINED: '검사 미완료(격리 중)', CLEAN: '검사 완료', REJECTED: '악성파일 탐지로 차단' };

/** Own voucher payout account: masked view, versioned save, bank book copy upload and inspection. */
export function registerVoucherAccount(doc, dialog) {
  const root = doc.querySelector('[data-voucher-account]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const api = root.dataset.apiUrl;
  const summary = root.querySelector('[data-account-summary]');
  const feedback = root.querySelector('[data-account-feedback]');
  const form = root.querySelector('[data-account-form]');
  const accountFields = root.querySelector('[data-account-fields]');
  const proofFields = root.querySelector('[data-proof-fields]');
  const proofStatus = root.querySelector('[data-proof-status]');
  const proofForm = root.querySelector('[data-proof-form]');
  const fileInput = proofForm.elements.file;
  const fileLabel = root.querySelector('[data-file-selected]');
  const inspectButton = root.querySelector('[data-proof-inspect]');
  const downloadButton = root.querySelector('[data-proof-download]');
  const preview = root.querySelector('[data-proof-preview]');
  const reloadButton = root.querySelector('[data-account-reload]');
  const abort = new AbortController();
  const listeners = [];
  let active = true;
  let busy = false;
  let ready = false;
  let current = null;
  let previewUrl = null;
  let previewSequence = 0;

  const on = (node, event, handler) => { node.addEventListener(event, handler); listeners.push(() => node.removeEventListener(event, handler)); };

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
    if (response.status === 401) { view.location.assign(root.dataset.loginUrl); throw { name: 'AbortError' }; }
    if (!response.ok) {
      let code;
      try { code = (await response.json()).code; } catch (_) { /* Use the status message. */ }
      throw { status: response.status, code, userMessage: messages[code]
        || (response.status === 403 ? '이용 권한과 동의를 확인해 주세요.' : response.status === 404 ? '대상을 찾을 수 없습니다.'
          : response.status === 400 ? '입력값을 확인해 주세요.' : '처리하지 못했습니다. 잠시 후 다시 시도해 주세요.') };
    }
    return response;
  }

  function controls() {
    const account = current?.account;
    const proof = account?.proof;
    form.setAttribute('aria-busy', String(busy));
    accountFields.disabled = busy || !ready;
    proofFields.disabled = busy || !account;
    reloadButton.disabled = busy;
    inspectButton.hidden = proof?.scanStatus !== 'QUARANTINED';
    downloadButton.hidden = proof?.scanStatus !== 'CLEAN';
  }

  function releasePreview() {
    previewSequence++;
    if (previewUrl) { view.URL.revokeObjectURL(previewUrl); previewUrl = null; }
    preview.removeAttribute('src');
    preview.hidden = true;
  }

  async function showPreview(proof) {
    releasePreview();
    if (!proof || proof.scanStatus !== 'CLEAN' || !proof.image) return;
    const sequence = previewSequence;
    try {
      const response = await request(`${api}/proofs/${encodeURIComponent(proof.proofId)}/content?variant=thumbnail`, { headers: { Accept: 'image/png,image/jpeg' } });
      const blob = await response.blob();
      if (!active || sequence !== previewSequence) return;
      previewUrl = view.URL.createObjectURL(blob);
      preview.src = previewUrl;
      preview.hidden = false;
    } catch (_) { /* The preview is optional; the download button remains. */ }
  }

  function render() {
    const account = current?.account;
    form.reset();
    if (!account) {
      summary.textContent = '등록된 입금계좌가 없습니다. 아래에서 계좌를 등록해 주세요.';
      proofStatus.textContent = '입금계좌를 저장한 뒤 계좌사본을 올릴 수 있습니다.';
      releasePreview();
    } else {
      summary.textContent = `현재 계좌(버전 ${account.versionNo}): ${bankText(account.bankCode)} · 계좌번호 ${account.maskedAccountNumber} · 예금주 ${account.maskedHolderName}`;
      const proof = account.proof;
      proofStatus.textContent = !proof ? '계좌사본이 아직 없습니다. 파일을 선택해 올려 주세요.'
        : `계좌사본 상태: ${statusLabels[proof.scanStatus] || '확인 필요'}${account.proofReady ? ' (사용 가능)' : ' (검사가 끝나야 사용할 수 있습니다)'}`;
      showPreview(proof);
    }
    fileInput.value = '';
    fileLabel.textContent = fileSelectedLabel(null);
    controls();
  }

  async function run(action, announce = true) {
    if (busy || !active) return;
    busy = true; controls();
    try { await action(); }
    catch (error) {
      if (!active || error.name === 'AbortError') return;
      feedback.textContent = error.userMessage || '처리 결과를 확인할 수 없습니다. 현재 정보를 다시 불러와 주세요.';
      if (announce) {
        try { await dialog.fire({ icon: 'error', title: '입금계좌 확인', text: feedback.textContent }); }
        catch (_) { /* Inline feedback remains. */ }
      }
    } finally {
      busy = false;
      if (active) controls();
    }
  }

  async function load() {
    current = await (await request(api)).json();
    ready = true;
    if (active) render();
  }

  async function inspect(proofId) {
    await request(`${api}/proofs/${encodeURIComponent(proofId)}/inspection`, { method: 'POST' });
    await load();
  }

  on(form, 'submit', event => {
    event.preventDefault();
    if (busy || !form.reportValidity()) return;
    run(async () => {
      const confirmed = await dialog.fire({ title: '입금계좌를 저장할까요?', text: '저장하면 새 계좌 버전이 만들어지고 계좌사본을 다시 확인해야 할 수 있습니다.', showCancelButton: true, confirmButtonText: '저장' });
      if (!active || confirmed?.isConfirmed !== true) return;
      const body = { bankCode: form.elements.bankCode.value, accountNumber: form.elements.accountNumber.value, holderName: form.elements.holderName.value, expectedRevision: current?.revision ?? -1 };
      current = await (await request(api, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })).json();
      render();
      feedback.textContent = '입금계좌를 저장했습니다. 계좌사본을 올려 주세요.';
    });
  });

  on(fileInput, 'change', () => { fileLabel.textContent = fileSelectedLabel(fileInput.files[0]); });
  on(root.querySelector('[data-file-picker]'), 'click', () => fileInput.click());
  on(proofForm, 'submit', event => {
    event.preventDefault();
    const file = fileInput.files[0];
    if (busy || !file || file.size === 0) { feedback.textContent = '파일을 선택해 주세요.'; return; }
    run(async () => {
      const body = new FormData();
      body.append('file', file);
      const proof = await (await request(`${api}/proofs`, { method: 'POST', body })).json();
      feedback.textContent = '계좌사본을 올렸습니다. 악성파일 검사를 진행합니다.';
      try { await inspect(proof.proofId); feedback.textContent = '악성파일 검사를 마쳤습니다. 상태를 확인해 주세요.'; }
      catch (error) { await load(); throw error; }
    });
  });
  on(inspectButton, 'click', () => run(async () => {
    await inspect(current.account.proof.proofId);
    feedback.textContent = '악성파일 검사를 마쳤습니다. 상태를 확인해 주세요.';
  }));
  on(downloadButton, 'click', () => run(async () => {
    const response = await request(`${api}/proofs/${encodeURIComponent(current.account.proof.proofId)}/content`, { headers: { Accept: 'application/pdf,image/png,image/jpeg' } });
    await downloadResponse(doc, view, response, 'bank-book');
  }));
  on(reloadButton, 'click', () => run(load));

  run(load, false);
  return () => {
    active = false;
    abort.abort();
    listeners.forEach(remove => remove());
    releasePreview();
    form.reset();
    fileInput.value = '';
  };
}
