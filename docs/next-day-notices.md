# 돌봄 익일 실적·후기 안내 정책 및 발송 계약 초안 (ICARE-33, SFR-14/15)

본 문서는 원문 SFR-14("돌보미 활동 후 익일까지 실적을 입력하지 않은 경우 안내 발송") 및 SFR-15("이용자 돌봄 이용 후 익일까지 후기를 작성하지 않은 경우 만족도/후기 작성 안내") 요구사항에 대응하여 확정 돌봄 익일 돌보미 실적 보고 및 사용자 후기 작성을 독려하는 자동 안내 정책, 멱등 발송 규약, 업무 경계 및 미합의 쟁점을 정의한 **기술 검토 초안**이다.

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 본 문서에 기술된 발송 시각, 복수일 기산점, 재실행 중복 방지 규약은 개발 착수 및 기술 검토를 위한 **v0 정책 초안**이며, **공단과의 공식 운영 정책 합의 완료를 의미하지 않는다**.
> - 가짜 발송 배치나 실제 외부 문자/카카오 알림톡 업체를 호출하지 않으며, 실발송 인프라는 [ICARE-42 공통 알림 발송](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog) 및 공단 승인 템플릿 연계로 위임한다.
> - 기존 실적 및 후기 정책과의 정합성을 위해 [돌보미 활동 실적 초안(ICARE-31)](activity-reports.md) 및 [사용자 후기 초안(ICARE-32)](satisfaction-reviews.md)의 계약과 상태 전이 규칙을 준수한다.

---

## 1. 핵심 수용 기준 및 발송 필터링 규칙 (v0 계약)

1. **`CONFIRMED` 매칭 한정 연결 및 일정 도과 검증**:
   - 익일 안내 대상 매칭은 반드시 양측 최종 확정 및 캘린더 점유가 완료된 `status = 'CONFIRMED'` 매칭이어야 한다.
   - 돌봄 예정 종료 시각(`careEndAt`)이 도과하지 않은 미래 일정이나 진행 중인 일정은 발송 대상에서 원천 배제된다.
