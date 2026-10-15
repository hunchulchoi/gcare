# 알림 발송 이력 조회 및 성공·실패 통계 정책 초안 (ICARE-43, SFR-17)

본 문서는 원문 SFR-17("자동·관리자 발송 이력 조회와 성공/실패 통계") 요구사항에 대응하여 플랫폼의 자동/관리자 알림 발송 이력 추적, 시도별(Attempt) 오류 및 재시도 체인 관리, 성공·실패 통계 집계, 수신자 연락처 마스킹 정책 및 미합의 쟁점을 정의한 **기술 검토 초안**이다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 발송 상태 코드, 이력 스키마, 통계 집계 산식 및 재시도 체인 규약은 개발 착수 및 기술 검토를 위한 **v0 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 발송 배치나 실제 외부 문자/알림톡 업체를 호출하지 않는다.
> - **ICARE-42 선행 갭 명시**: 현재 코드베이스에는 알림 템플릿 작성본(`NotificationTemplateDraft`)과 도메인 이벤트(`NotificationEvent`)의 기본 구조만 존재하며, 실제 통신사/카카오 비즈메시지 연동, 메시지 렌더링 엔진, 발송 큐/워커, `NotificationDispatch` / `NotificationAttempt` 영속화 및 재처리 로직은 **미구현(ICARE-42 진행 중)** 상태다. 본 문서는 향후 ICARE-42 발송 엔진이 제공할 데이터 계약을 전제로 이력 조회 및 통계 요구사항을 사전 정의한다.

---

## 1. 발송 이력 핵심 수용 기준 및 데이터 모델 (v0 계약)

1. **자동 발송(`AUTO`)과 관리자 수동 발송(`ADMIN`)의 엄격한 구분**:
   - 업무 트리거에 의해 자동으로 유발된 발송(매칭 요청 접수, 승인 안내, 확정 알림, [익일 독려](next-day-notices.md) 등)은 `sendMode = 'AUTO'`로 기록한다.
   - 관리자가 화면에서 특정 미등록자를 선택하여 수동 독려한 발송([ICARE-34](admin-activity-reviews.md))이나 수동 공지는 `sendMode = 'ADMIN'`으로 기록하고, 발송을 실행한 관리자 식별자(`actorMemberId`)를 연결한다.
2. **발송 단위(Dispatch)와 개별 시도(Attempt)의 1:N 체인 분리**:
   - **`NotificationDispatch` (업무 발송 의뢰 단위)**:
     - 1건의 업무 목적 알림을 나타내며, `businessSendKey`를 통해 매칭당/사건당 중복 발행을 멱등하게 통제한다.
     - 논리 구조는 [데이터 모델 — NotificationDispatch](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog) 절을 따른다.
   - **`NotificationAttempt` (실제 통신 시도 단위)**:
     - 외부 통신사/카카오 게이트웨이에 실제로 요청을 보낸 개별 시도 기록이다.
     - 최초 발송은 `parentAttemptId = null`, 통신 장애로 인한 재시도는 `parentAttemptId`로 직전 시도를 참조하는 append-only 체인으로 이력을 영구 보존한다.
     - 각 시도별 시각(`requestedAt`, `finishedAt`), 결과(`PENDING`, `SUCCESS`, `FAILURE`), 외부 오류 코드 및 상세 원인(`errorDetail`, `providerResponseRef`)을 투명하게 보존한다.
3. **매칭별 발송 타임라인 추적 (`matchRequestId` 연계)**:
   - 매칭과 관련된 모든 알림(신청, 승인, 확정, 취소, 익일안내, 관리자독려)은 `matchRequestId`를 외래키로 인덱싱하여, 관리자가 특정 매칭의 상세 화면에서 전체 알림 발송 타임라인을 시간순으로 추적할 수 있도록 한다.
4. **수신자 개인정보 보호 및 연락처 마스킹**:
   - 관리자 화면 및 이력 조회 API 응답에서 수신자 전화번호(`recipientPhoneMasked`)는 원칙적으로 가운데 4자리를 마스킹(`010-****-1234`)하여 제공한다.
   - 이력 테이블에 평문 전화번호를 저장하지 않으며, 회원 엔티티(`Member`)의 암호화 저장된 연락처를 발송 직전에만 복호화하여 사용한다.
