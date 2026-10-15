/**
 * Shared demo notification display. The demo build never sends anything; business screens call showDemoNotification(preview) with the body of
 * GET /api/admin/notification-dispatches/{id}/preview. Remove the demo notice together with DemoNotificationSender before production.
 */
export const DEMO_NOTICE = '데모 버전입니다 — 실제로 발송되지 않습니다';

/** Builds the dialog content from text nodes only, so no server or user value is ever parsed as HTML. */
export function buildDemoContent(doc, preview) {
  const root = doc.createElement('div');
  root.className = 'demo-notification';
  const badge = doc.createElement('p');
  badge.className = 'demo-badge';
  badge.textContent = DEMO_NOTICE;
  const title = doc.createElement('p');
  title.className = 'demo-title';
  title.textContent = String(preview?.title ?? '');
  const body = doc.createElement('p');
  body.className = 'demo-body';
  body.style.whiteSpace = 'pre-line';
  body.textContent = String(preview?.body ?? '');
  root.append(badge, title, body);
  const values = preview?.values && typeof preview.values === 'object' ? Object.entries(preview.values) : [];
  if (values.length) {
    const list = doc.createElement('dl');
    for (const [key, value] of values) {
      const term = doc.createElement('dt');
      term.textContent = String(key);
      const detail = doc.createElement('dd');
      detail.textContent = String(value ?? '-');
      list.append(term, detail);
    }
    root.append(list);
  }
  return root;
}

/** Shows the preview in a SweetAlert2 dialog headed by the demo notice. Resolves when the dialog closes. */
export function showDemoNotification(preview, swal = window.Swal, doc = document) {
  return swal.fire({ title: DEMO_NOTICE, icon: 'info', html: buildDemoContent(doc, preview), confirmButtonText: '닫기' });
}

/** Fetches a dispatch preview. Throws an Error with .status on a non-OK response. */
export async function fetchDemoPreview(baseUrl, dispatchId, signal) {
  const response = await fetch(`${baseUrl}/${encodeURIComponent(dispatchId)}/preview`, {
    headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal,
  });
  if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
  return response.json();
}
