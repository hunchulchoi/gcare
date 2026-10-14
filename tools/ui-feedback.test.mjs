import test from 'node:test';
import assert from 'node:assert/strict';
import { registerUiFeedback } from '../src/main/frontend/ui-feedback.js';

// Stub environment helper
function createEnvironment() {
  const listeners = {};
  const doc = {
    addEventListener: (event, handler) => {
      listeners[event] = listeners[event] || [];
      listeners[event].push(handler);
    },
    removeEventListener: (event, handler) => {
      if (listeners[event]) {
        listeners[event] = listeners[event].filter(h => h !== handler);
      }
    },
    querySelector: (selector) => {
      if (selector === 'meta[name="csrf-token"]') {
        return doc._csrfTokenMeta || null;
      }
      if (selector === 'meta[name="csrf-header"]') {
        return doc._csrfHeaderMeta || null;
      }
      return null;
    },
    _csrfTokenMeta: null,
    _csrfHeaderMeta: null,
    dispatchEvent: (event) => {
      const handlers = listeners[event.type] || [];
      for (const h of handlers) {
        h(event);
      }
    }
  };

  const swalCalls = [];
  let swalResolver = null;
  const swal = {
    calls: swalCalls,
    fire: (options) => {
      swalCalls.push(options);
      if (typeof swalResolver === 'function') {
        return new Promise((resolve, reject) => {
          swalResolver(resolve, reject, options);
        });
      }
      return Promise.resolve({ isConfirmed: false });
    },
    setResolver: (fn) => {
      swalResolver = fn;
    }
  };

  return { doc, swal, listeners };
}

test('htmx:configRequest attaches CSRF token matching fragments.html contract (csrf-token / csrf-header)', () => {
  const { doc, swal } = createEnvironment();
  doc._csrfTokenMeta = { content: 'test-token-xyz' };
  doc._csrfHeaderMeta = { content: 'X-CSRF-TOKEN' };

  const cleanup = registerUiFeedback(doc, swal);

  const event = {
    type: 'htmx:configRequest',
    detail: {
      headers: {}
    }
  };
  doc.dispatchEvent(event);

  assert.equal(event.detail.headers['X-CSRF-TOKEN'], 'test-token-xyz');
  cleanup();
});

test('htmx:configRequest is safe when meta tags do not exist', () => {
  const { doc, swal } = createEnvironment();
  doc._csrfTokenMeta = null;
  doc._csrfHeaderMeta = null;

  const cleanup = registerUiFeedback(doc, swal);

  const event = {
    type: 'htmx:configRequest',
    detail: {
      headers: {}
    }
  };
  assert.doesNotThrow(() => doc.dispatchEvent(event));
  assert.equal(event.detail.headers['X-CSRF-TOKEN'], undefined);
  cleanup();
});

test('htmx:confirm ignores elements without data-confirm', () => {
  const { doc, swal } = createEnvironment();
  const cleanup = registerUiFeedback(doc, swal);

  let defaultPrevented = false;
  let issued = false;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => { defaultPrevented = true; },
    detail: {
      elt: {
        getAttribute: () => null
      },
      issueRequest: () => { issued = true; }
    }
  };

  doc.dispatchEvent(event);

  assert.equal(defaultPrevented, false);
  assert.equal(swal.calls.length, 0);
  assert.equal(issued, false);
  cleanup();
});

test('htmx:confirm prevents default and prompts Swal with text when data-confirm exists, issues request on isConfirmed === true', async () => {
  const { doc, swal } = createEnvironment();
  swal.setResolver((resolve) => resolve({ isConfirmed: true }));
  const cleanup = registerUiFeedback(doc, swal);

  let defaultPrevented = false;
  let issuedArg = null;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => { defaultPrevented = true; },
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '정말 취소하시겠습니까?' : null)
      },
      issueRequest: (arg) => { issuedArg = arg; }
    }
  };

  doc.dispatchEvent(event);

  assert.equal(defaultPrevented, true);
  assert.equal(swal.calls.length, 1);
  assert.equal(swal.calls[0].text, '정말 취소하시겠습니까?');
  assert.equal(swal.calls[0].html, undefined);

  await new Promise(resolve => setImmediate(resolve));

  assert.equal(issuedArg, true);
  cleanup();
});

