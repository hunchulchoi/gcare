# 바우처 지원 분류 — ICARE-37

## 현재 구현

관리자가 `/admin/voucher-categories`에서 지원 분류 코드와 이름을 등록·조회·수정·보관 삭제한다. `/admin/voucher-categories/{code}/history`에서는 변경 당시 이름·상태·종류·관리자 ID·시각과 revision을 확인한다. 이력은 수정·삭제하지 않는다. 관리자 메뉴의 바우처 대상·지원 기준 항목으로 진입한다.

기존 심사 분류 모듈의 편집·목록 수명주기를 재사용한다. 지원 분류 화면은 심사 대상과 기준 발행 기능을 제공하지 않고 STORED/ARCHIVED 상태를 사용한다. 금액과 대상자 승인·청구 적용은 별도 업무다. 분류의 active는 미보관 여부이며 지원 가능 상태가 아니다. API의 effectiveForClaims는 false다.

- KRDS 폼, 코드·이름 경계 검증, 코드 생성 후 변경 금지, 보관된 분류 조회 전용.
- 버전 고정 CDN TanStack Core로 서버 검색·상태 필터·정렬·페이지·저장 후 live fetch. 검색 debounce 300ms, 이전 요청 취소·응답 순서 검사, striped/hover·aria-sort·좌우 표 스크롤.
- SweetAlert2 저장/보관/미저장 입력 폐기 확인. 취소하면 쓰기 요청을 보내지 않으며 처리 중 중복 조작을 막는다. 사용자 입력은 텍스트로 표시한다.
- PUT의 expectedRevision과 DELETE의 If-Match로 경쟁을 검사한다. 불확실한 처리 결과·충돌은 재입력을 잠그고 다시 불러오도록 안내한다.
- 인증·typed ADMIN·CSRF와 no-store는 기존 서버 계약을 유지한다. 영속성 미설정은 503이며 가짜 저장소로 대체하지 않는다.
- 화면 정리 시 요청·이벤트·행·입력을 제거한다. 응답 JSON 해석 후에도 활성 상태와 재조회 필요 상태를 확인하여 늦은 상세가 입력을 복원하지 못하게 한다. 목록 401/403은 입력·확인창 내용과 행을 제거하고 조회 조건 및 편집을 잠근다.

