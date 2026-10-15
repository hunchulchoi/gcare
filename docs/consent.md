# 동의 영속성·REST 체크포인트 — ICARE-8 / ICARE-9

## 구현 범위

`persistence` profile에서 JPA Repository·서비스·JSON API를 활성화한다. 승인 문안·필수/선택 정책을 임의로 생성하지 않으며 DB의 공개된 유효 문안만 읽는다. 사용자·돌보미 역할은 서버의 `AccessPolicy`로 검사하고 본인 ID는 인증된 `MemberPrincipal`에서 얻는다. 관리자 조회도 서비스에서 ADMIN 권한을 다시 검사한다.

현재 상태 변경과 이력 추가는 서비스의 단일 쓰기 트랜잭션에서 처리한다. API 응답은 엔티티의 문안 관계를 직렬화하지 않으며 `Cache-Control: no-store`를 제공한다. 모든 변경은 Spring Security CSRF 검사를 통과해야 한다.

## 매핑과 승인 데이터

| 테이블 | 키·제약 | 내용 |
| --- | --- | --- |
| `gcare_consent_document` | `(item_code, document_version)` PK | 제목, 일반 텍스트 문안 `body`, `required`, `audience`, `published`, `effective_at` |
| `gcare_consent` | `(member_id, item_code)` PK; 문안 복합 FK | 문안 버전, 현재 상태, 변경 시각, JPA `revision` |
| `gcare_consent_history` | UUID 문자열 PK; `(member_id, item_code, revision)` UNIQUE; 문안 복합 FK | 당시 문안 버전, 동의/미동의/철회 사건, 시각, 변경 순서 |

`audience`의 구현 코드는 `USER`, `CAREGIVER`, `BOTH`이다. 공개(`published=true`)·시행 시각 도래 문안 중 해당 역할에 적용되는 항목별 가장 높은 버전을 제공한다. 역할별 문안/필수 여부가 다르면 항목 코드를 분리한다. 제공 가능한 승인 문안이 없으면 503 `CONSENT_DOCUMENTS_UNAVAILABLE`로 제한한다.

문안은 승인된 내용만 관리 절차에서 반영하고 공개 후 내용을 덮어쓰지 않는다. 문안 수정은 새 버전을 추가한다. 현재 체크포인트에는 문안 편집 API·실제 승인 문안·seed 데이터가 없다. 회원 ID는 기존 SSO 식별값이며 회원 테이블 FK는 기존 플랫폼 회원 구조 확인 후 연결한다.

문자열 길이는 회원 ID 255, 항목 코드 64, 제목 255, 상태/대상 16, 이력 UUID 36으로 매핑했다. 항목 코드는 영문·숫자·`_`·`-`만 허용한다. 기존 플랫폼 식별 규칙이 다르면 배포 전 매핑과 입력 검증을 함께 조정한다. 본문은 표준 JPA `@Lob`이므로 실제 DB의 CLOB/대형 텍스트 매핑을 확인해야 한다. UTC JDBC 시각 정규화와 함께 `Date`/TIMESTAMP를 사용하며 JSON 시각은 epoch millisecond다.

실제 DDL과 마이그레이션은 DB 제품 확정 후 작성한다. 자동 DDL은 `validate`로 유지하며 이 코드는 접속정보를 읽거나 DB 스키마를 변경하지 않았다.

## API 계약

| 경로 | 메서드 | 응답·권한 |
| --- | --- | --- |
| `/api/me/consents` | GET | 사용자/돌보미의 최신 문안·현재 상태 목록 |
| `/api/me/consents/{itemCode}` | GET | 최신 문안·현재 상태 한 항목 |
| `/api/me/consents/{itemCode}` | PUT | 본인의 항목 상태 변경, 성공 200 |
| `/api/me/consents/{itemCode}/history?page=0&size=20` | GET | 본인 이력, revision 오름차순 |
| `/api/admin/members/{memberId}/consents` | GET | ADMIN 전용 회원 현재 상태 |
| `/api/admin/members/{memberId}/consents/{itemCode}/history?page=0&size=20` | GET | ADMIN 전용 회원·항목 이력 |

