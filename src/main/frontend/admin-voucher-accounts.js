import { downloadResponse } from './file-transfer.js';

const statusLabels = { QUARANTINED: '검사 미완료(격리 중)', CLEAN: '검사 완료', REJECTED: '악성파일 탐지로 차단' };

/** Read-only administrator view of one member's masked voucher account and bank book copy. */
export function registerAdminVoucherAccounts(doc) {
  const root = doc.querySelector('[data-admin-voucher-accounts]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const form = root.querySelector('[data-account-search]');
  const status = root.querySelector('[data-account-status]');
  const detail = root.querySelector('[data-account-detail]');
  const downloadButton = root.querySelector('[data-proof-download]');
  const preview = root.querySelector('[data-proof-preview]');
  const submit = form.querySelector('button[type="submit"]');
  let controller = null;
  let sequence = 0;
  let previewUrl = null;
  let memberId = '';
  let proofId = null;
  let active = true;

  function releasePreview() {
    if (previewUrl) { view.URL.revokeObjectURL(previewUrl); previewUrl = null; }
    preview.removeAttribute('src');
    preview.hidden = true;
  }
  function clear() { releasePreview(); detail.textContent = ''; downloadButton.hidden = true; proofId = null; }
  const contentUrl = suffix => `${root.dataset.apiUrl}/${encodeURIComponent(memberId)}/proofs/${encodeURIComponent(proofId)}/content${suffix}`;

  async function fetchJson(url, accept) {
    const response = await fetch(url, { credentials: 'same-origin', cache: 'no-store', headers: { Accept: accept }, signal: controller.signal });
    if (response.status === 401) { view.location.assign(root.dataset.loginUrl); throw { name: 'AbortError' }; }
    return response;
  }

  async function search(event) {
    event.preventDefault();
    const value = form.elements.memberId.value.trim();
    if (!value || !form.reportValidity()) return;
    controller?.abort();
    controller = new AbortController();
    const current = ++sequence;
    clear();
    memberId = value;
    submit.disabled = true;
    status.textContent = '계좌 정보를 조회하고 있습니다.';
    try {
      const response = await fetchJson(`${root.dataset.apiUrl}/${encodeURIComponent(value)}`, 'application/json');
      if (!active || current !== sequence) return;
      if (response.status === 404) { status.textContent = '등록된 입금계좌가 없습니다.'; return; }
      if (!response.ok) { status.textContent = response.status === 403 ? '관리자 권한이 필요합니다.' : '계좌 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.'; return; }
      const account = (await response.json()).account;
      if (!active || current !== sequence) return;
      const proof = account.proof;
      proofId = proof?.proofId ?? null;
      detail.textContent = `회원 ${memberId}\n계좌 버전 ${account.versionNo} (동의 문안 버전 ${account.consentDocVersion})\n은행 코드 ${account.bankCode}\n계좌번호 ${account.maskedAccountNumber}\n예금주 ${account.maskedHolderName}\n계좌사본: ${proof ? statusLabels[proof.scanStatus] || '확인 필요' : '없음'}`;
      status.textContent = '조회했습니다. 계좌번호와 예금주는 마스킹된 값만 표시합니다.';
      downloadButton.hidden = proof?.scanStatus !== 'CLEAN';
      if (proof?.scanStatus === 'CLEAN' && proof.image) {
        const image = await fetchJson(contentUrl('?variant=thumbnail'), 'image/png,image/jpeg');
        if (image.ok && active && current === sequence) { previewUrl = view.URL.createObjectURL(await image.blob()); preview.src = previewUrl; preview.hidden = false; }
      }
    } catch (error) {
      if (active && error.name !== 'AbortError') status.textContent = '계좌 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
    } finally {
      if (active && current === sequence) submit.disabled = false;
    }
  }
  async function download() {
    if (!proofId) return;
    downloadButton.disabled = true;
    try {
      const response = await fetchJson(contentUrl(''), 'application/pdf,image/png,image/jpeg');
      if (!response.ok) { status.textContent = '계좌사본을 내려받지 못했습니다.'; return; }
      await downloadResponse(doc, view, response, 'bank-book');
    } catch (error) {
      if (active && error.name !== 'AbortError') status.textContent = '계좌사본을 내려받지 못했습니다.';
    } finally { if (active) downloadButton.disabled = false; }
  }

  form.addEventListener('submit', search);
  downloadButton.addEventListener('click', download);
  return () => {
    active = false;
    controller?.abort();
    form.removeEventListener('submit', search);
    downloadButton.removeEventListener('click', download);
    releasePreview();
  };
}
