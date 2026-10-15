# 사용자 이용·만족도·후기 정책 및 계약 초안 (ICARE-32, SFR-15)

본 문서는 원문 SFR-15("확정 돌봄일 도과 후 이용 여부·만족도·후기 입력과 조회를 제공한다") 요구사항을 수용하기 위한 사용자 후기(`SatisfactionReview`) 등록·조회 정책, 데이터 모델, REST API 계약 초안 및 미합의 쟁점을 정의한다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 상태 코드, API 경로, 필드 목록 및 제약 조건은 개발 착수 및 기술 검토를 위한 **v0 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 엔드포인트나 임의의 자동 완료 배치를 사전에 구현하지 않으며, 공단 합의 결과에 따라 평점 척도, 후기 필수 여부, 수정 기한 및 게시 정책을 확정한다.
> - 이용자의 이용/만족도 보고(`SatisfactionReview`)는 돌보미의 활동 보고([ActivityReport](activity-reports.md), ICARE-31)와 독립적인 사실이며, 한쪽의 제출만으로 매칭 상태를 임의로 `COMPLETED`로 전이하지 않는다.

---

## 1. 핵심 업무 원칙 및 수용 기준 (v0 계약)

1. **`CONFIRMED` 매칭 한정 연결**:
   - 만족도 및 후기 등록은 반드시 양측 확정 및 원자적 일정 점유가 완료된 `status = 'CONFIRMED'` 매칭 건에 대해서만 허용된다.
   - 신청 대기(`REQUESTED`), 승인 대기(`APPROVED`), 취소(`CANCELLED`) 상태인 매칭에 대한 후기 등록 요청은 `409 Conflict` 또는 `400 Bad Request`로 거절된다.
2. **돌봄 일정 도과 후 등록 (`now >= careEndAt`)**:
   - 돌봄 예정 종료 시각(`careEndAt`)이 도과하기 전(즉, `now < careEndAt`)에는 후기를 등록할 수 없다.
   - 일정이 아직 종료되지 않은 상태에서의 등록 시도는 `400 Bad Request`(`CARE_SCHEDULE_NOT_ENDED`)로 즉시 차단한다.
3. **인가 경계 및 본인 작성 보장**:
   - 해당 `MatchRequest`를 신청한 이용자 본인(`demand.userId` / `reviewerMemberId`)만 후기를 등록하고 본인 결과를 조회할 수 있다.
   - 타인의 매칭이거나 비로그인/돌보미의 후기 등록 요청은 `403 Forbidden` 또는 `404 Not Found`(존재 은닉)로 엄격히 차단한다.
4. **1:1 연결 및 중복 제출 차단 (멱등성 보장)**:
   - `SatisfactionReview`는 `matchRequestId`를 PK(Primary Key이자 FK)로 사용하여 동일 매칭 건에 대해 물리적으로 최대 1행만 존재할 수 있다.
   - 이미 후기가 등록된 건에 대한 추가 등록(POST) 요청은 `409 Conflict`(`SATISFACTION_REVIEW_ALREADY_EXISTS`)로 거절하거나, 동일 조건 재전송 시 멱등한 성공 응답을 반환한다.
5. **사실 분리 원칙 (SatisfactionReview vs ActivityReport)**:
   - 이용자가 보고하는 이용/미이용 사실(`SatisfactionReview`)과 돌보미가 보고하는 활동/미활동 사실([ActivityReport](activity-reports.md))은 별개의 독립된 사실이다.
   - 이용자가 `USED`를 보고했다고 해서 자동으로 이용완료(`COMPLETED`)나 바우처 지급 적격으로 확정되지 않으며, 양측 결과의 일치 여부 검증이 선행되어야 한다.
6. **바우처 청구(ICARE-37~41) 연계 전제 조건**:
   - 원문 SFR-15 및 SFR-16에 따라, 바우처 지원 대상 이용자가 바우처를 정산 청구하기 위해서는 후기 작성이 완료(`completed = true`)되어야 한다.
   - 미이용(`usageFlag = 'UNUSED'`)으로 종결되거나 돌보미 실적과 불일치하는 경우 바우처 청구가 차단되며 관리자 중재 절차로 연계된다.

---

