# 관리자 실적·후기 통합 조회 및 미등록 독려 정책 계약 초안 (ICARE-34, SFR-12/14/15)

본 문서는 원문 SFR-12(관리자 매칭·돌봄 내역 조회/정정), SFR-14(돌보미 실적 관리), SFR-15(사용자 만족도·후기 관리) 요구사항에 대응하여 관리자가 매칭(`MatchRequest`), 돌보미 활동 실적(`ActivityReport`), 사용자 후기(`SatisfactionReview`)를 통합 조회하고 미등록자를 식별하여 안전하게 독려(안내 재발송)를 수행하기 위한 정책, API 계약 초안 및 미합의 쟁점을 정의한 **기술 검토 초안**이다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 통합 조회 규약, 수동 독려 API 및 쿨다운 정책은 개발 착수 및 기술 검토를 위한 **v0 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 발송 배치나 실제 외부 문자/알림톡 업체를 호출하지 않으며, 실발송 인프라는 [ICARE-42 공통 알림 발송](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)의 경계로만 위임한다.
> - 기존 정책 문서와의 정합성을 위해 [돌보미 활동 실적 초안(ICARE-31)](activity-reports.md), [사용자 후기 초안(ICARE-32)](satisfaction-reviews.md), [익일 자동 안내 초안(ICARE-33)](next-day-notices.md)의 계약과 상태 모델을 준수한다.

---

## 0. 구현 현황 (ICARE-34 체크포인트 1: 조회, 체크포인트 2: 수동 독려 기록)

- 구현: `GET /api/admin/activity-reviews`(ADMIN, `no-store`)와 `/admin/activity-reviews` 화면, 관리자 메뉴 "활동 실적·만족도·후기". 아래 1.2의 `match-activity-reviews` 경로와 `status`/`reportingStatus`/`keyword` 조건은 초안이며, 구현은 더 좁은 `activity-reviews` 경로와 아래 조건을 사용한다.
- 조회 대상: `status = CONFIRMED`이고 `careEndAt <= 서버 현재 시각`인 매칭만. 실적(`ActivityReport`)·후기(`SatisfactionReview`)는 매칭 ID로 대조하며 목록 조회는 데이터를 변경하지 않는다.
- 조건: `activityReport`/`review`(`REGISTERED`|`MISSING`, 생략은 전체), `careEndFrom`/`careEndTo`(epoch ms, `[from,to)`), `q`(이용자 또는 돌보미 식별값 앞부분 일치, LIKE 와일드카드는 이스케이프, 최대 255자), `sort`(`careEndAt|careStartAt`,`asc|desc`, 동률은 matchRequestId 내림차순), `page`(0~1000000), `size`(1~100). 이름 필터는 400 `INVALID_ADMIN_ACTIVITY_REVIEW_FILTER`, 그 밖의 잘못된 값은 400 `INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH`, 저장소 장애는 503 `ACTIVITY_REVIEW_STORAGE_UNAVAILABLE`.
- 응답: `{items,total,page,size,nameSearchAvailable:false}`. item은 matchRequestId·memberId·caregiverId·careStartAt·careEndAt, `activityReport{registered,activityFlag,inactiveReasonCode,reportedAt}`, `satisfactionReview{registered,usageFlag,unusedReasonCode,score,completed,reviewedAt}`, 1.1 매트릭스의 `reportingStatus`다. 후기 본문(암호문 포함)·주소·아이 정보·연락처·이름은 조회하지도 반환하지도 않는다. 후기 상세 열람은 초안에 정의가 없어 미구현이다.
- 화면: TanStack 코어 표(서버 검색·필터·정렬·페이지, debounce, 오래된 응답 무시, 로딩·빈 결과·오류·재시도), "실적 미등록"·"후기 미등록" 빠른 필터(토글, `aria-pressed`), 행 선택(실적과 완료된 후기가 모두 있는 행은 선택 불가)과 "독려 발송" 버튼.
- 독려 발송(체크포인트 2): 선택한 매칭을 SweetAlert2로 확인한 뒤 `POST /api/admin/next-day-notices/reminders`(본문 `{"matchRequestIds":[...]}`, 1~100건, ADMIN+CSRF)를 호출한다. 서버는 `CONFIRMED`이고 돌봄이 끝난 매칭에서 실적이 없으면 돌보미에게 `ACTIVITY_REPORT_REMINDER`, 후기가 완료되지 않았으면 이용자에게 `SATISFACTION_REVIEW_REMINDER` 이벤트를 만든다. 업무 키 `{종류}:{matchRequestId}:MANUAL:{yyyyMMdd}`(Asia/Seoul)가 유니크라 같은 매칭·당사자에게는 하루 1회만 기록한다(**쿨다운은 개발 가정이며 미합의**). 응답의 건수와 건너뜀 사유(`ALREADY_NOTIFIED`, `ALREADY_REGISTERED`, `NOT_ENDED`, `NOT_FOUND_OR_NOT_CONFIRMED`)를 화면에 보이고 종류별 데모 미리보기를 SweetAlert2로 보여준다. 실제 발송은 하지 않는다. 자동 익일 안내([ICARE-33](next-day-notices.md))와는 키가 달라 서로 막지 않는다.

