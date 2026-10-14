# UI Feedback & Request Protection (ICARE-3 / ICARE-7) 개발 리포트

## 1. 개요 및 구현 목적
- **관련 작업**: ICARE-3 / ICARE-7 공통 프런트엔드 요청 보호 및 확인 대화상자 연계
- **편집 소유권 준수**:
  - `src/main/frontend/ui-feedback.js`
  - `tools/ui-feedback.test.mjs`
  - `docs/ui-feedback-report.md`
  *(기존 app.js, pom.xml, package.json, Java 코드, Thymeleaf 템플릿, CSS, Plane 상태 등 수정 없음)*

---

## 2. 인터페이스 및 구현 계약 (Contract)

### 모듈 시그니처
```javascript
export function registerUiFeedback(doc = document, swal = window.Swal): () => void
```

### 동작 상세 계약
1. **CSRF 헤더 주입 (`htmx:configRequest`)**:
   - `fragments.html` 템플릿 메타 계약에 맞추어 `doc.querySelector('meta[name="csrf-token"]')` 및 `doc.querySelector('meta[name="csrf-header"]')`를 조회.
   - 두 태그가 유효하게 존재할 때 `detail.headers[headerName] = token` 설정.
   - 메타 태그가 누락되어도 예외를 던지지 않고 안전하게 통과.

2. **확인 대화상자 제어 (`htmx:confirm`)**:
   - 트리거 엘리먼트(`detail.elt`)에 `data-confirm` 속성이 정의된 경우에만 기본 동작을 `preventDefault()`.
   - 확인 대화상자 표시 중 중복 모달 호출 방지 플래그(`isConfirming`)로 연속 클릭 차단.
   - SweetAlert2(`swal.fire`) 호출 시 문구는 HTML 태그가 아닌 일반 `text` 속성으로만 전달 (XSS 방지).
   - 대화상자 결과가 엄격한 불리언 일치(`result.isConfirmed === true`)인 경우에만 `detail.issueRequest(true)` 호출.
   - `swal.fire` 실행 중 동기 예외(`throw`) 또는 비동기 거부(`reject`) 발생 시 안전하게 잠금을 복구(`finally`/`catch`)하고 요청 발송 금지.
   - 모달 대기 중 `unregister()`가 호출된 경우(`isActive === false`), 이후 사용자가 확인을 눌러도 요청을 발송하지 않음.
   - `data-confirm`이 없는 일반 요소는 `preventDefault` 하지 않고 기본 동작 유지 (브라우저 기본 confirm/alert 미사용).

3. **중복 방지 범위 한계 명시 (In-flight 경계)**:
   - `isConfirming` 플래그는 **확인 모달이 열려 있는 동안의 중복 모달 생성/다중 확인 클릭**을 차단합니다.
   - 모달 확인 완료 후 실제 HTTP 요청이 서버로 전송 중인 상태(In-flight)의 중복 방지는 `ui-feedback.js`에서 별도의 beforeRequest/afterRequest DOM 비활성화나 요청 취소를 강제하지 않습니다 (이 부분은 htmx의 표준 속성인 `hx-disabled-elt` 또는 서버 측 멱등성/토큰 검증 등 각 업무 템플릿과의 연계 영역임). 따라서 모달 종료 후 HTTP in-flight 상태 자체에 대한 중복 방지는 본 모듈의 단독 보증 범위가 아님을 명시합니다.

4. **안전한 오류 알림 (`htmx:responseError`)**:
   - **401 Unauthorized**:
     - `HX-Redirect` 응답 헤더가 존재할 경우 Swal 모달을 띄우지 않고 htmx의 로그인 리다이렉트 흐름 유지.
     - `HX-Redirect`가 없을 때만 표준 인증 만료 알림 표시.
   - **403 Forbidden**: "요청에 대한 권한이 없거나 요청이 거부되었습니다." 한국어 안내 표시.
   - **500+ Server Error**: "일시적인 서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요." 한국어 안내 표시.
   - **민감정보 보호**: XHR `responseText`나 오류 세부 스택/바디는 UI 및 모달에 절대 노출하지 않음.

5. **Lifecycle 및 정리 (Cleanup)**:
   - 반환되는 `unregister()` 함수 실행 시 등록된 모든 이벤트 리스너 제거 및 `isActive = false` 설정.
   - 대기 중이던 비동기 확인 응답이 뒤늦게 도착하더라도 부작용 없이 폐기.

---