test('htmx:confirm does not issue request when isConfirmed is truthy but not strictly true', async () => {
  const { doc, swal } = createEnvironment();
  swal.setResolver((resolve) => resolve({ isConfirmed: 1 })); // truthy number, not boolean true
  const cleanup = registerUiFeedback(doc, swal);

  let issuedArg = null;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '확인?' : null)
      },
      issueRequest: (arg) => { issuedArg = arg; }
    }
  };

  doc.dispatchEvent(event);
  await new Promise(resolve => setImmediate(resolve));

  assert.equal(issuedArg, null, 'Strict equality isConfirmed === true must be checked');
  cleanup();
});

test('htmx:confirm does not issue request when Swal is dismissed/cancelled', async () => {
  const { doc, swal } = createEnvironment();
  swal.setResolver((resolve) => resolve({ isConfirmed: false, isDismissed: true }));
  const cleanup = registerUiFeedback(doc, swal);

  let issuedArg = null;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '삭제하시겠습니까?' : null)
      },
      issueRequest: (arg) => { issuedArg = arg; }
    }
  };

  doc.dispatchEvent(event);
  await new Promise(resolve => setImmediate(resolve));

  assert.equal(issuedArg, null);
  cleanup();
});

test('htmx:confirm prevents duplicate confirmation while pending', async () => {
  const { doc, swal } = createEnvironment();
  let pendingResolve;
  swal.setResolver((resolve) => {
    pendingResolve = resolve;
  });
  const cleanup = registerUiFeedback(doc, swal);

  const event1 = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '동일 처리' : null)
      },
      issueRequest: () => {}
    }
  };
  const event2 = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '중복 클릭' : null)
      },
      issueRequest: () => {}
    }
  };

  doc.dispatchEvent(event1);
  doc.dispatchEvent(event2);

  assert.equal(swal.calls.length, 1, 'Second confirmation should be blocked while first is pending');

  pendingResolve({ isConfirmed: false });
  await new Promise(resolve => setImmediate(resolve));

  doc.dispatchEvent(event2);
  assert.equal(swal.calls.length, 2, 'Subsequent confirmation should be allowed after pending finishes');
  cleanup();
});

test('htmx:confirm does NOT issue request if unregister was called while Swal was pending', async () => {
  const { doc, swal } = createEnvironment();
  let pendingResolve;
  swal.setResolver((resolve) => {
    pendingResolve = resolve;
  });
  const cleanup = registerUiFeedback(doc, swal);

  let issued = false;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '비동기 대기 중 해제 테스트' : null)
      },
      issueRequest: () => { issued = true; }
    }
  };

  doc.dispatchEvent(event);
  assert.equal(swal.calls.length, 1);

  // Unregister during pending modal
  cleanup();

  // Now modal resolves with isConfirmed: true
  pendingResolve({ isConfirmed: true });
  await new Promise(resolve => setImmediate(resolve));

  assert.equal(issued, false, 'Should not issue request after unregister even if user clicked confirm');
});

test('htmx:confirm recovers lock and does not issue request when swal.fire throws synchronously', () => {
  const { doc, swal } = createEnvironment();
  const brokenSwal = {
    calls: [],
    fire: () => {
      throw new Error('Sync Swal Error');
    }
  };
  const cleanup = registerUiFeedback(doc, brokenSwal);

  let issued = false;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '에러 테스트' : null)
      },
      issueRequest: () => { issued = true; }
    }
  };

  assert.doesNotThrow(() => doc.dispatchEvent(event));
  assert.equal(issued, false);

  // Lock must be released so next attempt can proceed
  let secondAttemptIssued = false;
  brokenSwal.fire = () => Promise.resolve({ isConfirmed: false });
  doc.dispatchEvent({
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '재시도' : null)
      },
      issueRequest: () => { secondAttemptIssued = true; }
    }
  });

  assert.equal(secondAttemptIssued, false);
  cleanup();
});