### 남은 작업 (미구현·미합의)

| 항목 | 상태 |
| --- | --- |
| 독려 이벤트 기록 | 구현(위 체크포인트 2). 경로는 2.2절 초안(`.../{id}/prompt`) 대신 일괄 `POST /api/admin/next-day-notices/reminders` 사용 |
| 독려 `AdminAuditLog` 증적, 독려 사유(`promptReason`) 입력, 실발송 | 미구현. 감사 로그 모델과 공통 알림 발송(ICARE-42) 선행 |
| 독려 쿨다운·횟수 상한 | 미합의(3절 1번). 매칭·종류별 하루 1회는 개발 가정으로만 구현. 횟수 상한은 구현하지 않음 |
| 3일·7일 N차 자동 독려 | 원문 범위 외 후보. 구현하지 않음 |
| 자동 익일 안내 이력 표시(3절 5번) | 미구현. 목록에 발송 이력 열 없음 |
| 회원 이름·마스킹 연락처 표시와 이름 검색 | 미구현. 회원 디렉터리 없음(`admin-member-directory.md`) |
| 진술 불일치 중재·후기 블라인드·자동 안내 이력 표시 | 미구현·미합의(3절 2, 3, 5번) |
| 통합 상태 필터(`reportingStatus`) | 미구현. 실적/후기 각각의 등록 여부 필터로 대체 |

### TDD 기록

- RED: `AdminActivityReview*Test` 9건 중 8건 실패(엔드포인트·화면 없음), `npm run test:ui` 108건 중 1건 실패(모듈 없음).
- GREEN/회귀 결과는 체크포인트 커밋 코멘트(Plane)에 기록한다. 실제 브라우저 검증은 미실시(미검증).

---

## 1. 매칭·실적·후기 연결 상태 모델 및 통합 조회 계약 초안

### 1.1 통합 업무 판정 매트릭스
확정 돌봄(`status = 'CONFIRMED'`)이 종료된 건에 대해, 돌보미의 활동 보고와 이용자의 이용 확인 상태 조합은 다음과 같이 분류된다.