2. **취소·거절 건 즉시 제외**:
   - 매칭 전 취소(`REQUESTED` 취소, 돌보미 거절) 건은 물론, 확정 후 취소 신청이 승인/전이된 건([ICARE-27](matching-policy-draft.md#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전))은 안내 발송 대상에서 즉시 제외된다.
3. **기등록 여부 교차 검증 (불필요한 독려 차단)**:
   - **돌보미 실적 안내 대상**: 해당 매칭에 연결된 [ActivityReport](activity-reports.md) 레코드가 **미존재**하는 경우에만 발송한다. 이미 돌보미가 활동/미활동 보고를 제출한 경우 발송 대상에서 제외한다.
   - **사용자 후기 안내 대상**: 해당 매칭에 연결된 [SatisfactionReview](satisfaction-reviews.md) 레코드가 **미존재하거나 작성 미완료(`completed = false`)**인 경우에만 발송한다. 이미 만족도·후기 작성이 완료된 경우 발송 대상에서 제외한다.
4. **당사자별 맞춤형 진입 링크 및 인가 보안**:
   - 돌보미에게는 본인 실적 등록 화면(`/caregiver/match-requests/{id}/activity-report`), 사용자에게는 본인 후기 등록 화면(`/user/match-requests/{id}/satisfaction-review`)으로 연결되는 안전한 상대 경로 링크를 발송한다.
   - 발송 메시지 본문에는 상세주소나 아동 민감정보를 포함하지 않으며, 링크 접속 시 SSO 세션 및 해당 매칭 소유권(돌보미 `caregiverId`, 사용자 `demand.userId`)을 서버에서 반드시 재검증한다. 타인이 링크에 접근할 경우 `403 Forbidden` 또는 `404 Not Found`(존재 은닉)로 차단한다.
5. **멱등성 보장 및 배치 재실행 중복 발송 차단**:
   - [NotificationDispatch](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)의 업무 고유키(`businessSendKey`)를 적용하여 동일 매칭 건에 대해 돌보미 실적 안내와 사용자 후기 안내가 각각 **최대 1회**만 발행되도록 원자적으로 제어한다.
   - 배치 작업이 실패 후 재실행되거나 서버가 재시작되어도 `UK(businessSendKey)` 제약에 의해 중복 Dispatch 생성을 원천 차단한다.

---

## 2. 업무 경계 및 연관 모듈 정의

| 연관 이슈 | 모듈 및 문서 | ICARE-33(익일 안내)과의 업무 경계 |
| --- | --- | --- |
| **ICARE-31** | [돌보미 활동 실적 등록·조회](activity-reports.md) | - 실적 등록/조회 API 및 `ActivityReport` 엔티티 제공.<br>- ICARE-33은 `ActivityReport` 존재 여부(`existsByMatchRequestId`)를 확인하여 미등록 돌보미에게만 독려 발송을 의뢰함. |
| **ICARE-32** | [사용자 만족도·후기 등록·조회](satisfaction-reviews.md) | - 이용 확인/평점/후기 등록 API 및 `SatisfactionReview` 엔티티 제공.<br>- ICARE-33은 후기 작성 완료 여부(`completed=true`)를 확인하여 미작성 이용자에게만 독려 발송을 의뢰함. |
| **ICARE-42** | [공통 알림 발송 및 템플릿 관리](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog) | - 알림톡/SMS 발송 인프라, 템플릿 버전 관리, 통신사/업체 연동 및 재시도(`NotificationAttempt`) 수행.<br>- ICARE-33은 업무 트리거로서 `NotificationDispatch` 생성을 담당하며, 실제 전송 프로토콜 및 외부 업체 통신은 ICARE-42로 위임함. |
| **ICARE-27** | [확정 후 취소 및 변경](matching-policy-draft.md#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전) | - 확정 후 취소된 건은 돌봄이 이행되지 않은 취소 상태이므로, ICARE-33 안내 대상 쿼리에서 실시간 제외 필터링함. |
| **ICARE-44** | [운영 통계 지표](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드) | - 알림 발송 성공/실패 통계 및 모니터링 연계. 안내 발송 성공 여부와 무관하게 매칭 상태 트랜잭션을 격리함. |

---

## 3. 미합의 쟁점 및 공단 정책 협의 필요 항목

다음 쟁점은 공단 정책 담당자와의 명시적 합의가 선행되어야 하는 미확정 항목이다. 합의 전까지 임의의 기본값을 운영 규칙으로 단정하지 않는다.

| 쟁점 구분 | 미합의 핵심 내용 | 대안 및 고려사항 | 비고 |
| --- | --- | --- | --- |
| **1. 복수일(연속/다회차) 돌봄의 '익일' 기산점** | 2일 이상 연속 돌봄 또는 분할 회차 돌봄의 경우 실적/후기 안내 발송 시점 | - **대안 A (일별 발송)**: 매일 돌봄 종료 익일마다 당일 분 실적/후기 독려 발송 (실시간성 우수, 알림 피로도 증가).<br>- **대안 B (최종 종료일 익일 발송)**: 전체 계약 일정의 마지막 날 종료 익일에 통합 1회 발송 (이용자 편의 우수, 앞선 일자 기억 왜곡 우려).<br>- **대안 C (단일 일정 원칙)**: 현재 데이터 모델은 단일 시작/종료(`careStartAt`, `careEndAt`)를 전제하므로, 향후 반복/다회차 모델 도입 시 재합의. | 공단 업무 지침 확인 필요 |
| **2. 익일 발송 시각 및 야간 방해 방지** | 안내 메시지를 발송하는 정확한 시각 및 수신자 방해 차단 기준 | - **대안 A (24시간 경과)**: `careEndAt + 24시간` 경과 시점 발송 (야간 돌봄의 경우 발송 시각도 야간이 되는 부작용).<br>- **대안 B (달력일 오전 고정)**: 돌봄 종료 익일 오전 10:00 KST 일괄 발송 (수신자 확인 용이, 업무시간 준수).<br>- 야간 발송 제한(20:00 ~ 08:00 KST) 및 주말/공휴일 발송 유예 여부 합의 필요. | 정보통신망법 야간광고/안내 규제 검토 |
| **3. 취소·기등록·배치 재실행 간 동시성(Race Condition) 방어** | 스케줄러 배치가 대상을 읽은 직후 당사자가 등록/취소했을 때의 발송 방어 | - 발송 직전 최종 상태 재검증(`status == 'CONFIRMED'` 유지 및 여전히 미등록 상태 확인).<br>- `businessSendKey` 멱등키 선점을 통해 동시 실행 중복 생성 방어.<br>- 알림 발송 처리 중 당사자가 제출 완료한 경우의 멱등 처리 규약. | 멱등 발송 트랜잭션 분리 |
| **4. 미입력 시 재독려(N차 안내) 및 최종 마감** | 익일 1차 안내 후에도 계속 미입력 상태인 경우 후속 처리 | - 3일차 독려, 7일차 최종 마감 안내 등 다회차 독려 스케줄 도입 여부.<br>- 장기 미입력 시 바우처 청구 자격 상실 또는 자동 미활동/미이용 간주 여부. | SFR-14/15 원문 범위 외 추가 합의 대상 |
| **5. 발송 채널 및 실패 시 대체 발송(Fallback)** | 카카오 알림톡 실패 시 SMS 자동 전환 및 비용 정책 | - 알림톡 우선 발송 후 미수신/차단 시 SMS/LMS 대체 발송 여부.<br>- 알림톡 템플릿 공단 사전 승인 문안 확정 필요. | ICARE-42 연계 |

---

## 4. 논리 발송 규약 및 멱등 키(businessSendKey) 설계

### 4.1 멱등 발송 키 생성 규약
중복 발송을 원천 차단하기 위해 `NotificationDispatch`에 유일 제약(`UK`)이 걸리는 `businessSendKey`를 다음과 같이 정의한다.

- **돌보미 실적 안내 키**: `NEXT_DAY_ACTIVITY_REPORT:{matchRequestId}`
- **사용자 후기 안내 키**: `NEXT_DAY_SATISFACTION_REVIEW:{matchRequestId}`

### 4.2 스케줄러 배치 대상 조회 논리 쿼리 (의사 코드)
```sql
-- 1. 돌보미 실적 미등록 안내 대상 추출 (익일 10:00 KST 배치 기준 예시)
SELECT mr.match_request_id, mr.caregiver_id
FROM gcare_match_request mr
WHERE mr.status = 'CONFIRMED'
  AND mr.care_end_at >= :yesterdayStart AND mr.care_end_at < :todayStart
  AND NOT EXISTS (
      SELECT 1 FROM gcare_activity_report ar 
      WHERE ar.match_request_id = mr.match_request_id
  )
  AND NOT EXISTS (
      SELECT 1 FROM gcare_notification_dispatch nd
      WHERE nd.business_send_key = CONCAT('NEXT_DAY_ACTIVITY_REPORT:', mr.match_request_id)
  );

-- 2. 사용자 후기 미작성 안내 대상 추출
SELECT mr.match_request_id, cd.user_id
FROM gcare_match_request mr
JOIN gcare_care_demand_snapshot cd ON mr.demand_snapshot_id = cd.demand_snapshot_id
WHERE mr.status = 'CONFIRMED'
  AND mr.care_end_at >= :yesterdayStart AND mr.care_end_at < :todayStart
  AND NOT EXISTS (
      SELECT 1 FROM gcare_satisfaction_review sr 
      WHERE sr.match_request_id = mr.match_request_id AND sr.completed = true
  )
  AND NOT EXISTS (
      SELECT 1 FROM gcare_notification_dispatch nd
      WHERE nd.business_send_key = CONCAT('NEXT_DAY_SATISFACTION_REVIEW:', mr.match_request_id)
  );
```

### 4.3 트랜잭션 격리 및 장애 복구 원칙
- 대상 조회와 `NotificationDispatch` 생성은 각 매칭 단위로 독립 트랜잭션으로 커밋하여, 일부 매칭의 발송 실패가 전체 배치의 롤백을 유발하지 않도록 격리한다.
- 외부 발송 통신(ICARE-42) 실패 시 `NotificationAttempt`에 실패 이력을 기록하며, 매칭의 업무 상태(`status='CONFIRMED'`)를 변경하거나 롤백하지 않는다.

---

## 5. 구현 현황 (ICARE-33 v0)

아래는 개발 가정에 따른 구현이며 공단 정책 합의 사항이 아니다. 4.1절의 `NEXT_DAY_*` 키 이름은 초안이고 구현은 알림 이벤트 키 형식(`{종류}:{matchRequestId}:NEXT_DAY`)을 쓴다.

| 항목 | 구현 |
| --- | --- |
| 익일 처리 | `POST /api/admin/next-day-notices/process?date=yyyy-MM-dd`(ADMIN, 기본 오늘 Asia/Seoul). 전날 달력일에 돌봄이 끝난 `CONFIRMED` 매칭을 조회하고 매칭마다 현재 상태를 다시 읽어 확인한 뒤 이벤트를 만든다 |
| 대상 | 실적 기록이 없으면 `ACTIVITY_REPORT_REMINDER`(돌보미), 후기가 완료되지 않았으면 `SATISFACTION_REVIEW_REMINDER`(이용자) |
| 업무 키 | `ACTIVITY_REPORT_REMINDER:{matchRequestId}:NEXT_DAY`, `SATISFACTION_REVIEW_REMINDER:{matchRequestId}:NEXT_DAY`. 유니크라 재실행은 새 이벤트를 만들지 않는다 |
| 응답 | 생성·건너뜀 건수(사유별), 종류별 데모 미리보기 |
| 수동 독려 | [관리자 실적·후기 조회](admin-activity-reviews.md)의 "독려 발송"이 `POST /api/admin/next-day-notices/reminders`를 호출. 키 `...:MANUAL:{yyyyMMdd}`로 매칭·종류별 하루 1회 |
| 실발송 | 데모 발송기만 있으며 실제 문자·알림톡은 보내지 않는다. 링크는 `/caregiver/match-requests`, `/user/match-requests` 목록으로 안내 |

정책·운영 결정 대기 (구현하지 않음):
- **발송 시각**: 관리자 API는 호출 시점에 바로 이벤트를 만든다. 익일 10:00 같은 고정 시각, `careEndAt + 24시간` 중 무엇인지는 미합의이며 10:00은 임의 기본값이다.
- **야간 발송 제한**: 21:00~08:00 미룸은 임의 기본값이다. 주말·공휴일 유예는 구현하지 않았다.
- **복수일 기준**: `careEndAt` 날짜를 종료일로 보는 것은 개발 가정이다. 일별 발송과 최종 종료일 발송 중 선택은 미합의다.
- **스케줄러**: 이 빌드에는 스케줄러가 없다. 하루 한 번 위 API를 호출하는 cron은 운영 결정 사항이며 호출 시각·계정·재시도는 정하지 않았다. 호출이 누락되면 `date`를 지정해 다시 호출하면 된다(중복 없음).
- **N차 독려(3일·7일)와 최종 마감**: 원문에 없는 범위 외 후보로 남기고 구현하지 않았다.
- **채널 대체 발송, 템플릿 문안**: ICARE-42/템플릿 관리 범위다.

### 5.1 정책 인터페이스

정책이 합의되지 않은 부분은 인터페이스로 분리하고 임의 기본 구현을 두었다. 협의 결과가 나오면 구현체나 설정값만 바꾼다. 임의 결정 목록은 [정책 협의 항목 §1](policy-consultation.md)에 있다.

| 인터페이스 | 역할 | 기본 구현 | 설정 키 (기본값) |
|---|---|---|---|
| `NextDayNoticeSchedule` | 실행 시각(`nextRunAt`)과 실행 기준일(`runDate`) | `ConfiguredNextDayNoticeSchedule`: 매일 지정 시각, Asia/Seoul | `gcare.notice.next-day.run-time` (`10:00`) |
| `NoticeQuietHours` | 발송 시간대(`allowedAt`, `nextAllowed`) | `ConfiguredNoticeQuietHours`: 시작~종료 구간 발송 금지, 자정을 넘길 수 있음. 시작=종료이면 제한 없음 | `gcare.notice.quiet-hours` (`21:00-08:00`) |
| `NextDayBasisPolicy` | 돌봄 종료 시각이 속하는 안내 기준일 | `DayAfterCareEndBasisPolicy`: 돌봄 종료일(`careEndAt`)의 다음 날 | 없음 |

- 스케줄러는 만들지 않았다. 나중에 스케줄러가 `NextDayNoticeService.runScheduled(now)`를 호출하면 `schedule.runDate(now)` 기준일로 기존 처리 로직을 실행한다(관리자 인증 없음, HTTP로 노출하지 않음). 관리자 처리 API 응답에는 다음 실행 예정 시각 `nextRunAt`이 추가된다.
- 야간 제한은 `ACTIVITY_REPORT_REMINDER`, `SATISFACTION_REVIEW_REMINDER` 발송에만 적용한다. 제한 시간에 발송 대상이 된 전달은 시도 기록과 시도 횟수 없이 `PENDING`으로 돌아가고 `nextAttemptAt`이 제한 종료 시각으로 바뀐다. 다른 알림 종류는 영향이 없다. 설정값이 잘못되면 기본값을 쓴다.
- 이 값들은 합의된 정책이 아니다.

---

## 6. 관련 문서 및 교차 참조

- [돌보미 활동·미활동 실적 정책 초안 (ICARE-31)](activity-reports.md)
- [사용자 이용·만족도·후기 정책 초안 (ICARE-32)](satisfaction-reviews.md)
- [데이터 모델 — NotificationDispatch / Attempt](data-model.md#38-notificationdispatch--notificationattempt--adminauditlog)
- [매칭 정책 결정 초안 — 확정 후 취소 및 기한 처리](matching-policy-draft.md)
- [운영 통계 지표 초안 — 실시간 알림 모니터링](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드)
- [원문 및 PRD 검수 기준 — SFR-14/15](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)
