# 돌보미 활동·미활동 실적 정책 및 계약 초안 (ICARE-31, SFR-14)

본 문서는 원문 SFR-14("확정 돌봄일 도과 후 매칭별 실적과 최종 활동/미활동 여부를 입력한다") 요구사항을 수용하기 위한 돌보미 실적(`ActivityReport`) 등록·조회 정책, 데이터 모델, REST API 계약 초안 및 미합의 쟁점을 정의한다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 상태 코드, API 경로, 필드 목록 및 제약 조건은 개발 착수 및 기술 검토를 위한 **v0 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 엔드포인트나 임의의 자동 완료 배치를 사전에 구현하지 않으며, 공단 합의 결과에 따라 실적 세부 필드, 수정 기한 및 불일치 중재 규칙을 확정한다.
> - 활동/미활동(`ActivityReport`) 등록 사실만으로 매칭 상태를 임의로 `COMPLETED`로 전이하지 않으며, 이용자의 이용/미이용(`SatisfactionReview`, ICARE-32) 확인과의 관계는 사실 분리 원칙을 준수한다.

---

## 1. 핵심 업무 원칙 및 수용 기준 (v0 계약)

1. **`CONFIRMED` 매칭 한정 연결**:
   - 실적 등록은 반드시 양측 확정 및 원자적 일정 점유가 완료된 `status = 'CONFIRMED'` 매칭 건에 대해서만 허용된다.
   - 신청 대기(`REQUESTED`), 승인 대기(`APPROVED`), 취소(`CANCELLED`) 상태인 매칭에 대한 실적 등록 요청은 `409 Conflict` 또는 `400 Bad Request`로 거절된다.
2. **돌봄 일정 도과 전 등록 차단 (미래 일정 선등록 방지)**:
   - 돌봄 예정 종료 시각(`careEndAt`)이 도과하기 전(즉, `now < careEndAt`)에는 실적을 등록할 수 없다.
   - 일정이 아직 종료되지 않은 상태에서의 등록 시도는 `400 Bad Request`(`CARE_SCHEDULE_NOT_ENDED`)로 즉시 차단한다.
3. **인가 경계 및 본인 작성 보장**:
   - 해당 `MatchRequest`에 배정된 돌보미 본인(`caregiverId` / `reporterMemberId`)만 실적을 등록하고 본인 결과를 조회할 수 있다.
   - 타 돌보미의 매칭이거나 비로그인/일반 이용자의 실적 등록 요청은 `403 Forbidden` 또는 `404 Not Found`(존재 은닉)로 엄격히 차단한다.
4. **1:1 연결 및 중복 제출 차단 (멱등성 보장)**:
   - `ActivityReport`는 `matchRequestId`를 PK(Primary Key이자 FK)로 사용하여 동일 매칭 건에 대해 물리적으로 최대 1행만 존재할 수 있다.
   - 이미 실적이 등록된 건에 대한 추가 등록(POST) 요청은 `409 Conflict`(`ACTIVITY_REPORT_ALREADY_EXISTS`)로 거절하거나, 동일 조건 재전송 시 멱등한 성공 응답을 반환한다.
5. **사실 분리 원칙 (ActivityReport vs SatisfactionReview)**:
   - 돌보미가 보고하는 활동/미활동 사실(`ActivityReport`)과 이용자가 보고하는 이용/미이용 사실([SatisfactionReview](satisfaction-reviews.md))은 별개의 독립된 사실이다.
   - 돌보미가 `ACTIVE`를 보고했다고 해서 자동으로 이용완료(`COMPLETED`)나 바우처 청구 적격으로 확정되지 않으며, 양측 결과의 일치 여부 검증이 선행되어야 한다.

---

## 2. ActivityReport 논리 데이터 모델 초안