5. **성공 / 실패 / 재시도 판정 규약**:
   - **최종 성공 (`SUCCESS`)**: 최신 시도(`NotificationAttempt`)의 결과가 `SUCCESS`인 경우.
   - **최종 실패 (`FAILURE`)**: 최신 시도의 결과가 `FAILURE`이며, 최대 재시도 횟수를 초과하였거나 영구적 오류(예: 없는 전화번호)로 재처리가 중단된 경우.
   - **처리 중 / 재시도 대기 (`PENDING`)**: 최초 발송 요청 후 결과를 대기 중이거나 일시적 오류로 재시도 큐에 대기 중인 상태.

---

## 2. 관리자 발송 이력 조회 및 통계 REST API 계약 초안

### 2.1 발송 이력 목록 조회 (`GET /api/admin/notification-dispatches`)
- **설명**: 기간, 발송 모드, 채널, 최종 상태, 매칭 ID 등으로 알림 발송 이력을 페이징 조회한다.
- **인증/인가**: `ADMIN` 역할 필수, CSRF 적용, `Cache-Control: no-store`.
- **조회 조건 (Query Parameters)**:
  - `startDate`, `endDate`: 발송 의뢰 일시 범위 (ISO-8601 Date/DateTime)
  - `sendMode`: 발송 구분 (`ALL`, `AUTO`, `ADMIN`)
  - `channel`: 채널 필터 (`ALL`, `ALIMTALK`, `SMS`, `LMS`)
  - `finalResult`: 최종 결과 (`ALL`, `SUCCESS`, `FAILURE`, `PENDING`)
  - `templateCode`: 알림 템플릿 코드
  - `matchRequestId`: 특정 매칭 식별자 (선택)
  - `recipientKeyword`: 수신자 회원명 검색어
  - `page`, `size`, `sort`: 페이징(기본 20건) 및 정렬 조건
- **응답 DTO 구조 (`AdminNotificationDispatchItemDto`)**:
  ```json
  {
    "items": [
      {
        "dispatchId": "disp-9a8b-1001",
        "businessSendKey": "NEXT_DAY_ACTIVITY_REPORT:mr-9f8a-4b1c",
        "sendMode": "AUTO",
        "channel": "ALIMTALK",
        "templateCode": "TMPL_NEXT_DAY_ACTIVITY",
        "templateVersion": 1,
        "recipientMemberId": "mem-caregiver-01",
        "recipientName": "김*순",
        "recipientPhoneMasked": "010-****-1234",
        "matchRequestId": "mr-9f8a-4b1c",
        "createdAt": "2026-10-15T10:00:00+09:00",
        "finalResult": "SUCCESS",
        "totalAttempts": 2,
        "latestAttemptAt": "2026-10-15T10:05:00+09:00"
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
  ```

### 2.2 발송 단건 상세 및 시도(Attempt) 체인 조회 (`GET /api/admin/notification-dispatches/{id}`)
- **설명**: 특정 발송 의뢰의 상세 정보와 재시도 체인 전체를 조회한다.
- **응답 DTO 구조 (`AdminNotificationDispatchDetailDto`)**:
  ```json
  {
    "dispatchId": "disp-9a8b-1001",
    "businessSendKey": "NEXT_DAY_ACTIVITY_REPORT:mr-9f8a-4b1c",
    "sendMode": "AUTO",
    "channel": "ALIMTALK",
    "templateCode": "TMPL_NEXT_DAY_ACTIVITY",
    "recipientMemberId": "mem-caregiver-01",
    "recipientName": "김*순",
    "recipientPhoneMasked": "010-****-1234",
    "matchRequestId": "mr-9f8a-4b1c",
    "createdAt": "2026-10-15T10:00:00+09:00",
    "finalResult": "SUCCESS",
    "attempts": [
      {
        "attemptId": "att-1001",
        "parentAttemptId": null,
        "attemptNo": 1,
        "channel": "ALIMTALK",
        "result": "FAILURE",
        "errorDetail": "PROVIDER_TIMEOUT: 게이트웨이 응답 시간 초과",
        "providerResponseRef": "REQ_ERR_GATEWAY_TIMEOUT_504",
        "requestedAt": "2026-10-15T10:00:02+09:00",
        "finishedAt": "2026-10-15T10:00:32+09:00"
      },
      {
        "attemptId": "att-1002",
        "parentAttemptId": "att-1001",
        "attemptNo": 2,
        "channel": "SMS",
        "result": "SUCCESS",
        "errorDetail": null,
        "providerResponseRef": "SMS_SUCCESS_MSG_992182",
        "requestedAt": "2026-10-15T10:05:00+09:00",
        "finishedAt": "2026-10-15T10:05:03+09:00"
      }
    ]
  }
  ```

