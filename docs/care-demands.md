# 돌봄 수요 JPA·REST 계약 — ICARE-17 / SFR-10

## 현재 구현

CareDemand와 복수 Child 연결을 JPA로 구현했다. 본인 등록·조회·전체 교체·임시저장/작성완료·보관 삭제를 제공한다. 현재 작성본을 다루며 COMPLETE 저장 시 불변 snapshot을 함께 보존한다. 매칭 요청·확정 후 공개·기존 매칭 정정 정책은 아직 구현하지 않았다.

| 경로 | 메서드 | 계약 |
| --- | --- | --- |
| `/api/care-demands` | GET | 본인 활성 수요 요약, 상세주소 미포함 |
| `/api/care-demands` | POST | UUID Idempotency-Key·JSON, 201 + Location/ETag |
| `/api/care-demands/{demandId}` | GET | 본인 상세, 주소 동의 후 복호화, ETag |
| `/api/care-demands/{demandId}` | PUT | 전체 교체·expectedRevision, 200 + ETag |
| `/api/care-demands/{demandId}` | DELETE | 강한 If-Match revision·승인된 ARCHIVE 모드, 204 |

persistence profile에서 활성화하며 USER 역할·인증 권한과 DB 소유자 조건을 검사한다. 타인은 404, USER 역할 없는 요청은 403이다. CSRF/no-store·안전한 오류를 유지하고 member/owner/role 및 알 수 없는 JSON 필드는 받지 않는다.

## 입력·완료 기준

JSON: addressDetail, regionCode, preferredPool, contactableTime, careType, careStartAt, careEndAt, multiChildCare, cctvPresent, childIds, writeStatus, expectedRevision. 등록 revision은 -1, 수정은 조회 revision이다. PUT의 누락 값은 null/빈 연결 목록으로 교체한다.

주소 4000자, 지역/인력풀/유형 64자, 연락 가능 시간 128자·유효 UTF-8을 검사한다. 기관 코드 사전·입력 형식은 미확정이다. 일시는 UTC epoch millisecond 정수로 받고 0001~9999년의 기술 저장 범위를 확인한다. 양쪽 일시가 있으면 종료가 시작보다 뒤여야 하며 DRAFT는 일부 미입력을 허용한다. 업무 시간대·허용 날짜·최소/최대 돌봄 시간은 기관 정책과 별도다.

아이 ID는 최대 100개를 API 자원 경계로 제한하고 중복·타인·보관 아이를 거부한다. 가족 수 제한 정책을 확정한 것이 아니다. COMPLETE의 구현 조건은 양쪽 일시·최소 1개 아이·동시돌봄 flag와 선택 수의 일치이며 모든 아이는 COMPLETE여야 한다. 2개 이상이면 multiChildCare=true다. 기술 완료 코드/기준은 운영 승인과 정합성 확인이 필요하다.

## 동의·암호화·정책

상세주소는 record/owner/addressDetail AAD의 AES-GCM envelope로 bytes/BLOB에 저장한다. 주소 저장·수정·반환은 지정된 최신 문안 동의가 필요하다. 요약에는 상세주소·암호문·아이 민감정보·소유자 ID를 제공하지 않는다. 공통 최신 필수 동의도 검사한다.

| 설정 | 의미 | 미설정 처리 |
| --- | --- | --- |
| gcare.consent.address-item-code | 승인된 주소 수집/이용 동의 코드 | 주소 저장/반환 503 |
| gcare.demand.required-fields | 추가 완료 필수: addressDetail/regionCode/preferredPool/contactableTime/careType/cctvPresent 쉼표 목록. 명시적 추가 필수 없음은 NONE | COMPLETE 503 |
| gcare.demand.deletion-mode | 보관 삭제 승인 시 ARCHIVE | DELETE 503 |

운영 기본값·문안·키는 만들지 않았다. 테스트 terms 연결·필수/삭제 설정은 합성 정책이며 기관 승인이 아니다. 키/암호문 인증 실패는 503이고 평문 저장/빈값 대체를 제공하지 않는다.

## 관계·동시 변경