PUT JSON 예시(항목 코드·문안 버전은 서버 조회 결과를 사용):

```json
{"documentVersion":1,"state":"AGREED","expectedRevision":-1}
```

`state`는 `AGREED`, `DISAGREED`, `WITHDRAWN`이다. 최초 선택 전 revision은 `-1`, 저장 후에는 서버 응답 revision을 전달한다. `memberId`, `role`, `ownerId`, `required`를 요청 본문에 넣지 않는다. JSON 알 수 없는 필드·숫자 enum·소수 정수 변환은 거부한다.

최신 문안에 대한 동의/미동의만 허용한다. 동의한 항목의 해제는 `WITHDRAWN`으로 기록하며, 철회는 저장된 동의 문안 버전을 사용한다. 이미 최신 문안이 바뀌었어도 과거 동의는 철회할 수 있다. 기존 동의 상태에서 `DISAGREED`로 바로 바꾸는 요청은 409로 거부한다.

이미 같은 상태·문안이면 현재 revision이나 직전 revision의 반복 요청은 현재 값을 반환하고 이력을 추가하지 않는다. 그 외 오래된 revision은 409로 거부한다. JPA 낙관적 잠금과 복합 PK로 기존 행의 동시 변경·최초 등록 경쟁을 제한한다. 상태 변경 flush 후 결과 revision으로 이력을 추가하며 두 저장 중 하나라도 실패하면 모두 롤백한다. 이력 조회 page는 0~1000000, size는 1~100이다.