### 2.3 발송 성공·실패 요약 통계 (`GET /api/admin/notification-statistics`)
- **설명**: 지정된 기간(일별/월별) 동안의 발송 통계(총건수, 성공률, 채널별, 오류 원인별 분포)를 집계한다.
- **원천 및 수식**: [운영 통계 초안](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드)과의 정합성 유지.
  - **총 발송 의뢰 건수**: `COUNT(DISTINCT dispatch_id)`
  - **최종 성공률(%)**: `(최종 SUCCESS 건수 * 100.0) / NULLIF(총 의뢰 건수, 0)`
  - **대체 발송(Fallback) 성공률**: 알림톡 1차 실패 후 SMS/LMS로 전환되어 성공한 비율.
  - **실패 원인별 분포**: 외부 통신사 오류 코드 그룹별 건수.

---

## 3. ICARE-42 미구현 경계 및 미합의 쟁점 표

다음 항목은 ICARE-42 알림 발송 엔진 개발 및 공단 정책 협의 과정에서 확정되어야 하는 미합의 쟁점이다. 합의 전까지 임의의 기본값을 운영 규칙으로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 비고 |
| --- | --- | --- | --- |
| **1. ICARE-42 발송 엔진 미구현 경계** | 실제 통신사/카카오 비즈메시지 연동, 템플릿 변수 치환 엔진, 발송 큐/워커의 부재 | - 현재 저장소는 작성본 CRUD 및 `NotificationEvent` 스텁 수준에 머물러 있음.<br>- 실제 발송 엔진 및 `NotificationDispatch` 생성 로직이 완성되기 전까지는 발송 이력 조회가 빈 목록을 반환함.<br>- 단위/통합 테스트는 가짜 통신사 Mock 인터페이스로 검증 필요. | ICARE-42 선행 필수 |
| **2. 자동 재시도 및 채널 Fallback 규칙** | 통신사 장애 또는 수신자 차단 시 자동 재시도 횟수 및 대체 발송 규약 | - 최대 재시도 횟수(예: 3회) 및 백오프 주기(1분, 5분, 15분).<br>- 카카오 알림톡 실패 시 자동으로 SMS/LMS로 대체 발송할지 여부.<br>- 수신자 번호 오류/결번인 경우 즉시 영구 실패 처리하여 비용 낭비 방지. | 공단 알림 예산 및 통신사 계약 조건 |
| **3. 성공 후 동일 businessSendKey 재발송 허용 여부** | 동일 매칭/동일 사건에 대해 이미 성공한 건에 대한 관리자 수동 재발송 허용 여부 | - 원칙: `businessSendKey` 중복으로 인한 이중 발송 방지.<br>- 예외: 이용자가 알림 미수신을 주장하여 관리자가 강제 재발송을 요청할 경우, 새 `dispatchId`를 발행하되 감사 로그(`AdminAuditLog`)에 사유를 남길지 합의 필요. | [ICARE-34](admin-activity-reviews.md) 연계 |
| **4. 통신사 오류 코드 표준화 매핑** | 카카오 비즈메시지 및 통신사별 제각각인 응답 코드를 플랫폼 공통 코드로 정규화 | - 공통 오류 코드셋 정의: `INVALID_PHONE`(번호 오류), `BLOCKED`(수신 거부/스팸 차단), `TIMEOUT`(통신사 응답 지연), `TEMPLATE_MISMATCH`(문안 불일치), `SYSTEM_ERROR`(게이트웨이 장애). | 통계 정확도 확보 |
| **5. 마스킹 해제 권한 및 열람 감사 통제** | 관리자가 장애 대응 또는 민원 처리를 위해 수신자 평문 연락처를 열람할 수 있는 권한 | - 원칙: 화면 및 일반 API에서 마스킹 강제.<br>- 예외: 마스킹 해제 권한이 있는 관리자가 사유를 입력하고 열람할 경우, [AdminAuditLog](data-model.md#922-adminauditlog)에 열람자, 일시, 사유를 의무 기록. | 개인정보보호법 안전성 확보조치 |
| **6. 발송 이력 보존 기간 및 파기 정책** | `NotificationDispatch` 및 `NotificationAttempt` 레코드의 보존 기간 | - 발송 성공/실패 통계 수치는 영구 보존.<br>- 수신자 식별자 및 통신 참조값은 법정 의무 기간(통신비밀보호법 6개월 ~ 1년) 도과 후 비식별화 또는 파기. | 개인정보 처리방침 반영 |

---

## 4. 관련 문서 및 교차 참조

- [데이터 모델 — NotificationDispatch / Attempt / AdminAuditLog](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)
- [돌봄 익일 실적·후기 자동 안내 정책 초안 (ICARE-33)](next-day-notices.md)
- [관리자 실적·후기 조회 및 미등록 독려 정책 초안 (ICARE-34)](admin-activity-reviews.md)
- [운영 통계 지표 초안 — 실시간 알림 모니터링 (ICARE-44)](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드)
- [원문 및 PRD 검수 기준 — SFR-17](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)

---

## 5. 구현 체크포인트 (ICARE-43 조회·통계)

> 본 절은 ICARE-42에서 구현된 `NotificationDispatch` / `NotificationDispatchAttempt`를 기준으로 한 **구현 사실**이다. 위 1~3절의 초안 용어(`sendMode`, `NotificationAttempt`, 마스킹된 수신자 전화번호, `/api/admin/notification-statistics` 등)와 다른 부분은 이 절이 우선한다. 공단 정책 합의를 의미하지 않는다.

- **조회 API**: `GET /api/admin/notification-dispatches`(목록), `/{id}`(Dispatch와 Attempt 타임라인, SMS 대체 발송 연결), `/stats`(통계). 계약은 [REST API](rest-api.md)를 따른다. 모두 ADMIN 전용이며 읽기 전용이다.
- **연락처·본문**: 수신자는 `recipientMemberId`만 노출한다. 연락처와 메시지 본문은 발송 순간 메모리에서만 쓰이고 저장되지 않으므로 이력 화면에도 없다. 초안의 `recipientPhoneMasked`와 평문 열람 권한(쟁점 5)은 연락처 저장 정책이 정해질 때까지 구현하지 않는다.
- **발송 구분**: 현재 Dispatch는 자동 업무 이벤트에서만 생성된다. 관리자 수동 발송 구분(`sendMode`)은 해당 기능이 생길 때 추가한다.
- **집계 기준**:
  - 모든 통계는 목록과 같은 조건(상태, 채널, 이벤트 종류, 기간, 수신자, 업무 키)에 해당하는 Dispatch 집합에 대해 계산한다. 기간은 Dispatch 생성 시각(`createdAt`) 기준이다.
  - Dispatch 수준(`total`, `byStatus`, `byChannel`, `byEventKind`, `byChannelStatus`): Dispatch 행의 현재 상태를 센다. 알림톡 실패 후 만들어진 SMS 대체 발송은 별도 Dispatch이므로 따로 센다. 하나의 업무 이벤트에 대한 최종 성공 여부로 합치지 않는다.
  - Attempt 수준(`attemptsByResult`): 위 Dispatch 집합에 속한 모든 시도 행을 결과(`SENT`/`FAILED`/`NOT_SENT`)별로 센다. 재시도마다 행이 늘어나므로 Dispatch 수와 다르다. `NOT_SENT`는 업체 미설정 등으로 보내지 않은 기록이며 실패 횟수에 넣지 않는다.
  - 성공률 같은 파생 지표는 `SENT`와 `GIVEN_UP`을 종결로 볼지 등 정의가 미합의여서 제공하지 않고 건수만 제공한다. 운영 통계·엑셀(ICARE-44)과 합칠 때 합의된 기준을 따른다.
  - 모든 상태·채널 코드는 0건이어도 0으로 반환한다.
- **데모 발송**: 현재 빌드의 기본 발송기는 데모(`gcare.notification.sender=demo`)이며 실제로 보내지 않는다. 데모 시도는 결과 `DEMO`, Dispatch는 `DEMO_SENT`로 남고 통계에서 실제 성공(`SENT`)과 따로 집계한다. 데모 완료는 성공률 계산에 넣지 않는다. 운영 전에 실제 발송기로 교체해야 하며 교체 후에도 과거 `DEMO` 기록은 그대로 남는다. 미리보기 API는 [REST API](rest-api.md)를 따른다.
- **관리자 화면**: `/admin/notification-dispatches`에서 위 조건으로 서버 조회하고 통계 카드와 상세 타임라인을 보며, 기한이 된 Dispatch를 1회 처리하는 `POST /api/admin/notification-dispatches/process-due`를 확인 후 실행할 수 있다. 자동 스케줄러는 없다.
