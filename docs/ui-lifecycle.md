# 페이지 컨트롤러와 htmx 수명주기 — ICARE-4

## 구현

기존 app.js는 DOMContentLoaded에서만 업무 컨트롤러를 호출했다. 컨트롤러의 정리 후 새 htmx HTML을 넣어도 새 폼/표에 등록하지 않는 문제가 있었다. app.js에 명시된13개 루트/컨트롤러를 page-modules.js에서 관리하도록 연결했다.

- 최초 렌더링과 htmx:load에서 현재 루트를 조회한다. 동일 루트가 이미 등록되어 있으면 추가 등록/조회/입력 초기화를 하지 않는다.
- htmx:beforeCleanupElement에서 해당 루트·상위 영역·소유한 내부 HTML 교체의 컨트롤러 정리 함수를 호출한다. 관계없는 영역 교체는 기존 컨트롤러/미저장 입력을 유지한다.
- 루트가 바뀌었는데 제거 이벤트를 못 받은 경우에도 이전 인스턴스를 정리하고 새 인스턴스를 등록한다.
- pagehide에서 모든 등록을 정리하고 load/cleanup/pagehide 연결을 제거한다. cleanup은 반복 호출해도 다시 실행하지 않는다. 기존 pageshow.persisted의 서버 재조회 reload를 유지한다.
- 전역 htmx CSRF/Swal/오류 피드백은 최초 한 번만 등록하고 pagehide에 해제한다. 컨트롤러마다 중복 등록하지 않는다.
- 재등록되는 데이터 표는 thead를 새 헤더 한 행으로 교체한다. 이전 본문·요청·이벤트의 정리는 기존 업무 컨트롤러가 수행한다.
- 같은 루트를 공유하는 목록/편집 컨트롤러는 각각 등록/정리한다. ProfileHistory의 새 등록은 내부 교체 후 조회 입력을 다시 활성화하고 보호 목록의 이전 차단 표식을 새 조회 인스턴스에서 초기화한다. 요청의 서버 역할/동의·소유권·CSRF와 이후401/403 차단은 유지한다.

루트 선택/메타데이터 계약은 기존 업무 컨트롤러의 첫 querySelector를 유지한다. 현재 업무 페이지는 종류별 루트 하나를 사용한다. 같은 종류의 여러 위젯을 한 페이지에 추가하려면 스코프를 명시하는 별도 변경과 검증이 필요하다. 리소스/회원/권한/정책 메타데이터를 바꾸는 HTML은 컨트롤러 루트 전체를 교체해야 한다. 내부 교체는 같은 리소스의 소유 영역에 적용한다. JSON 표 내부와 htmx가 동시 갱신하지 않도록 기존 규칙을 따른다.

이 작업은 컨트롤러 재등록을 연결한다. 업무 페이지 전체를 SPA/htmx 라우터로 전환하거나 새 업무 정책/백엔드 API를 추가하지 않는다. npm/번들러/프런트엔드 빌드·의존성을 추가하지 않았다. 원본 ES module과 고정 CDN을 유지한다.

