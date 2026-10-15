# 공통 알림 발송 경로 및 템플릿·멱등성 정책 초안 (ICARE-42, SFR-09/11/12/14/15/17)

본 문서는 원문 SFR-09, 11, 12, 14, 15, 17 전반에 걸친 플랫폼 알림(카카오 알림톡/SMS) 발송 요구사항을 수용하기 위한 공통 발송 파이프라인, 업무 이벤트별 수신자·템플릿·멱등키(`businessSendKey`) 매핑 후보, 트랜잭션 격리(커밋 후 발송) 원칙, 실패/재시도 기록 모델 및 미합의 쟁점을 정의한 **기술 검토 초안**이다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 이벤트 매핑, 템플릿 코드, 멱등키 형식 및 재시도 규약은 개발 착수 및 기술 검토를 위한 **v0 정책 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 발송 배치나 실제 외부 문자/알림톡 통신사 업체를 호출하지 않으며, 실제 통신사 연동은 공단 계약 업체 확정 및 사전 템플릿 승인 후 연결한다.
> - 발송 이력 조회 및 통계에 관한 세부 계약은 [알림 발송 이력 정책 초안(ICARE-43)](notification-history.md)을 준수한다.

---

## 1. 공통 발송 경로 핵심 아키텍처 원칙

1. **상태 변경 성공 후 발송 원칙 (Post-Commit Transactional Outbox)**:
   - 알림 발송은 핵심 업무 상태 전이(매칭 생성, 승인, 확정, 취소 등)의 성공을 전제로 한다.
   - 업무 트랜잭션 내에서 외부 통신사 API를 동기 호출하지 않으며, Spring의 `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` 또는 Transactional Outbox 패턴을 적용한다.
   - 외부 통신 장애나 발송 실패가 비즈니스 트랜잭션의 커밋을 차단하거나 롤백시키지 않도록 발송 인프라를 업무 트랜잭션과 철저히 격리한다.