입력 오류 400, 인증/권한 401/403, 항목 없음 404, 문안/상태/revision/쓰기 충돌 409, 승인 문안 또는 저장소 준비 실패 503을 제공한다. 오류 응답에는 안전한 코드만 포함하고 SQL·내부 예외를 반환하지 않는다. `/api/me/consents/**` 경로의 회원(`isMember`) URL 경계 및 USER/CAREGIVER 본인 검증 서비스 경계는 [ICARE-2 권한 계약](access-control.md#현재-경로와-역할)을 따른다.

## 보호 기능과 미확정 정책

`ConsentService.requireRequiredConsents`는 역할별 최신 문안의 필수 동의가 없거나 철회되었거나 이전 버전이면 403 `REQUIRED_CONSENT_MISSING`으로 제한하는 공통 서비스 경계다. 후속 아이·수요·매칭 등 보호 기능의 서비스에서 호출해야 한다. 현재 해당 업무 서비스가 없어 실제 보호 기능과의 연결은 아직 미구현이다.

선택 동의 거부·철회의 제한, 기존 확정 건·발송·바우처·삭제/보존 영향은 ICARE-8/9·22 합의 전 구현하지 않는다. 철회 저장을 해당 업무의 취소·파기·발송 차단 완료로 표현하지 않는다. 문안과 상태 코드의 운영 승인도 필요하다.

## 체크포인트 증거와 잔여 작업

### KRDS 동의 화면

`/account/consents`와 내 정보의 동의 관리 링크를 연결했다. USER/CAREGIVER만 자신의 항목을 조회한다. DB profile이 없거나 문안/저장소가 준비되지 않았으면 503 안내를 제공하며 실제 항목을 대신하는 샘플 문안을 표시하지 않는다. ADMIN 전용 계정 접근은 403이다.

Thymeleaf가 문안·필수/선택·문안 버전·현재 상태를 이스케이프하여 렌더링한다. 항목별 fieldset/legend와 라디오 레이블·설명 연결, 키보드로 접근 가능한 문안 영역과 라이브 상태 안내를 제공한다. JavaScript를 사용할 수 없어도 문안·현재 상태를 읽을 수 있으며 저장 버튼은 비활성화한다. UI 버튼·라디오·토큰은 KRDS 1.1.0을 사용한다.

빌드 없는 `consents.js` 모듈에서 JSON PUT을 전송한다. 저장·철회는 SweetAlert2 확인 후 실행하며 취소 시 요청하지 않는다. 확인 대화상자와 HTTP 처리 동안 화면 전체의 동의 조작을 잠가 중복 제출을 막는다. CSRF 헤더를 제공하고 문안은 텍스트로만 표시한다. 저장 후 GET으로 문안·상태·revision을 다시 조회하여 화면 이동 없이 반영한다. 409 충돌에서는 최신 내용을 다시 표시하고 재선택을 안내한다. 401은 컨텍스트 경로를 반영한 로그인으로 이동한다.

저장 성공 후 조회 실패나 네트워크로 저장 결과가 불명확한 경우 재저장을 잠그고 화면 다시 불러오기를 안내한다. UI는 내부 예외 문장을 표시하지 않는다. 결과 안내 후 원래 조작 또는 현재 상태로 초점을 돌리고 페이지 이탈 시 요청·리스너를 정리한다.

디자인 참고: [KRDS 동의 기본 패턴](https://www.krds.go.kr/html/site/global/global_03.html). 선택 동의의 효과는 기관 정책을 우선하므로 KRDS 예시의 일괄 서비스 이용 허용 문구를 그대로 채택하지 않는다.

### 관리자 동의 조회 표

`/admin/consents`와 관리자 메뉴의 동의 이력 링크를 연결했다. ADMIN 권한을 서버에서 검사하며 영속성 서비스가 없으면 503 안내를 제공한다. 데이터 표는 샘플 행을 넣지 않고 실제 JSON API를 조회한다.

| 경로 | 용도 | 응답 |
| --- | --- | --- |
| `GET /api/admin/consents` | 전체 회원의 저장된 현재 상태 | `{items,total,page,size}` |
| `GET /api/admin/consent-history` | 전체 회원의 변경 이력 | `{items,total,page,size}` |

두 API는 ADMIN 전용이다. `q`는 회원 식별값·항목 코드의 부분 검색, `memberId`·`itemCode`는 정확히 일치하는 필터, `state`는 `AGREED`/`DISAGREED`/`WITHDRAWN` 필터다. 이름·전화번호 등 SSO 원천 필드 검색은 구현하지 않았다. 행에는 `memberId`, `itemCode`, `documentVersion`, `state`, `changedAt`, `revision`을 제공하고 이력에는 `historyId`를 추가한다. 이는 저장된 상태 조회이며 최신 문안의 동의 충족 여부를 별도로 판정한 결과가 아니다.

`sort`는 `memberId`, `itemCode`, `documentVersion`, `state`, `changedAt`, `revision` 중 하나와 `asc`/`desc`만 허용한다. 기본값은 `changedAt,desc`다. 검색어 최대 255자, page 0~1000000, size 1~100으로 제한한다. 검색의 `%`·`_`·역슬래시는 LIKE 리터럴로 이스케이프하고 Criteria API 파라미터로 바인딩한다. 검색·필터·정렬은 전체 결과 기준으로 서버에서 처리하고 같은 조건으로 총건수를 센다. 동률에서는 회원·항목·revision으로 순서를 보완한다. 조회와 count가 같은 읽기 트랜잭션에 있지만 DB 격리 수준에 따른 동시 변경의 snapshot 일치까지 보장한 것은 아니다.

TanStack Table Core 8.21.3의 브라우저 UMD production 파일을 버전 고정 CDN으로 로드한다. 직접 작성한 `admin-consents.js`는 빌드 없는 ES module이며 React는 추가하지 않았다. Node용 index.mjs는 `process.env`를 참조하므로 사용하지 않는다. CDN을 불러오지 못하면 조회 조작을 활성화하지 않고 다시 불러오기를 안내한다.

Table의 manual sorting/filtering/pagination과 상태를 서버 조건에 동기화한다. 검색 입력은 300ms debounce, 필터·정렬 변경은 즉시 조회한다. 이전 요청을 abort하고 sequence를 확인하여 오래된 응답이 최신 조건을 덮어쓰지 못하게 한다. 조건 변경 시 오래된 행을 비우고 로딩·빈 결과·오류·재시도·전체 건수·페이지 상태를 제공한다. 현재 상태의 항목 이력 버튼은 회원/항목 필터를 채우고 이력 표를 조회한다.

표는 KRDS 토큰 기반 striped/hover와 focus-within 행 강조, 정렬 버튼과 `aria-sort`, caption, 키보드로 이동할 수 있는 가로 스크롤 영역을 제공한다. 이 표의 DOM은 htmx로 갱신하지 않으며 페이지 이탈·htmx 영역 정리 시 요청·debounce·리스너·데이터 참조를 정리한다.

참고: [TanStack Table Core API](https://tanstack.com/table/v8/docs/api/core/table), [pagination API](https://tanstack.com/table/v8/docs/api/features/pagination).

초기 구현 시 JDK 8에서 `./mvnw -B -Dmaven.test.skip=true package`와 `node --check`로 컴파일·패키징·JS 구문을 확인했다. 후속 검증에서 테스트 전용 H2 2.2.224 메모리 DB와 합성 문안/회원으로 JPA·API·Thymeleaf 경계를 실행했다. H2와 테스트 클래스는 WAR에 포함하지 않는다. 실제 운영 DB 제품 선정이나 운영 DB 접속을 의미하지 않는다.

`ConsentPersistenceTest` 8건에서 동의→철회→재동의 이력과 revision, 반복 요청/오래된 revision, 최신 문안 재동의와 과거 동의 철회, 이력 저장 실패 시 현재 상태/버전 롤백, Criteria LIKE 리터럴·전체 건수·페이지·정렬 허용 목록·ADMIN 권한, 두 EntityManager의 오래된 쓰기 차단, CSRF/본문 owner 주입 거부, 타인 상태 미반환과 Thymeleaf 문안 이스케이프/화면 렌더링을 확인했다.

첫 실행은 8건 중 실패 1·오류 7이었다. Hibernate 5.2의 H2 dialect가 JPQL Boolean 상수를 숫자 literal로 바꾸어 현대 H2 Boolean 비교가 거절되는 것이 원인이었다. `published = :published`와 Boolean 파라미터 바인딩으로 수정한 후 8건 모두 통과했다. H2 호환 모드나 구버전 DB로 오류를 숨기지 않았다.

전체 `./mvnw -B clean verify`에서 Java 38건 실패/오류 0, WAR 빌드 성공을 확인했다. 기존 공통 htmx/SweetAlert2 이벤트 테스트 14건도 통과했다. 이 공통 UI 테스트는 새 동의 모듈·TanStack Table의 브라우저 동작 검증을 포함하지 않는다. 운영 DB/JNDI·실제 SSO·실제 문안·DB별 최초 등록 경쟁·브라우저 조작·접근성·부하·운영 키는 여전히 미검증이다.

후속 작업: 실제 화면·업무 흐름 검수, 승인 문안 배포, DB 마이그레이션, 실제 SSO 연결, 보호 업무 서비스 연결과 합의된 철회 후속 처리. ICARE-8/9/46을 Done으로 처리하지 않는다.

JSON 처리 참고: [Jackson 2.17 릴리스](https://github.com/FasterXML/jackson/wiki/Jackson-Release-2.17). JPA 연계 기준은 [영속성 문서](persistence.md)를 따른다.

후속 [브라우저 검증](browser-verification.md)에서 관리자 TanStack Table의 합성 데이터 검색·상태 필터·정렬·이력 전환과 striped/hover를 실행했다. 다중 페이지·응답 경쟁·모바일/접근성·운영 연계는 별도 검수 대상이다.


## 동의 화면 교체·이탈 및 늦은 응답 보호

ICARE-8/9의 본인 동의 화면 수명주기를 보강했다. 기존 정리는 요청과 이벤트만 해제하여 대기 중인 확인창·현재 상태·선택을 남겼다. refresh가 화면 정리 뒤 조용히 반환하면 이전 change가 저장 안내를 표시할 수 있었고, 늦은401 응답은 새 화면을 로그인으로 이동시킬 수 있었다.

consents.js의 정리는 반복 호출에 안전하다. 활성 상태를 해제하고 요청을 취소하며 현재 state/savedVersion/revision/changedAt·표시 상태/안내·선택 라디오·요약을 제거하고 모든 입력/버튼을 잠근다. 자신이 연 Swal 확인/오류창의 텍스트를 비우고 닫는다. pagehide와 htmx 제거에서 기존 화면 등록을 해제하며 공통 수명주기의 내부 영역 교체도 같은 정리를 호출한다. 문안 코드/현재 공개 문안/버전/필수 표시는 유지한다.

GET/PUT 응답 직후와 JSON 해석 뒤 활성 상태를 검사한다. 저장 후 refresh 완료에도 재검사해 이전 피드백을 바꾸지 못하게 한다. 401/403과 잘못된 refresh 응답은 개인 선택 상태를 제거하고 재조회 잠금을 유지한다. 오류 안내는 tabindex=-1인 feedback에 초점을 제공한다. 정상 취소/성공의 기존 초점 규칙을 유지하고 Swal의 자동 이전 요소 초점 복귀는 사용하지 않는다.

refresh는 목록 전체의 코드/개수/중복과 버전·revision·상태 enum·required Boolean·title/body String·변경 시각의 형식을 검사한 뒤 카드 전체를 갱신한다. 항목 집합이 변경되면 전체 페이지를 새로 불러오고, 그 외 잘못된 응답은 안전한 안내와 잠금을 제공한다. 항목별 갱신 중 일부만 잘못된 상태로 표시하지 않는다.

동의 카드 하나만 htmx로 교체하면 유지된 다른 카드의 개인 상태도 이전 컨트롤러 정리에서 지워진다. 새 컨트롤러는 지워진 revision을 감지하고 전체 본인 상태 GET을 완료한 뒤 입력을 활성화한다. 빈 revision을0으로 해석해 선택/저장을 제공하지 않는다. 정상 서버 렌더링의 초기 상태는 기존 흐름을 유지한다. 백엔드 동의/이력·역할·소유권·CSRF·재전송·보호 업무의 검사와 실제 문안/필수 정책은 바꾸지 않았다.

### 검증

RED: 대기 확인창 정리 실패, pagehide 이후 상태/선택 유지, 정리 뒤 저장 안내 표시, 정리 뒤 늦은401의/login 이동, 응답 검증 함수 미구현. 오류403 후 비어 있는 현재 상태로 초점이 이동하는 문제도 테스트 실패로 확인했다. GREEN에서 확인창/상태/선택 제거·입력 잠금·이전 callback 무효화·오류 feedback 초점을 확인했다.

새7건은 대기 확인창/반복 cleanup·idle pagehide·늦은 refresh JSON·늦은401·목록 코드/형식 검증·내부 교체 후 상태 GET/입력 활성·403 잠금/반복 제출 차단/오류 초점을 검증한다. `node --test tools/*.test.mjs` JS85건 실패0. 최종 JDK8 `./mvnw -B clean verify` Java172건 실패/오류/스킵0·WAR 성공(2026-10-14 10:28:30 KST). WAR consents.js는 원본 byte와 같고 H2/BrowserFixtureServer를 포함하지 않는다.

Orca 실제 Thymeleaf/원본JS/CDN/htmx2.0.11·MockMvc/Security/JPA와 합성 H2/USER·문안/상태를 사용했다. 실제 승인 문안이나 SSO 검증이 아니다.

- 철회 확인창 중 전체 루트 교체: PUT0, 이전 두 카드의 상태/현재 표시/선택0·확인창 텍스트 빈 값. 새 서버 렌더링 두 카드는AGREED로 표시한다.
- 한 카드 교체: 루트 유지·상태 GET1, 두 카드 모두AGREED/revision0/선택1·입력 활성. 철회 취소도PUT0/AGREED 유지.
- 실제 terms 철회 PUT1 후 refresh JSON을 지연, 전체 루트 교체/이전 JSON 완료: 이전 상태/피드백 빈 값·새WITHDRAWN/피드백 빈 값·필수 미동의1. 새 표시는 새 서버 렌더링 결과이며 이전 callback에서 쓰지 않았다.
- PUT 응답401을 합성 대기시켜 전체 교체 후 완료: URL/account/consents 유지·새WITHDRAWN·이전 상태 빈 값. 해당401 요청은 계측 응답이며 추가 DB 쓰기가 아니다.
- pagehide 이벤트: 두 상태/요약 빈 값·선택0·활성 입력/버튼0.
- 403 계측 응답 후 오류 Swal 닫기: 개인 상태 빈 값·활성 입력0·오류feedback 초점과 안전한 문구를 확인했다. 마지막 콘솔 메시지0.

조작은 DOM click/submit·Swal 확인/취소·htmx.ajax 실제 GET/select/outerHTML·지연/권한 응답 계측과 native wait/snapshot/eval로 수행했다. 401/403 계측은 실제 인증/CSRF 실패의 운영 검수가 아니다. 물리 키보드 전체·스크린리더·지원 브라우저 전체/실제 모바일·실제 BFcache/history·SSO/운영 DB·공단 승인 문안/필수·선택·철회 효과의 전체 검수는 남아 있다. ICARE-8/9는 In Progress다. .env/운영 DB/실제 알림/커밋/push/배포는 사용하지 않았다.

## 본인 동의 이력 화면과 철회 효과 현황 — ICARE-9

### 본인 이력 화면

`/account/consents`의 각 항목 카드에 `동의 이력 보기` 버튼을 추가했다. 기존 `GET /api/me/consents/{itemCode}/history?page=&size=`를 그대로 사용하므로 API 변경은 없다. 이력은 revision 오름차순이며 동의·미동의·철회 사건, 당시 문안 버전, 시각을 표시한다. 한 번에 20건을 읽고 20건이 채워지면 `이력 더 보기` 버튼을 제공한다. 서버 이력은 본인 ID로만 조회하며 다른 회원의 이력은 반환하지 않는다.

`consents.js`의 기존 수명주기를 따른다. 이력 요청은 컨트롤러 abort와 연결되고 카드별로 이전 요청을 취소한다. 정리(pagehide, htmx 교체) 시 이력 목록·상태·더 보기 버튼을 비우고 응답 형식(action enum, 문안 버전, 시각, revision)을 검증한 뒤에만 표시한다. 오류는 안전한 문구만 표시한다. 동의 변경 저장이 성공하면 열려 있는 이력을 처음부터 다시 조회한다. 시각은 브라우저 지역 시각으로 표시한다.

검증: `tools/consents.test.mjs` 신규 3건(순서·버전·시각, 페이지 이어 보기, 오류 안내와 정리). Java는 템플릿의 이력 버튼과 URL 렌더링을 `ConsentPersistenceTest`에서 확인한다. 실제 브라우저 조작은 미검증이다.

### 철회 효과 구현 현황

| 항목 | 상태 |
| --- | --- |
| 필수 동의 철회 시 보호 기능 제한 | 기존 `requireRequiredConsents` 403 `REQUIRED_CONSENT_MISSING`로 구현됨 |
| 알림 발송 차단 | 미구현, 정책 대기. 알림 수신에 해당하는 동의 항목 코드가 코드·문서에 정의되어 있지 않다(문안과 항목 코드는 DB의 승인 데이터이며 seed가 없다). 항목이 확정되기 전에는 발송 경로에 동의 검사를 넣지 않았다 |
| 진행 매칭·상세주소·아이 민감정보 접근 | 미구현, 정책 대기(ICARE-52, ICARE-22). 철회 저장만으로 접근 권한을 회수하지 않는다 |
| 선택 동의 철회의 제한 효과 | 정책 대기. 일괄 서비스 잠금으로 확대하지 않는다 |
| 이력 보존 기간·파기 | 정책 대기. 현재 이력은 삭제하지 않는다 |
| 관리자 회원·항목별 상태·이력 조회 | 구현됨(`/admin/consents`) |

정책이 확정되면 확정 항목 코드와 효과를 이 문서에 기록한 뒤 해당 서비스 경로에 서버 검사를 추가한다.