gcare_care_demand는 현재 값·등록 요청 키·revision·생성/수정/보관 시각, gcare_demand_child는 양쪽 FK와 중복 방지 제약을 가진다. Child 삭제 cascade를 사용하지 않는다. 연결은 UUID 순서로 아이 행을 PESSIMISTIC_WRITE 잠그고 본인/활성/완료를 확인한다. 아이 수정/보관 삭제도 같은 잠금을 사용하며 활성 수요 참조 아이 삭제는 409 CHILD_IN_USE다.

@Version과 owner/key UNIQUE도 사용한다. 같은 등록 키/같은 현재 값·동일 PUT 재시도는 중복 행/불필요한 revision 증가를 만들지 않는다. 다른 값의 키 재사용/오래된 PUT은 409, DELETE 조건 불일치는 412다. 보관 삭제는 원천·연결을 보존한다.

순차 참조 보호는 검증했으나 DB별 격리 수준·연결/삭제 경쟁·최초 등록·deadlock/재시도는 미검증이다. 모든 DB의 경쟁 차단을 보장하지 않는다. 이후 매칭 요청 생성 시 승인된 snapshot/변경 정책을 먼저 연결해야 한다.

## TDD·증거

API 미구현 404로 4건 실패 RED 후 기본 CRUD를 연결했다. 아이 연결 검증에서 사용 중 아이 삭제 204를 409 기대값으로 재현하고 참조 검사·행 잠금·잠금 순서를 적용했다.

CareDemandApiTest 7건: 암호화 저장/상세/요약·등록 재시도, 타인/잘못된 시간/revision, 미설정 정책, CSRF/조건부 삭제, 본인 아이 연결/완료/사용 중 삭제 차단, 타인/중복 아이 거부, 2명 동시돌봄 flag. H2 메모리 DB·합성 회원/정책·무작위 키만 사용했다. 전체 JDK 8 clean verify: Java 55건 실패/오류 0·WAR 빌드 성공. 아이 UI는 CHILD_IN_USE를 변경 충돌과 구분해 안내한다.

잔여: KRDS 수요 화면·검색 진입, 기관 기준·시간대, 제출 snapshot·기존 매칭 변경/삭제 정책·확정 공개, 운영 DB/JNDI/SSO/문안/키·보존/파기·경쟁·브라우저 검수. ICARE-17/18을 Done으로 처리하지 않는다.

## KRDS 수요 화면 체크포인트

/user/care-demands와 이용자 메뉴 링크를 연결했다. 권한/필수 동의는 403, 서비스 부재는 503으로 안내하며 동작 가능한 폼을 제공하지 않는다. GET /api/care-demands/form-policy는 완료 가용·필수항목·주소 동의·삭제 가용과 본인 아이의 일반 요약만 제공한다. 운영 키·아이 민감정보는 포함하지 않는다.

지역·인력풀·연락 가능 시간·유형·일정·동시돌봄·CCTV·복수 아이·상세주소 KRDS 폼을 제공한다. 입력 시각은 기기 시간대로 표시하고 UTC epoch millisecond로 전송한다. 이는 업무 시간대/기한 정책의 운영 확정을 의미하지 않는다. 완료에는 완료된 아이 선택과 동시돌봄 조건을 확인한다.

아이/수요의 JSON 저장·CSRF·등록 키·revision·If-Match·SweetAlert2 확인·live fetch·결과 불명확 처리·민감 입력 정리를 record-form.js로 공통화했다. children.js와 care-demands.js는 필드·레이블·도메인 값 변환과 검증을 정의한다. 빌드·새 의존성·Bootstrap은 추가하지 않았다.

화면 미구현 RED는 19건 중 2건 실패였다. 연결 후 전체 Java 57건 통과·WAR 빌드 성공, 변경 모듈 node --check 통과. 합성 브라우저 fixture에서 공통화 후 아이 작성완료를 재확인하고, 수요 작성완료·목록 1건·아이 선택/주소/입력 시각 복원·보관 삭제 후 목록 0건/주소 지움을 확인했다. 일부 활성화와 확인은 DOM click/Swal clickConfirm으로 수행했다. 검사 구간 콘솔 오류는 없었다.

