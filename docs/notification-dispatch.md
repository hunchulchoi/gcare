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
   - 동일 업무 이벤트로 인해 동일 수신자에게 중복 메시지가 발송되는 것을 방지하기 위해 [NotificationDispatch](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)에 유일 제약(`UK`)이 걸린 `businessSendKey`를 의무화한다.
   - 스케줄러 배치 재실행, 네트워크 타임아웃, 서버 재시작 등의 상황에서도 동일 `businessSendKey`에 대해서는 두 번째 Dispatch 생성을 DB 레벨에서 원자적으로 차단한다.
3. **발송 단위(Dispatch)와 시도(Attempt)의 체인 분리**:
   - 1건의 업무 알림 의뢰(`NotificationDispatch`) 아래에 1..N건의 실제 통신 시도(`NotificationAttempt`)를 append-only로 연결한다.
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

## 5. 관련 문서 및 교차 참조

- [알림 발송 이력 조회 및 성공·실패 통계 정책 초안 (ICARE-43)](notification-history.md)
- [돌봄 익일 실적·후기 자동 안내 정책 초안 (ICARE-33)](next-day-notices.md)
- [관리자 실적·후기 조회 및 미등록 독려 정책 초안 (ICARE-34)](admin-activity-reviews.md)
- [데이터 모델 — NotificationDispatch / Attempt / AdminAuditLog](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)
- [운영 통계 지표 초안 — 실시간 알림 모니터링 (ICARE-44)](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드)
- [원문 및 PRD 검수 기준 — SFR-09/11/12/14/15/17](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)
