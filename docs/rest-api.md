# REST API 구현 계약

사용자 지시: 가능한 경우 동작 파라미터 방식 대신 REST 리소스 경로와 HTTP 메서드를 사용한다. 아래 업무 API는 설계 후보이며 구현된 endpoint 목록을 의미하지 않는다.

## 경로·메서드

| 기능 | 리소스 경로 예시 | 메서드 |
| --- | --- | --- |
| 본인 아이 목록·등록 | `/api/children` | GET / POST |
| 아이 상세·수정·삭제 | `/api/children/{childId}` | GET / PATCH / DELETE |
| 수요 목록·등록 | `/api/care-demands` | GET / POST |
| 수요 상세·수정·삭제 | `/api/care-demands/{demandId}` | GET / PATCH / DELETE |
| 돌보미 검색·상세 | `/api/caregivers`, `/api/caregivers/{caregiverId}` | GET |
| 관심 돌보미 등록·해제·목록(구현 v0) | `/api/user/favorite-caregivers`, `/api/user/favorite-caregivers/{caregiverId}` | GET / PUT / DELETE |
| 돌보미별 매칭 요청 | `/api/match-requests` | POST |
| 매칭 조회·허용된 상태 전이 | `/api/match-requests/{matchRequestId}` | GET / PATCH |
| 심사 결정 등록·조회 | `/api/caregivers/{caregiverId}/review-decisions` | POST / GET |
| 동의 상태 조회·갱신 | `/api/me/consents/{itemCode}` | GET / PUT |
| 활동 실적·만족도/후기(구현 v0) | `/api/caregiver/match-requests/{matchRequestId}/activity-report`(돌보미 POST/GET), `/api/user/match-requests/{matchRequestId}/satisfaction-review`(이용자 POST/GET) | POST / GET |
| 바우처 다건 청구(구현 v0) | `/api/user/voucher-claims` | GET / POST (`/{claimId}/cancel` POST) |
| 권한 있는 증빙 파일 조회(구현됨) | `/api/caregiver/credentials/versions/{credentialId}/content`(본인), `/api/admin/profile-submissions/{submissionId}/credentials/{credentialId}/content`(관리자). 선택 조회 조건 `?variant=thumbnail\|display`로 CLEAN 이미지의 섬네일·표시용 복사본을 받는다(생략 시 원본, PDF는 404 `CREDENTIAL_DERIVATIVE_NOT_APPLICABLE`) | GET |
| 현재 세션 종료(구현됨) | `/api/session` | DELETE |

리소스 ID는 경로에, 등록/수정 값은 JSON 본문에 전달한다. 매칭 상태를 PATCH한다고 임의 상태 변경을 허용하지 않는다. 서버의 역할·소유권·허용 전이·동의·일정/금액 제약을 통과해야 한다. URI에 행동 선택 파라미터를 붙인 GET으로 등록/취소/삭제하지 않는다.

검색·필터·정렬·페이지 조건은 조회 query parameter로 유지한다. 예: `GET /api/caregivers?region=...&careType=...&sort=satisfaction,desc&page=0&size=20`. 허용 검색 필드·정렬 키·크기를 검증하며 값으로 SQL/컬럼명을 직접 조립하지 않는다. 민감정보·계좌·증빙 내용은 URL에 넣지 않는다.

## 응답·보호

조회는 200, 생성은 201과 Location, 내용 없는 성공 삭제는 204를 기준으로 한다. 검증 오류는 400, 미인증 401, 권한 부족 403, 없는 리소스 404, 중복/상태/일정 충돌 409를 사용한다. 외부에 존재 여부를 숨겨야 하는 리소스의 403/404 정책은 공단과 합의한다. 오류 본문에는 안전한 코드·입력 오류를 사용하고 내부 예외·민감정보를 넣지 않는다.

세션 인증 API도 CSRF를 적용한다. 클라이언트가 보낸 memberId·role·ownerId는 소유권 증거가 아니다. GET/HEAD는 상태를 변경하지 않는다. POST 재시도·PUT/DELETE 반복·상태 전이는 해당 업무의 중복 및 감사 정책을 구현한다.

현재 JSON REST 컨트롤러는 `produces=application/json`을 명시한다. 지원하지 않는 Accept 응답 형식은 메서드 실행 전에 406으로 거절하여 저장 후 응답 변환 실패로 변경만 남는 것을 방지한다. 동의 철회/이력·아이·수요·돌보미 작성본·증빙 업로드·심사 초안에서 저장/변경 0건을 검증했다. 각 JSON 쓰기의 Content-Type/consumes 계약과 multipart 파일 요청은 별도로 유지한다. 실제 파일 다운로드를 추가할 때는 해당 메서드에 파일 응답 형식을 명시해야 한다.

