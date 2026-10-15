# 매칭 요청 REST — ICARE-21 슬라이스 A

[구현 가정 v0](matching-policy-draft.md#구현-가정-v0--최대-3명-요청-icare-21-2026-10-14) 및 [매칭 상태 전이 정책 현황](matching-policy-draft.md#매칭-상태-전이-현황--icare-22-상태-정책-정리)을 적용한 개발 체크포인트다. 공단 최종 합의나 운영 검수 완료를 의미하지 않는다.

## 접근·입력·응답

- persistence 프로필의 `POST /api/match-requests`: JSON `{ "demandSnapshotId": "UUID", "caregiverId": "memberId" }`. 본인 USER 및 필수 동의를 검사하고 CSRF를 적용한다. 사본 ID는 소문자 UUID, 돌보미 ID는 1~255자의 `[A-Za-z0-9][A-Za-z0-9._@:-]*`이며 본인 ID는 거부한다. 대상 돌보미는 심사 승인 기준(아래 ICARE-49)을 충족해야 하며, 미충족·미존재는 구분 없이 409 `MATCH_CAREGIVER_NOT_ELIGIBLE`이다. 활동 가능 여부·공개 프로필 조건은 원천이 없어 아직 검사하지 않는다.
- 성공은 201. `matchRequestId`, `demandId`, `demandSnapshotId`, `caregiverId`, `status=REQUESTED`, `careStartAt`, `careEndAt`(epoch ms), `createdAt`, `updatedAt`, `cancelCause`(기본 null), `max=3`, `activeCount`, `remainingSlots`를 반환한다. `activeCount`는 요청 자녀들 중 가장 큰 활성 대상 돌보미 수이며, `remainingSlots=3-activeCount`는 모든 자녀에 함께 요청할 수 있는 최소 잔여 슬롯이다. 응답 시점 이후 다른 요청으로 달라질 수 있다.
- `GET /api/match-requests?page=0&size=20`: 본인 USER·필수 동의, 본인 요청만 조회. `items`, `total`, `page`, `size`를 반환한다. 각 항목은 POST와 같은 필드에 해당 요청의 불변 자녀·일정 기준 현재 `activeCount`·`remainingSlots`·`max=3`를 포함한다(페이지 밖 요청도 집계하며 CONFIRMED가 있으면 remainingSlots=0). 생성 시각 내림차순, 동률은 요청 ID 내림차순이다. page 0~1,000,000, size 1~100. 검색·선택 정렬은 이번 슬라이스에 없다.
- 응답은 `Cache-Control: no-store`. 주소·자녀 민감정보·암호화 envelope·사본 원문·소유자 memberId·연락처는 반환하지 않는다. 익명 401, 비USER 403 `ACCESS_DENIED`, 필수 동의 미충족 403, 타인/없는 사본 404 `DEMAND_SNAPSHOT_NOT_FOUND`, 잘못된 입력 400이다.
- 본인 신청 내역 화면: 이용자 메뉴의 신청 내역 링크를 통해 `/user/match-requests` HTML 화면에서 목록 조회 및 취소 폼이 연결된다([화면 검증](browser-verification.md#역할별-사이트맵-체크포인트--icare-5)).

## 제한·저장 계약

- 조건과 자녀 집합은 저장된 `CareDemandSnapshot`·`DemandChildSnapshot`만 사용한다. 현재 수요의 조건/자녀 연결 변경은 기존 요청의 제한 단위를 바꾸지 않는다. `demandId`는 사본의 원천 수요 FK이며 조건 비교에 사용하지 않는다.
- 원천 자녀 행을 childId 순서로 `PESSIMISTIC_WRITE` 잠근 뒤 **각 childId × 사본 시작/종료 시각 정확 동등**을 검사한다. 자녀 집합이 일부만 겹쳐도 제한을 공유한다. 구간 겹침은 v0에서 판정하지 않는다.
- `REQUESTED`·`APPROVED`의 서로 다른 caregiverId를 집계한다. 같은 돌보미 활성 요청은 409 `DUPLICATE_MATCH_REQUEST`, 3명 초과는 409 `MATCH_LIMIT_REACHED`, 같은 자녀·일정의 `CONFIRMED` 존재는 409 `MATCH_ALREADY_CONFIRMED`다. 모든 자녀 검사 후 요청·자녀 사본 연결·append-only 생성 MatchEvent를 한 트랜잭션에 저장한다. 초기 이벤트의 fromStatus는 null, toStatus는 REQUESTED다. 실패 시 전부 롤백된다.
- 반복 POST는 활성 중복 거절로 추가 행을 만들지 않는다. 별도 Idempotency-Key 계약은 없다. `CANCELLED`는 집계에서 제외되어 재요청할 수 있다. 슬라이스 B의 `POST /api/match-requests/{matchRequestId}/cancel`(본문 없음)은 본인 USER·필수 동의·CSRF를 검사하고 자녀 정렬 잠금 후 요청 행을 잠가 REQUESTED만 CANCELLED로 변경하며 USER MatchEvent를 원자적으로 추가한다(성공 200·기존 view와 현재 슬롯 재계산, 타인/없음 404 MATCH_REQUEST_NOT_FOUND, 그 외 상태 409 MATCH_NOT_CANCELLABLE). 돌보미 승인·거절은 아래 ICARE-23 A 계약, 양측 확정은 아래 ICARE-24 A 계약을 따른다.
- v0는 본인 보관 수요/아이의 사본도 사용하며, 잠금 원천 행은 보관 행을 포함한다. 원천 행이 물리 삭제되거나 사본 조건/자녀 참조가 잘못되면 503으로 실패한다. 사본·요청·이벤트에 삭제 cascade를 두지 않는다. 후속 상태 전이도 동일 자녀 잠금 규약을 지켜야 한다.

## 대상 돌보미 승인 검증 — ICARE-49

[개발 가정 v0](matching-policy-draft.md#icare-49-매칭-요청-대상-돌보미-승인-검증-2026-10-15)를 적용한다. 요청 생성 시 사본 소유 확인(404) 다음, 자녀 잠금 전에 검사한다.

- 기준: 돌보미의 심사 결정이 있는 가장 최근 프로필 제출본(submissionNo 최대)을 본다. 그 제출본의 항목별 최신 `ReviewDecision`이 1건 이상이고, 모두 `APPROVE`이며, 서버 날짜가 `validFrom`~`validTo`(양끝 포함, 값이 없으면 제한 없음) 안이어야 한다.
- 심사 대기 중인 새 제출본은 이전에 심사된 제출본의 승인을 바꾸지 않는다. 새 제출본에 결정이 기록되면 그 제출본이 기준이 된다.
- 프로필 없음·결정 없음·`SUPPLEMENT`/`REJECT` 항목 존재·만료·시작 전은 모두 409 `MATCH_CAREGIVER_NOT_ELIGIBLE`이며 요청·이벤트를 저장하지 않는다. 존재 여부를 노출하지 않기 위해 같은 코드를 쓴다.
- 미구현/정책대기: 필수 심사 항목 집합(어떤 카테고리를 모두 승인받아야 하는지), 활동 가능·정지 플래그, 승인 공개 프로필(ICARE-14), CalendarSlot 가용성(ICARE-29), 돌보미 동의 상태, 날짜 기준 시간대(현재 서버 기본 시간대, `ReviewExpiryService`와 동일), 승인·확정 단계 재검사는 원천 또는 합의가 없어 적용하지 않았다.

## 돌보미 승인·거절 — ICARE-23 A

[개발 가정 v0](matching-policy-draft.md#구현-가정-v0--돌보미-승인거절-icare-23-a-2026-10-14)를 적용한다. `POST /api/caregiver/match-requests/{id}/approve`와 `/decline`(본문 없음)은 기존 `/api/caregiver/**` CAREGIVER URL ACL을 재사용한다. 본인 caregiverId·필수 동의·CSRF를 검사한다. USER용 `/api/match-requests/**` ACL은 유지된다.

- REQUESTED만 처리한다. approve는 APPROVED, decline은 CANCELLED 및 `cancelCause=CAREGIVER_DECLINED`. 상태·시각과 `REQUESTED`에서의 CAREGIVER MatchEvent를 같은 트랜잭션으로 저장한다. 실패 시 원자적으로 롤백한다. 승인·거절 동시 호출은 한 전이만 성공한다.
- 타인/없는 요청은 404 `MATCH_REQUEST_NOT_FOUND`, 비CAREGIVER 403 `ACCESS_DENIED`, 필수 동의 미충족 403, 잘못된 UUID 400. 이미 처리된 상태는 409 `MATCH_NOT_APPROVABLE` 또는 `MATCH_NOT_DECLINABLE`이다.
- 요청 생성과 승인 시 같은 caregiverId의 CONFIRMED와 구간이 겹치면 409 `MATCH_SCHEDULE_CONFLICT`(ICARE-47). 겹침은 반열린 구간 `[start,end)` 기준이며 끝과 시작이 맞닿은 일정은 허용한다(경계 판정은 합의 전 개발 가정). APPROVED끼리의 겹침은 차단하지 않으며 최종 보장은 양측 확정 단계에서 한다.
- 성공 200은 기존 비민감 view 필드와 `cancelCause`, 현재 `activeCount`·`remainingSlots`·`max=3`를 반환하며 no-store다. 거절 후 동일 돌보미 재요청을 허용한다. 사용자 소유자 ID·연락처·주소·자녀 사본 원문·민감정보는 반환하지 않는다. 연락처 원천이 없어 공개 필드를 생략하며 발송 이벤트/SMS/실발송은 추가하지 않는다.
- 돌보미 수신함 화면: 돌보미 메뉴의 받은 신청 링크를 통해 `/caregiver/match-requests` HTML 화면에서 접수 목록 열람과 승인/거절 처리가 연결된다([REST](rest-api.md#돌보미-받은-신청-수신함--icare-25-구현됨)·[화면 검증](browser-verification.md#역할별-사이트맵-체크포인트--icare-5)).

## 양측 확정 — ICARE-24 A

[양측 확정 개발 가정 v0](matching-policy-draft.md#구현-가정-v0--양측-확정-icare-24-a-2026-10-14)를 적용한다. `POST /api/match-requests/{id}/confirm`(이용자) 및 `POST /api/caregiver/match-requests/{id}/confirm`(돌보미)은 양측 확정 증거(`userConfirmed`, `caregiverConfirmed`)를 수집하고, 양측 증거가 모두 모이면 `CONFIRMED` 전이와 함께 돌보미 일정 슬롯을 원자적으로 점유한다(동일 돌보미·일정 중복 확정 시 409 `MATCH_SCHEDULE_CONFLICT`, 같은 자녀·같은 일정에 이미 CONFIRMED 요청이 있으면 다른 돌보미라도 409 `MATCH_ALREADY_CONFIRMED`로 차단(ICARE-48, 자녀 잠금으로 직렬화, 다른 대기 요청은 자동 취소하지 않음), 상세 API 계약은 [REST 명세](rest-api.md#매칭-양측-확정--icare-24-구현됨)를 본다).
- 민감정보 접근 게이트: 확정 매칭에 대해 `POST /api/caregiver/match-requests/{id}/sensitive-access`를 제공하며 확정 돌보미 본인에게만 true를 반환한다([ICARE-10 게이트 계약](rest-api.md#매칭-민감정보-접근-게이트--icare-10-구현됨)). 게이트는 감사 이벤트를 쓰지 않는다.
- 민감정보 상세 조회(ICARE-52): `POST /api/caregiver/match-requests/{id}/sensitive-details/views`가 요청 사본의 상세주소·아이 민감정보를 확정 돌보미에게만 복호화해 반환하고 반환 시에만 열람 감사 이벤트를 남긴다([계약](rest-api.md#민감정보-상세-조회--icare-52-구현됨)). 돌보미 목록의 확정 행에는 "상세 정보 보기" 버튼이 있다. 동의 철회와 취소·완료 후 접근은 정책대기다.
- 자동취소 기한 쟁점: 미확정 요청의 익일 안내 및 3영업일 자동취소 정책 쟁점은 [ICARE-26 미합의 쟁점](matching-policy-draft.md#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전)을 따른다.

## 검증·잔여 범위

- JDK8 `./mvnw -B -Dtest=MatchRequestApiTest test`: RED 8건/실패 8건(API 미존재 404), `/tmp/gcare-match-request-red.log`. 초기 구현 실행은 8건/오류 1건(합성 TIMESTAMP SQL fixture), `/tmp/gcare-match-request-green.log`.
- JDK8 `./mvnw -B -Dtest=MatchRequestApiTest,CareDemandApiTest,ChildApiTest test`: GREEN 38건/실패 0/오류 0, `/tmp/gcare-match-request-green-final.log`. MatchRequest 11건에 부분 겹침·중복·취소 재사용·APPROVED/CONFIRMED·사본 불변 조건·동시 마지막 슬롯·권한/동의·감사 저장 롤백을 포함한다.
- H2 합성 검증이며 운영 DB의 격리 수준·잠금·동시성·스키마/인덱스는 미검증이다. 양측 확정 및 일정 점유는 개발 가정 v0로 구현되었으며, 승인 검색·관심 돌보미·상태머신·민감정보 공개·알림 실발송·화면 브라우저 검수·SSO·운영 배포는 후속 범위다.
- URL ACL: `SecurityConfig`는 `/api/match-requests/**`에 USER antMatchers를 적용한다. 미인증 401·비USER 403은 persistence 없이도 필터에서 거절하며, 서비스 계층 USER·동의 검사는 유지한다([권한 계약](access-control.md#매칭-요청-rest-url-acl--icare-21)). 경계 검증: `/tmp/gcare-match-acl-red.log`, `/tmp/gcare-match-acl-green.log`.

## 목록 필터·검색·정렬과 확정 버튼 — ICARE-56

이용자 목록 `GET /api/match-requests`와 돌보미 목록 `GET /api/caregiver/match-requests`(CSRF 헤더 필수 유지)에 조회 조건을 추가했다. 모든 값은 JPQL 파라미터로 바인딩하며 GET은 상태를 바꾸지 않고 소유권·역할·동의 검사는 그대로다.

| 파라미터 | 계약 |
| --- | --- |
| `status` | REQUESTED, APPROVED, CONFIRMED, CANCELLED 중 하나 이상. 반복(`status=A&status=B`)과 쉼표 구분(`status=A,B`)을 모두 허용한다. 빈 값·미지원 값은 400 |
| `from`, `to` | 돌봄 기간 epoch ms. 신청의 `[careStartAt, careEndAt)`이 `[from, to)`와 겹치면 포함한다(맞닿기만 하면 제외). 둘 다 0~253402300799999이고 둘이 함께 오면 `to > from`. 위반은 400 `INVALID_MATCH_FILTER`, 숫자가 아니면 400 `INVALID_MATCH_REQUEST` |
| `q` | 대소문자 무시 부분 일치. 이용자 목록은 돌보미 식별자 또는 신청 번호, 돌보미 목록은 신청 번호만 찾는다. 허용 문자 `[A-Za-z0-9._@:-]`, 1~100자이며 그 밖의 값은 400이라 LIKE 와일드카드가 들어가지 않는다 |
| `sort` | `createdAt` 또는 `careStartAt` + `,asc`/`,desc`. 기본 `createdAt,desc`. 같은 값은 `matchRequestId`를 같은 방향으로 정렬한다. 그 밖의 값은 400 |

`total`은 같은 조건으로 센다. 목록 항목에는 비민감 필드 `userConfirmed`, `caregiverConfirmed`(boolean)를 추가했다. 확정 시각·증거는 목록에 싣지 않는다.

화면 `/user/match-requests`, `/caregiver/match-requests`는 `match-requests.js` 모듈(`app.js` 등록)로 옮겼다. 검색은 300ms debounce 후, 상태·기간·페이지 크기·정렬 변경은 즉시 서버를 재조회하고 이전 요청은 취소한다. 화면은 상태를 단일 선택으로 제공하며 API의 다중 선택은 직접 호출용이다. 기간 입력은 로컬 날짜를 `[시작일 0시, 종료일 다음날 0시)`로 변환한다. 로딩·빈 결과·오류·다시 조회 상태와 `aria-sort`를 제공한다.

확정 버튼은 상태가 REQUESTED 또는 APPROVED이고 해당 측 확정 플래그가 false인 행에만 보인다(이용자 `POST /api/match-requests/{id}/confirm`, 돌보미 `POST /api/caregiver/match-requests/{id}/confirm`). SweetAlert2 확인 후에만 CSRF 헤더와 함께 POST하고 처리 중에는 다른 작업을 막으며 성공 시 표를 다시 조회한다. 409는 서버 코드(`MATCH_SCHEDULE_CONFLICT`, `MATCH_ALREADY_CONFIRMED`, `MATCH_NOT_CONFIRMABLE`)를 한국어 안내로 바꿔 표시한 뒤 목록을 갱신한다. 관리자 목록은 범위 밖이다.

### TDD 기록

- RED(서버): `./mvnw -B -q -Dtest=MatchRequestApiTest test` 46건 중 실패 3건(필터 미구현으로 이용자·돌보미 필터 테스트 2건, 응답 필드에 확정 플래그가 없는 기존 필드 집합 테스트 1건).
- GREEN(서버): 같은 명령 46건 실패 0.
- RED(화면): `match-requests.js` 부재로 `npm run test:ui`가 ERR_MODULE_NOT_FOUND로 실패했다.
- GREEN(화면): `npm run -s test:ui` 119건 실패 0(기준선 107건 + 신규 12건).
- 회귀: JDK8 `./mvnw -B verify` 373건 실패/오류/스킵 0(기준선 371건 + 신규 2건), BUILD SUCCESS. 첫 전체 실행 한 번은 다른 작업과 겹친 환경에서 테스트 JVM이 응답 없이 멈춰 중단했고, 같은 트리에서 재실행해 통과했다.
- 미검증: 실제 TanStack table-core 번들·실제 브라우저·htmx 교체에서의 동작, 운영 DB의 `lower(...) like` 인덱스·성능은 확인하지 않았다. 화면 테스트는 DOM과 table-core를 대역으로 사용한다.

## 업무 기록 메모와 데모 알림 — ICARE-58 체크포인트 2 · ICARE-42

- 신청(`POST /api/match-requests`)은 본문에 선택 `note`를 받고, `cancel`, `approve`, `decline`, `confirm`(이용자·돌보미)은 본문 없이 또는 `{ "note": {"body","visibility"} }`로 호출한다. 메모는 전이가 만든 MatchEvent에 연결되어 같은 트랜잭션에 저장된다. 상세와 단계 코드, 확정 재전송 규칙은 [업무 기록](work-notes.md#체크포인트-2--매칭-단계-연결-icare-58)을 따른다.
- 오류: 400 `INVALID_MATCH_NOTE`(메모 본문·공개 범위 오류), 409 `MATCH_NOTE_CONFLICT`(확정 재전송 메모가 원 메모와 다름), 메모 저장 실패 시 전이 롤백 409 `MATCH_WRITE_CONFLICT`.
- 응답에 `notificationPreviews`가 추가된다(데모 발송기일 때 상대방용 미리보기, 아니면 빈 배열). 이벤트 종류·업무 키는 [알림 발송 경로 8절](notification-dispatch.md#8-데모-알림-표시와-매칭-이벤트-icare-42)을 따른다.
- 화면: 두 목록의 확인창에 선택 메모와 공개 범위, 행별 "업무 기록" 링크, 성공 뒤 데모 알림 대화상자.

## 확정 마감·자동 취소·확정 후 취소 — ICARE-26 · ICARE-27

개발 가정이며 공단 합의가 아니다([정책 협의 목록 §5·§6](policy-consultation.md), [정책 초안](matching-policy-draft.md#확정-마감자동-취소-v0--icare-26-2026-10-15)). API 계약은 [REST API](rest-api.md#확정-마감확정-후-취소--icare-26--icare-27-구현-v0)에 있다.

- **저장**: `gcare_match_request.confirm_deadline_at`(승인 시 `ConfirmationDeadlinePolicy`로 계산, nullable)과 `cancel_reason_enc`(확정 후 취소 사유, `SensitiveFieldCipher`, nullable)를 추가했다(마이그레이션 V3). 취소 원인 코드 `AUTO_CANCEL`, `USER_CONFIRMED_CANCEL`, `CAREGIVER_CONFIRMED_CANCEL`이 추가되어 기존 `ADMIN_CORRECTION`, `CAREGIVER_DECLINED`, null(이용자 요청 취소)과 함께 쓰인다.
- **목록**: 두 목록에 "확정 마감" 열(APPROVED 행에만 마감 일시, 그 외 `-`)과 CONFIRMED이며 돌봄 시작 전인 행의 "확정 취소" 버튼이 있다. 버튼은 SweetAlert2 확인창에서 필수 사유(500자 이하)와 선택 메모를 받고, 확인 뒤에만 CSRF 헤더와 JSON 본문으로 요청한다. 서버가 시작 시각·바우처 청구를 다시 검사한다.
- **관리자 화면**: 상세에 확정 마감과 당사자 취소 사유를 보여 주고, CONFIRMED 신청도 사유를 입력해 취소할 수 있다.
- **일정 해제**: 확정 후 취소는 `gcare_match_confirmed_schedule` 행을 삭제하고 겹침 판정(CONFIRMED 상태 기준)에서도 빠진다. 취소된 시간에 같은 돌보미의 새 요청·승인·확정이 가능하다.
- **TDD 기록**: RED 새 테스트가 컴파일 단계에서 실패(클래스·필드 없음) 후 구현해 GREEN, 전체 `./mvnw -B verify` 624건, `node --test tools/*.test.mjs` 247건 통과. 실제 브라우저·PostgreSQL 동시성 검증은 미수행이다.