도중 Orca 연결이 닫혔으나 같은 페이지/런타임을 재조회하여 복구를 확인하고 이어서 검증했다. 관찰 실패를 저장 성공/실패로 간주하거나 서버를 재시작하지 않았다. 운영 SSO/DB/문안/키·모바일/키보드·시간대/DST 경계·경쟁·snapshot/검색·접근성은 남아 있다.


## 일정 입력 경계 보강

기존 new Date 입력은 잘못된 날짜와 DST 시작 시 존재하지 않는 시각을 자동 보정했다. 표시 시 setMinutes로 시간대 차이를 빼는 방식은 DST 경계를 건널 때 다른 시각을 표시할 수 있었고 초·밀리초를 잘랐다. 원래 동작을 추출하여 경계 테스트 5건 실패를 재현한 후 수정했다.

현재 입력은 YYYY-MM-DDTHH:mm[:ss[.SSS]] 형식과 로컬 날짜 구성요소를 대조한다. 잘못된 날짜·0000년·존재하지 않는 DST 시각은 거부한다. 표시에는 로컬 구성요소를 직접 사용하고 datetime-local의 step은 0.001초로 설정하여 저장된 초·밀리초를 보존한다. 폼 초기화는 날짜 원본 시각 메타데이터와 복수 선택을 함께 지운다.

DST 종료의 중복 시각은 기존 상세값과 표시가 같으면 기존 UTC instant를 보존한다. 신규 입력의 중복 시각은 JavaScript Date가 선택하는 이른 instant를 사용한다. 이는 기관의 시간대/중복시각 정책 승인이 아니며 정책 확정 시 입력 UX를 조정해야 한다.