## 2. SatisfactionReview 논리 데이터 모델 초안

상세 논리 매핑은 [데이터 모델 — ActivityReport · SatisfactionReview](data-model.md#36-activityreport--satisfactionreview) 절을 따른다.

| 속성명 | 물리 컬럼명 (후보) | PK/FK | 필수 | 타입 | 설명 및 제약 |
| --- | --- | --- | --- | --- | --- |
| `matchRequestId` | `match_request_id` | PK, FK | Y | VARCHAR(36) | 대상 확정 매칭 식별자 (MatchRequest 참조) |
| `reviewerMemberId` | `reviewer_member_id` | FK | Y | VARCHAR(36) | 작성 이용자 회원 식별자 (인증된 로그인 사용자) |
| `caregiverId` | `caregiver_id` | FK | Y | VARCHAR(36) | 대상 돌보미 식별자 (돌보미 프로필 평점 집계용) |
| `usageFlag` | `usage_flag` | | Y | VARCHAR(16) | 실제 이용 여부: `USED`(정상 이용) \| `UNUSED`(미이용) |
| `unusedReasonCode` | `unused_reason_code` | | C | VARCHAR(32) | 미이용 시 필수 사유 코드 (`usageFlag='UNUSED'` 시 필수) |
| `score` | `score` | | C | INTEGER | 만족도 평점 (1~5점 등 척도 미확정, `usageFlag='USED'` 시 필수 후보) |
| `reviewText` | `review_text` | | N | VARCHAR(2000) | 돌봄 이용 후기 본문 (텍스트, 선택/필수 미확정) |
| `completed` | `completed` | | Y | BOOLEAN | 후기 작성 완료 여부 (바우처 청구 전제 조건) |
| `reviewedAt` | `reviewed_at` | | Y | TIMESTAMPTZ | 최초 후기 제출 시각 (서버 타임스탬프) |
| `completedAt` | `completed_at` | | C | TIMESTAMPTZ | 작성완료(`completed=true`) 도달 시각 |
| `createdAt` | `created_at` | | Y | TIMESTAMPTZ | 레코드 생성 시각 |
| `updatedAt` | `updated_at` | | Y | TIMESTAMPTZ | 레코드 최종 수정 시각 |

---

## 3. 사용자 후기 REST API 계약 초안 (v0 제안)

### 3.1 사용자 만족도·후기 등록 (`POST /api/user/match-requests/{id}/satisfaction-review`)

- **설명**: 확정 돌봄 일정이 종료된 후, 해당 매칭의 이용자가 이용 여부, 평점 및 후기를 등록한다.
- **인증/인가**: `USER` 역할 필수, 대상 `matchRequestId`의 신청 이용자(`demand.userId`) 일치 검사, CSRF 토큰 필수.
- **요청 헤더**:
  - `Content-Type: application/json`
  - `X-CSRF-TOKEN: ...`
- **요청 본문 (`SatisfactionReviewRequestDto`)**:
  *(이용 완료 시 예시)*
  ```json
  {
    "usageFlag": "USED",
    "score": 5,
    "reviewText": "시간 약속을 잘 지켜주셨고 아이와 즐겁게 놀아주셔서 매우 만족했습니다.",
    "unusedReasonCode": null
  }
  ```
  *(미이용 시 예시)*
  ```json
  {
    "usageFlag": "UNUSED",
    "score": null,
    "reviewText": "돌보미가 당일 연락 두절되어 서비스를 이용하지 못했습니다.",
    "unusedReasonCode": "CAREGIVER_NO_SHOW"
  }
  ```
- **검증 규칙**:
  1. `usageFlag`는 `USED` 또는 `UNUSED` 중 하나여야 한다 (누락 시 400).
  2. `usageFlag = 'USED'`인 경우 `score`는 유효 범위(예: 1~5점) 내의 정수여야 한다 (누락/범위 초과 시 400 `INVALID_SCORE`).
  3. `usageFlag = 'UNUSED'`인 경우 `unusedReasonCode`는 필수이며 사유 코드셋에 포함되어야 한다 (누락 시 400 `UNUSED_REASON_REQUIRED`).
  4. `matchRequest.status == 'CONFIRMED'`여야 한다 (아닐 경우 409 `MATCH_NOT_CONFIRMED`).
  5. 서버 현재 시각 `now >= matchRequest.careEndAt`이어야 한다 (아닐 경우 400 `CARE_SCHEDULE_NOT_ENDED`).
  6. `demand.userId == currentMember.memberId`여야 한다 (불일치 시 404 또는 403).
  7. 이미 해당 매칭의 후기가 등록되어 있는 경우 409 `SATISFACTION_REVIEW_ALREADY_EXISTS`.
- **응답 (201 Created)**:
  - `Location: /api/user/match-requests/{id}/satisfaction-review`
  - `Cache-Control: no-store`
  ```json
  {
    "matchRequestId": "mr-9f8a-4b1c",
    "reviewerMemberId": "mem-user-01",
    "usageFlag": "USED",
    "score": 5,
    "reviewText": "시간 약속을 잘 지켜주셨고 아이와 즐겁게 놀아주셔서 매우 만족했습니다.",
    "completed": true,
    "reviewedAt": "2026-10-15T18:30:00+09:00",
    "voucherClaimEligible": true
  }
  ```

### 3.2 사용자 후기 본인 조회 (`GET /api/user/match-requests/{id}/satisfaction-review`)

- **설명**: 본인이 작성한 후기 내용을 조회한다.
- **인증/인가**: 신청 이용자 본인 또는 관리자(`ADMIN`).
- **응답 (200 OK)**:
  - `Cache-Control: no-store`
  - 미등록 시 `404 Not Found` (`SATISFACTION_REVIEW_NOT_FOUND`).

---

## 4. 미합의 쟁점 및 공단 정책 협의 필요 항목

다음 쟁점은 공단 정책 담당자와의 명시적 합의가 필요한 항목이며, 합의 전까지 임의의 규칙을 확정 사실로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 관련 이슈 |
| --- | --- | --- | --- |
| **1. 평점 척도 표준화** | 만족도 점수 척도(5점 만점, 10점 만점, 또는 3단계 평가) 확정 | - 5점 척도(1~5점 별점): 모바일 UX 표준이며 이용자 직관성 우수.<br>- 3단계(만족/보통/불만족): 단순 명료하나 세부 변별력 부족.<br>- 항목별 세부 평가(친절도, 시간준수, 전문성) 도입 여부. | ICARE-32, ICARE-35 |
| **2. 텍스트 후기 본문 필수 여부** | 평점 외에 서술형 후기(`reviewText`) 작성을 필수로 강제할 것인지 여부 | 원문은 '만족도·후기 등록'을 명시하나, 텍스트 후기를 강제할 경우 이용자 피로도로 인해 후기 등록 및 바우처 청구가 지연될 우려. 평점만 필수로 하고 서술형은 선택으로 하는 방안 검토 필요. | ICARE-32, ICARE-15 |
| **3. 후기 수정 기한 및 불변성** | 최초 제출 후 후기 수정(PUT)을 허용할 것인지, 허용 시 시한 | - 방안 A: 제출 즉시 확정 및 수정 불가 (평점 조작 방지).<br>- 방안 B: 돌봄 종료 후 7일 이내 또는 바우처 청구 제출 전까지만 수정 허용.<br>- 방안 C: 오입력 시 관리자 정정 절차만 허용. | ICARE-32, ICARE-28 |
| **4. 미이용 사유 표준 코드셋** | 이용자가 '미이용(`UNUSED`)'을 보고할 때의 세부 사유 분류 체계 | - 돌보미 귀책: `CAREGIVER_NO_SHOW`(돌보미 불출석), `CAREGIVER_TARDY_REFUSAL`(과도한 지각으로 거절)<br>- 이용자 사정: `USER_EMERGENCY`(가족 급환/일정취소), `CHILD_ILLNESS`(자녀 질병)<br>- 합의 취소: `MUTUAL_CANCEL`(사전 유선 합의)<br>- 노쇼 제재 및 패널티 부여 기준과 연계 필요. | ICARE-32, ICARE-22 |
| **5. 게시 정책 및 공개 범위** | 이용자가 작성한 후기를 돌보미 공개 프로필에 노출하는 기준 | - 작성자 익명화: 이름 마스킹(`홍*동`), 작성일시 연월만 표시.<br>- 비방/개인정보 노출 방지: 관리자 승인 후 공개 vs 등록 즉시 공개 후 신고 블라인드.<br>- 낮은 평점(1~2점) 후기에 대한 돌보미 소명/답글 권한 부여 여부. | ICARE-32, ICARE-35 |
| **6. 바우처 청구 및 실적 불일치 연계** | `usageFlag = 'UNUSED'` 또는 실적 불일치 시 바우처 처리 기준 | 이용자가 미이용을 주장하거나 돌보미 실적(`ActivityReport`)과 불일치하는 경우, 바우처 지급 청구를 즉시 보류하고 관리자 사실 확인 단계로 전환하는 업무 규약 확정 필요. | ICARE-32, ICARE-37~41 |

---

## 5. 관련 문서 및 교차 참조

- [데이터 모델 — ActivityReport · SatisfactionReview](data-model.md#36-activityreport--satisfactionreview)
- [돌보미 활동·미활동 실적 정책 초안](activity-reports.md)
- [매칭 정책 결정 초안 — 후속 상태 전이 후보](matching-policy-draft.md#3-미합의-항목-및-후속-상태-전이-후보)
- [운영 통계 지표 초안 — 만족도 및 후기 지표](operational-statistics.md#27-만족도-및-후기review-지표-icare-35)
- [원문 및 PRD 검수 기준 — SFR-15](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)

---

## 6. 구현 결과 — 본인 수정 (ICARE-32 후속)

`PUT /api/user/match-requests/{id}/satisfaction-review`는 본문 `{usageFlag, score, unusedReasonCode, reviewText, expectedRevision}`으로 본인 후기를 수정하고 200과 갱신된 후기를 반환한다. 입력 검증은 등록과 같다(점수 1~5 정수).

- 수정 기한: 등록(`createdAt`) 후 7일 이내(`editableUntil`, 포함). 기한 계산은 `ReportEditPolicy` 인터페이스(기본 `DefaultReportEditPolicy`)에 있으며 공단 합의 전 임의 결정이다([정책 협의 §7](policy-consultation.md)).
- 청구 후 수정 금지: 해당 이용내역에 활성 바우처 청구 잠금(`gcare_voucher_claim_usage_lock`)이 있으면 수정할 수 없다. 청구가 취소되어 잠금이 풀리면 기한 안에서 다시 수정할 수 있다.
- 이력: 수정할 때마다 수정 전 값을 추가 전용 이력 테이블에 한 행 보존한다(수정·삭제 API 없음). `revision`은 이력 행 수 + 1이며 최초 등록은 1이다. 이력 행의 `revision_no`는 대체된 판의 번호, `edited_at`·`editor_member_id`는 수정 시각과 수정자다.
- 동시성: 수정은 매칭 행을 잠근 뒤 `expectedRevision`을 현재 `revision`과 비교한다. 다르면 409 `REPORT_REVISION_STALE`이다. 잠금 순서는 등록과 같다.
- 오류: 기한 경과 409 `REPORT_EDIT_CLOSED`, 청구 포함 409 `REPORT_EDIT_LOCKED`(둘 다 해당하면 LOCKED), `expectedRevision` 누락 또는 입력 오류 400, 본인 외 404, 역할 불일치 403.
- 응답 필드: `editable`(기한 이내이고 청구 잠금이 없을 때 true), `editableUntil`(epoch ms), `revision`.
- 후기 본문은 수정 후에도 저장 시 암호화하며, 이력 행에는 수정 전 암호문을 그대로 복사해 보존한다(평문 없음). 이력 복호화 조회 기능은 없다.
- 점수 수정은 평균 만족도 집계([satisfaction-aggregates.md](satisfaction-aggregates.md))에 즉시 반영된다.
- 화면 `/user/satisfaction-reviews`: 기한 이내 수정 모드(버튼 "후기 수정", SweetAlert2 확인 후 PUT, 저장 뒤 즉시 재조회)와 수정 가능 기한 표시.
- 이력 테이블 `gcare_satisfaction_review_revision`(마이그레이션 V3). 미검증: 브라우저 검수, 청구 제출과 수정의 동시 실행.