| 돌보미 실적 상태 ([ActivityReport](activity-reports.md)) | 사용자 후기 상태 ([SatisfactionReview](satisfaction-reviews.md)) | 통합 업무 판정 상태 | 관리자 독려 가능 대상 | 비고 / 후속 영향 |
| --- | --- | --- | --- | --- |
| 미등록 (`UNREPORTED`) | 미등록 / 미완료 (`UNREVIEWED`) | **양측 미등록** (`BOTH_PENDING`) | 돌보미, 이용자 개별 독려 가능 | 일정 종료 익일 경과 시 양측 독려 대상 |
| 미등록 (`UNREPORTED`) | 등록 완료 (`USED` 또는 `UNUSED`) | **돌보미 실적 대기** (`CAREGIVER_PENDING`) | **돌보미만 가능** (이용자 독려 원천 차단) | 이용자는 이미 제출했으므로 돌보미만 독려 |
| 등록 완료 (`ACTIVE` 또는 `INACTIVE`) | 미등록 / 미완료 (`UNREVIEWED`) | **사용자 후기 대기** (`USER_PENDING`) | **이용자만 가능** (돌보미 독려 원천 차단) | 돌보미는 이미 제출했으므로 이용자만 독려 |
| 정상 활동 (`ACTIVE`) | 정상 이용 (`USED`, `completed=true`) | **정상 완료 일치** (`MATCH_COMPLETED`) | 독려 불가 (종결건) | 바우처 청구 적격 요건 충족 |
| 미활동 (`INACTIVE`) | 미이용 (`UNUSED`, `completed=true`) | **미이용 일치 종결** (`MATCH_UNUSED`) | 독려 불가 (종결건) | 양측 미이용 합의 종결 (바우처 청구 불가) |
| 정상 활동 (`ACTIVE`) | 미이용 (`UNUSED`) | **진술 불일치 분쟁** (`DISPUTED_ACTIVITY`) | 독려 불가 (소명/중재 대상) | 돌보미 활동 vs 이용자 노쇼/미이용 주장, 관리자 중재 개입 필요 |
| 미활동 (`INACTIVE`) | 정상 이용 (`USED`) | **진술 불일치 분쟁** (`DISPUTED_USAGE`) | 독려 불가 (소명/중재 대상) | 실적 오입력 또는 부정수급 의심 건, 관리자 사실 확인 필요 |

### 1.2 관리자 통합 조회 REST API 계약 (`GET /api/admin/match-activity-reviews`)
- **설명**: 확정 매칭 목록과 각 매칭에 연계된 돌보미 실적, 사용자 후기 등록 상태를 통합 페이징 조회한다.
- **인증/인가**: `ADMIN` 역할 필수, CSRF 적용, `Cache-Control: no-store`.
- **조회 조건 (Query Parameters)**:
  - `careStartFrom`, `careStartTo`: 돌봄 일정 기간 (ISO-8601 Date/DateTime)
  - `status`: 매칭 상태 (`CONFIRMED`, `CANCELLED` 등)
  - `reportingStatus`: 실적/후기 보고 상태 필터 (`ALL`, `BOTH_PENDING`, `CAREGIVER_PENDING`, `USER_PENDING`, `MATCH_COMPLETED`, `MATCH_UNUSED`, `DISPUTED`)
  - `caregiverId`, `userId`: 특정 당사자 식별자 필터
  - `keyword`: 돌보미명 또는 이용자명 검색어
  - `page`, `size`, `sort`: 페이징(기본 20건) 및 정렬 조건
- **응답 DTO 구조 (`AdminMatchActivityReviewItemDto`)**:
  ```json
  {
    "items": [
      {
        "matchRequestId": "mr-9f8a-4b1c",
        "matchStatus": "CONFIRMED",
        "caregiver": {
          "caregiverId": "cg-1001",
          "caregiverName": "김*순",
          "phoneMasked": "010-****-1234"
        },
        "user": {
          "userId": "usr-2001",
          "userName": "이*진",
          "phoneMasked": "010-****-5678"
        },
        "schedule": {
          "careStartAt": "2026-10-14T14:00:00+09:00",
          "careEndAt": "2026-10-14T18:00:00+09:00"
        },
        "activityReport": {
          "exists": false,
          "activityFlag": null,
          "reportedAt": null
        },
        "satisfactionReview": {
          "exists": true,
          "usageFlag": "USED",
          "score": 5,
          "completed": true,
          "reviewedAt": "2026-10-14T19:00:00+09:00"
        },
        "reportingStatus": "CAREGIVER_PENDING",
        "canPromptCaregiver": true,
        "canPromptUser": false
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
  ```

---

## 2. 관리자 미등록 독려(Prompt) 발송 정책 및 계약 초안