상세 논리 매핑은 [데이터 모델 — ActivityReport](data-model.md#36-activityreport--satisfactionreview) 절을 따른다.

| 속성명 | 물리 컬럼명 (후보) | PK/FK | 필수 | 타입 | 설명 및 제약 |
| --- | --- | --- | --- | --- | --- |
| `matchRequestId` | `match_request_id` | PK, FK | Y | VARCHAR(36) | 대상 확정 매칭 식별자 (MatchRequest 참조) |
| `reporterMemberId` | `reporter_member_id` | FK | Y | VARCHAR(36) | 작성 돌보미 회원 식별자 (인증된 로그인 사용자) |
| `activityFlag` | `activity_flag` | | Y | VARCHAR(16) | 활동 여부: `ACTIVE`(정상 활동 수행) \| `INACTIVE`(미활동) |
| `inactiveReasonCode` | `inactive_reason_code` | | C | VARCHAR(32) | 미활동 시 필수 사유 코드 (`activityFlag='INACTIVE'` 시 필수) |
| `actualStartAt` | `actual_start_at` | | N | TIMESTAMPTZ | 실제 돌봄 시작 시각 (제공 시 검증 대상, 미합의) |
| `actualEndAt` | `actual_end_at` | | N | TIMESTAMPTZ | 실제 돌봄 종료 시각 (제공 시 검증 대상, 미합의) |
| `activitySummary` | `activity_summary` | | N | VARCHAR(1000) | 돌봄 활동 요약 / 특이사항 (선택 입력) |
| `checklistJson` | `checklist_json` | | N | TEXT / JSON | 일지 체크리스트 응답 데이터 (벤치마킹 권장 필드, 선택) |
| `reportedAt` | `reported_at` | | Y | TIMESTAMPTZ | 최초 실적 보고 제출 시각 (서버 타임스탬프) |
| `createdAt` | `created_at` | | Y | TIMESTAMPTZ | 레코드 생성 시각 |
| `updatedAt` | `updated_at` | | Y | TIMESTAMPTZ | 레코드 최종 수정 시각 |

> [!NOTE]
> 벤치마킹 자료의 일지 본문 및 체크리스트는 권장 추가 필드이며, 원문 SFR-14의 필수 범위를 넘어 의무 입력으로 강제하지 않는다.

---

## 3. 돌보미 실적 REST API 계약 초안 (v0 제안)

### 3.1 돌보미 실적 등록 (`POST /api/caregiver/match-requests/{id}/activity-report`)

- **설명**: 확정 돌봄 일정이 종료된 후, 담당 돌보미가 활동 또는 미활동 실적을 제출한다.
- **인증/인가**: `CAREGIVER` 역할 필수, 대상 `matchRequestId`의 담당 돌보미 일치 검사, CSRF 토큰 필수.
- **요청 헤더**:
  - `Content-Type: application/json`
  - `X-CSRF-TOKEN: ...`
- **요청 본문 (`ActivityReportRequestDto`)**:
  ```json
  {
    "activityFlag": "ACTIVE",
    "inactiveReasonCode": null,
    "actualStartAt": "2026-10-15T13:00:00+09:00",
    "actualEndAt": "2026-10-15T17:00:00+09:00",
    "activitySummary": "아이 하원 지도 및 실내 놀이 돌봄 정상 진행",
    "checklistJson": "{\"snackGiven\": true, \"homeworkChecked\": true}"
  }
  ```
  *(미활동 제출 시 예시)*
  ```json
  {
    "activityFlag": "INACTIVE",
    "inactiveReasonCode": "USER_NO_SHOW",
    "activitySummary": "돌봄 장소 방문하였으나 연락 두절 및 부재로 진행 불가"
  }
  ```
- **검증 규칙**:
  1. `activityFlag`는 `ACTIVE` 또는 `INACTIVE` 중 하나여야 한다 (누락 시 400).
  2. `activityFlag = 'INACTIVE'`인 경우 `inactiveReasonCode`는 필수이며 사유 코드셋에 포함되어야 한다 (누락 시 400 `INACTIVE_REASON_REQUIRED`).
  3. `matchRequest.status == 'CONFIRMED'`여야 한다 (아닐 경우 409 `MATCH_NOT_CONFIRMED`).
  4. 서버 현재 시각 `now >= matchRequest.careEndAt`이어야 한다 (아닐 경우 400 `CARE_SCHEDULE_NOT_ENDED`).
  5. `matchRequest.caregiverId == currentMember.caregiverId`여야 한다 (불일치 시 404 또는 403).
  6. 이미 해당 매칭의 실적이 등록되어 있는 경우 409 `ACTIVITY_REPORT_ALREADY_EXISTS`.
- **응답 (201 Created)**:
  - `Location: /api/caregiver/match-requests/{id}/activity-report`
  - `Cache-Control: no-store`
  ```json
  {
    "matchRequestId": "mr-9f8a-4b1c",
    "reporterMemberId": "mem-caregiver-01",
    "activityFlag": "ACTIVE",
    "inactiveReasonCode": null,
    "activitySummary": "아이 하원 지도 및 실내 놀이 돌봄 정상 진행",
    "reportedAt": "2026-10-15T18:05:00+09:00",
    "editable": true
  }
  ```

### 3.2 돌보미 실적 단건 조회 (`GET /api/caregiver/match-requests/{id}/activity-report`)

- **설명**: 등록된 실적 내용을 조회한다.
- **인증/인가**: 담당 돌보미 본인 또는 관리자(`ADMIN`).
- **응답 (200 OK)**:
  - `Cache-Control: no-store`
  - 미등록 시 `404 Not Found` (`ACTIVITY_REPORT_NOT_FOUND`).

---

## 4. 미합의 쟁점 및 공단 정책 협의 필요 항목

다음 쟁점은 공단 정책 담당자와의 명시적 합의가 필요한 항목이며, 합의 전까지 임의의 규칙을 확정 사실로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 관련 이슈 |
| --- | --- | --- | --- |
| **1. 실적 세부 필드 필수 여부** | 단순 활동/미활동 플래그 외에 실 활동시간, 일지, 체크리스트 입력을 의무화할 것인지 여부 | 원문 SFR-14는 활동 여부/실적 입력을 요구하나 일지 본문 작성을 강제하지 않음. 과도한 입력 부담 시 실적 등록 지연 우려 vs 바우처 정산 증빙용 상세 기록 필요성 대립. | ICARE-31, ICARE-46 |
| **2. 실적 수정 기한 및 불변성** | 최초 제출 후 내용 수정(PUT)을 허용할 것인지, 허용 시 시한은 언제까지인지 | - 방안 A: 제출 즉시 불변(수정 불가, 오입력 시 관리자 정정).<br>- 방안 B: 돌봄 종료 익일 24:00까지 본인 수정 허용 후 확정.<br>- 방안 C: 이용자 후기 제출 전까지만 수정 허용. | ICARE-31, ICARE-28 |
| **3. 미활동 사유 표준 코드셋** | 돌보미가 '미활동(`INACTIVE`)'을 선택했을 때 제출해야 하는 사유의 분류 체계 | - 이용자 귀책: `USER_NO_SHOW`(이용자 노쇼/연락두절), `USER_REFUSAL`(현장 거부), `USER_PRE_CANCEL`(사전 취소 미반영)<br>- 돌보미 귀책: `CAREGIVER_EMERGENCY`(돌보미 급환/사고), `CAREGIVER_ABSENT`(돌보미 귀책 미출석)<br>- 불가항력: `WEATHER_DISASTER`(천재지변), `HEALTH_EPIDEMIC`(감염병)<br>- 과실/페널티 판정 연계 규칙 합의 필요. | ICARE-31, ICARE-22 |
| **4. 이용결과 불일치 처리 규약** | 돌보미의 실적 보고(`ActivityReport`)와 이용자의 이용 확인(`SatisfactionReview`)이 상충할 때의 업무 진실값 판정 | - 불일치 유형: 돌보미 `ACTIVE` vs 이용자 `UNUSED`(노쇼 주장), 돌보미 `INACTIVE` vs 이용자 `USED`<br>- 판정 규칙: 단순 당사자 일방 진술만으로 바우처 지급/노쇼 확정 불가.<br>- 관리자 중재 개입(`AdminAuditLog`, 증빙 소명 기한) 절차 합의 필수. | ICARE-22, ICARE-31, ICARE-32 |
| **5. 익일 실적 안내(ICARE-33) 경계** | 돌봄 종료 익일까지 실적 미등록 시 알림 발송 기산점 및 발송 정책 | - 원문 SFR-14/15: "돌봄 종료 익일까지 실적/후기 미입력 시 알림 발송"<br>- 기산점: `careEndAt` 당일 자정 기준 익일인지, 종료 시각 + 24시간 경과 시점인지 확정 필요.<br>- 재독려 횟수 및 최종 미입력 시 자동 미활동/미이용 처리 여부. | ICARE-33, ICARE-42 |
| **6. 바우처 청구(ICARE-37~41) 연계** | 실적 등록 완료가 바우처 청구 요건에 미치는 영향 | 바우처 청구는 '돌보미 활동(`ACTIVE`) + 이용자 후기 작성 완료(`completed=true`)'가 모두 충족되어야 가능한지, 일방 지연 시 구제 방안 합의 필요. | ICARE-16, ICARE-37 |

---

## 5. 관련 문서 및 교차 참조

- [데이터 모델 — ActivityReport · SatisfactionReview](data-model.md#36-activityreport--satisfactionreview)
- [사용자 이용·만족도·후기 정책 및 계약 초안](satisfaction-reviews.md)
- [매칭 정책 결정 초안 — 후속 상태 전이 후보](matching-policy-draft.md#3-미합의-항목-및-후속-상태-전이-후보)
- [원문 및 PRD 검수 기준 — SFR-14](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)

---

## 6. 구현 결과 — 본인 수정 (ICARE-31 후속)

`PUT /api/caregiver/match-requests/{id}/activity-report`는 본문 `{activityFlag, inactiveReasonCode, expectedRevision}`으로 본인 실적을 수정하고 200과 갱신된 실적(`reportedAt`·`createdAt`은 유지, `updatedAt` 갱신)을 반환한다. 입력 검증은 등록과 같다.

- 수정 기한: 등록(`createdAt`) 후 7일 이내(`editableUntil`, 포함). 기한 계산은 `ReportEditPolicy` 인터페이스(기본 `DefaultReportEditPolicy`)에 있으며 공단 합의 전 임의 결정이다([정책 협의 §7](policy-consultation.md)).
- 청구 후 수정 금지: 해당 이용내역에 활성 바우처 청구 잠금(`gcare_voucher_claim_usage_lock`)이 있으면 수정할 수 없다. 청구가 취소되어 잠금이 풀리면 기한 안에서 다시 수정할 수 있다.
- 이력: 수정할 때마다 수정 전 값을 추가 전용 이력 테이블에 한 행 보존한다(수정·삭제 API 없음). `revision`은 이력 행 수 + 1이며 최초 등록은 1이다. 이력 행의 `revision_no`는 대체된 판의 번호, `edited_at`·`editor_member_id`는 수정 시각과 수정자다.
- 동시성: 수정은 매칭 행을 잠근 뒤 `expectedRevision`을 현재 `revision`과 비교한다. 다르면 409 `REPORT_REVISION_STALE`이다. 잠금 순서는 등록과 같다.
- 오류: 기한 경과 409 `REPORT_EDIT_CLOSED`, 청구 포함 409 `REPORT_EDIT_LOCKED`(둘 다 해당하면 LOCKED), `expectedRevision` 누락 또는 입력 오류 400, 본인 외 404, 역할 불일치 403.
- 응답 필드: `editable`(기한 이내이고 청구 잠금이 없을 때 true), `editableUntil`(epoch ms), `revision`.
- 화면 `/caregiver/activity-reports`: 기한 이내에는 수정 모드(버튼 "실적 수정", SweetAlert2 확인 후 PUT, 저장 뒤 즉시 재조회)와 수정 가능 기한을 표시하고, 기한 경과·청구 포함이면 읽기 전용이다.
- 이력 테이블 `gcare_activity_report_revision`(마이그레이션 V3). 이력 조회 API·화면은 없다.
- 미검증: 브라우저 검수, 운영 DB에서의 청구 제출과 수정의 동시 실행(수정은 매칭 행 잠금, 청구 제출은 사용 잠금 행 삽입이라 경합 시 청구가 이미 읽은 값을 수정이 바꿀 수 있음).