2. **업무 멱등키(`businessSendKey`) 기반 중복 발송 차단**:
   - 멱등 키는 두 단계다. 이벤트(업무 발생 1건)는 `businessSendKey` UK, 전달(Dispatch)은 (event, 수신자, 채널) 복합 UK이다. 키 규약은 [데이터 모델](data-model.md#키-규약-event--dispatch--attempt-icare-42-구현)을 따른다.
   - 스케줄러 배치 재실행, 네트워크 타임아웃, 서버 재시작 등의 상황에서도 같은 (event, 수신자, 채널)의 두 번째 Dispatch 생성을 DB 레벨에서 원자적으로 차단한다.
3. **발송 단위(Dispatch)와 시도(Attempt)의 체인 분리**:
   - 1건의 전달(`NotificationDispatch`) 아래에 1..N건의 실제 통신 시도(`NotificationDispatchAttempt`)를 append-only로 연결한다.
   - 최초 발송은 `parentAttemptId = null`, 통신 장애로 인한 재시도는 `parentAttemptId`로 직전 시도를 참조하여 오류 원인 및 재처리 이력을 투명하게 보존한다.
4. **링크 보안 및 최소 권한 본인 검증**:
   - 알림 메시지에 포함되는 모든 업무 링크(실적 입력, 후기 작성, 상세주소 확인 등)는 공개 토큰 방식이 아닌 플랫폼 로그인 및 세션을 전제하는 상대 경로를 제공한다.
   - 링크 접속 시 서버에서 현재 로그인 사용자의 식별자 및 역할을 검증하며, 타인 매칭 접근 시 `403 Forbidden` 또는 `404 Not Found`(존재 은닉)로 차단한다.
   - 알림 메시지 본문에는 개인정보 보호를 위해 상세주소, 자녀 주민등록번호 등 민감정보를 절대 포함하지 않는다.

---

## 2. 업무 이벤트별 발송 매핑 규약 후보

플랫폼 주요 업무 도메인에서 발생하는 이벤트와 공통 알림 발송 경로의 매핑 후보는 다음과 같다.

| 업무 도메인 | 유발 이벤트명 (`NotificationEvent`) | 수신 대상 | 발송 모드 | 템플릿 코드 후보 | 멱등키 (`businessSendKey`) 형식 | 수신자 안내 목적 및 포함 링크 | 관련 이슈 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **돌보미 심사** | `CAREGIVER_REVIEW_APPROVED` | 돌보미 | `AUTO` | `TMPL_CAREGIVER_APPROVED` | `REVIEW_APPROVED:{caregiverId}:{version}` | 심사 통과 및 검색 공개 안내 (`/caregiver/profile`) | SFR-09, ICARE-13 |
| **돌보미 심사** | `CAREGIVER_REVIEW_REJECTED` | 돌보미 | `AUTO` | `TMPL_CAREGIVER_REJECTED` | `REVIEW_REJECTED:{caregiverId}:{version}` | 반려 사유 안내 및 서류 보완 요청 (`/caregiver/profile/edit`) | SFR-09, ICARE-13 |
| **승인 만료** | `CAREGIVER_EXPIRY_WARNING` | 돌보미 | `AUTO` | `TMPL_CAREGIVER_EXPIRY_WARN` | `EXPIRY_WARN:{caregiverId}:{expiryDate}` | 자격 만료 30일/7일 전 갱신 안내 (`/caregiver/credentials`) | SFR-09, ICARE-15 |
| **매칭 신청** | `MATCH_REQUEST_CREATED` | 돌보미 | `AUTO` | `TMPL_MATCH_REQUESTED` | `MATCH_REQUESTED:{matchRequestId}` | 신규 돌봄 신청 수신 안내 (`/caregiver/match-requests`) | SFR-11, ICARE-21/25 |
| **돌보미 승인** | `MATCH_CAREGIVER_APPROVED` | 이용자 | `AUTO` | `TMPL_CAREGIVER_APPROVED_NOTI` | `MATCH_APPROVED:{matchRequestId}` | 돌보미 수락 알림 및 돌보미 연락처 안내, 사용자 확정 독려 | SFR-12, ICARE-23 |
| **돌보미 거절** | `MATCH_CAREGIVER_DECLINED` | 이용자 | `AUTO` | `TMPL_CAREGIVER_DECLINED_NOTI` | `MATCH_DECLINED:{matchRequestId}` | 돌보미 거절 알림 및 타 돌보미 재요청 슬롯 반환 안내 | SFR-12, ICARE-23 |
| **양측 최종확정** | `MATCH_CONFIRMED_FINAL` | 이용자 / 돌보미 | `AUTO` | `TMPL_MATCH_CONFIRMED` | `MATCH_CONFIRMED:{targetRole}:{matchRequestId}` | 최종 확정 완료, 일정 점유 및 상세정보/서식 안내 | SFR-12, ICARE-24 |
| **승인 익일안내** | `MATCH_AUTO_EXPIRY_WARNING` | 이용자 | `AUTO` | `TMPL_APPROVE_NEXT_DAY_WARN` | `APPROVE_NEXT_DAY_WARN:{matchRequestId}` | 돌보미 승인 후 익일 미확정 독려 안내 | SFR-12, ICARE-26 |
| **기한 만료취소** | `MATCH_AUTO_CANCELLED` | 이용자 / 돌보미 | `AUTO` | `TMPL_MATCH_AUTO_CANCEL` | `AUTO_CANCEL:{targetRole}:{matchRequestId}` | 3영업일 미확정 자동취소(`AUTO_CANCEL`) 및 슬롯 반환 안내 | SFR-12, ICARE-26 |
| **확정 후 취소** | `MATCH_POST_CONFIRM_CANCELLED` | 상대 당사자 | `AUTO` | `TMPL_MATCH_POST_CANCEL` | `POST_CANCEL:{targetRole}:{matchRequestId}` | 확정 후 취소 발생 및 일정 해제 안내 | SFR-12, ICARE-27 |
| **돌봄 익일독려** | `NEXT_DAY_ACTIVITY_REPORT` | 돌보미 | `AUTO` | `TMPL_NEXT_DAY_ACTIVITY` | `NEXT_DAY_ACTIVITY_REPORT:{matchRequestId}` | 돌봄 종료 익일 실적 미등록 독려 (`/caregiver/match-requests/{id}/activity-report`) | SFR-14, [ICARE-33](next-day-notices.md) |
| **돌봄 익일독려** | `NEXT_DAY_SATISFACTION_REVIEW` | 이용자 | `AUTO` | `TMPL_NEXT_DAY_REVIEW` | `NEXT_DAY_SATISFACTION_REVIEW:{matchRequestId}` | 돌봄 종료 익일 후기 미작성 독려 (`/user/match-requests/{id}/satisfaction-review`) | SFR-15, [ICARE-33](next-day-notices.md) |
| **관리자 수동독려** | `ADMIN_PROMPT_UNREPORTED` | 미등록 당사자 | `ADMIN` | `TMPL_ADMIN_PROMPT_MANUAL` | `ADMIN_PROMPT:{targetRole}:{matchRequestId}:{timestamp}` | 관리자 수동 실적/후기 독려 안내 ([AdminAuditLog](data-model.md#922-adminauditlog) 기록) | SFR-12/14/15, [ICARE-34](admin-activity-reviews.md) |

---

## 3. 실패 처리 및 재시도(Retry) 파이프라인 규약

```
[업무 상태 커밋 완료]
       │
       ▼ (AFTER_COMMIT 이벤트 수신)
[NotificationDispatch 생성] (businessSendKey 중복 검사)
       │
       ├─ 중복 존재 시 ──> [발송 무시 (Idempotent Skip)]
       │
       ▼
[NotificationAttempt #1 생성 (PENDING)]
       │
       ▼
[외부 통신사 게이트웨이 호출 (카카오 알림톡)]
       │
       ├─ 성공 (200 OK) ──> [Attempt #1: SUCCESS] ──> [종료]
       │
       └─ 실패 (타임아웃 / 통신오류)
              │
              ▼
       [Attempt #1: FAILURE 기록 (오류 상세 저장)]
              │
              ▼ (재시도 정책 평가)
       [Fallback 여부 판정: 알림톡 실패 -> SMS 전환 여부]
              │
              ▼ (지수 백오프 대기)
       [NotificationAttempt #2 생성 (parentAttemptId = Attempt #1)]
              │
              ▼
       [통신사 SMS 게이트웨이 호출]
              │
              ├─ 성공 ──> [Attempt #2: SUCCESS] ──> [종료]
              └─ 최종 실패 ──> [Attempt #2: FAILURE] ──> [관리자 알림 장애 모니터링 노출]
```

---

## 4. 미합의 쟁점 및 공단 정책 협의 필요 항목

다음 쟁점은 공단 정책 담당자 및 외부 통신사와의 공식 협의가 선행되어야 하는 미확정 항목이다. 합의 전까지 임의의 기본값을 운영 규칙으로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 비고 |
| --- | --- | --- | --- |
| **1. 외부 발송 대행업체 및 프로토콜 선정** | 카카오 비즈메시지 공식 딜러사 및 SMS 중계사 선정 미확정 | - REST API 기반 연동(CJ올리브네트웍스, NHN Cloud, KT 등) vs DB 연동(Agent 방식).<br>- 공단 전산망 보안 규약(폐쇄망 연계 에이전트 여부) 및 SSL 인증 방식 확인 필요. | 인프라 연계 규격 |
| **2. 카카오 알림톡 사전 템플릿 심사·승인** | 알림톡 발송을 위한 카카오 공식 사전 검수 통과 여부 | - 정보성 메시지만 허용(광고/마케팅 문구 절대 배제).<br>- 고정 텍스트와 가변 변수(`#{변수명}`) 형식 확정 및 승인 템플릿 코드 매핑 필요.<br>- 템플릿 반려 시 수정 절차 및 대체 문안 준비. | 카카오 검수 가이드 준수 |
| **3. SMS/LMS 자동 대체 발송(Fallback) 정책** | 알림톡 수신 불가(카카오톡 미설치, 번호 차단) 시 SMS 전환 규칙 | - 자동 Fallback 허용 시 문자 발송 건당 단가 증가로 인한 예산 문제.<br>- 단문(SMS, 90byte) vs 장문(LMS, 2000byte) 전환 기준 및 글자 수 초과 시 자르기/LMS 승격 정책. | 공단 운영 예산 기준 |
| **4. 자동 재시도 횟수 및 백오프 스케줄** | 통신 장애 시 시스템 재시도 주기 및 상한선 | - 최대 재시도 횟수: 3회 제한 권장.<br>- 재시도 주기: 즉시 1회 -> 5분 후 2회 -> 15분 후 3회 (지수 백오프).<br>- 수신자 번호 오류(결번, 형식 오류) 시 재시도 생략 즉시 영구 실패 처리. | [ICARE-43](notification-history.md) 연계 |
| **5. 야간 발송 제한 및 발송 가능 시간대 규약** | 수신자 방해 방지를 위한 발송 시간 통제 | - 「정보통신망법」 상 야간(20:00 ~ 08:00 KST) 발송 통제 원칙.<br>- 긴급 매칭 승인/취소 등 즉시성이 요구되는 업무 안내의 야간 예외 허용 여부 합의 필요. | 법령 및 민원 방지 |

---

## 6. 구현 체크포인트 (ICARE-42 Dispatch · Attempt · 발송기)

> [!NOTE]
> 아래 재시도 횟수·백오프·대기 시간은 **개발 가정**이며 공단 합의 전 운영 규칙이 아니다. 실제 업체 호출은 구현하지 않았다.

### 6.1 동작

1. 이벤트 저장과 같은 트랜잭션에서 Dispatch를 만든다. 기본 채널은 ALIMTALK 1건이다.
2. `NotificationDispatchService.processDue(now, limit)`가 `PENDING`/`FAILED` 중 `next_attempt_at <= now`인 건을 오래된 순으로 가져온다.
3. 건별로 조건부 UPDATE(`status in (PENDING, FAILED)` 일 때만 `SENDING`)로 선점한다. 갱신 행이 1인 작업자만 발송하므로 동시 작업자가 중복 발송하지 않는다. 선점·결과 기록은 각각 짧은 별도 트랜잭션이며 업체 호출은 트랜잭션 밖에서 한다.
4. 발송기 `NotificationSender`와 연락처 `NotificationContactResolver`는 인터페이스다. 빈이 없으면 기본값이 비활성(fail-closed)이다. 연락처는 발송 직전에만 조회하고 지역 변수로만 사용하며 저장·로그하지 않는다. 업체에는 `dispatchId-attemptNo` 형식의 `requestId`를 멱등 토큰으로 전달할 수 있다.
5. 결과 처리:
   - 발송기 비활성 또는 연락처 출처 미설정: Attempt `NOT_SENT`(`SENDER_DISABLED`/`CONTACT_SOURCE_UNCONFIGURED`) 기록, Dispatch는 `PENDING` 유지, `next_attempt_at = now + disabled-recheck-minutes`, 재시도 횟수 미증가.
   - 연락처 없음: `GIVEN_UP`(`CONTACT_UNAVAILABLE`), 재시도 없음.
   - 성공: `SENT`.
   - 일시 실패(업체 `RETRYABLE_FAILURE` 또는 예외 `SEND_EXCEPTION`): 횟수 증가 후 `max-attempts` 미만이면 `FAILED`와 백오프 대기, 이상이면 `GIVEN_UP`.
   - 영구 실패: 즉시 `GIVEN_UP`.
6. `GIVEN_UP`된 ALIMTALK 건은 `sms-fallback-enabled=true`일 때 같은 트랜잭션에서 SMS Dispatch(`fallback_of_dispatch_id` 연결)를 만든다. 유일 제약으로 1건뿐이다.
7. `SENDING`이 `claim-timeout-minutes`를 넘기면 작업자 중단으로 보고 `FAILED`(`CLAIM_EXPIRED`)로 풀어 다시 시도한다(횟수 미증가). 업체가 `requestId`로 중복 제거하지 않으면 이 경우 중복 발송 가능성이 남는다.
8. 저장하는 업체 메시지는 6자리 이상 숫자열·이메일 형태를 마스킹하고 200자로 자른다. 예외는 클래스 이름만 저장한다.

### 6.2 설정 (`gcare.notification.dispatch.*`, 모두 개발 가정)

| 속성 | 기본 | 의미 |
| --- | --- | --- |
| `channels` | `ALIMTALK` | 이벤트 생성 시 만들 채널(쉼표 구분, `ALIMTALK`/`SMS`) |
| `max-attempts` | `3` | Dispatch당 실제 발송 시도 상한(1~10) |
| `backoff-minutes` | `5,15` | n번째 실패 후 대기 분. 마지막 값 반복 |
| `sms-fallback-enabled` | `false` | ALIMTALK 포기 시 SMS 대체발송 생성 |
| `disabled-recheck-minutes` | `15` | 발송기·연락처 미설정 시 재확인 간격 |
| `claim-timeout-minutes` | `10` | 선점 후 이 시간이 지나면 중단된 작업으로 간주 |

### 6.3 실행 방식

프로젝트에 스케줄러가 없어 `@Scheduled`를 추가하지 않았다. 관리자 전용 `POST /api/admin/notification-dispatches/process-due?limit=50`(CSRF 필요, limit 1~100)이 `processDue`를 1회 실행하고 `claimed/sent/retrying/givenUp/notSent` 건수를 반환한다. 주기 실행은 운영 환경 스케줄러(예: 서버 cron의 관리자 호출, 또는 승인된 `@Scheduled`)로 별도 결정한다.

- 야간 제한(ICARE-33): `ACTIVITY_REPORT_REMINDER`, `SATISFACTION_REVIEW_REMINDER`는 `gcare.notice.quiet-hours`(기본 `21:00-08:00`, 임의 기본값) 동안 발송하지 않고 시도 횟수 없이 제한 종료 시각으로 미룬다. [익일 안내 §5.1](next-day-notices.md)

### 6.4 남은 일 · 합의 필요

- 업체·프로토콜·템플릿 승인 후 `NotificationSender` 구현, 연락처 출처 확정 후 `NotificationContactResolver` 구현(둘 다 미결정).
- 템플릿 변수 치환: 템플릿 스냅샷에 확정된 변수 문법과 승인 템플릿 참조가 없어 구현하지 않았다. Dispatch에는 템플릿 코드·버전을 아직 저장하지 않는다.
- 주기 실행 방식, 야간 발송 제한, 재시도·백오프·대체발송 값의 공단 합의.
- Dispatch/Attempt 관리자 조회·마스킹 API와 통계는 [ICARE-43](notification-history.md)에서 다룬다.
- 운영 DB 확정 후 `FOR UPDATE SKIP LOCKED` 등 DB별 최적화와 다중 노드 동시성 검증, 스키마 마이그레이션.
- 이벤트 생산자는 현재 심사 결정뿐이며 다른 업무 이벤트 매핑(2절)은 후보이다.

### 6.5 TDD 기록

`NotificationDispatchServiceTest` 12건. RED: 신규 클래스 없음으로 컴파일 실패. GREEN: 12건 통과(동시 ensure 8스레드 1건, 동시 processDue 6스레드 발송 1회, 재시도 3회 후 포기/Dispatch 1·Attempt 3, 비활성 기본값, SMS 대체 1건, 연락처·번호 미저장, 선점 만료, 관리자·CSRF 엔드포인트).

## 7. 관련 문서 및 교차 참조

- [알림 발송 이력 조회 및 성공·실패 통계 정책 초안 (ICARE-43)](notification-history.md)
- [돌봄 익일 실적·후기 자동 안내 정책 초안 (ICARE-33)](next-day-notices.md)
- [관리자 실적·후기 조회 및 미등록 독려 정책 초안 (ICARE-34)](admin-activity-reviews.md)
- [데이터 모델 — NotificationDispatch / Attempt / AdminAuditLog](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)
- [운영 통계 지표 초안 — 실시간 알림 모니터링 (ICARE-44)](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드)
- [원문 및 PRD 검수 기준 — SFR-09/11/12/14/15/17](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)

## 8. 데모 알림 표시와 매칭 이벤트 (ICARE-42)

사용자 결정(2026-10-15): 발송은 인터페이스(`NotificationSender`)로 남기고, 현재는 업무 행동 직후 알림 내용을 SweetAlert2 대화상자("데모 버전입니다 — 실제로 발송되지 않습니다")로 보여준다. 실제 발송은 하지 않는다.

- **응답 필드**: 알림 이벤트를 만드는 행동의 응답에 `notificationPreviews` 배열을 추가한다. 항목은 관리자 미리보기와 같은 생성 로직(`NotificationDispatchHistoryService.content`)으로 만든 `demo, template, title, body, values{eventKind, channel, recipientRole, linkPath}, message`이며 수신자 식별값·dispatchId·연락처·주소를 넣지 않는다. 발송기가 데모(`gcare.notification.sender=demo`, 기본)일 때만 채우고 아니면 빈 배열이다. 이벤트 기록은 발송기와 무관하게 항상 남는다. 재전송(replay)은 새 알림을 만들지 않으므로 빈 배열이다.
- **심사 결정**: `PUT /api/admin/profile-submissions/{submissionId}/decisions/{id}`의 생성 응답에 돌보미에게 가는 `REVIEW_ITEM_DECIDED` 미리보기를 싣고, 심사 결정 화면이 저장 뒤 `showDemoNotification`으로 보여준다.
- **매칭 전이**: 같은 트랜잭션에서 아웃박스 이벤트(`NotificationEventRepository.insert`)를 만든다. 업무 키는 `MATCH_<STAGE>:<matchEventId>`(전이마다 만들어지는 MatchEvent id)이고 유니크다. 응답에는 상대방에게 가는 내용의 미리보기만 싣는다.

| 전이 | 이벤트 종류 | 수신자 | `businessSendKey` | 응답 미리보기 |
| --- | --- | --- | --- | --- |
| 신청 생성 | `MATCH_REQUESTED` | 대상 돌보미 | `MATCH_REQUESTED:{matchEventId}` | 돌보미용 |
| 돌보미 승인 | `MATCH_APPROVED` | 이용자 | `MATCH_APPROVED:{matchEventId}` | 이용자용 |
| 돌보미 거절 | `MATCH_DECLINED` | 이용자 | `MATCH_DECLINED:{matchEventId}` | 이용자용 |
| 한쪽 확정 | `MATCH_CONFIRMED` | 상대 당사자 | `MATCH_CONFIRMED:{matchEventId}` | 상대방용 |
| 마지막 확정(양측 확정 완료) | `MATCH_CONFIRMED` | 확정한 본인 | `MATCH_CONFIRMED:{matchEventId}:FINAL` | 없음 |

승인 만료 안내(ICARE-15)는 관리자가 `POST /api/admin/review-expiries/notices`로 기록하며 `REVIEW_EXPIRY_NOTICE` 이벤트의 업무 키는 `REVIEW_EXPIRY_NOTICE:{memberId}:{validTo}`(수신자 돌보미, 같은 만료일 1회, 응답 미리보기는 배치당 1건)이다. 자동(예약) 발송은 스케줄러가 없어 제외한다.

익일 실적·후기 안내(ICARE-33)는 이벤트 `ACTIVITY_REPORT_REMINDER`(수신자 돌보미)와 `SATISFACTION_REVIEW_REMINDER`(수신자 이용자)를 매칭 단위로 만든다. 익일 처리 `POST /api/admin/next-day-notices/process`의 업무 키는 `{종류}:{matchRequestId}:NEXT_DAY`, 관리자 수동 독려 `POST /api/admin/next-day-notices/reminders`(ICARE-34 화면)의 업무 키는 `{종류}:{matchRequestId}:MANUAL:{yyyyMMdd}`(Asia/Seoul 날짜)이다. 키는 유니크이므로 재실행·반복 제출은 새 이벤트를 만들지 않고 `ALREADY_NOTIFIED`로 집계한다. 응답 미리보기는 종류별 1건이다. 자동 호출을 위한 스케줄러는 없으며 운영 cron이 하루 한 번 호출하는 방식은 운영 정책 결정 사항이다.

바우처 청구 처리(ICARE-40/41)는 청구자에게 가는 이벤트를 같은 트랜잭션에서 만든다. 상태 전이마다 한 번이며 업무 키가 유니크이므로 재전송은 새 이벤트를 만들지 않는다. 지급 정정은 알림을 만들지 않는다(정책 협의 목록 §2).

| 처리 | 이벤트 종류 | 수신자 | `businessSendKey` | 응답 미리보기 |
| --- | --- | --- | --- | --- |
| 청구 승인 | `VOUCHER_CLAIM_APPROVED` | 청구자 | `VOUCHER_CLAIM_APPROVED:{claimId}` | 이용자용 |
| 청구 반려 | `VOUCHER_CLAIM_REJECTED` | 청구자 | `VOUCHER_CLAIM_REJECTED:{claimId}` | 이용자용 |
| 지급 기록(최초) | `VOUCHER_CLAIM_PAID` | 청구자 | `VOUCHER_CLAIM_PAID:{claimId}` | 이용자용 |

일괄 승인의 응답 미리보기는 1건이다. 이 이벤트의 `NotificationEvent.voucher_claim_id`에 청구 id가 들어간다(신규 nullable 열, 운영 마이그레이션 필요).

관리자 매칭 취소(ICARE-28)는 `POST /api/admin/match-requests/{id}/cancel`이 취소 MatchEvent 한 건에 대해 양측에게 가는 이벤트를 같은 트랜잭션에서 만든다. 수신자별 업무 키가 달라 재전송은 새 이벤트를 만들지 않고, 응답 미리보기는 이용자용·돌보미용 2건이다(재전송은 빈 배열).

| 전이 | 이벤트 종류 | 수신자 | `businessSendKey` | 응답 미리보기 |
| --- | --- | --- | --- | --- |
| 관리자 취소 | `MATCH_ADMIN_CANCELLED` | 이용자 | `MATCH_ADMIN_CANCELLED:{matchEventId}:USER` | 이용자용 |
| 관리자 취소 | `MATCH_ADMIN_CANCELLED` | 대상 돌보미 | `MATCH_ADMIN_CANCELLED:{matchEventId}:CAREGIVER` | 돌보미용 |

확정 마감·자동 취소(ICARE-26)와 확정 후 취소(ICARE-27)는 같은 방식으로 이벤트를 만든다. 업무 키가 유니크이므로 재실행·재전송은 새 이벤트를 만들지 않는다. 확정 안내는 승인 다음 날 아직 확정하지 않은 쪽에만 만들고 요청·쪽당 1회다. 야간 제한은 아직 적용하지 않는다(미결).

| 처리 | 이벤트 종류 | 수신자 | `businessSendKey` | 응답 미리보기 |
| --- | --- | --- | --- | --- |
| 익일 확정 안내 | `MATCH_CONFIRM_REMINDER` | 미확정 이용자 / 돌보미 | `MATCH_CONFIRM_REMINDER:{matchRequestId}:USER\|CAREGIVER` | 실행 응답에 종류·쪽별 1건 |
| 자동 취소 | `MATCH_AUTO_CANCELLED` | 이용자 | `MATCH_AUTO_CANCELLED:{matchEventId}:USER` | 실행 응답에 쪽별 1건 |
| 자동 취소 | `MATCH_AUTO_CANCELLED` | 대상 돌보미 | `MATCH_AUTO_CANCELLED:{matchEventId}:CAREGIVER` | 실행 응답에 쪽별 1건 |
| 확정 후 취소(이용자/돌보미) | `MATCH_CONFIRMED_CANCELLED` | 상대 당사자 | `MATCH_CONFIRMED_CANCELLED:{matchEventId}` | 상대방용 |

관리자가 확정 신청을 취소하면 위 관리자 취소 이벤트 2건이 만들어진다. 이용자의 REQUESTED 취소 알림은 아직 만들지 않는다(정책 미합의, 2절 후보 표 참조). `NotificationEvent`의 `review_decision_id`는 심사 이벤트에만 값이 있고(null 허용, 유니크는 업무 키가 담당), 매칭 이벤트는 `match_request_id`, `match_event_id`를 가진다. 이벤트 목록 API는 심사 결정을 외부 조인하여 매칭 이벤트도 함께 조회한다(`businessEventId`는 결정 id 또는 매칭 이벤트 id). 운영 스키마는 DB 확정 후 승인된 마이그레이션으로 만든다.
