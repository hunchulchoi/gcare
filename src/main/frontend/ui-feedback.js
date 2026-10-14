/**
 * UI Feedback & Request Protection Module for htmx & SweetAlert2
 *
 * Implements:
 * - CSRF token injection on htmx:configRequest matching fragments.html meta names (csrf-token / csrf-header)
 * - SweetAlert2 confirmation dialog on htmx:confirm for elements with data-confirm
 * - Strict isConfirmed === true check
 * - Synchronous throw / asynchronous rejection safety with lock recovery
 * - Cancellation of pending issueRequest if module is unregistered before confirmation
 * - Duplicate confirmation modal protection while pending
 * - Safe error handling on htmx:responseError without leaking PII or internal responses
 * - 401 + HX-Redirect bypass for smooth login redirection
 * - Releasable lifecycle via cleanup function
 */

export function registerUiFeedback(doc = document, swal = window.Swal) {
  let isConfirming = false;
  let isActive = true;

  const handleConfigRequest = (event) => {
    if (!doc || !event?.detail) return;
    const tokenMeta = doc.querySelector('meta[name="csrf-token"]');
    const headerMeta = doc.querySelector('meta[name="csrf-header"]');

    if (tokenMeta?.content && headerMeta?.content) {
      if (!event.detail.headers) {
        event.detail.headers = {};
      }
      event.detail.headers[headerMeta.content] = tokenMeta.content;
    }
  };

  const handleConfirm = (event) => {
    const elt = event?.detail?.elt;
    const confirmMessage = elt?.getAttribute?.('data-confirm');

    if (!confirmMessage) {
      return;
    }

    event.preventDefault();

    if (isConfirming) {
      return;
    }

    isConfirming = true;

    try {
      const swalPromise = swal.fire({
        text: confirmMessage,
        icon: 'question',
        showCancelButton: true,
      });

      Promise.resolve(swalPromise)
        .then((result) => {
          if (isActive && result && result.isConfirmed === true) {
            event.detail.issueRequest(true);
          }
        })
        .catch(() => {
          // Safe fallback: do not issue request on error
        })
        .finally(() => {
          isConfirming = false;
        });
    } catch {
      // Synchronous failure fallback: release lock immediately without issuing request
      isConfirming = false;
    }
  };

  const handleResponseError = (event) => {
    const xhr = event?.detail?.xhr;
    if (!xhr) return;

    const status = xhr.status;

    if (status === 401) {
      const hxRedirect = xhr.getResponseHeader?.('HX-Redirect') || xhr.getResponseHeader?.('hx-redirect');
      if (hxRedirect) {
        // Let htmx handle the redirect without modal interruption
        return;
      }
      swal.fire({
        icon: 'warning',
        title: '인증 필요',
        text: '로그인이 필요하거나 세션이 만료되었습니다. 다시 로그인해 주세요.',
      });
      return;
    }

    if (status === 403) {
      swal.fire({
        icon: 'error',
        title: '접근 제한',
        text: '요청에 대한 권한이 없거나 요청이 거부되었습니다.',
      });
      return;
    }

    if (status >= 500) {
      swal.fire({
        icon: 'error',
        title: '서버 오류',
        text: '일시적인 서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.',
      });
      return;
    }

    if (status >= 400) {
      swal.fire({
        icon: 'warning',
        title: '요청 오류',
        text: '요청을 처리할 수 없습니다. 입력 내용을 확인해 주세요.',
      });
    }
  };

  doc.addEventListener('htmx:configRequest', handleConfigRequest);
  doc.addEventListener('htmx:confirm', handleConfirm);
  doc.addEventListener('htmx:responseError', handleResponseError);

  return function unregister() {
    isActive = false;
    doc.removeEventListener('htmx:configRequest', handleConfigRequest);
    doc.removeEventListener('htmx:confirm', handleConfirm);
    doc.removeEventListener('htmx:responseError', handleResponseError);
  };
}