test('htmx:confirm recovers lock and does not issue request when swal.fire rejects asynchronously', async () => {
  const { doc, swal } = createEnvironment();
  swal.setResolver((resolve, reject) => {
    reject(new Error('Async Swal Rejection'));
  });
  const cleanup = registerUiFeedback(doc, swal);

  let issued = false;
  const event = {
    type: 'htmx:confirm',
    preventDefault: () => {},
    detail: {
      elt: {
        getAttribute: (attr) => (attr === 'data-confirm' ? '비동기 거부' : null)
      },
      issueRequest: () => { issued = true; }
    }
  };

  doc.dispatchEvent(event);
  await new Promise(resolve => setImmediate(resolve));

  assert.equal(issued, false);

  // Lock recovered
  swal.setResolver((resolve) => resolve({ isConfirmed: false }));
  doc.dispatchEvent(event);
  assert.equal(swal.calls.length, 2, 'Subsequent confirmation allowed after rejection');
  cleanup();
});

test('htmx:responseError handles 403 and server errors with safe Korean messages without exposing body/PII', () => {
  const { doc, swal } = createEnvironment();
  const cleanup = registerUiFeedback(doc, swal);

  // 403 Forbidden
  const event403 = {
    type: 'htmx:responseError',
    detail: {
      xhr: {
        status: 403,
        responseText: '{"error":"Sensitive internal detail: user 010-1234-5678"}'
      }
    }
  };
  doc.dispatchEvent(event403);

  assert.equal(swal.calls.length, 1);
  assert.equal(swal.calls[0].icon, 'error');
  assert.ok(swal.calls[0].text.includes('권한이 없거나 요청이 거부되었습니다'));
  assert.ok(!swal.calls[0].text.includes('010-1234-5678'));

  // 500 Server Error
  const event500 = {
    type: 'htmx:responseError',
    detail: {
      xhr: {
        status: 500,
        responseText: 'Exception trace with sensitive stack details'
      }
    }
  };
  doc.dispatchEvent(event500);

  assert.equal(swal.calls.length, 2);
  assert.equal(swal.calls[1].icon, 'error');
  assert.ok(swal.calls[1].text.includes('서버 오류가 발생했습니다'));
  assert.ok(!swal.calls[1].text.includes('Exception trace'));
  cleanup();
});

test('htmx:responseError does not intercept 401 with HX-Redirect header', () => {
  const { doc, swal } = createEnvironment();
  const cleanup = registerUiFeedback(doc, swal);

  const event401Redirect = {
    type: 'htmx:responseError',
    detail: {
      xhr: {
        status: 401,
        getResponseHeader: (name) => (name.toLowerCase() === 'hx-redirect' ? '/login' : null)
      }
    }
  };
  doc.dispatchEvent(event401Redirect);

  assert.equal(swal.calls.length, 0, 'Swal should not be shown when 401 has HX-Redirect');
  cleanup();
});

test('htmx:responseError shows login notice on 401 without HX-Redirect', () => {
  const { doc, swal } = createEnvironment();
  const cleanup = registerUiFeedback(doc, swal);

  const event401NoRedirect = {
    type: 'htmx:responseError',
    detail: {
      xhr: {
        status: 401,
        getResponseHeader: () => null
      }
    }
  };
  doc.dispatchEvent(event401NoRedirect);

  assert.equal(swal.calls.length, 1);
  assert.ok(swal.calls[0].text.includes('로그인이 필요하거나 세션이 만료되었습니다'));
  cleanup();
});

test('Lifecycle cleanup removes all registered event listeners and allows clean re-registration', () => {
  const { doc, swal, listeners } = createEnvironment();
  const cleanup = registerUiFeedback(doc, swal);

  assert.equal(listeners['htmx:configRequest']?.length, 1);
  assert.equal(listeners['htmx:confirm']?.length, 1);
  assert.equal(listeners['htmx:responseError']?.length, 1);

  cleanup();

  assert.equal(listeners['htmx:configRequest']?.length, 0);
  assert.equal(listeners['htmx:confirm']?.length, 0);
  assert.equal(listeners['htmx:responseError']?.length, 0);

  // Re-registration works cleanly
  const cleanup2 = registerUiFeedback(doc, swal);
  assert.equal(listeners['htmx:configRequest']?.length, 1);
  assert.equal(listeners['htmx:confirm']?.length, 1);
  assert.equal(listeners['htmx:responseError']?.length, 1);
  cleanup2();
});