Spring 4의 기본 suffix pattern과 path-extension content negotiation을 비활성화했다. 식별자 끝의 점/문자열을 잘라 다른 리소스로 처리하지 않고 전체 경로 값을 검증한다. `.json/.xml`은 자동 경로/응답 표현 별칭이 아니며 응답 형식은 Accept로 요청한다. 기존 아이·수요·프로필·첨부와 정적 JS/CSS 전송 테스트를 포함한 전체 회귀를 확인했다. 상세 RED/GREEN 증거는 [심사 초안 체크포인트](review-categories.md#rest-경로-suffix-오류-수정)에 기록한다.

## 화면과 전송 경계

동의 API의 구현 경로·본문·revision·이력·권한·잔여 범위는 [동의 API 계약](consent.md)에 별도로 기록했다. `persistence` profile에서 활성화하며 실제 DB 동작은 아직 미검증이다. 본인 이력(`GET /api/me/consents/{itemCode}/history?page=&size=`)은 `/account/consents`의 이력 보기에서 사용한다.

아이 API의 실제 등록 요청 키·revision·If-Match와 동의/암호화·정책 경계는 [아이 API 계약](children.md)에 기록했다. `/api/children/**`의 USER URL ACL 및 인가 경계는 [아이정보 접근 경계](access-control.md#아이정보-rest-접근-경계--icare-18)를 따른다. H2 합성 데이터 검증과 운영 DB 검수를 구분한다.

TanStack Table은 JSON fetch로 조회하고 현재 필터·검색·정렬·페이지 조건과 서버 결과를 동기화한다. htmx는 HTML 상세/폼 등 테이블 외 영역을 갱신한다. HTML fragment 경로와 JSON API를 구분하고 같은 테이블 DOM을 동시에 제어하지 않는다.

프런트엔드는 빌드 없이 고정 버전 CDN과 native ES module로 동작한다. 알림·확인은 SweetAlert2, 디자인은 KRDS다. `/api/session`의 htmx DELETE 성공은 204 + HX-Redirect로 홈으로 이동한다. JavaScript 장애 시 POST `/logout` 폼을 유지한다.

돌봄 수요의 구현 경로·일정·주소 동의·복수 아이 연결과 잔여 매칭 정책은 [수요 API 계약](care-demands.md)에 기록한다. `/api/care-demands/**`의 USER URL ACL 및 서비스 인가 경계는 [수요·사본 접근 경계](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17)를 따른다.


관리자 심사 카테고리 초안의 PUT/DELETE·revision·변경 이력·보관·관리자 화면과 기준 적용 PUT/버튼/불변 사본 조회 계약은 [카테고리 API](review-categories.md)에 기록한다. 공개 범위는 아직 연결하지 않았다.

제출별 항목 심사는 `/api/admin/profile-submissions/{submissionId}/decisions/{decisionId}` PUT/GET과 결정 목록/정책 GET을 구현했다. 불변 기준/제출/증빙 FK·암호화 사유·직전 결정/재전송·명시적 정책·권한·유효기간과 남은 결과 집계/공개/발송은 [관리자 심사 계약](admin-review.md#항목별-결정불변-이력-api-체크포인트)을 따른다. 위 표의 돌보미별 POST 경로는 설계 후보이며 구현 경로와 구분한다.

## 승인 만료자 조회 — ICARE-15 (조회 v0)

관리자 승인 만료 조회 `GET /api/admin/review-expiries`가 `persistence` 프로필에 구현되었다.
- **접근**: `/api/admin/**` ADMIN URL ACL. 미인증 401, 비ADMIN 403.
- **필수 필터**: `validToFrom`, `validToTo`(YYYY-MM-DD, from≤to). 없으면 400 `INVALID_REVIEW_EXPIRY_FILTER`.
- **선택**: `q`(memberId LIKE, escape), `page`/`size`(1~100), `sort`=`validTo|daysUntilExpiry|decidedAt|memberId`,`asc|desc`(기본 `validTo,asc`), `noticeStatus`=`NONE|PENDING|NOTIFIED|FAILED`(잘못된 값 400).
- **대상**: 현재(최신 decision_no) `APPROVE`이면서 `validTo`가 있는 항목만. 이후 REJECT/SUPPLEMENT로 덮인 과거 승인은 제외.
- **응답**: `items`/`total`/`page`/`size`, no-store. 항목은 decisionId·submissionId·memberId·category·validFrom/validTo·decidedAt·`expiryStatus`(EXPIRED|EXPIRING)·`daysUntilExpiry`(Asia/Seoul)·`noticeStatus`(이벤트·dispatch 계산). reason·심사자·암호문 미반환.
- **안내 기록**: `POST /api/admin/review-expiries/notices` 본문 `{"targets":[{"memberId","validTo"}]}`(1~100건, ADMIN+CSRF). 응답 `{results:[{memberId,validTo,outcome}],created,skipped,notificationPreviews}`, `outcome`은 `CREATED|ALREADY_NOTIFIED|NOT_CURRENT`. 업무 키 `REVIEW_EXPIRY_NOTICE:{memberId}:{validTo}` 유니크로 중복 차단, 형식 오류 400 `INVALID_REVIEW_EXPIRY_NOTICE`, 동시 중복 409 `REVIEW_EXPIRY_NOTICE_CONFLICT`.
- **잔여**: 이름/생년월 디렉터리 검색, 자동(예약) 만료 안내는 후속. 상세는 [관리자 심사 — 만료 조회](admin-review.md#승인-만료자-조회-icare-15-a)를 본다.

## 익일 실적·후기 안내 — ICARE-33 (v0, 개발 가정)

`persistence` 프로필, ADMIN+CSRF(미인증 401, 비ADMIN 403), 응답 `Cache-Control: no-store`.
- **익일 처리**: `POST /api/admin/next-day-notices/process?date=yyyy-MM-dd`(생략 시 오늘, Asia/Seoul. 미래 날짜·형식 오류는 400 `INVALID_NEXT_DAY_DATE`). `date` 전날 달력일에 `careEndAt`이 속하는 `CONFIRMED` 매칭마다 실적 기록이 없으면 `ACTIVITY_REPORT_REMINDER`(돌보미), 후기가 완료(`completed=true`)가 아니면 `SATISFACTION_REVIEW_REMINDER`(이용자)를 만든다. 복수일 돌봄은 `careEndAt` 날짜 기준(개발 가정).
- **수동 독려**: `POST /api/admin/next-day-notices/reminders` 본문 `{"matchRequestIds":["..."]}`(1~100건, 형식 오류 400 `INVALID_NEXT_DAY_REMINDER`). `CONFIRMED`이고 돌봄 종료 시각이 지난 매칭에만 적용한다.
- **응답**: `{created, skipped, createdByKind, skippedByReason, notificationPreviews[, date]}`. `skippedByReason`은 `ALREADY_REGISTERED`, `ALREADY_NOTIFIED`, `NOT_CONFIRMED`(익일 처리 재검증), `NOT_FOUND_OR_NOT_CONFIRMED`·`NOT_ENDED`(수동). 미리보기는 만든 종류별 1건(데모 발송기일 때만).
- **업무 키**: `{종류}:{matchRequestId}:NEXT_DAY`, `{종류}:{matchRequestId}:MANUAL:{yyyyMMdd}`. 유니크로 중복을 막고 동시 중복은 409 `NEXT_DAY_NOTICE_CONFLICT`(다시 실행하면 `ALREADY_NOTIFIED`).
- **스케줄러 없음**: 하루 한 번 호출하는 운영 cron(또는 스케줄러)은 정책·운영 결정 사항이다. 상세는 [익일 안내](next-day-notices.md#5-구현-현황-icare-33-v0)를 본다.

본인 제출의 항목 결과는 `/api/caregiver/profile/submissions/{submissionId}/review-results` GET과 `/policy`, `/{decisionId}` GET을 제공한다. CURRENT/HISTORY·본인/동의·명시적 메타데이터 공개 정책·내부 사유/심사자 제외와 남은 사유 안내는 [본인 결과 계약](admin-review.md#돌보미-본인-항목-결과-조회)을 따른다. 결과 목록 조회는 회원 승인이나 공개 자격 변경을 수행하지 않는다.

업무 변경 이벤트는 `/api/admin/notification-events` GET/`/{eventId}` GET으로 관리자 메타데이터를 조회한다. 심사와 이벤트의 원자적 저장·중복/롤백·검색/정렬/페이지 및 미구현 Dispatch/Attempt/업체 발송 범위는 [발송 데이터 모델](data-model.md#notificationevent-구현된-업무-변경-이벤트)을 따른다. 이벤트 존재를 발송 성공으로 표현하지 않는다.

템플릿 작성본은 `/api/admin/notification-templates/{code}/versions/{version}` GET/PUT/DELETE와 목록/이력/사본 GET을 제공한다. 작성본/본문 암호화·revision·불변 변경 사본·조건부 보관·버전 재사용 금지·미구현 승인/발행/발송은 [템플릿 모델 계약](data-model.md#notificationtemplatedraft--notificationtemplatesnapshot-작성본-구현)을 따른다. 작성본 등록은 업체 승인이나 실제 발송 가능 판정이 아니다.

발송 작업자는 `POST /api/admin/notification-dispatches/process-due?limit=` (ADMIN, CSRF)로 기한이 된 Dispatch를 1회 처리하고 `claimed/sent/retrying/givenUp/notSent` 건수를 반환한다(오류: 403 `ACCESS_DENIED`, 400 `INVALID_PROCESS_LIMIT`, 503 저장소 오류). 업체가 설정되지 않으면 아무것도 보내지 않고 `NOT_SENT` 시도를 기록한다. 키 규약과 재시도·대체발송은 [발송 정책 초안 6절](notification-dispatch.md#6-구현-체크포인트-icare-42-dispatch-attempt-발송기)을 따른다.

발송 이력은 `GET /api/admin/notification-dispatches` (ADMIN, `Cache-Control: no-store`)로 조회한다. 조건은 `status`(PENDING/SENDING/SENT/FAILED/GIVEN_UP), `channel`(ALIMTALK/SMS), `eventKind`(정확 일치), `createdFrom`/`createdTo`(Dispatch 생성 시각 epoch ms, 시작 포함·끝 미포함), `recipientMemberId`(정확 일치), `q`(업무 발송 키 앞부분), `sort`(`createdAt|updatedAt|attemptCount|status|channel` + `,asc|desc`, 기본 `createdAt,desc`), `page`(0부터), `size`(1~100, 기본 20)이다. 응답은 `items`, `total`, `page`, `size`이며 `total`은 같은 조건의 전체 건수다. 항목은 `dispatchId, eventId, businessSendKey, eventKind, channel, recipientMemberId, status, attemptCount, nextAttemptAt, lastResultCode, lastResultMessage, createdAt, updatedAt, fallbackOfDispatchId`를 담는다. 연락처와 메시지 본문은 저장하지도 반환하지도 않는다. 업체 메시지는 저장 시와 응답 시 모두 긴 숫자열·이메일 형태를 `***`로 가린다.
`GET /api/admin/notification-dispatches/{id}`는 항목 필드에 시도 타임라인 `attempts`(`attemptId, attemptNo, parentAttemptId, result, resultCode, resultMessage, vendorRef, requestedAt, finishedAt`, 시도 번호 오름차순)와 이 Dispatch를 대체하는 SMS `fallbackDispatches`를 더해 반환한다. 없는 id는 404 `NOTIFICATION_DISPATCH_NOT_FOUND`다.
`GET /api/admin/notification-dispatches/stats`는 목록과 같은 조건(페이지·정렬 제외)을 받아 `total`, `byStatus`, `byChannel`, `byEventKind`, `byChannelStatus`(채널별 상태), `attemptsByResult`(SENT/FAILED/NOT_SENT)를 반환한다. 집계 기준은 [발송 이력 정책 5절](notification-history.md#5-구현-체크포인트-icare-43-조회통계)을 따른다. 오류: 403 `ACCESS_DENIED`, 400 `INVALID_NOTIFICATION_DISPATCH_REQUEST`, 503 `NOTIFICATION_DISPATCH_STORAGE_UNAVAILABLE`.

**데모 발송(운영 전 교체 필요)**: 발송기는 `NotificationSender` 인터페이스로 유지하고, 현재 빌드는 `DemoNotificationSender`가 기본이다(`gcare.notification.sender=demo`, 기본값). 데모는 아무것도 보내지 않고 연락처도 조회하지 않으며 시도를 결과 `DEMO`/코드 `DEMO`로, Dispatch를 상태 `DEMO_SENT`로 기록한다. `gcare.notification.sender=disabled`이면 이전처럼 `SENDER_DISABLED`로 미발송 기록만 남긴다. `process-due` 응답에는 `demo` 건수가 추가되고 통계의 `byStatus.SENT`/`attemptsByResult.SENT`는 실제 발송 성공만, `DEMO_SENT`/`DEMO`는 데모만 센다. 실제 발송 업체를 연동할 때는 `NotificationSender` 구현을 교체하고 데모 구현과 화면의 데모 표시를 제거한다.
`GET /api/admin/notification-dispatches/{id}/preview` (ADMIN, 읽기 전용, 저장하지 않음)는 Dispatch의 이벤트 종류·채널에 맞는 가장 최근 비보관 템플릿 작성본으로 표시용 문구를 그때 만들어 반환한다. 응답: `demo`(항상 true), `dispatchId`, `template`(`templateCode, templateVersion, name` 또는 없으면 null), `title`(`[데모] ...`), `body`(템플릿 본문을 그대로 사용. 변수 치환 문법이 아직 없다. 템플릿이 없으면 기본 안내문), `values`(안전한 업무 값만: `eventKind, channel, recipientRole, linkPath`), `message`(데모 안내문). 수신자 식별값·연락처·주소·아이 정보는 포함하지 않는다. 없는 id는 404 `NOTIFICATION_DISPATCH_NOT_FOUND`.
다른 업무 화면(심사 결정, 매칭 등)에서 행동 직후 같은 안내를 보이려면 `src/main/frontend/demo-notification.js`의 `showDemoNotification(preview, swal, doc)`를 사용한다. `fetchDemoPreview(baseUrl, dispatchId)`가 위 API를 호출하며, 대화상자 제목은 `DEMO_NOTICE`("데모 버전입니다 — 실제로 발송되지 않습니다")이고 내용은 텍스트 노드로만 만든다. 업무 화면이 Dispatch id를 얻는 방법(응답에 포함 등)은 해당 이슈에서 정한다.

관리자 작성 화면은 `/admin/notification-templates`, 버전별 변경 이력은 `/admin/notification-templates/{code}/versions/{version}/history`를 제공한다. 목록은 본문을 조회하지 않고 선택한 현재 작성본 또는 불변 변경 사본만 상세 GET한다. 보관 버전은 읽기 전용이며 저장 성공 후 현재 작성본 재조회 실패 시 성공 안내를 유지하고 폼을 잠근다. [화면 검증](data-model.md#템플릿-작성본-관리자-화면-체크포인트)에 경계를 기록한다.

공통 보안 필터는 공개/인증 화면·정적 자산·401/403/503/로그인 redirect를 포함한 응답에 `Referrer-Policy: no-referrer`를 추가한다. 기본 외부 요청의 URL 전달 차단과 검증 범위는 [접근 제어 문서](access-control.md#icare-3-referrer-정책-체크포인트)에 기록한다.

본인 일정 구간은 `/api/caregiver/calendar-slots/{slotId}` PUT/GET/DELETE와 목록/변경 사본 GET을 제공한다. 시간·역할/소유권·동의·암호화 사유·revision·원본/이력 롤백 계약은 [일정 API 문서](calendar-slots.md)를 따른다. 현재 저장 구간은 매칭 가능/확정 일정 판정과 연결하지 않았다.

본인 일정 화면 `/caregiver/calendar`는 현재 동의를 확인한 뒤 KRDS 월간 보기·TanStack 목록·편집과 Swal 변경 사본을 제공한다. 목록 q는 일정 UUID 앞부분이며 사유를 검색 URL에 넣지 않는다. 조회/저장 후 live fetch·보관 읽기 전용·권한/화면 이탈 정리는 [일정 화면 계약](calendar-slots.md#krds-본인-일정-화면-체크포인트)을 따른다.

관리자 일정 메타데이터는 `/api/admin/calendar-slots` 목록 GET과 `/{slotId}` 상세 GET을 제공한다. 정확한 회원 ID 필터/정렬과 소유권 경계를 유지하며 사유 LOB를 선택하지 않는 scalar 조회를 사용한다. 관리자 쓰기·확정 점유 연계는 남아 있으며 [관리자 일정 계약](calendar-slots.md#icare-30-관리자-일정-메타데이터-api)을 따른다.

관리자 `/admin/calendar`는 월간/회원 필터·TanStack 메타데이터 목록·Swal 읽기 전용 상세를 제공한다. 본인/관리자 화면의 조회 영역은 Thymeleaf fragment와 raw ES module로 공유하며 관리자 편집 동작은 제공하지 않는다. 권한 상실 시 검색 식별자까지 제거한다. [관리자 화면 검증](calendar-slots.md#icare-30-관리자-캘린더-화면)에 범위와 남은 검수를 기록한다.

일정 목록의 기간 조건은 본인/관리자 모두 [fromAt,toAt) 교차로 교정했다. fromAt에 종료하거나 toAt에 시작한 구간은 해당 조회에서 제외하고 내부 교차는 포함한다. 목록/total/달력 표시의 같은 시간 구간을 검증했으며 [월 경계 수정](calendar-slots.md#월간목록-경계-일치-수정)에 API 동작 변경과 데이터 보존 증거를 기록한다.

일정 `/counts` GET은2~32개의 boundaries로 기간별 유형/보관 건수와 전체 total을 조회한다. 목록과 같은 역할/소유권/동의·필터·반개구간 조건을 적용하고 집계에는 사유/개별 ID를 포함하지 않는다. 월간 전체 메타데이터 다운로드/5000건 생략을 제거하고 날짜 상세는20건 페이지를 사용한다. [대량 조회 계약](calendar-slots.md#대량-월간-조회와-기간별-건수-api)에 검증과 운영 성능 범위를 기록한다.

지원 분류 정의는 `/api/admin/voucher-categories/{code}` GET/PUT/조건부 DELETE와 목록/변경 이력 GET을 제공한다. 코드/이름·ADMIN·CSRF·revision·불변 처리자/당시 이름·원자적 롤백 계약은 [분류 정의 모델](data-model.md#voucher-category-분류-정의-api-체크포인트)을 따른다. 분류별 금액 규칙은 아래 amount-rules를 따른다. 승인·청구 적용은 별도다.

## 지원 대상자 등록·명단 업로드 — ICARE-36

`/api/admin/voucher-eligible-users`는 GET 목록(`status,validOn,q,categoryCode,sort,page,size`)·GET `/{memberId}`(ETag)·POST(JSON 1건)·PUT `/{memberId}`(`expectedRevision`, 낡으면 409)·DELETE `/{memberId}`(`If-Match`, 낡으면 412, 보관 방식)와 `/uploads` POST(multipart CSV)를 제공한다. typed ADMIN·CSRF·`Cache-Control: no-store`. 등록·수정 본문은 `categoryCode`와 선택 `validFrom`·`validTo`(포함 경계, 개발 가정)이며 응답은 `eligibilityStatus`(APPROVED|DELETED)·`approvedAt`·`revision` 등을 반환한다. 수정·삭제는 UPDATE/DELETE 이벤트에 변경 전후 값을 남긴다. 중복 memberId 409, 미보관 분류만 허용, CSV는 UTF-8 BOM·행별 오류·BoundedMultipart(262144)·POI 금지·단일 트랜잭션(DB 오류 시 전체 롤백)을 따른다. 서비스 `isEligible(memberId, at)`이 삭제·유효기간 게이트이며 아직 청구 API가 호출하지 않는다. 회원 디렉터리 존재 검사는 포함하지 않는다. 상세는 [지원 대상자 계약](voucher-eligible-users.md)을 본다.

## 바우처 금액 규칙 — ICARE-37

`/api/admin/voucher-categories/{code}/amount-rules`에 POST(append)·GET 목록·GET `/{amountRuleId}`·DELETE(보관)를 제공한다. typed ADMIN·CSRF·JSON·`Cache-Control: no-store`를 적용한다. POST 본문은 `{"amount":양수}`만 받으며 201과 `amountRuleId`·`amountVersion`(분류별 1부터)·`amount`·`status=STORED`·`effectiveForClaims=false`를 반환한다. 목록 기본 `status=STORED`·`amountVersion` 내림차순. DELETE는 행을 지우지 않고 `ARCHIVED`로 보관해 과거 `amount`를 유지한다. 0·음수 400, 없는 분류 404, 익명 401·USER/CSRF 403. 청구 명세 연결·유효기간·한도 산식·관리자 화면은 포함하지 않는다. 화면·검증·잔여는 [금액 규칙 API](voucher-categories.md#금액-규칙-api)를 본다.

위의 관리자 화면 미포함 설명은 초기 API 슬라이스의 범위이며, 후속 관리자 화면은 아래 경로에 구현했다.
관리자 화면 `/admin/voucher-categories/{code}/amount-rules`는 기존 금액규칙 API의 목록/상세 GET·POST·DELETE만 호출한다.
상태 필터·페이지·live fetch와 API의 고정 버전 내림차순을 제공하며 검색·사용자 선택 정렬은 지원하지 않는다.
화면 검증 및 통합 verify 증거는 [ICARE-37 브라우저 검증](browser-verification.md#icare-37-관리자-금액규칙-화면)을 참고한다.
진입 경로·화면 계약과 잔여 범위는 [관리자 금액규칙 화면](voucher-categories.md#관리자-금액규칙-화면--icare-37)을 따른다.

## 관리자 불가 구간 시간 정정 — ICARE-30

기존 `/api/admin/calendar-slots/{slotId}`에 PUT(JSON startAt/endAt/expectedRevision/changeReason)과 DELETE(If-Match+JSON changeReason)를 추가했다. 기존 미보관 BLOCKED만 변경하며 시간 정정·조건부 보관/원본 사유 보존/변경 주체와 불변 사본/AdminAuditLog를 같은 트랜잭션으로 처리한다. `/audit`은 관리자 전용 검색/종류/정렬/페이지 메타데이터, `/audit/{auditId}`은 슬롯에 바인딩된 정정 사유 상세다. 신규 등록·가능/확정 일정 변경·인력 검색 연계는 포함하지 않는다. [현재 계약과 검증](calendar-slots.md#관리자-불가-구간-시간-정정보관-api와-감사--icare-30)을 참고한다.


관리자 시간 정정/보관 폼과 `/admin/calendar/{slotId}/audit` 검색·필터·정렬·페이지/Swal 상세 화면을 연결했다. 신규 슬롯 등록·AVAILABLE/확정 변경은 해당 폼에 제공하지 않는다. [UI 검증과 남은 연계](calendar-slots.md#관리자-시간-정정보관감사-화면--icare-30)를 참고한다.

## 본인 돌봄 수요 불변 사본 조회 — ICARE-17 슬라이스 B (구현됨)

다음 GET은 구현된 read-only JSON REST API이며, 위 경로 예시 표의 설계 후보와 구분한다. `persistence` profile에서 활성화하며 현재 수요/자녀 대신 COMPLETE 저장 시 보존한 사본을 조회한다.

| 경로 | 응답 |
| --- | --- |
| `/api/care-demands/{demandId}/snapshots?q=&capturedFrom=&capturedTo=&sort=snapshotNo,desc&page=0&size=20` | `items` 배열과 `total`, `page`, `size` |
| `/api/care-demands/{demandId}/snapshots/{snapshotId}` | 해당 수요에 속한 사본의 비민감 조건과 `children` 배열 |

두 경로 모두 GET이며 성공은 200이다. 목록 기본 정렬은 snapshotNo 내림차순이다. page는 기본 0, 허용 0~1,000,000이며 size는 기본 20, 허용 1~100이다. 잘못된 정수/범위/UUID는 400이다. 마지막 페이지 이후는 빈 items와 전체 total을 반환하며 사본이 없는 본인 수요는 total=0이다. ICARE-51에서 목록 조회 조건을 추가했다. `q`는 사본 번호(숫자 1~18자리) 일치 검색, `capturedFrom`(포함)/`capturedTo`(제외)는 동결 시각 epoch millisecond 범위, `sort`는 `snapshotNo|capturedAt` + `asc|desc`다. 숫자가 아닌 q, 음수·비숫자 시각, from≥to, 허용 외 정렬은 400(`INVALID_DEMAND_SNAPSHOT_QUERY`/`INVALID_DEMAND_SNAPSHOT_SORT`)이다. total은 같은 조건의 전체 건수다. 조건값은 JPQL 파라미터로 바인딩하며 GET은 사본을 변경하지 않는다. 돌봄 유형·지역 등 conditionPayload(JSON LOB) 안의 값은 DB 독립 검색이 어려워 검색·정렬 대상에서 제외했다.

| 필드 | 목록 items 항목 | 상세 | 의미 |
| --- | --- | --- | --- |
| demandSnapshotId | 포함 | 포함 | 사본 UUID |
| snapshotNo | 포함 | 포함 | 수요별 증가 번호 |
| capturedAt | 포함 | 포함 | 동결 시각, epoch millisecond |
| regionCode, preferredPool, contactableTime, careType | 포함 | 포함 | 동결된 지역·희망인력풀·연락 가능 시간·돌봄 유형 |
| careStartAt, careEndAt | 포함 | 포함 | 동결된 일정, UTC epoch millisecond |
| multiChildCare, cctvPresent | 포함 | 포함 | 동시돌봄·CCTV 조건 |
| childCount | 포함 | 포함 | 해당 사본의 자녀 수 |
| children | 제외 | 포함 | childId 순서의 일반 정보 배열 |
| children[].childId, gender, relation, birthYearMonth | 제외 | 포함 | 당시 자녀 ID·성별·관계·생년월 |

본인 USER 역할과 최신 필수 동의를 검사하며 보관된 수요의 사본도 같은 소유자에게 허용한다. 미인증은 401, USER 권한 부재/필수 동의 철회는 403, 타인/없는 수요 또는 다른 수요에 속한 snapshot은 404다. snapshotId만 알아도 수요·소유자 검사를 우회할 수 없다.

상세주소는 마스킹 값도 없이 응답에서 제외한다. 아이 민감정보의 평문·암호문, memberId, 원본 conditionPayload/childPayload는 반환하지 않는다. 응답은 위 허용 필드만 구성하며 알 수 없는 payload 필드는 제외한다. 주소 암호문을 조회하거나 민감정보를 복호화하지 않으므로 주소 동의 설정/암호화 키가 미설정이어도 최신 필수 동의를 충족하면 이 비민감 조회는 가능하다. 응답은 `Cache-Control: no-store`를 유지한다.

새 쓰기나 매칭 요청·공개·알림 기능은 추가하지 않는다. 사본 생성·불변성·암호화 저장 계약과 검증 범위는 [수요 API 상세 계약](care-demands.md#본인-사본-이력-rest--icare-17-슬라이스-b)을 따른다.

## 매칭 요청 — ICARE-21 (구현됨)

돌보미별 매칭 요청 `POST /api/match-requests` 및 본인 요청 목록 `GET /api/match-requests`는 `persistence` 프로필에 구현되었으며, 동일 자녀·동일 일정 기준 활성 요청 최대 3명 제한·불변 사본(`CareDemandSnapshot`) 참조 등 개발 규칙은 [매칭 정책 구현 가정 v0](matching-policy-draft.md#구현-가정-v0--최대-3명-요청-icare-21-2026-10-14)을 적용했다. 대상 돌보미가 최근 심사된 제출본의 모든 현재 항목에서 유효한 `APPROVE`를 받지 않았거나 존재하지 않으면 409 `MATCH_CAREGIVER_NOT_ELIGIBLE`이다([ICARE-49 계약](match-requests.md#대상-돌보미-승인-검증--icare-49)).

본인 요청 취소 `POST /api/match-requests/{matchRequestId}/cancel`(본문 없음)이 구현되어 `REQUESTED` 상태의 요청을 `CANCELLED`로 원자적 전이하고 점유 슬롯을 즉시 반환한다(성공 200 및 슬롯 재계산, 타인/부재 404 `MATCH_REQUEST_NOT_FOUND`, 취소 불가 상태 409 `MATCH_NOT_CANCELLABLE`). 상세 영속성·REST 계약은 [매칭 요청 계약](match-requests.md)을 따른다.

## 돌보미 매칭 승인·거절 — ICARE-23 (구현됨)

이용자·돌보미 매칭 목록(`GET /api/match-requests`, `GET /api/caregiver/match-requests`)은 `status`(반복 또는 쉼표 구분), `from`/`to`(돌봄 기간 겹침 `[from,to)` epoch ms), `q`(식별자 문자만, 부분 일치), `sort`(`createdAt|careStartAt`,`asc|desc`, 기본 `createdAt,desc`)를 지원하고 `total`은 같은 조건으로 계산한다. 잘못된 값은 400 `INVALID_MATCH_FILTER`다. 항목에 `userConfirmed`, `caregiverConfirmed`가 추가되었다. 목록 항목에는 본인 쪽 등록 여부가 하나씩 더 붙는다(이용자 목록 `reviewRegistered`: 후기 등록 여부, 돌보미 목록 `reportRegistered`: 활동 실적 등록 여부. 상세 응답에는 없다). 목록의 행 동작 이름("실적 보기/수정", "후기 보기/수정")에 쓴다(ICARE-60). 상세는 [매칭 요청 계약](match-requests.md#목록-필터검색정렬과-확정-버튼--icare-56)을 따른다.

돌보미의 매칭 요청 승인 `POST /api/caregiver/match-requests/{matchRequestId}/approve` 및 거절 `POST /api/caregiver/match-requests/{matchRequestId}/decline`(본문 없음)은 `persistence` 프로필에 구현되었으며, `/api/caregiver/**` CAREGIVER URL ACL과 본인 `caregiverId` 및 필수 동의를 검사한다.

`REQUESTED` 상태에 한해 approve는 `APPROVED`로, decline은 `CANCELLED`(`cancelCause=CAREGIVER_DECLINED`)로 원자적 전이하며 CAREGIVER MatchEvent를 기록한다. 성공은 200과 비민감 view 필드 및 `cancelCause`, `activeCount`, `remainingSlots`를 반환하며 `Cache-Control: no-store`를 유지한다(타인/부재 404 `MATCH_REQUEST_NOT_FOUND`, 비CAREGIVER 403 `ACCESS_DENIED`, 기처리 상태 409, 동일 돌보미 CONFIRMED 일정 겹침 시 승인 409 `MATCH_SCHEDULE_CONFLICT`). 상세 계약은 [매칭 요청 계약](match-requests.md#돌보미-승인거절--icare-23-a) 및 [권한 계약](access-control.md#돌보미-매칭-승인거절-url-acl--icare-23)을 따른다.

## 돌보미 받은 신청 수신함 — ICARE-25 (구현됨)

돌보미에게 접수된 매칭 요청 목록 `GET /api/caregiver/match-requests?page=0&size=20`이 `persistence` 프로필에 구현되었다.
- **접근·권한**: `/api/caregiver/**` CAREGIVER URL ACL, 본인 CAREGIVER 역할 및 최신 필수 동의를 검사한다. GET 요청이라도 유효한 CSRF 헤더를 필수로 요구하며(누락/불일치 시 403 `ACCESS_DENIED`), 미인증은 401이다.
- **페이징**: `page`(기본 0, 0~1,000,000), `size`(기본 20, 1~100) 범위 검사를 적용하며 초과/비정상 파라미터는 400이다.
- **응답**: `items`, `total`, `page`, `size`를 반환하며 `Cache-Control: no-store`다. 각 항목은 `matchRequestId`, `demandSnapshotId`, `caregiverId`, `status`, `careStartAt`, `careEndAt`, `createdAt`, `demandId`, `updatedAt`, `cancelCause`, `max=3`, `activeCount`, `remainingSlots` 비민감 필드로만 구성된다(사용자 상세주소·아이 민감정보·연락처는 배제).
- **화면 경로**: 돌보미 전용 수신함 화면 `/caregiver/match-requests`가 연결되어 목록 열람과 승인/거절 액션을 제공한다([화면 검증](browser-verification.md#역할별-사이트맵-체크포인트--icare-5)).

## 매칭 양측 확정 — ICARE-24 (구현됨)

이용자의 매칭 확정 `POST /api/match-requests/{matchRequestId}/confirm` 및 돌보미의 매칭 확정 `POST /api/caregiver/match-requests/{matchRequestId}/confirm`(본문 없음)이 `persistence` 프로필에 구현되었다.
- **접근·인가**: 이용자는 `/api/match-requests/**` USER URL ACL 및 본인 소유권을, 돌보미는 `/api/caregiver/**` CAREGIVER URL ACL 및 본인 `caregiverId`를 검사하며, 양측 모두 최신 필수 동의와 CSRF 토큰을 요구한다(미인증 401, 권한 부재/동의 미충족 403 `ACCESS_DENIED`, 타인/미존재 404 `MATCH_REQUEST_NOT_FOUND`, 잘못된 UUID 400).
- **상태 및 전이**: `REQUESTED` 또는 `APPROVED` 상태에서 호출 가능하며(CANCELLED 등은 409 `MATCH_NOT_CONFIRMABLE`), 어느 쪽이 먼저 증거를 제출해도 된다. 첫 번째 호출은 현재 상태를 유지하며 `userConfirmed` 또는 `caregiverConfirmed` 증거와 시각을 기록한다. 두 번째 호출 시 양측 증거가 충족되어 `CONFIRMED`로 원자적 전이하고 `confirmedAt`을 기록한다. 이미 보존된 증거의 동일 당사자 재전송은 200 성공 및 기존 상태/시각을 유지한다.
- **원자적 일정 점유 및 충돌 방지**: 두 번째 확정으로 `CONFIRMED` 전이 시 `MatchConfirmedSchedule`의 `(caregiverId, careStartAt, careEndAt)` unique 제약을 통해 정확히 같은 일정의 중복 점유를 원자적으로 차단한다. 이미 확정된 일정과 겹치면 409 `MATCH_SCHEDULE_CONFLICT`를 반환하고 실패한 전이의 모든 증거·상태를 롤백한다. 요청의 자녀 중 하나라도 같은 일정(시작·종료 정확 동등)에 이미 `CONFIRMED` 요청이 있으면 돌보미가 달라도 409 `MATCH_ALREADY_CONFIRMED`를 반환하고 같은 방식으로 롤백한다(ICARE-48).
- **응답 및 비민감 원칙**: 성공은 200과 비민감 view 필드, 양측 증거 플래그(`userConfirmed`, `caregiverConfirmed`), 증거 시각(`userConfirmedAt`, `caregiverConfirmedAt`, `confirmedAt`), `sensitiveAccessAvailable`, `sensitiveGrantedAt`(최종 확정 시각 `confirmedAt`, 접근 불가 시 null)를 반환하며 `Cache-Control: no-store`다. `sensitiveAccessAvailable`는 오직 확정된 당해 돌보미 본인이 최종 확정을 완료한 경우에만 `true`로 설정되며(이용자 확정 응답은 항상 `false`), 암호문 복호화는 수행하지 않는다(ICARE-10). 상세주소·아이 민감정보·소유자 연락처는 복호화하거나 공개하지 않는다.
- 상세 계약과 검증은 [매칭 정책 초안 — 양측 확정](matching-policy-draft.md#구현-가정-v0--양측-확정-icare-24-a-2026-10-14) 및 [매칭 요청 계약](match-requests.md#양측-확정--icare-24-a)을 따른다.

## 매칭 민감정보 접근 게이트 — ICARE-10 (구현됨)

돌보미의 확정 매칭 상세/민감정보 접근 게이트 `POST /api/caregiver/match-requests/{matchRequestId}/sensitive-access`(본문 없음)가 `persistence` 프로필에 구현되었다.
- **접근·인가**: `/api/caregiver/**` CAREGIVER URL ACL, 본인 CAREGIVER 역할, 필수 동의 및 CSRF를 검사한다(미인증 401, 권한 부재/동의 미충족 403 `ACCESS_DENIED`, 잘못된 UUID 400).
- **게이트 규칙**: 요청 상태가 `CONFIRMED`이고 본인 `caregiverId`와 일치하며 양측 확정(`userConfirmed && caregiverConfirmed`)이 모두 보존된 경우에만 접근을 허용하고 `{"sensitiveAccessAvailable": true}`를 반환한다.
- **존재 은닉 및 미확정 처리**: 대상 매칭이 존재하지 않거나, 다른 돌보미의 매칭이거나, `CONFIRMED`가 아닌 상태(REQUESTED/APPROVED 등)인 경우 존재 유무 노출을 방지하기 위해 404/403 대신 동일한 200 응답과 `{"sensitiveAccessAvailable": false}`를 반환한다.
- **감사(ICARE-52 변경)**: 게이트와 확정 응답은 데이터를 돌려주지 않으므로 더 이상 `SENSITIVE_ACCESS_ALLOWED` 이벤트를 기록하지 않는다(호출마다 쌓이던 감사 잡음 제거). 기존 이벤트는 삭제하지 않는다. 불리언 응답 계약은 그대로다. 실제 데이터 접근 감사는 아래 상세 조회가 기록한다.

### 민감정보 상세 조회 — ICARE-52 (구현됨)

`POST /api/caregiver/match-requests/{matchRequestId}/sensitive-details/views`(본문 없음, CSRF 필요, `Cache-Control: no-store`).
- **GET이 아닌 POST인 이유**: 성공 호출마다 열람 감사 기록(MatchEvent)을 추가하므로 "GET은 상태를 변경하지 않는다" 규칙에 따라 열람 기록 생성 리소스(`views`)에 대한 POST로 정했다. `GET .../sensitive-details`는 제공하지 않는다.
- **접근 규칙**: `CONFIRMED` 상태, 양측 확정 증거 보존, 본인이 배정된 돌보미일 때만 200이다. 단일 판정 함수(`sensitiveAccessGranted`)를 게이트·확정 응답·상세 조회가 공유하므로 이후 취소·완료 등 `CONFIRMED`가 아닌 상태는 자동으로 접근이 철회된다(취소 흐름은 ICARE-27 미구현). 그 외 모든 경우(미존재·타인·미확정·상태 변경·형식 오류 ID)는 동일한 404 `MATCH_REQUEST_NOT_FOUND`다. 역할/동의 미충족은 403 `ACCESS_DENIED`다.
- **응답**: `matchRequestId`, `sensitiveGrantedAt`(= `confirmedAt`), `addressDetail`, `children[]`(`relation`, `birthYearMonth`, `allergy`, `medication`, `disabilityDisease`, `notes`). 요청에 고정된 불변 사본(수요 사본 상세주소, 자녀 사본 암호문)만 사용하며 현재 아이/수요 원본은 읽지 않는다. 복호화는 기존 `SensitiveFieldCipher`와 저장 시점의 AAD(상세주소: 수요 사본 ID·소유자·`addressDetail`, 아이: 원본 아이 ID·소유자·필드명)로 수행한다. 자녀 ID·소유자 ID·연락처는 반환하지 않는다.
- **감사**: 데이터가 실제로 반환될 때만 `MatchEvent`(`CONFIRMED`→`CONFIRMED`, 증거 `SENSITIVE_DETAILS_VIEWED`, 열람 시각)를 같은 트랜잭션에서 기록한다. 감사 기록 실패나 복호화 실패(503 `SENSITIVE_DATA_UNAVAILABLE`, 고정 문장)는 데이터를 반환하지 않는다. 복호화된 값은 로그와 감사 증거에 넣지 않는다.
- **동의 철회 반영(정책대기)**: 동의 철회가 이미 확정된 매칭의 열람에 미치는 영향은 정책이 확정되지 않아 구현하지 않았다. 취소·완료 후 접근 정책도 합의 전이다.
- 상세 계약은 [매칭 정책 초안 — 민감정보 접근 게이트](matching-policy-draft.md#구현-가정-v0--민감정보-접근-게이트-icare-10-2026-10-14)를 따른다.





## 관리자 매칭 목록 — ICARE-28 A

관리자 회원 현황은 `GET /api/admin/caregivers`·`/api/admin/care-users`(목록: `q` 이름 부분 일치 또는 식별자 앞부분, `sort`, `page`, `size`)와 `GET /api/admin/caregivers/{memberId}`·`/api/admin/care-users/{memberId}`(읽기 전용 상세 요약)를 제공한다. 목록 원천은 `MemberDirectory`(현재 로컬 계정) 가입자와 프로필·수요 작성자의 합집합이다. 오류: 403 `ACCESS_DENIED`, 400 `INVALID_ADMIN_DIRECTORY_SEARCH|FILTER|MEMBER`, 404 `MEMBER_NOT_FOUND`, 503 `ADMIN_DIRECTORY_STORAGE_UNAVAILABLE`. 필드와 의미는 [관리자 회원 현황](admin-member-directory.md)을 따른다.

`GET /api/admin/match-requests`는 persistence 프로필의 ADMIN 전용 읽기 API다. 기존 ADMIN URL ACL과 서비스 역할 검사를 적용하며 미인증 401, 비ADMIN/위조 principal 403, 저장소 장애 503 `MATCH_STORAGE_UNAVAILABLE`이다. 모든 응답에 `Cache-Control: no-store`를 적용한다. 관리자 조회는 기존 관리자 조회 패턴을 따라 이용자·돌보미의 필수 동의를 요구하지 않는다.

- 상태 `status`: 생략/빈 값은 전체, REQUESTED·APPROVED·CONFIRMED·CANCELLED만 허용한다.
- 기간 `fromAt`/`toAt`: 선택 epoch milliseconds. 돌봄 일정이 `[fromAt,toAt)`와 겹치는 요청을 조회한다(`careEndAt > fromAt`, `careStartAt < toAt`). 양쪽 지정 시 fromAt < toAt, 각각 -62135596800000~253402300799999 범위다. 생성일 필터가 아니다.
- 페이지: page 기본 0, 0~1000000; size 기본 20, 1~100. 필터 후 전체 total과 페이지 items를 반환한다.
- 정렬: `sort=createdAt,desc` 기본. createdAt·updatedAt·careStartAt·careEndAt·status와 asc/desc만 허용하며 동률은 matchRequestId 내림차순이다. 잘못된 조회 값은 400 `INVALID_ADMIN_MATCH_SEARCH`다.
- 응답: `{items,total,page,size,nameSearchAvailable:false}`. 각 item은 matchRequestId·demandSnapshotId·memberId·caregiverId·status·careStartAt·careEndAt·createdAt·demandId·updatedAt·cancelCause만 포함한다. 주소·아이 상세·암호문·연락처·감사 payload·민감접근 권한은 반환하지 않는다.
- 이름 필터는 회원 이름 조회 원천이 없어 미구현이다. `name` 또는 `displayName` 파라미터가 있으면 빈 값도 400 `INVALID_ADMIN_MATCH_FILTER`로 거부하고, 목록의 `nameSearchAvailable=false`로 미지원 상태를 알린다. 이름 검색은 회원 디렉터리 선행 후 연결한다. memberId/caregiverId를 이름으로 대체하지 않는다. q 검색은 제공하지 않는다. 화면·메뉴와 정정 API는 이번 슬라이스에 추가하지 않는다. live fetch는 클라이언트가 필터·페이지·정렬 변경 시 동일 GET을 다시 호출하는 계약이며 polling/push를 추가하지 않는다.

### 관리자 매칭 상세·취소 정정 — ICARE-28 B (구현 v0)

- `GET /api/admin/match-requests/{matchRequestId}`: ADMIN 전용, `Cache-Control: no-store`. 응답 `{request,events,audits}`. `request`는 목록 item과 같은 필드, `events`는 시각 오름차순 처리 이력 `{eventId,fromStatus,toStatus,actorMemberId,actorRole,evidenceType,occurredAt}`, `audits`는 `{auditId,adminMemberId,action,beforeStatus,afterStatus,occurredAt,reason}`이다. `evidenceType`은 증거 종류만 보여 주며(`CONFIRMATION_EVIDENCE`, `SENSITIVE_DETAILS_VIEWED` 등, 증거 없음은 null) 증거 원문·주소·자녀 정보는 반환하지 않는다. `reason`은 관리자에게만 복호화하여 보여 준다(복호화 실패 503 `SENSITIVE_DATA_UNAVAILABLE`). 잘못된 UUID 400 `INVALID_MATCH_IDENTIFIER`, 없는 신청 404 `MATCH_REQUEST_NOT_FOUND`.
- `POST /api/admin/match-requests/{matchRequestId}/cancel`: ADMIN·CSRF·JSON 필수. 본문 `{reason(필수, 500자 이하), expectedStatus(선택), note(선택, 연결 업무 메모)}`. REQUESTED·APPROVED·CONFIRMED 신청을 취소하며(CONFIRMED는 ICARE-27, 돌봄 시작 전후 모두) `status=CANCELLED`, `cancelCause=ADMIN_CORRECTION`으로 바꾼다. 응답 `{matchRequestId,status,cancelCause,changed,updatedAt,notificationPreviews}`.
- 오류: 입력 오류 400 `INVALID_MATCH_ADMIN_CANCEL`(사유 누락·초과, 알 수 없는 expectedStatus, 읽을 수 없는 본문)·`INVALID_MATCH_NOTE`, 이용자·돌보미가 이미 취소·거절한 신청 409 `MATCH_NOT_ADMIN_CANCELLABLE`, 바우처 청구가 잡고 있는 확정 이용내역 409 `MATCH_VOUCHER_CLAIMED`, `expectedStatus`가 현재 상태와 다르거나 동시 쓰기 충돌 409 `MATCH_STATE_CONFLICT`. 같은 신청을 관리자가 이미 취소했으면 `expectedStatus`와 관계없이 200 `changed=false`이며 이벤트·감사·알림·메모를 새로 만들지 않는다.
- 같은 트랜잭션에서 신청 행을 `PESSIMISTIC_WRITE`로 잠그고(이용자 취소와 같은 순서: 원천 자녀 행 -> 신청 행) MatchEvent(actor ADMIN, REQUESTED/APPROVED/CONFIRMED -> CANCELLED, CONFIRMED이면 확정 일정 점유 해제), AdminAuditLog(entity_type `MATCH_REQUEST`, action `ADMIN_CANCEL`, 전후 상태, 암호화 사유 `reason_enc`), 알림 이벤트 2건, 선택 메모를 기록한다. 취소된 신청은 활성 요청 집계에서 빠지므로 요청 슬롯이 반환된다.

## 확정 마감·확정 후 취소 — ICARE-26 · ICARE-27 (구현 v0)

개발 가정이며 공단 합의가 아니다. 정책은 [매칭 정책 초안](matching-policy-draft.md#확정-마감자동-취소-v0--icare-26-2026-10-15)을 따른다.

- 목록·승인/확정 응답·관리자 목록과 상세 항목에 `confirmDeadlineAt`(epoch ms, 승인 전 null)이 추가되었다. 관리자 상세 `request`에는 이용자·돌보미가 확정 후 취소할 때 입력한 `cancelReason`(복호화, 없으면 null)도 있다.
- `POST /api/admin/match-confirmations/process`: ADMIN·CSRF, 본문·시각 파라미터 없음(서버 시계 사용). 마감이 지난 APPROVED를 자동 취소(`CANCELLED`, `cancelCause=AUTO_CANCEL`, MatchEvent actor `SYSTEM`, 알림 `MATCH_AUTO_CANCELLED` 양측)하고 전날 승인된 APPROVED의 미확정 쪽에 `MATCH_CONFIRM_REMINDER`를 만든다. 응답 `{reminded,cancelled,skippedByReason,notificationPreviews,date,nextRunAt}`. 반복 실행은 새 이벤트·알림을 만들지 않는다. 비ADMIN 403 `ACCESS_DENIED`, 미인증 401, CSRF 없음 403.
- `POST /api/match-requests/{matchRequestId}/confirmed-cancel`(USER), `POST /api/caregiver/match-requests/{matchRequestId}/confirmed-cancel`(CAREGIVER): CSRF·JSON 필수. 본문 `{reason(필수, 공백 제거 후 1~500자), note(선택, 연결 업무 메모)}`. CONFIRMED 신청을 돌봄 시작 전에만 `CANCELLED`로 바꾸고 `cancelCause`는 `USER_CONFIRMED_CANCEL`/`CAREGIVER_CONFIRMED_CANCEL`이다. 응답은 신청 view와 `notificationPreviews`(상대방용 1건).
- 오류: 400 `INVALID_MATCH_CANCEL`(사유 누락·초과)·`INVALID_MATCH_NOTE`·`INVALID_MATCH_IDENTIFIER`·`INVALID_MATCH_REQUEST`(읽을 수 없는 본문), 403 `ACCESS_DENIED`, 타인/부재 404 `MATCH_REQUEST_NOT_FOUND`, CONFIRMED가 아니거나 이미 취소 409 `MATCH_NOT_CONFIRMED_CANCELLABLE`, 돌봄 시작 후 409 `MATCH_CANCEL_AFTER_START`, 바우처 청구된 이용내역 409 `MATCH_VOUCHER_CLAIMED`, 암호화 실패 503 `SENSITIVE_DATA_UNAVAILABLE`.
- 같은 트랜잭션에서 신청 행을 잠그고 상태 변경, 암호화 사유 저장, 확정 일정 점유 삭제, MatchEvent(`CONFIRMED` -> `CANCELLED`), 선택 메모, 상대방 알림 `MATCH_CONFIRMED_CANCELLED`를 기록한다. 상세주소·아이 민감정보 열람은 상태가 CONFIRMED가 아니게 되는 즉시 404/false가 된다.

## 돌보미 활동실적 — ICARE-31 B (구현 v0)

`POST /api/caregiver/match-requests/{matchRequestId}/activity-report`와 같은 경로의 GET을 persistence 프로필에서 제공한다. [활동실적 초안](activity-reports.md)의 개발 후보를 사용하며 공단 운영 정책 합의 완료가 아니다.

- 두 메서드 모두 본인 CAREGIVER·최신 필수 동의를 검사한다. POST는 JSON·CSRF 필수이며 GET은 일반 조회 CSRF 예외를 유지한다. 익명 401, 비CAREGIVER/위조 principal/동의 미충족 403이다. ADMIN 조회·별도 관리자 실적 API는 이번 범위에 없다.
- 타 돌보미/없는 매칭은 동일한 404 MATCH_REQUEST_NOT_FOUND, 잘못된 UUID는 400 INVALID_MATCH_IDENTIFIER다. 상태 CONFIRMED·양측 확정 증거·해당 매칭과 일치하는 MatchConfirmedSchedule 기록을 모두 요구한다(불충족 409 MATCH_NOT_CONFIRMED). 서버 now >= 불변 매칭 careEndAt이어야 한다(이전이면 400 CARE_SCHEDULE_NOT_ENDED). GET에도 같은 게이트를 적용한다.
- POST 입력은 `activityFlag`와 `inactiveReasonCode`만 허용한다. activityFlag는 ACTIVE 또는 INACTIVE 필수다. ACTIVE의 사유는 null/생략만 허용한다. INACTIVE는 사유 필수(400 INACTIVE_REASON_REQUIRED)이며 후보 7개 USER_NO_SHOW·USER_REFUSAL·USER_PRE_CANCEL·CAREGIVER_EMERGENCY·CAREGIVER_ABSENT·WEATHER_DISASTER·HEALTH_EPIDEMIC 중 하나다(그 외 400 INVALID_INACTIVE_REASON).
- 후보 코드는 귀책·페널티 판정이 아니다. 실제 활동시간·activitySummary·checklistJson과 reporterMemberId·제출 시각 등 추가 필드는 이번 v0에서 받지 않는다(400 INVALID_ACTIVITY_REPORT_INPUT). 일지의 민감정보 저장·노출 및 세부 필드 정책은 후속이다.
- 성공 POST는 201과 Location(동일 GET 경로), GET은 200이다. 응답은 matchRequestId·reporterMemberId·activityFlag·inactiveReasonCode·reportedAt·createdAt·updatedAt·`editable:false`·`reasonCodesFinal:false`만 포함한다. 시각은 서버 생성 epoch milliseconds이며 최초 제출 시각을 보존한다. 주소·아이 상세·원천 payload/암호문은 반환·복호화하지 않는다. 모든 응답은 no-store다.
- ActivityReport는 matchRequestId PK/FK로 최대 1행이다. 매칭 요청 행 잠금 후 상태·종료·중복을 재검사하고 등록한다. 동일/다른 내용 재등록 모두 409 ACTIVITY_REPORT_ALREADY_EXISTS이며 최초 행을 덮어쓰지 않는다. 미등록 실적 조회는 404 ACTIVITY_REPORT_NOT_FOUND, 저장소 장애는 503 ACTIVITY_REPORT_STORAGE_UNAVAILABLE다.
- 삭제·돌보미 목록 API·발송은 추가하지 않는다. 돌보미 화면 `/caregiver/activity-reports`와 메뉴 '활동 실적'은 구현되어 있으며 브라우저 검수는 미검증이다. `PUT`으로 등록 후 7일 이내 본인 수정을 제공한다(`expectedRevision` 필수, 409 `REPORT_REVISION_STALE`·`REPORT_EDIT_CLOSED`·`REPORT_EDIT_LOCKED`, 응답 `editable`·`editableUntil`·`revision`, 수정 전 값은 이력 보존). 임의 결정이며 상세는 [실적 문서 §6](activity-reports.md#6-구현-결과--본인-수정-icare-31-후속). MatchRequest 상태·확정 일정·MatchEvent·민감접근 권한과 이용자 후기·바우처 적격을 변경하지 않는다.
- H2 TDD는 활동/미활동 후보, 본인·역할·동의·CSRF·확정/종료 경계, 민감 제외, 중복 PK 및 동시 POST 한 행을 검사한다. 운영 DB의 PK/FK·잠금·격리, 최종 사유 코드·수정 기한·결과 불일치 중재는 미검증 또는 미합의다.

## 이용·만족도·후기 — ICARE-32 B (구현 v0)

`POST /api/user/match-requests/{matchRequestId}/satisfaction-review`와 같은 경로의 GET을 persistence 프로필에서 제공한다. [만족도·후기 초안](satisfaction-reviews.md)의 개발 후보이며 평점 척도·후기 필수·수정 기한·게시·청구 정책의 공단 합의 완료가 아니다.

- 두 메서드 모두 본인 USER·최신 필수 동의를 검사한다. 소유자는 불변 MatchRequest.memberId 기준이다. POST는 JSON·CSRF 필수, GET은 일반 조회 CSRF 예외다. 익명 401, 비USER/위조 principal/동의 미충족 403이다. ADMIN 조회는 이번 범위에 없다.
- 타인/없는 매칭은 동일한 404 MATCH_REQUEST_NOT_FOUND, 잘못된 UUID는 400 INVALID_MATCH_IDENTIFIER다. CONFIRMED·양측 확정 증거·해당 매칭과 일치하는 MatchConfirmedSchedule을 요구한다(409 MATCH_NOT_CONFIRMED). 서버 now >= careEndAt을 요구하며 미도과는 400 CARE_SCHEDULE_NOT_ENDED다. GET에도 같은 게이트를 적용한다.
- 입력은 `usageFlag`, `unusedReasonCode`, `score`, `reviewText`만 허용한다. usageFlag는 USED/UNUSED 필수다. USED는 후보 척도 1~5 정수 score 필수(400 INVALID_SCORE), unusedReasonCode는 null/생략이다. UNUSED는 score null/생략, 사유 필수(400 UNUSED_REASON_REQUIRED)다. 후보 사유는 CAREGIVER_NO_SHOW·CAREGIVER_TARDY_REFUSAL·USER_EMERGENCY·CHILD_ILLNESS·MUTUAL_CANCEL이며 그 외/상충 사유는 400 INVALID_UNUSED_REASON이다. 후보 코드는 귀책·제재 판정이 아니다.
- reviewText는 v0에서 선택이며 null/빈 문자열을 허용한다. 최대 2000자·유효 UTF-8, 줄바꿈/탭 외 제어문자 금지(400 INVALID_REVIEW_TEXT)다. 추가 필드·잘못된 JSON은 400 INVALID_SATISFACTION_REVIEW_INPUT이다. reviewerMemberId·caregiverId·completed·시각·바우처 적격을 클라이언트가 지정할 수 없다.
- 후기 본문은 기존 SensitiveFieldCipher AES-GCM으로 암호화한다. AAD는 매칭 ID·작성자 ID·satisfactionReviewText 필드에 묶는다. 본인 권한·동의·매칭 게이트 후에만 복호화하며 원천 주소·아이 상세·암호문은 반환하지 않는다. 키 누락·암호문 인증 실패는 503 SATISFACTION_REVIEW_PROTECTION_UNAVAILABLE로 차단하며 본문을 로그/오류에 기록하지 않는다.
- 성공 POST는 201과 Location(동일 GET 경로), GET은 200, 응답은 no-store다. 응답 필드는 matchRequestId·reviewerMemberId·caregiverId·usageFlag·unusedReasonCode·score·reviewText·completed·reviewedAt·completedAt·createdAt·updatedAt·editable·policyFinal·voucherClaimEligible·voucherPolicyConnected다. 시각은 서버 생성 epoch milliseconds다.
- 정상 제출은 `completed=true`와 completedAt을 기록한다. 이는 v0 입력 제출 완료이며 매칭 이용완료나 청구 자격 판정이 아니다. `policyFinal=false`, `editable`·`editableUntil`·`revision`(7일 이내이고 청구 잠금이 없으면 수정 가능), `voucherClaimEligible`(지원 대상자·완료 USED 후기·미청구일 때 true, [ICARE-39](voucher-claims.md#8-구현-결과--icare-39)), `voucherPolicyConnected=true`를 반환한다. 후기는 비공개 본인 조회만 제공하며 공개 게시·발송 API는 추가하지 않는다. `PUT`으로 등록 후 7일 이내 본인 수정을 제공한다(실적과 같은 `expectedRevision`·오류 코드, 후기 본문은 이력에도 암호문으로 보존, [후기 문서 §6](satisfaction-reviews.md#6-구현-결과--본인-수정-icare-32-후속)). 이용자 화면 `/user/satisfaction-reviews`와 메뉴 '만족도·후기'는 구현되어 있으며 브라우저 검수는 미검증이다. 수정 기한과 청구 후 수정 금지는 합의 전 임의 결정이다.
- SatisfactionReview는 matchRequestId PK/FK로 최대 1행이다. 요청 행 잠금 후 상태·종료·중복을 검사하며 동일/다른 내용 재등록 모두 409 SATISFACTION_REVIEW_ALREADY_EXISTS다. 미등록 조회는 404 SATISFACTION_REVIEW_NOT_FOUND, 저장소 장애는 503 SATISFACTION_REVIEW_STORAGE_UNAVAILABLE다. 최초 후기·시각을 덮어쓰지 않는다.
- ActivityReport와 독립된 사실로 저장한다. 상충 보고의 진실값·노쇼·이용완료·청구 적격을 판정하거나 Match 상태·점유·MatchEvent·실적을 변경하지 않는다. H2 TDD 범위는 권한/동의/CSRF·종료·후보 검증·중복/동시성·암호화 저장/바꿔치기/키 누락이다. 운영 DB 잠금·격리·키 운영, 후기 게시/수정·중재·바우처 정책은 미검증 또는 미합의다.

## 관리자 실적·후기 조회 — ICARE-34 (읽기 전용 v0)

`GET /api/admin/activity-reviews`는 persistence 프로필의 ADMIN 전용 읽기 API다. 미인증 401, 비ADMIN/위조 principal 403, 저장소 장애 503 `ACTIVITY_REVIEW_STORAGE_UNAVAILABLE`, 모든 응답 `Cache-Control: no-store`다. 조회 대상은 `CONFIRMED`이며 `careEndAt`이 서버 현재 시각 이전인 매칭이다.

- 조건: `activityReport`·`review`(`REGISTERED`|`MISSING`), `careEndFrom`·`careEndTo`(epoch ms, `[from,to)`), `q`(memberId/caregiverId 앞부분 일치, 이름 검색 아님), `mismatch`(`true`면 진술 불일치만, 표시 전용), `sort`(`careEndAt|careStartAt`,`asc|desc`, 기본 `careEndAt,desc`), `page`, `size`(1~100). 잘못된 값은 400 `INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH`, `name`/`displayName` 파라미터는 400 `INVALID_ADMIN_ACTIVITY_REVIEW_FILTER`다.
- 응답: `{items,total,page,size,nameSearchAvailable:false}`. 각 item에 매칭 식별자·일정, 실적 등록 여부·활동 구분·사유 코드, 후기 등록 여부·이용 구분·사유 코드·점수·완료 여부, 통합 상태(`reportingStatus`)와 진술 불일치 표시(`mismatch`)를 담는다. 후기 본문·암호문·주소·아이 정보는 반환하지 않는다.
- 독려 발송, 쿨다운, 이름 표시는 미구현이다. 상세는 [관리자 실적·후기 조회 초안](admin-activity-reviews.md#0-구현-현황-icare-34-체크포인트-1-읽기-전용-조회)을 본다.

## 업무 단계별 메모 — ICARE-58

- `GET /api/work-notes?subjectType=&subjectId=&page=0&size=20` (size 1~100): `{items,total,page,size}`. 오래된 순. 항목: `noteId, subjectType, subjectId, stage, linkedEventId, authorRole, authorMemberId(관리자에게만), mine, visibility, body, createdAt(epoch ms)`.
- `GET /api/work-notes/{noteId}`: 단건. 열람 불가 시 404.
- `POST /api/work-notes` + `Idempotency-Key: <UUID>` 헤더 + JSON `{subjectType, subjectId, stage?("NOTE"만), visibility, body}` → 201 + Location, 같은 키·같은 내용 재전송 200, 다른 내용 409 `WORK_NOTE_KEY_CONFLICT`.
- 수정·삭제 메서드 없음(405). no-store, CSRF, `produces=application/json`(406).
- 오류 코드: 400 `INVALID_WORK_NOTE_SUBJECT|INVALID_WORK_NOTE_BODY|INVALID_WORK_NOTE_VISIBILITY|INVALID_WORK_NOTE_INPUT|INVALID_WORK_NOTE_REQUEST_KEY|INVALID_WORK_NOTE_IDENTIFIER|INVALID_WORK_NOTE_PAGE|INVALID_WORK_NOTE_REQUEST`, 403 `REQUIRED_CONSENT_MISSING`, 404 `WORK_NOTE_SUBJECT_NOT_FOUND|WORK_NOTE_NOT_FOUND`, 409 `WORK_NOTE_KEY_CONFLICT|WORK_NOTE_WRITE_CONFLICT|WORK_NOTE_STAGE_CLOSED`, 503 `SENSITIVE_DATA_UNAVAILABLE|WORK_NOTE_STORAGE_UNAVAILABLE`.
- 상태 전이 요청(심사 결정 PUT, 프로필 제출 POST)은 선택 `note: {body, visibility}`를 받아 같은 트랜잭션에 저장한다. 상세: [업무 기록](work-notes.md).
- 첨부(체크포인트 3): 메모 view에 `attachments[]`(`attachmentId, noteId, filename, mediaType, byteSize, status(QUARANTINED|CLEAN|REJECTED), inspectionOutcome, image, createdAt`)가 포함된다. 메모를 볼 수 있는 사람만 목록을 본다.
- `POST /api/work-notes/{noteId}/attachments` multipart(`file` 1개만) + `Idempotency-Key: <UUID>`: 메모 작성자 본인만, 메모당 최대 3개. 201 + Location(내용 URL), 같은 키·같은 내용 200, 다른 내용 409 `WORK_NOTE_ATTACHMENT_KEY_CONFLICT`. 형식·크기·시그니처·이미지 디코딩 한도는 증빙 업로드 설정(`gcare.credential.allowed-formats|max-bytes|image-max-pixels`)을 쓴다. 저장 직후 ClamAV 검사를 시도하고 스캐너가 없거나 실패하면 QUARANTINED로 남는다.
- `POST /api/work-notes/{noteId}/attachments/{id}/inspection`: 작성자가 QUARANTINED 파일 검사를 다시 시도한다(200 + 첨부 view, CLEAN이 아니면 `inspectionOutcome`에 사유, 이미 CLEAN/REJECTED면 409 `WORK_NOTE_ATTACHMENT_INSPECTION_CLOSED`, 동시 검사 429).
- `GET /api/work-notes/{noteId}/attachments/{id}/content[?variant=thumbnail|display]`: 메모와 같은 열람 규칙(PUBLIC 당사자·관리자, INTERNAL 관리자·작성자, 그 외 404). CLEAN만 내려주며 QUARANTINED 423 `WORK_NOTE_ATTACHMENT_QUARANTINED`, REJECTED 423 `WORK_NOTE_ATTACHMENT_REJECTED`. 이미지가 아니면 variant 404, 알 수 없는 variant 400, 무결성 불일치 503 `WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE`. `Cache-Control: no-store`.
- 첨부 오류: 400 `INVALID_WORK_NOTE_ATTACHMENT|INVALID_WORK_NOTE_ATTACHMENT_VARIANT`, 403 `WORK_NOTE_ATTACHMENT_AUTHOR_ONLY`, 404 `WORK_NOTE_ATTACHMENT_NOT_FOUND`, 409 `WORK_NOTE_ATTACHMENT_LIMIT`, 413 `WORK_NOTE_ATTACHMENT_TOO_LARGE`, 503 `WORK_NOTE_ATTACHMENT_POLICY_UNAVAILABLE`.

## 승인 돌보미 공개 프로필 — ICARE-14

- `GET /api/caregivers/{caregiverId}/public-profile`: USER 또는 ADMIN만 허용한다(CAREGIVER 403, 미인증 401). USER는 필수 동의를 확인한다. no-store. 응답에 `satisfaction{average|null, count, insufficient}`(평균 만족도 요약, 후기 본문 없음)를 포함한다. [집계 문서 §7](satisfaction-aggregates.md#7-구현-결과--평균-만족도-icare-35)
- 응답 `{caregiverId, publishedAt(epoch ms), fields}`. `fields`는 발행 시점의 공개 규칙에 허용된 필드만이며 검색 요약과 상세가 같은 값을 쓴다. 연락처·이름·주소·증빙은 포함하지 않는다.
- 현재 승인(모든 최신 항목 결정이 APPROVE이고 유효)이 아니거나 공개 규칙이 없어 발행본이 없으면 404 `PUBLIC_PROFILE_NOT_FOUND`다. ADMIN은 최신 발행본을 승인 여부와 무관하게 볼 수 있고 `active`, `versionNo`, `submissionId`, `ruleRevision`, `rulePolicyVersion`이 추가된다.
- 오류: 400 `INVALID_CAREGIVER_IDENTIFIER`, 403 `ACCESS_DENIED|REQUIRED_CONSENT_MISSING`, 404, 503 `PUBLIC_PROFILE_STORAGE_UNAVAILABLE`. 쓰기 메서드는 없다. 발행은 심사 결정 저장과 공개 규칙 저장이 내부에서 수행한다. 상세 가정은 [공개 범위 적용](review-categories.md#공개-범위-적용과-승인-공개본--icare-14).

## 승인 돌보미 검색 — ICARE-19

- `GET /api/caregivers`: USER만 허용(CAREGIVER·ADMIN 403, 미인증 401), 필수 동의 확인, no-store, 읽기 전용. 본인 식별자는 결과에서 제외한다.
- 조건(모두 query parameter, 모두 선택): `regionCode`, `careType`, `qualification`, `ageBand`(각 64자, 공개 프로필 값과 정확 일치), `maxHourlyRate`(0 이상 숫자), `q`(100자, 식별자·자기소개·자격·경력 부분 일치), `careStartAt`·`careEndAt`(epoch ms, 함께 지정, end가 start보다 뒤), `declaredAvailable`(true/false, 기간 필요), `demandSnapshotId`(본인 소유 수요 사본, 기간 미지정 시 사본 일정을 기간으로 사용), `sort`(`publishedAt|hourlyRate|availability|rating` + `,asc|desc`, 기본 `publishedAt,desc`), `page`(0~1000000), `size`(1~100, 기본 20).
- 응답 `{items, total, page, size, sortBasis, filterableFields, sortableFields, period?, demandSlots?}`. `items[]`는 `{caregiverId, publishedAt, fields, approval:{validUntil}, availability(NOT_REQUESTED|DECLARED|NOT_DECLARED), satisfaction{average|null,count,insufficient}, alreadyRequested?}`이며 `fields`는 공개 프로필 API와 같은 공개 필드뿐이다. `validUntil`은 현재 승인 결정의 가장 이른 종료일(yyyy-MM-dd)이거나 null이다. `demandSlots`는 `{demandSnapshotId, max:3, activeCount, remainingSlots, alreadyConfirmed}`로 매칭 요청 생성과 같은 계산이다.
- 오류: 400 `INVALID_CAREGIVER_FILTER|INVALID_CAREGIVER_SORT|INVALID_CAREGIVER_PAGE|INVALID_CAREGIVER_PERIOD`, 403 `ACCESS_DENIED|REQUIRED_CONSENT_MISSING`, 404 `DEMAND_SNAPSHOT_NOT_FOUND`, 503 `CAREGIVER_SEARCH_POOL_LIMIT|MATCH_SNAPSHOT_UNAVAILABLE|PUBLIC_PROFILE_STORAGE_UNAVAILABLE|CAREGIVER_SEARCH_UNAVAILABLE`.
- 정렬·필터 규칙, 풀 상한과 개발 가정은 [돌보미 검색](caregiver-search-readiness.md#6-구현-결과--승인-돌보미-검색-icare-19)에 기록한다.

### 매칭 전이의 업무 기록 메모와 데모 알림 미리보기 (ICARE-58 체크포인트 2 · ICARE-42)

- `POST /api/match-requests`: 선택 필드 `note: {body, visibility}`. `POST /api/match-requests/{id}/cancel`, `/confirm`, `POST /api/caregiver/match-requests/{id}/approve`, `/decline`, `/confirm`: 본문은 선택이며 `{ "note": {body, visibility} }`를 받을 수 있다. 본문 없는 호출은 그대로 동작한다. `visibility`는 `PUBLIC` 또는 `INTERNAL`, `body`는 1~2,000자. 잘못된 메모는 400 `INVALID_MATCH_NOTE`, 확정 재전송 시 다른 메모는 409 `MATCH_NOTE_CONFLICT`.
- 위 전이 응답과 관리자 심사 결정 생성 응답(`PUT /api/admin/profile-submissions/{submissionId}/decisions/{id}`)에 `notificationPreviews: []`가 포함된다. 데모 발송기일 때 해당 행동이 만든 알림의 표시용 내용(`demo, template, title, body, values, message`)이 들어가며 수신자 식별값·연락처는 없다.
- `GET /api/work-notes`와 `POST /api/work-notes`는 `subjectType=MATCH_REQUEST`, `subjectId={matchRequestId}`를 지원한다(당사자 이용자·돌보미와 관리자, 그 외 404).
- 화면: `GET /user/match-requests/{id}/work-notes`, `GET /caregiver/match-requests/{id}/work-notes`(당사자가 아니면 404).

## 입금계좌·계좌사본 — ICARE-38

- 본인(USER, 지원 대상자만): `GET /api/user/voucher-account`, `PUT /api/user/voucher-account`(JSON `{bankCode, accountNumber, holderName, expectedRevision}`; 계좌가 없으면 -1, 같은 값 재전송은 새 버전 없이 현재 값, 낡은 revision은 409). 응답 `{revision, account:null | {versionNo, bankCode, maskedAccountNumber, maskedHolderName, consentDocVersion, updatedAt, proof:null | {proofId, proofNo, scanStatus, mediaType, byteSize, createdAt, image}, proofReady}}`. 전체 계좌번호·예금주는 어떤 응답에도 없다.
- 계좌사본: `POST /api/user/voucher-account/proofs`(multipart `file` 1개, CSRF, 같은 파일 재전송은 기존 사본 반환), `POST .../proofs/{proofId}/inspection`(ClamAV 동기 검사, CLEAN 또는 REJECTED), `GET .../proofs/{proofId}/content[?variant=thumbnail|display]`(CLEAN만, 아니면 423 `VOUCHER_PROOF_QUARANTINED|VOUCHER_PROOF_REJECTED`).
- ADMIN 읽기 전용: `GET /api/admin/voucher-accounts/{memberId}`(마스킹 값), `GET /api/admin/voucher-accounts/{memberId}/proofs/{proofId}/content[?variant=]`. 본인 소유가 아닌 사본은 404.
- 모든 응답 `Cache-Control: no-store`. 게이트 순서: USER 역할(403 `ACCESS_DENIED`) → 지원 대상자 `isEligible`(403 `VOUCHER_ACCOUNT_NOT_ELIGIBLE`) → 필수 동의(403 `REQUIRED_CONSENT_MISSING`) → 계좌 동의(403 `VOUCHER_ACCOUNT_CONSENT_REQUIRED`, 항목 코드 `gcare.consent.voucher-account-item-code` 미설정·미등록은 503 `VOUCHER_ACCOUNT_CONSENT_POLICY_UNAVAILABLE`).
- 오류: 400 `INVALID_VOUCHER_BANK_CODE|INVALID_VOUCHER_ACCOUNT_NUMBER|INVALID_VOUCHER_HOLDER_NAME|INVALID_VOUCHER_ACCOUNT_REQUEST|INVALID_VOUCHER_PROOF_MULTIPART|INVALID_VOUCHER_PROOF_VARIANT`와 업로드 검증 코드(`INVALID_CREDENTIAL_FORMAT` 등 자격 증빙과 같음), 409 `VOUCHER_ACCOUNT_REVISION_CONFLICT|VOUCHER_ACCOUNT_REQUIRED|VOUCHER_PROOF_INSPECTION_CLOSED`, 413, 429 `CREDENTIAL_SCANNER_BUSY`, 503 `VOUCHER_PROOF_STORAGE_POLICY_UNAVAILABLE|CREDENTIAL_SCANNER_*|SENSITIVE_DATA_UNAVAILABLE|VOUCHER_ACCOUNT_STORAGE_UNAVAILABLE`.
- 화면: `/user/voucher-account`(USER), `/admin/voucher-accounts`(ADMIN, 회원 식별값 단건 조회). 상세는 [입금계좌 계약 §10](bank-accounts.md#10-구현-결과--icare-38).

## 다건 바우처 청구 — ICARE-39 (구현 v0)

모든 응답은 `Cache-Control: no-store`이며 본인(USER) 전용이다. 쓰기는 CSRF를 요구한다. 상세 정책·개발 가정은 [바우처 청구 §8](voucher-claims.md#8-구현-결과--icare-39).

| 메서드·경로 | 설명 |
| --- | --- |
| `GET /api/user/voucher-claims/claimable?page=&size=&q=&sort=careEndAt,asc\|desc` | 청구 가능한 본인 이용내역. 양측 확정(`CONFIRMED`)·돌봄 종료·본인 후기 완료(`usageFlag=USED`)이고 돌보미가 미활동(`INACTIVE`)으로 등록하지 않았으며 활성 청구가 없는 건만 반환한다. `q`는 돌보미 식별자 부분 검색. 응답은 `items[{matchRequestId,caregiverId,careStartAt,careEndAt,categoryCode,amount,amountRuleId,amountVersion}]`·`total`·`page`·`size`·`maxItemsPerClaim`·`categoryCode`·`unitAmount`(금액 규칙이 없으면 null)·`account{ready,reason}`(`reason`은 `NO_ACCOUNT`·`PROOF_NOT_CLEAN`·null). 계좌 미준비는 목록 조회를 막지 않고 안내만 한다. |
| `POST /api/user/voucher-claims` | 다건 청구 제출. `Idempotency-Key`(소문자 UUID) 필수. 본문 `{"matchRequestIds":[1~50개],"note":{"body","visibility"}?}`. 201과 Location, 같은 키 재전송은 200과 같은 본문. |
| `GET /api/user/voucher-claims?page=&size=&sort=submittedAt,asc\|desc` | 본인 청구 헤더 목록(`items[]`에 명세 없음). |
| `POST /api/user/voucher-claims/{claimId}/cancel` | 본인 `SUBMITTED` 청구 취소(CSRF). 200과 취소된 청구 헤더·명세(`status=CANCELLED`, `cancelledAt`). 이미 취소된 청구에 다시 보내면 200으로 같은 결과(멱등). 취소하면 이용내역을 다시 청구할 수 있고 청구·명세는 이력으로 남는다. 다른 상태는 409 `VOUCHER_CLAIM_NOT_CANCELLABLE`, 타인·없는 청구는 404 `VOUCHER_CLAIM_NOT_FOUND`, 형식 오류는 400 `INVALID_VOUCHER_CLAIM_IDENTIFIER`. |
| `GET /api/user/voucher-claims/{claimId}` | 본인 청구 헤더와 명세(`items[{matchRequestId,caregiverId,careStartAt,careEndAt,categoryCode,amountRuleId,amountVersion,lineAmount}]`). 타인 청구는 404 `VOUCHER_CLAIM_NOT_FOUND`. |

- 헤더 필드: `claimId`·`status`(`SUBMITTED`·`CANCELLED`·`APPROVED`·`REJECTED`·`PAID`, 관리자 전이는 ICARE-40/41)·`cancelledAt`(취소 전 null)·`submittedAt`(epoch ms)·`categoryCode`·`eligibleValidFrom`·`eligibleValidTo`·`eligibleCheckedOn`(제출 시 지원 대상자 스냅샷)·`accountVersionId`(제출 시 입금계좌 버전)·`totalAmount`·`itemCount`.
- 게이트 순서: USER 역할(403 `ACCESS_DENIED`) → 키·본문 형식(400 `INVALID_VOUCHER_CLAIM_REQUEST_KEY|INVALID_VOUCHER_CLAIM_REQUEST`) → 필수 동의(403) → 같은 키 재전송 확인 → 지원 대상자 `isEligible`(Asia/Seoul 오늘, 403 `VOUCHER_CLAIM_NOT_ELIGIBLE`) → 입금계좌 없음 409 `VOUCHER_ACCOUNT_REQUIRED` → 입금계좌 수집 동의 철회 403 `VOUCHER_ACCOUNT_CONSENT_REQUIRED` → CLEAN 계좌사본 없음 409 `VOUCHER_ACCOUNT_PROOF_REQUIRED` → 분류 금액 규칙 없음 409 `VOUCHER_AMOUNT_RULE_MISSING` → 이용내역: 본인 소유가 아니거나 없는 ID 404 `MATCH_REQUEST_NOT_FOUND`, 청구 조건 미충족 409 `VOUCHER_USAGE_NOT_CLAIMABLE`, 이미 활성 청구가 있음 409 `VOUCHER_USAGE_ALREADY_CLAIMED`(활성 청구는 `gcare_voucher_claim_usage_lock`으로 판정, 취소된 청구는 해당 없음; 두 409는 `matchRequestIds`를 함께 반환). 한 건이라도 실패하면 전체를 거절하며 부분 청구는 없다.
- 같은 키에 다른 이용내역 목록·다른 메모를 보내면 409 `VOUCHER_CLAIM_KEY_CONFLICT`.
- 오류 공통: 400 `INVALID_VOUCHER_CLAIM_PAGE|INVALID_VOUCHER_CLAIM_SORT|INVALID_VOUCHER_CLAIM_SEARCH|INVALID_VOUCHER_CLAIM_IDENTIFIER`, 409 `VOUCHER_CLAIM_WRITE_CONFLICT`, 503 `VOUCHER_CLAIM_STORAGE_UNAVAILABLE`.
- 후기 응답의 `voucherClaimEligible`은 같은 청구 가능 규칙(지원 대상자 + 청구 가능 판정 정책: 완료 USED 후기·돌보미 미활동 아님 + 활성 청구 없음)을 따르며 `voucherPolicyConnected`는 true다. 계좌 준비 여부는 반영하지 않는다.
- 화면: `/user/voucher-claims`(USER, 지원 대상자만). 이용자 메뉴에서 "바우처 청구"와 "입금계좌 관리"로 연결한다.
- ADMIN 조회·상태 변경·취소는 ICARE-40/41 범위이며 제공하지 않는다.

## 관리자 바우처 청구 — ICARE-40 (구현 v0)

ADMIN 전용(그 외 역할 403, 비로그인 401)이며 모든 응답은 `Cache-Control: no-store`다. 읽기 전용이라 CSRF가 필요 없다. 정책·개발 가정은 [관리자 청구 문서 §9](admin-voucher-exports.md#9-구현-결과--icare-40-v0).

| 요청 | 설명 |
| --- | --- |
| `GET /api/admin/voucher-claims?status=&submittedFrom=&submittedTo=&memberId=&categoryCode=&q=&sort=submittedAt,desc&page=0&size=20` | 필터는 모두 선택. `submittedFrom`/`submittedTo`는 epoch ms(`[from,to)`), `memberId`는 정확히 일치, `q`는 청구 번호 앞부분. `sort`는 `submittedAt`, `totalAmount`, `itemCount` 중 하나와 `asc` 또는 `desc`, `size` 1~100. 응답 `items[{claimId,memberId,status,submittedAt,categoryCode,itemCount,totalAmount}]`·`total`·`page`·`size`·`summary{claimCount,itemCount,amountSum,byStatus{상태:{claimCount,itemCount,amountSum}}}`(페이지가 아니라 필터 전체 기준, `itemCount`·`amountSum`은 `CANCELLED` 청구를 제외하고 취소분은 `byStatus`에서 확인). `status`는 `SUBMITTED·CANCELLED·APPROVED·REJECTED·PAID`. 잘못된 조건은 400 `INVALID_ADMIN_VOUCHER_CLAIM_SEARCH`. |
| `GET /api/admin/voucher-claims/{claimId}` | 헤더 스냅샷, `items[{matchRequestId,caregiverId,careStartAt,careEndAt,categoryCode,amountRuleId,amountVersion,lineAmount}]`, `account{versionNo,bankCode,maskedAccountNumber,maskedHolderName,consentDocVersion,createdAt,proofs[{proofId,proofNo,scanStatus,mediaType,byteSize,downloadable,downloadUrl}]}`, `decidedAt`, `rejectReason`(복호화, 반려일 때만), `payouts[]`(지급 이력, 유효 기록 `effective=true`), `payout{payoutId,sequenceNo,paidOn,amount,difference}`(유효 기록, 없으면 null), `workNotes{subjectType:"VOUCHER_CLAIM",subjectId}`. `downloadUrl`은 기존 관리자 계좌사본 경로이며 CLEAN만 `downloadable`이다. 계좌번호 전체는 주지 않는다. 형식 오류 400 `INVALID_ADMIN_VOUCHER_CLAIM_ID`, 없으면 404 `VOUCHER_CLAIM_NOT_FOUND`. |
| `GET /api/admin/voucher-claims/export.csv` + 목록과 같은 필터(페이지·정렬 제외) | UTF-8 BOM CSV, 명세 단위 1행(취소 청구 포함, `claimStatus` 열), 수식 방지 처리, 마스킹 계좌값만, 끝에 `paidOn`·`paidAmount`(유효 지급 기록, 없으면 빈 칸). 파일명 `voucher-claims-YYYYMMDD.csv`. 조건 오류 400, 10,000행 초과 413 `VOUCHER_CLAIM_EXPORT_TOO_LARGE`. |

#### 관리자 바우처 청구 처리 (ICARE-40, 임시 결정)

ADMIN 전용, CSRF 필요, 응답 `Cache-Control: no-store`. 규칙은 [바우처 청구 §8.7](voucher-claims.md#87-관리자-승인반려-icare-40)이다.

| 요청 | 설명 |
| --- | --- |
| `POST /api/admin/voucher-claims/{claimId}/approve` | 본문 선택 `{"note":{"body","visibility"}}`. `SUBMITTED→APPROVED`. 200 `{claimId,status,changed,decidedAt,notificationPreviews[]}`. 이미 `APPROVED`면 200 `changed=false`(새 기록·알림 없음). 그 외 상태 409 `VOUCHER_CLAIM_STATE_CONFLICT`. |
| `POST /api/admin/voucher-claims/{claimId}/reject` | 본문 `{"reason":"1~500자 필수","note"?}`. `SUBMITTED→REJECTED`. 사유 없음·초과 400 `INVALID_VOUCHER_CLAIM_REJECTION`. 응답·멱등·충돌 규칙은 승인과 같다. |
| `POST /api/admin/voucher-claims/approvals` | 본문 `{"claimIds":[1~100개, 중복 불가]}`. 200 `{approved,results[{claimId,result,status?}],notificationPreviews[]}`. `result`는 `APPROVED`, `ALREADY_APPROVED`, `CONFLICT`, `NOT_FOUND`. 목록 오류 400 `INVALID_VOUCHER_CLAIM_BULK`. |
| `POST /api/admin/voucher-claims/{claimId}/payouts` | 지급 기록(ICARE-41). `Idempotency-Key` 필수. 본문 `{"paidOn":"yyyy-MM-dd","amount":원,"transferReference"?,"differenceReason"?,"note"?}`. `APPROVED`이면 최초 기록으로 `PAID`가 되며 201, `PAID`이면 정정 기록을 추가해 201(청구는 `PAID` 유지). 응답 `{claimId,status,changed,payout{payoutId,sequenceNo,paidOn,amount,transferReference,differenceReason,actorMemberId,createdAt,supersedesPayoutId,effective},notificationPreviews[]}`. 같은 키·내용 재전송은 200 `changed=false`, 같은 키에 다른 내용은 409 `VOUCHER_PAYOUT_KEY_CONFLICT`. 400 `INVALID_VOUCHER_PAYOUT`·`VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED`·`INVALID_VOUCHER_PAYOUT_REQUEST_KEY`, 상태 불가 409 `VOUCHER_CLAIM_STATE_CONFLICT`. 정책은 [지급 기록 §9](voucher-payouts.md#9-구현-결과--icare-41). |

공통 오류: 형식 오류 400 `INVALID_ADMIN_VOUCHER_CLAIM_ID`, 없는 청구 404 `VOUCHER_CLAIM_NOT_FOUND`, 메모 오류 400 `INVALID_VOUCHER_CLAIM_NOTE`, 동시 쓰기 충돌 409 `VOUCHER_CLAIM_WRITE_CONFLICT`. 사용자 `GET /api/user/voucher-claims/{claimId}`는 `decidedAt`, `rejectReason`(본인 청구, 복호화)을 추가로 돌려주고, 지급이 있으면 `payout{paidOn,amount}`(유효 기록)를 준다. 참조번호·차액 사유는 주지 않는다.

화면: `/admin/voucher-claims`(ADMIN, 관리자 메뉴 "바우처 청구 현황"). 저장소 오류는 503 `VOUCHER_CLAIM_STORAGE_UNAVAILABLE`, 암호 복호화 실패는 503 `SENSITIVE_DATA_UNAVAILABLE`이다.

- 정책 인터페이스와 임시 기준은 [바우처 청구 §8.6](voucher-claims.md#86-정책-인터페이스와-취소재청구)와 [정책 협의 목록](policy-consultation.md)을 따른다.
- ADMIN 조회·승인·반려·지급은 ICARE-40/41 범위이며 이 사용자 API에서는 제공하지 않는다.

## 관심 돌보미 — ICARE-20 (구현 v0)

USER 전용이며 필수 동의가 필요하다(역할 URL 규칙 `/api/user/**`). 응답은 `Cache-Control: no-store`이고 본문에 회원 식별자를 받지 않는다.

| 메서드·경로 | 동작 | 응답 |
|---|---|---|
| `PUT /api/user/favorite-caregivers/{caregiverId}` | 멱등 등록. 현재 승인되고 공개 프로필이 있는 돌보미만 가능 | 200 `{caregiverId, favorite:true}` / 400 `INVALID_CAREGIVER_IDENTIFIER` / 404 `FAVORITE_CAREGIVER_NOT_FOUND`(본인 포함) / 409 `FAVORITE_LIMIT_REACHED`(100명 초과, 개발 가정) |
| `DELETE /api/user/favorite-caregivers/{caregiverId}` | 멱등 해제. 승인이 끝난 돌보미도 해제 가능 | 204 |
| `GET /api/user/favorite-caregivers` | 목록. `q`(식별자 부분 일치), `status`(`AVAILABLE`/`UNAVAILABLE`), `sort`(`createdAt`/`caregiverId` + `,asc|desc`, 기본 `createdAt,desc`), `page`, `size`(1~100) | `{items,total,page,size,limit,savedCount}`; 항목 `{caregiverId, createdAt, status, fields?, approval?}`. `UNAVAILABLE` 항목에는 `fields`·`approval`이 없다 |

- `GET /api/caregivers`의 각 항목에 `favorite`(본인 기준 boolean)가 추가되고 `favoriteOnly=true` 조건으로 관심 돌보미만 조회한다(그 외 값은 400 `INVALID_CAREGIVER_FILTER`). `sort=rating`은 평균 만족도 순이며 평균이 없는 돌보미(후기 3건 미만)는 방향과 관계없이 마지막이다. 관심 돌보미 목록의 `AVAILABLE` 항목에도 `satisfaction`이 포함된다.
- 스키마: `gcare_favorite_caregiver`(`uk_favorite_member_caregiver (member_id, caregiver_id)`), 마이그레이션 `V2__favorite_caregiver.sql`.

## 운영 통계 — ICARE-44/45

ADMIN 전용 읽기 API다(`/api/admin/**` URL ACL + 서비스 역할 검사: 미인증 401, 비ADMIN·위조 principal 403). 모든 응답에 `Cache-Control: no-store`. 지표 정의는 [operational-statistics.md](operational-statistics.md#0-구현된-지표-정의-임시-결정-icare-44), 화면·CSV 계약은 [operational-statistics-screen.md](operational-statistics-screen.md)를 따른다.

공통 query parameter(세 API 동일): `from`, `to`(`yyyy-MM-dd`, Asia/Seoul 일자, 둘 다 포함, 생략 가능), `regionCode`, `careType`(각 64자 이하, 생략 가능). 형식 오류·`from`>`to`·64자 초과는 400 `INVALID_STATISTICS_FILTER`, 저장소 장애는 503 `STATISTICS_STORAGE_UNAVAILABLE`.

| API | 응답 |
| --- | --- |
| `GET /api/admin/statistics/summary` | `{filter:{from,to,regionCode,careType}, metrics:{demandCount,requestCount,approvedRequestCount,approvalRate,confirmedDemandCount,confirmationRate,autoCancelCount,confirmedRequestCount,activityReportCount,activityReportRate,reviewCount,reviewRate,satisfactionScoredCount,averageSatisfaction,voucherClaimCount,voucherClaimAmount,voucherPaidAmount}}`. 비율·평균은 분모가 0이면 `null` |
| `GET /api/admin/statistics/distribution?dimension=region\|careType\|timeBucket` | `{filter, dimension, items:[{key,demandCount,requestCount}]}`. `dimension` 누락·그 외 값은 400. `timeBucket`은 항상 12구간(`00:00-02:00`~`22:00-24:00`), 행이 `gcare.statistics.max-bucket-rows`(기본 100000)를 넘으면 413 `STATISTICS_TOO_LARGE` |
| `GET /api/admin/statistics/export.csv` | `text/csv`, UTF-8 BOM, 수식 주입 방지(선행 `= + - @`에 `'`). 한 파일, 열 `section,key,value,demandCount,requestCount`. `filter` 구역(조건), `summary` 구역(`key`=지표 필드, `value`; 분모 0 비율은 빈 셀), `region`·`careType`·`timeBucket` 구역(`key`, 수요 수, 요청 수; 미지정 키는 `(미지정)`). 화면과 같은 필터·같은 서비스 값을 쓴다 |