### 2.1 엄격한 수신자 제한 (미등록 역할 한정 원칙)
- **오발송 및 불필요한 스팸 방지**:
  - 돌보미에게 독려를 발송할 때는 반드시 해당 매칭의 [ActivityReport](activity-reports.md)가 **미등록(`activityReport.exists == false`)** 상태여야 한다. 이미 실적을 제출한 돌보미에게 독려 발송을 시도하면 `400 Bad Request`(`CAREGIVER_ALREADY_REPORTED`)로 즉시 차단한다.
  - 이용자에게 독려를 발송할 때는 반드시 해당 매칭의 [SatisfactionReview](satisfaction-reviews.md)가 **미작성 또는 미완료(`satisfactionReview.completed == false`)** 상태여야 한다. 이미 후기를 작성한 이용자에게 독려 발송을 시도하면 `400 Bad Request`(`USER_ALREADY_REVIEWED`)로 즉시 차단한다.
- **취소 매칭 발송 차단**:
  - 취소된 매칭(`CANCELLED`, 확정 후 취소 포함)에 대한 독려 발송 시도는 `409 Conflict`(`MATCH_CANCELLED_CANNOT_PROMPT`)로 차단한다.

### 2.2 관리자 수동 독려 REST API 계약 (`POST /api/admin/match-activity-reviews/{id}/prompt`)
- **설명**: 관리자가 특정 미등록 당사자(돌보미 또는 이용자)를 지정하여 알림 재발송(독려)을 요청한다.
- **인증/인가**: `ADMIN` 역할 필수, CSRF 필수.
- **요청 헤더**:
  - `Content-Type: application/json`
  - `X-CSRF-TOKEN: ...`
- **요청 본문 (`AdminPromptRequestDto`)**:
  ```json
  {
    "targetRole": "CAREGIVER",
    "promptReason": "돌봄 종료 후 3일 경과 미입력 건에 대한 유선 확인 후 2차 독려"
  }
  ```
  *(또는 `targetRole: "USER"`)*