## 3. CDN 및 Native ESM 계약 (No-Build / Native ESM Contract)
- **외부 npm 의존성 없음 (No npm Import)**:
  - `src/main/frontend/ui-feedback.js`는 `import ... from '...'` 등 번들러/트랜스파일러가 필요한 외부 모듈 import를 일체 포함하지 않는 순수 **Native ES Module**입니다.
  - 브라우저 전역에 로드된 `document`, `window.Swal`, `htmx` 인스턴스(CDN script 태그로 로드)를 함수 인자 기본값(`doc = document`, `swal = window.Swal`) 및 이벤트 인터페이스를 통해 참조합니다.
- **배포 및 런타임 호환성**:
  - `src/main/frontend` 디렉터리가 Maven 리소스 복사로 별도 transpile/bundle 없이 그대로 정적 서빙되더라도 최신 브라우저에서 `<script type="module">`을 통해 네이티브로 직접 동작합니다.
  - `app.js`에서 `import { registerUiFeedback } from './ui-feedback.js';` 형태로 상대 경로 임포트하여 즉시 연계 가능합니다.

---

## 4. TDD 검증 결과

### 1) RED 단계 (회귀 및 계약 변경 실패 확인)
- **명령**: `node --test tools/ui-feedback.test.mjs`
- **결과**: `csrf-token`/`csrf-header` 메타 불일치, strict `=== true` 미확인, unregister 후 대기 응답 차단 실패, 동기 throw 락 복구 실패로 4건 실패 확인 완료
```text
✖ htmx:configRequest attaches CSRF token matching fragments.html contract (csrf-token / csrf-header)
✖ htmx:confirm does not issue request when isConfirmed is truthy but not strictly true
✖ htmx:confirm does NOT issue request if unregister was called while Swal was pending
✖ htmx:confirm recovers lock and does not issue request when swal.fire throws synchronously
ℹ tests 14 / pass 10 / fail 4
```

### 2) GREEN 단계 (구현 반영 및 전체 통과)
- **명령**: `node --test tools/ui-feedback.test.mjs`
- **결과**: 14개 테스트 전체 통과 (0 failed, 14 passed)
```text
✔ htmx:configRequest attaches CSRF token matching fragments.html contract (csrf-token / csrf-header) (1.165125ms)
✔ htmx:configRequest is safe when meta tags do not exist (0.126291ms)
✔ htmx:confirm ignores elements without data-confirm (0.10875ms)
✔ htmx:confirm prevents default and prompts Swal with text when data-confirm exists, issues request on isConfirmed === true (2.201875ms)
✔ htmx:confirm does not issue request when isConfirmed is truthy but not strictly true (0.345625ms)
✔ htmx:confirm does not issue request when Swal is dismissed/cancelled (0.286041ms)
✔ htmx:confirm prevents duplicate confirmation while pending (0.402042ms)
✔ htmx:confirm does NOT issue request if unregister was called while Swal was pending (0.274833ms)
✔ htmx:confirm recovers lock and does not issue request when swal.fire throws synchronously (0.422958ms)
✔ htmx:confirm recovers lock and does not issue request when swal.fire rejects asynchronously (0.533333ms)
✔ htmx:responseError handles 403 and server errors with safe Korean messages without exposing body/PII (0.165625ms)
✔ htmx:responseError does not intercept 401 with HX-Redirect header (0.05825ms)
✔ htmx:responseError shows login notice on 401 without HX-Redirect (0.043166ms)
✔ Lifecycle cleanup removes all registered event listeners and allows clean re-registration (0.037709ms)
ℹ tests 14
ℹ suites 0
ℹ pass 14
ℹ fail 0
```

---

## 5. 검증되지 않은 브라우저 / 외부 환경 범위 (Unverified Scope)
- **실제 브라우저 E2E/렌더링**: Node.js stub 환경에서 이벤트 흐름을 검증하였으므로 실제 브라우저(Chrome, Safari 등)에서 CDN 스크립트 로드 순서, SweetAlert2 CSS 애니메이션 및 KRDS 버튼 클래스 시각 스타일 확인 필요.
- **Spring Security 실제 세션 만료 응답 연계**: 실 운영/로컬 Spring 환경에서 401 응답 시 `HX-Redirect` 헤더가 정상 주입되어 클라이언트 로그인 페이지로 이동하는지 통합 확인 필요.
- **HTTP In-flight 이중 제출 방지**: 모달 닫힌 후 서버 응답 전까지의 버튼 더블클릭 등은 각 화면 단위의 `hx-disabled-elt` 또는 백엔드 멱등성 토큰과 연계 확인 필요.
- **app.js 통합**: 본 작업은 소유권 규칙에 따라 `app.js`를 직접 수정하지 않았으므로, 검토자 측에서 `import { registerUiFeedback } from './ui-feedback.js'; registerUiFeedback();` 호출 연결 필요.