node --test tools/*.test.mjs: 총 20건 통과(일정 6건, 기존 UI 14건). 일정 테스트는 별도 Node 프로세스의 Asia/Seoul·America/New_York·UTC 환경에서 실제 변환을 검사한다. 이 보강의 실제 브라우저 입력/시간대 변경·모바일 조작은 아직 검증하지 않았다. 이전 합성 브라우저 정상 경로 검증과 구분한다.


## COMPLETE 불변 사본 — ICARE-17 슬라이스 A

실제 등록/수정으로 COMPLETE 값이 저장되면 같은 서비스 트랜잭션에서 CareDemandSnapshot과 선택된 모든 DemandChildSnapshot을 추가한다. DRAFT에는 생성하지 않는다. COMPLETE 상태에서 조건/연결을 실제로 바꾸고 저장해도 새 사본을 생성하며, 동일 등록 키/동일 PUT 재시도는 기존 CRUD의 무변경 처리로 사본을 추가하지 않는다. DRAFT로 돌아갔다가 COMPLETE로 저장하면 새 사본을 생성한다.

수요별 snapshotNo는 1부터 증가하고 (demand_id, snapshot_no) UNIQUE로 보호한다. 원천 @Version 갱신과 snapshot 삽입이 같은 트랜잭션이므로 실패하면 현재 수요/연결/사본을 함께 롤백한다. 자녀는 기존 선택 경로의 행 잠금 안에서 복사한다. 운영 DB에서 동시 수정·잠금 경쟁은 별도 검증이 필요하다.

conditionPayload에는 지역·희망인력풀·연락 가능 시간·돌봄 유형·시작/종료 UTC 시각·동시돌봄·CCTV 조건을 JSON으로 복사한다. 상세주소는 JSON에 넣지 않고 snapshot ID/owner/addressDetail AAD로 다시 암호화하여 별도 BLOB에 저장한다. sourceRevision·memberId·capturedAt도 저장한다. 자녀 JSON에는 성별·관계·생년월·작성 상태·revision 및 민감필드 암호문 사본을 저장한다. 자녀 암호문은 Base64 표현이며 원래 childId/owner/field AAD와 키 ID를 유지한다. Base64 자체를 암호화로 취급하지 않는다.

사본 컬럼은 updatable=false이며 수정/삭제 서비스·repository 메서드를 제공하지 않는다. 현재 수요/자녀 수정·연결 교체·보관 삭제는 이전 사본을 수정하거나 삭제하지 않는다. 수요 FK와 사본-자녀사본 FK에는 삭제 cascade가 없고, 과거 childId는 원천 자녀 FK 없이 보존한다. 이는 애플리케이션 계약이며 운영 DB 권한·보존/파기 정책까지 확정한 것은 아니다. 슬라이스 A에서는 사본 조회/공개 API를 추가하지 않았다.

잔여 범위: MatchRequest 연결·최대 3명 제한·검색·알림·점유·확정·SSO·실제 발송은 이번 슬라이스에 포함하지 않는다. 앞 절의 snapshot 미구현 표기는 과거 체크포인트 기록이다. 운영 스키마 적용, 키 수명/보존 정책 및 실제 DB 경쟁 검증도 남아 있다.

검증: JDK 8 `./mvnw -B -Dtest=CareDemandApiTest test` RED에서 새 2건이 사본 테이블 부재로 실패했고, 최소 구현 후 11건이 통과했다. 암호문 복호화·사본 삽입 실패 시 롤백 검사까지 보강한 최종 `./mvnw -B verify`는 CareDemandApiTest 12건 및 전체 Java 197건 실패/오류 0, WAR 패키징 성공(2026-10-14 13:32:58 KST). 합성 H2·회원·동의·키만 사용했다. 운영 DB/JNDI·실제 동시 경쟁·운영 마이그레이션·브라우저는 이번 검증 대상이 아니다.


## 본인 사본 이력 REST — ICARE-17 슬라이스 B

| 경로 | 메서드 | 응답 |
| --- | --- | --- |
| `/api/care-demands/{demandId}/snapshots?page=0&size=20` | GET | `items`, `total`, `page`, `size`. snapshotNo 내림차순 |
| `/api/care-demands/{demandId}/snapshots/{snapshotId}` | GET | 특정 사본의 비민감 조건·자녀 일반 필드 |

페이지는 0부터 시작하며 0~1,000,000, size는 1~100이다. 기본 size는 20이다. 범위 밖/형식 오류는 400이며 마지막 페이지 이후는 items 빈 배열과 전체 total을 반환한다. DRAFT만 있는 본인 수요는 total=0이다. 페이지별 사본과 자녀 수를 일괄 조회하며 자녀 수 조회를 행마다 반복하지 않는다.

| 응답 필드 | 목록 항목 | 상세 | 의미 |
| --- | --- | --- | --- |
| demandSnapshotId, snapshotNo, capturedAt | 포함 | 포함 | 사본 식별자·증가 번호·동결 시각(epoch millisecond) |
| regionCode, preferredPool, contactableTime, careType | 포함 | 포함 | 동결된 비민감 조건 |
| careStartAt, careEndAt, multiChildCare, cctvPresent | 포함 | 포함 | UTC epoch millisecond 일정·조건 |
| childCount | 포함 | 포함 | 사본에 보존된 자녀 수 |
| children | 제외 | 포함 | childId 순서의 일반 필드 배열 |
| children[].childId, gender, relation, birthYearMonth | 제외 | 포함 | 원천의 현재 값 대신 동결된 일반 정보 |

주소는 마스킹 없이 완전히 제외한다. 민감정보 평문/암호문, memberId, 원본 conditionPayload/childPayload는 반환하지 않는다. JPA 엔티티를 그대로 직렬화하지 않고 명시한 필드만 응답한다. 자녀 payload의 알 수 없는 필드도 응답하지 않는다. 주소 암호문 조회·복호화는 수행하지 않으며 최신 필수 동의는 기존 서비스 경계대로 검사한다.

보관 수요도 본인 USER에게 조회를 허용한다. 미인증은 401, USER 권한 부재는 403, 타인/없는 수요 또는 해당 수요에 속하지 않는 snapshot은 404다. 필수 동의 철회는 403이다. 주소 동의/암호화 키가 미설정이어도 비민감 사본 조회만은 가능하다. 모든 응답은 Cache-Control: no-store이며 새 쓰기·공개 프로필·매칭·알림 기능은 추가하지 않는다.

브라우저 화면·검색/필터/사용자 선택 정렬은 이번 REST 슬라이스에 포함하지 않는다. 기본 사본 번호 정렬만 제공한다. 운영 DB/동시 조회·스키마 적용·브라우저 검수는 별도로 필요하며 이 체크포인트만으로 ICARE-17을 Done으로 처리하지 않는다.

경계 보강: `WebBoundaryTest`·`RoleBoundaryTest`에 snapshots 목록/상세 GET의 익명 401(`AUTHENTICATION_REQUIRED`)·위조 역할 403(`ACCESS_DENIED`)·typed USER persistence 없이 404를 추가했다. `/user/.../snapshots`는 CAREGIVER 403(URL ACL). `SecurityConfig`는 `/api/care-demands/**`에 USER ACL을 두어 persistence 없이도 CAREGIVER/ADMIN API가 `403 ACCESS_DENIED`다. ACL RED `/tmp/gcare-jpa/care-demand-acl-red.log`(30건·Failures 2), GREEN `/tmp/gcare-jpa/care-demand-acl-green.log`(46건·0, CareDemandApiTest 회귀 포함).

## 본인 사본 이력 화면 계약 — ICARE-17

본인 돌봄 수요의 작성완료(COMPLETE) 시점에 생성된 불변 사본 목록 및 상세 정보를 확인하는 KRDS 화면 계약이다.

| 화면 경로 | 호출 API | 렌더링/인터랙션 | 설명 |
| --- | --- | --- | --- |
| `/user/care-demands/{demandId}/snapshots` | `GET /api/care-demands/{demandId}/snapshots?q&capturedFrom&capturedTo&sort&page&size`<br>`GET /api/care-demands/{demandId}/snapshots/{snapshotId}` | Thymeleaf SSR(비JS 최근 목록) + ES module `care-demand-snapshots.js`(TanStack Table core) | 수요 기본 요약, 사본 목록 서버 검색·기간 필터·정렬·페이지, 사본 상세 및 자녀 비민감 정보 조회 |
| `/user/care-demands` | `GET /api/care-demands` | Thymeleaf SSR | 등록된 각 돌봄 수요 항목에 `사본 이력`(`/user/care-demands/{demandId}/snapshots`) 링크 제공 |

### 비민감 원칙 및 화면 표시 제약
* **민감정보 배제**: 상세주소, 주소 암호문, 아이 상세 민감정보는 화면 어디에도 전달하거나 표시하지 않는다.
* **자녀 정보 범위**: 사본 상세 조회 시 포함되는 대상 자녀 정보는 동결된 비민감 기본 필드인 `성별(gender)`, `관계(relation)`, `생년월(birthYearMonth)` 3종으로 한정한다.
* **소유권 및 역할 경계**: `USER` 권한이 없으면 403, 타인 수요 또는 없는 수요의 사본 화면 접근은 404를 반환한다. 화면 URL ACL 및 서비스 계층 소유권 인가 경계는 [권한 계약](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17)을 따른다.

### 프런트엔드 스택 — ICARE-51 개정

이전 구현(인라인 `<script>`·Alpine 수작업 표·`alert()` 대체·컨텍스트 경로 누락 `fetch('/api/...')`)을 다음과 같이 교체했다.

* **모듈**: `src/main/frontend/care-demand-snapshots.js`를 `app.js`의 `registerPageModules`에 `[data-demand-snapshots]`로 등록한다. htmx 교체·pagehide 정리는 page-modules가 호출하는 cleanup이 진행 요청 abort·이벤트 해제·자녀 표 비우기를 수행한다. 인라인 스크립트와 Alpine `x-data`는 제거하여 같은 DOM을 이중 제어하지 않는다.
* **URL**: 목록·상세 URL은 Thymeleaf `@{/api/care-demands/{id}/snapshots}`가 만든 `data-api-url`에서 파생하므로 `/gcare` 같은 서블릿 컨텍스트 경로를 유지한다.
* **표**: TanStack Table core 8.21.3(고정 CDN)의 manual sorting/pagination. 사본 번호 검색은 300ms debounce, 기간·페이지 크기·정렬 변경은 즉시 재조회한다. AbortController와 요청 순번으로 오래된 응답을 버린다. 로딩·빈 결과·오류·다시 조회 상태, `aria-sort`, 정렬 버튼, KRDS striped/hover 행(`data-table`), 가로 스크롤 영역을 제공한다.
* **기간**: date 입력은 브라우저 로컬 날짜 기준으로 [시작일 00:00, 종료일+1일 00:00) epoch millisecond로 변환해 전달한다. 서버 시간대 정책을 새로 정하지 않는다.
* **상세**: 버튼 처리 중 비활성화로 중복 요청을 막고, 성공 시 상세 제목으로 초점을 옮기며 닫으면 원래 버튼으로 초점을 돌린다. 실패는 상태 영역 문구와 SweetAlert2 `Swal.fire`(icon error) 후 버튼으로 초점 복귀한다. 값은 모두 `textContent`로 표시한다. 401은 로그인 화면으로 이동한다.
* **SSR 결함 수정**: 기존 템플릿의 `new java.util.Date(item.capturedAt)`는 JPA가 반환하는 `java.sql.Timestamp`에서 SpEL 생성자 오류를 일으켜 사본이 1건 이상인 실제 화면이 500이었다. `#dates.format(item.capturedAt, ...)`로 수정했다.

TDD: RED — `CareDemandApiTest.snapshotListSearchesFiltersAndSortsOnServerWithoutChangingSnapshots`가 정렬 파라미터 무시로 실패(`expected:<1> but was:<2>`), `tools/care-demand-snapshots.test.mjs` 5건이 인라인 스크립트·모듈 부재로 실패. 신규 `snapshotPageRendersPersistedRowsAndContextPathModuleRoot`는 기존 템플릿 줄로 되돌린 상태에서 `SpelEvaluationException EL1003E`(Timestamp→Date 생성자) 오류를 재현했다. GREEN — `./mvnw -B -Dtest='CareDemand*Test' test` 22건 실패0, `npm run -s test:ui` 107건 실패0.

HTTP 확인(BrowserFixtureServer, 합성 H2·회원, `/gcare` 컨텍스트): 합성 수요 사본 25건 생성 후 화면 200·`data-api-url="/gcare/api/care-demands/{id}/snapshots"`·SSR 20행, 모듈 `application/javascript` 200 조건(`q`·`sort=capturedAt,asc`) 포함 목록 API 200. **실제 브라우저 조작(정렬 클릭·debounce·오류 Swal·초점·모바일 넘침)은 이 세션에서 브라우저 도구를 사용할 수 없어 미검증이다.**

### 미구현 사항
* **조건 값 검색**: 돌봄 유형·지역 등 conditionPayload 내부 값 검색/정렬은 제공하지 않는다(JSON LOB, DB 독립성).
* **매칭/알림 연계**: 과거 사본 기준의 매칭 재신청 또는 돌보미 공유 기능은 포함하지 않는다.

페이지 경계: 사본 화면 CAREGIVER 403은 기존 `CareDemandPageTest.snapshotsPageRequiresUserRole`에서 검사하며, 일반 `/user/care-demands` 목록은 신규 `RoleBoundaryTest.careDemandListPageRejectsCaregiverAndAdmin`으로 CAREGIVER/ADMIN 403·redirect 없음·작동 폼 미노출을 직접 확인했다. 기존 ACL 동작이 정상이라 추가 검사 첫 실행부터 GREEN(RED 실패 미재현)이었으며 JDK 8 `./mvnw -B -Dtest=RoleBoundaryTest,WebBoundaryTest,CareDemandApiTest,CareDemandPageTest test` 54건/실패0/오류0/skip0, `/tmp/gcare-care-demand-page-acl-green.log`(2026-10-14 14:35:42 KST). 운영 SSO/DB·브라우저 검수는 별도다. [메뉴](browser-verification.md#역할별-사이트맵-체크포인트--icare-5)