API·JPA 계약은 [데이터 모델](data-model.md#voucher-category-분류-정의-api-체크포인트)에 기록한다. 운영 DB는 미정이며 표준 JPA·환경별 JNDI/드라이버/dialect를 유지한다.

## TDD·패키징 검증

RED: `VoucherCategoryApiTest#administratorPagesExposeCategoryEditorAndImmutableHistory`가 관리자 목록 200 대신 404로 실패했다. JS 지원 분류 입력 테스트는 심사 대상 필수 오류로 실패했다. 화면/공유 모듈 연결 후 관련 Java 17건과 JS 7건이 통과했다.

최종 JDK8 `./mvnw -B clean verify`: Java 167건, 실패/오류/스킵 0, WAR 성공(2026-10-14 09:07:12 KST). `node --test tools/*.test.mjs`: JS 67건, 실패 0. 페이지 검증은 목록/이력·메뉴 진입·no-store·심사 발행/대상 입력 부재·없는 코드 404·잘못된 코드 400·USER 403을 확인한다. 기존 심사 분류 API/페이지 회귀도 포함한다. WAR의 페이지 컨트롤러/두 화면 포함, H2/BrowserFixtureServer 제외를 확인했다.

## 브라우저 검증

Orca 내장 브라우저에서 실제 Thymeleaf·원본 ES module·고정 CDN·MockMvc/Security/JPA를 연결했다. 테스트 전용 H2 합성 분류 23건(등록 22, 보관 1), 첫 분류 변경 이력 22건으로 준비했다. 경로별 합성 인증을 사용하는 fixture이며 실제 SSO 검증이 아니다.

- 현재 등록 목록 22건·첫 페이지 20행, 지원 분류 열에서 심사 대상 제외.
- 신규 저장 확인 취소 후 GET 404·작성 입력 유지. 확인 후 등록, 수정 후 revision 1·변경 이름 확인. 코드 readonly 확인.
- 코드 검색 1건·수정 후 표 갱신, 보관 삭제 후 보관 필터 1건·삭제 버튼 비활성화.
- 변경 이력 22건에서 첫 페이지 20행·둘째 페이지 2행, 생성 당시 이름 보존. revision 오름차순 전환은 페이지 1로 복귀하고 aria-sort=ascending·첫 revision 0을 표시했다.
- 상세 응답 JSON을 지연시키고 htmx 정리 후 해제: 코드/이름 빈 값, 표 0행, 편집 잠금 유지. AbortSignal을 무시하는 합성 응답으로 확인했다.
- 저장 확인창을 연 상태에서 목록 403 주입: 확인창 입력 텍스트 제거·코드/이름 제거·표 조작 행 0·편집/조회 잠금. 앞선 합성 저장은 실제 GET 404로 미생성을 확인했다. 종료 애니메이션 완료 여부는 이 결과로 보장하지 않는다.
- 브라우저 콘솔 메시지 0, 데스크톱 실제 화면 스크린샷 확인.

조작은 DOM input/submit/click/change와 Swal 확인/취소, native snapshot/wait로 수행했다. 모든 물리 키보드 동작·실제 모바일 OS·지원 브라우저 전체·운영 프록시/SSO·실제 DB/잠금/마이그레이션·기관 접근성 검수는 남아 있다.

## 금액 규칙 API

관리자 API `/api/admin/voucher-categories/{code}/amount-rules`로 분류별 금액 규칙을 append-only 버전으로 등록·조회·보관한다. POST `{"amount":양수}`는 201과 `amountRuleId`·`amountVersion`(1부터)·`amount`·`status=STORED`·`effectiveForClaims=false`를 반환한다. GET 목록은 기본 `status=STORED`·`amountVersion` 내림차순이며 DELETE는 행을 지우지 않고 `ARCHIVED`로 보관해 과거 `amount`를 유지한다. 0·음수 금액은 400, 없는 분류는 404, 익명 401·USER/CSRF 403이다. 청구 적용·유효기간·한도 산식은 포함하지 않는다. REST 요약은 [rest-api.md 금액 규칙](rest-api.md#바우처-금액-규칙--icare-37)을 본다.

TDD: `VoucherAmountRuleApiTest` RED는 POST 201 대신 404(엔드포인트 부재). GREEN 2건 통과. 로그 `/tmp/gcare-jpa/voucher-amount-rule-red.log`, `/tmp/gcare-jpa/voucher-amount-rule-green.log`.

경계: `WebBoundaryTest`·`RoleBoundaryTest`에 amount-rules GET 목록/상세·POST·DELETE의 익명 401(`AUTHENTICATION_REQUIRED`, 쓰기 요청은 csrf 포함)·USER/위조 ADMIN 403(`ACCESS_DENIED`)·typed ADMIN은 persistence 없이 404(보안 통과)를 추가했다. 구현 소스는 변경하지 않았다. RED 로그 `/tmp/gcare-jpa/voucher-amount-rule-boundary-red.log`(30건·Failures 2), GREEN `/tmp/gcare-jpa/voucher-amount-rule-boundary-green.log`(30건·0).

## 관리자 금액규칙 화면 — ICARE-37

`/admin/voucher-categories/{code}/amount-rules`는 관리자(ADMIN) 전용 KRDS 화면이며 기존 분류 변경 이력 페이지(`/admin/voucher-categories/{code}/history`)에서 진입한다. 미존재/잘못된 분류는 404/400, 서비스 부재는 503으로 안내하며 작동 가능한 폼을 렌더링하지 않는다.

* **API 연계 및 호출 범위**: 기존 백엔드 금액 규칙 API(`/api/admin/voucher-categories/{code}/amount-rules` GET/POST 및 `/{amountRuleId}` GET/DELETE)만을 호출하며 별도의 추가 엔드포인트를 요구하지 않는다.
* **TanStack Table 및 목록 처리**: 버전 고정 CDN TanStack Table Core를 사용해 금액 규칙 목록을 렌더링하고 공통 striped/hover 스타일을 적용했다. 상태 필터(`STORED` / `ARCHIVED` / `ALL`), 페이지, size에 따른 live fetch를 제공한다.
* **정렬 및 검색 제약**: 백엔드 API가 제공하는 `amountVersion` 내림차순(최신 버전 선두)을 유지하며, API 미지원으로 키워드 검색 및 사용자 선택 정렬(헤더 클릭)은 제공하지 않는다.
* **SweetAlert2 및 안전한 입력**: 등록 확인/취소 및 보관 처리 시 SweetAlert2(`Swal.fire`) 대화상자를 사용한다. 확인 취소 시 쓰기 요청을 보내지 않으며, 처리 중 중복 제출을 차단한다. 기술적 금액 입력 범위는 JavaScript safe integer(양수, 최대 9,007,199,254,740,991)로 제한하며 불명확한 응답 시 등록을 잠근다.
* **보관 및 청구 미적용 안내**: 보관(ARCHIVED)된 버전은 읽기 전용 상세만 제공하며, 바우처 청구/지급 미적용(`effectiveForClaims=false`) 상태를 화면에 명시한다.
* **수명주기 관리**: `page-modules.js`로 htmx 및 pagehide 수명주기를 관리하여 화면 이탈 시 상세/확인 모달을 닫고 진행 요청을 정리한다. 403 권한 상실 시 입력/표/대화상자를 즉시 정리하고 저장을 잠근다.
* **교차 링크**:
  - 브라우저 검증 증거 및 테스트 내역: [브라우저 검증 — ICARE-37 관리자 금액규칙 화면](browser-verification.md#icare-37-관리자-금액규칙-화면)
  - REST API 계약: [REST API 명세 — 바우처 금액 규칙](rest-api.md#바우처-금액-규칙--icare-37)

## 남은 필수 작업

바우처 금액 규칙의 실제 청구 명세 연결, 적용 기간, 지원 대상자 승인 및 청구 연계가 필요하다. 계산 단위·한도·적용일·중복 분류 정책은 원문에서 확정하지 않았으며 사용자/기관의 정책 합의가 필요하다. ICARE-37은 In Progress다. `.env`·운영 DB·실제 알림·금전 처리를 사용하지 않았으며 커밋/push/배포하지 않았다.