- **서버 검증 및 처리 흐름**:
  1. 관리자 권한 및 대상 매칭(`matchRequestId`) 존재 검증.
  2. `targetRole`이 `CAREGIVER` 또는 `USER`인지 검증.
  3. `targetRole == 'CAREGIVER'`인 경우: 실적 미등록 여부(`exists == false`) 검증. 이미 등록되어 있으면 400 거절.
  4. `targetRole == 'USER'`인 경우: 후기 미완료 여부(`completed == false`) 검증. 이미 완료되어 있으면 400 거절.
  5. 쿨다운 검사: 최근 24시간 내 동일 관리자 독려가 발송된 이력이 있으면 429 Too Many Requests (`PROMPT_COOLDOWN_ACTIVE`).
  6. [NotificationDispatch](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog) 생성 의뢰 (`sendMode = 'ADMIN'`, `businessSendKey = "ADMIN_PROMPT:{targetRole}:{matchRequestId}:{timestamp}"`).
  7. [AdminAuditLog](data-model.md#922-adminauditlog)에 관리자 회원 ID, 대상 매칭 ID, 발송 역할, 사유(`promptReason`)를 감사 증적으로 원자적 기록.
- **응답 (200 OK)**:
  - `Cache-Control: no-store`
  ```json
  {
    "matchRequestId": "mr-9f8a-4b1c",
    "targetRole": "CAREGIVER",
    "dispatchId": "disp-8b9c-0d1e",
    "promptedAt": "2026-10-15T09:20:00+09:00",
    "status": "DISPATCH_QUEUED"
  }
  ```

---

## 3. 미합의 쟁점 및 공단 정책 협의 필요 항목

다음 쟁점은 시스템 개발 전 공단 정책 담당자와의 명시적인 합의가 선행되어야 하는 미확정 항목이다. 합의 완료 전까지 임의의 기본값을 운영 규칙으로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 비고 |
| --- | --- | --- | --- |
| **1. 관리자 수동 독려 빈도 및 쿨다운(Cooldown)** | 동일 매칭의 동일 당사자에 대해 관리자가 수동 독려를 발송할 수 있는 주기 및 상한 | - **대안 A**: 최소 24시간 쿨다운 적용 (동일인 대상 1일 1회 초과 발송 방지).<br>- **대안 B**: 매칭당 총 독려 횟수 상한(예: 최대 3회) 강제.<br>- 무분별한 스팸 발송으로 인한 회원 이탈 및 민원 방지 대책 필요. | 정보통신망법 준수 |
| **2. 진술 불일치(Dispute) 시 관리자 직권 중재 권한** | 돌보미 `ACTIVE` vs 이용자 `UNUSED` 상충 시 관리자의 최종 종결 권한 범위 | - 관리자가 양측 소명 증빙을 확인한 후 매칭을 `COMPLETED` 또는 `NO_SHOW`로 직권 정정할 수 있는지 여부.<br>- 관리자 직권 정정 시 바우처 지급/환수 연계 기준 및 감사 기록(`AdminAuditLog`) 보존 규약. | ICARE-28 관리자 정정 연계 |
| **3. 후기 본문 블라인드 및 비공개 조치 권한** | 부적절한 후기(욕설, 명예훼손, 개인정보 노출)에 대한 관리자 통제권 | - 관리자가 이용자 후기를 비공개(블라인드) 처리할 수 있는 권한 부여 여부.<br>- 블라인드 처리된 후기의 평점을 돌보미 프로필 누적 평점에서 제외할지 여부. | ICARE-35 연계 |
| **4. 개인정보 마스킹 및 상세 열람 통제** | 관리자 화면에서 당사자 실명, 연락처, 상세주소의 노출 수준 | - 기본 목록: 성명/전화번호 마스킹(`이*진`, `010-****-5678`).<br>- 상세 열람(마스킹 해제) 시 관리자 비밀번호 재확인 또는 열람 사유 입력 의무화 여부. | 개인정보보호법 안전성 확보조치 |
| **5. 자동 익일 안내([ICARE-33](next-day-notices.md)) 이력과의 통합 연계** | 스케줄러 자동 발송 이력과 관리자 수동 독려 이력의 화면 표기 | 관리자 통합 조회 화면에서 자동 익일 안내 발송 여부/시각/결과를 함께 표시하여, 관리자가 불필요하게 중복 독려를 보내지 않도록 지원하는 UI/UX 규약. | ICARE-43 발송 이력 연계 |

---

## 4. 관련 문서 및 교차 참조

- [돌보미 활동·미활동 실적 정책 초안 (ICARE-31)](activity-reports.md)
- [사용자 이용·만족도·후기 정책 초안 (ICARE-32)](satisfaction-reviews.md)
- [돌봄 익일 실적·후기 자동 안내 정책 초안 (ICARE-33)](next-day-notices.md)
- [데이터 모델 — NotificationDispatch / Attempt / AdminAuditLog](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)
- [운영 통계 지표 초안 (ICARE-44)](operational-statistics.md)
- [원문 및 PRD 검수 기준 — SFR-12/14/15](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)

---

## 5. 진술 불일치 표시 (ICARE-34 후속, 임의 결정)

- 돌보미가 미활동(`INACTIVE`)인데 이용자가 이용(`USED`)으로 등록했거나, 돌보미가 활동(`ACTIVE`)인데 이용자가 미이용(`UNUSED`)으로 등록한 매칭을 불일치로 표시한다. 표시 전용이며 상태·정정·청구에 영향을 주지 않는다([정책 협의 §7](policy-consultation.md)).
- `GET /api/admin/activity-reviews`의 각 item에 `mismatch`(boolean)를 추가했다. 조건 `mismatch=true`는 불일치 매칭만, 생략·`false`는 전체다. 그 밖의 값은 400 `INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH`다. 기존 `reportingStatus`의 `DISPUTED_*`와 같은 집합이다.
- 화면: 필터 "진술 불일치"와 표의 "진술 불일치" 열(배지 "불일치").