참고: [공식 htmx:load/beforeCleanupElement 이벤트](https://htmx.org/events/#htmx:load), [htmx JavaScript API](https://htmx.org/api/#ajax). 실제 검수 런타임은 htmx2.0.11/Alpine3.17.4다.

## TDD·패키징

RED는 페이지 수명주기 모듈 미구현이었다. 새6건은 초기/중복 load·교체/제거·관계없는 영역/미저장 입력 유지·상위 영역의 두 공유 컨트롤러 정리·늦은 삽입/제거 이벤트 누락·pagehide 후 재등록 차단·유지 루트의 내부 HTML 재등록을 확인한다. 기존 pagehide 테스트의 단일 핸들러 window 대역은 여러 실제 리스너를 재현하지 못해 EventTarget으로 보강했다.

브라우저 RED로 공유 목록/편집 루트의 내부 폼 교체 후 검색 입력 disabled=true를 확인했다. ProfileHistory 초기화를 보강한 GREEN에서는 검색 입력 disabled=false, 목록20행·헤더1행·새 편집 핸들러의 상세 조회1회를 확인했다.

최종 `node --test tools/*.test.mjs` JS78건 실패0. JDK8 `./mvnw -B clean verify` Java172건 실패/오류/스킵0·WAR 성공(2026-10-14 09:59:47 KST). WAR의 page-modules.js/app.js/profile-history.js는 원본 byte와 동일하고 H2/BrowserFixtureServer를 포함하지 않는다.

## 실제 브라우저 검수

Orca 내장 브라우저·실제 Thymeleaf/원본 module/CDN/htmx API/MockMvc/Security/JPA와 합성 H2·경로별 합성 인증 fixture를 사용했다. 실제 SSO/운영 데이터 검수는 아니다.

1. 바우처 분류22건에서 htmx.ajax의 전체 루트 outerHTML 교체: 이전 루트 행0·새 루트20행·헤더1행·편집 활성·새 목록 GET1회. 중복 load2회는 추가 GET/재등록을 만들지 않았다.
2. 관련 없는 aside를 정상 관리자 페이지의 h1으로 교체: 미저장 입력·category-name 초점·루트 유지, 업무 GET 증가 없음. 소유 폼 outerHTML 교체는 유지 루트에서 목록20행/헤더1행·편집 활성과 재조회1회를 확인했다.
3. 템플릿 작성본23건의 공유 루트 내부 폼 교체: 목록20행/헤더1행·검색/편집 활성, 편집 클릭의 상세 GET1회·본문 로드. 이전 상세의 JSON을 지연한 뒤 전체 루트 교체/해제: 이전/새 본문 모두 빈 값·새 목록20행/헤더1행·편집 활성. AbortSignal을 무시하는 합성 응답으로 확인했다.
4. 별도의 임시 Alpine 카운터 HTML을 htmx.swap으로 추가한 뒤 클릭: n=1, 기존 업무 표20행/헤더1행 유지. 수동 Alpine.initTree나 새 제품 위젯을 추가하지 않았다.
5. 본인 일정 전체 루트 교체: 월간23건·목록20행·날짜31개·헤더1행·새 일정 조작 활성.

처음 관계없는 영역 검수에서 fixture의 /gcare/ 요청이 IllegalArgumentException/HTTP500으로 실패해 오류 Swal이 열리고 초점이 확인 버튼으로 이동했다. 오류 안내와 서버 로그를 확인하고 성공한 /gcare/admin 요청으로 입력/초점 유지를 재검수했다. 이 결과를 정상 교체의 초점 실패로 취급하지 않는다. 해당 fixture 루트 요청 자체의 원인은 이 체크포인트에서 수정하지 않았다.

첫 늦은 응답 계측은 원래 fetch를 전역의 기존 래퍼로 다시 덮어써 자기 참조를 만들었다. 해당 관찰 결과는 검증 증거에서 제외했다. 진행 CLI를 종료 상태까지 재조회하고 서버 생존을 확인한 뒤 검수 탭을 새로 불러와, 원래 fetch를 별도 지역 변수에 보관하는 계측으로 JSON 대기→실제 루트 교체→완료를 다시 확인했다. 일부 관찰 요청은 Orca runtime_unavailable이었으며 서버/데이터를 재시작하지 않았다. 콘솔에는 앞선 fixture 루트500 오류3건이 남아 있어 콘솔0으로 보고하지 않는다. 정상 교체/재검수 단계에서 추가 제품 JS 오류는 관찰하지 않았다.

## 남은 검수

모든13개 업무 컨트롤러/역할·전체 물리 키보드/스크린리더·지원 브라우저/버전·모바일OS·실제 htmx history/BFcache·SSO/프록시·운영 DB/정책의 전체 조합은 미검증이다. 새 조각의 필드/aria 속성·동의/보안 정책과 민감정보 표시 시점은 해당 업무 계약을 유지한다. ICARE-4는 In Progress다. .env/운영 DB/실제 발송/커밋/push/배포는 사용하지 않았다.


## 동의 컨트롤러 후속 정리

본인 동의는 확인창/상태/선택을 추가로 제거하고 정리 후 늦은 JSON/401을 무효화했다. 내부 한 카드 교체 뒤 전체 본인 상태를 다시 읽어 유지 카드의 지워진 revision을0으로 해석하지 않는다. 403/잘못된 응답은 잠금과 오류 안내 초점을 유지한다. Java172/JS85·WAR 및 실제 합성 브라우저 전체/내부 교체·취소·실제 철회 후 늦은JSON·합성 늦은401/pagehide/403 초점을 검증했다. [세부 계약·증거·잔여 검수](consent.md#동의-화면-교체이탈-및-늦은-응답-보호)를 참고한다.

## 돌봄 수요 사본 이력 모듈 등록 — ICARE-51

`care-demand-snapshots.html`의 인라인 스크립트를 `care-demand-snapshots.js`로 옮겨 `app.js`의 `registerPageModules`에 `[data-demand-snapshots]`로 등록했다. 루트 교체·pagehide 시 page-modules가 반환된 cleanup을 호출하며 cleanup은 목록/상세 요청 abort, debounce 해제, form/root 리스너 해제, 자녀 표 비우기를 수행하고 반복 호출해도 한 번만 실행한다. 모듈 자체는 pagehide 리스너를 따로 등록하지 않는다. 브라우저에서의 실제 htmx 교체 검수는 미검증이다. 상세는 [돌봄 수요 문서](care-demands.md#프런트엔드-스택--icare-51-개정)를 참고한다.

## 잔여 인라인 모듈 외부화 — ICARE-55

활동 실적, 관리자 회원 명부(돌보미·이용자), 관리자 매칭 신청, 지원 대상자 명단, 심사 만료자, 바우처 금액 규칙, 만족도·후기 화면의 `<script type="module" th:inline="none">`을 `src/main/frontend/<화면>.js`로 옮겼다. 동작은 바꾸지 않았다.

- app.js 등록 선택자와 함수: `[data-activity-reports]` registerActivityReports, `[data-admin-directory]` registerAdminMemberDirectory, `[data-admin-match-requests]` registerAdminMatchRequests, `[data-admin-voucher-eligible]` registerAdminVoucherEligibleUsers, `[data-admin-review-expiries]` registerAdminReviewExpiries, `[data-voucher-amount-rules]` registerVoucherAmountRules, `[data-satisfaction-reviews]` registerSatisfactionReviews.
- 계약: 각 함수는 `(doc, swal)`을 받고 정리 함수를 반환한다. 루트가 없으면 아무것도 하지 않고 빈 정리 함수를 반환한다. TanStack 코어와 `location`은 `doc.defaultView`에서 읽는다. URL은 Thymeleaf `@{...}`로 만든 `data-*` 속성에서 읽는다. 더 이상 `data-module-url`로 page-modules.js를 동적 import하지 않고, 화면별 `window.gcare*Release` 전역도 쓰지 않는다. 등록·교체·pagehide 정리는 page-modules.js가 맡는다.
- 정리: 진행 중인 목록·상세·쓰기 요청 abort, debounce 해제, 추가한 리스너 해제, 표 데이터 비우기. 반복 호출해도 안전하다.
- 템플릿의 코드가 있는 인라인 `<script>`와 인라인 이벤트 핸들러 속성은 `tools/inline-script-pages.test.mjs`가 막는다. JSON 데이터 블록(`application/json`)만 예외로 허용한다(현재 사용 없음). 이에 따라 CSP `script-src`에서 `'unsafe-inline'`을 제거했다([access-control.md](access-control.md#csp-결정과-절충-임시-허용)).
- 모듈별 노드 테스트는 템플릿 계약, app.js 등록, 무관한 페이지 무시, 정리 시 요청 abort와 리스너 순증가 0을 가짜 DOM으로 확인한다. 실제 DOM 상호작용과 htmx 교체는 [browser-verification.md](browser-verification.md#인라인-모듈-외부화와-csp-script-src-unsafe-inline-제거--icare-55)에 미검증으로 남긴다.
