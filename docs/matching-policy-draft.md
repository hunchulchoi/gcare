# 아이돌봄 매칭 정책 결정 초안

매칭 구현에 필요한 확정 순서, 요청 제한, 공개 시점, 취소와 기한 처리를 공단 정책 담당자와 구현 담당자가 결정하기 위한 초안이다. 아래의 전이·코드·검사 방식은 제안이며 운영 합의나 구현 완료를 뜻하지 않는다. 합의 결과는 관련 Plane 이슈에 버전과 적용 대상을 남긴다.

## 구현된 돌봄 수요 사본 전제

매칭 요청(`MatchRequest`) 설계와 검토는 다음 구현 완료된 데이터 모델 및 API/화면 계약을 전제로 한다.

* **사본 엔티티 참조**: `MatchRequest.demandSnapshotId`는 이미 구현된 불변 사본인 `CareDemandSnapshot` 및 연결된 `DemandChildSnapshot`을 가리킨다. 원천 수요(`CareDemand`)나 가변 자녀(`Child`/`DemandChild`)를 직접 참조하지 않고 불변 사본을 기준으로 매칭 조건을 고정한다. 상세 논리 모델 정의는 [데이터 모델](data-model.md#caredemandsnapshot-제출요청-시점-불변)을 따른다.
* **사본 생성 시점**: 돌봄 수요 등록·수정 시 `writeStatus = COMPLETE` 저장 시점에 같은 서비스 트랜잭션에서 불변 사본이 생성된다(`DRAFT`에는 생성하지 않음). 상세 생성 계약은 [수요 API 계약 — COMPLETE 불변 사본](care-demands.md#complete-불변-사본--icare-17-슬라이스-a)에 기록되어 있다.
* **조회 REST 및 화면 범위**: 현재 구현된 사본 조회 API(`GET /api/care-demands/{demandId}/snapshots?page&size`, `GET .../{snapshotId}`) 및 사용자 화면(`/user/care-demands/{demandId}/snapshots`)은 **본인 USER의 비민감 정보 열람**(일반 조건, 자녀 3종 `gender`/`relation`/`birthYearMonth`)으로 한정된다. 상세주소, 주소 암호문, 아이 상세 민감정보는 응답과 화면에서 완전히 배제된다. 상세 명세는 [REST API 명세](rest-api.md#본인-돌봄-수요-불변-사본-조회--icare-17-슬라이스-b-구현됨) 및 [본인 사본 이력 화면 계약](care-demands.md#본인-사본-이력-화면-계약--icare-17)을 따른다.
* **미합의·부분 착수 경계**: 돌보미에 대한 사본 공개 시점, 상호 확정 순서 및 최종 확정 후 상세주소/민감정보 공개·회수 정책은 **여전히 미합의**다. 동일 자녀·동일 일정 최대 3명 요청은 아래 **구현 가정 v0**로 개발 착수하며, 공단 최종 합의와 다를 수 있다.

## 원문에서 정한 동작

[원문 SFR11과 SFR12](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/d9e539c7-f284-4393-b214-c941324b7e5a/)는 다음 동작을 요구한다. [PRD](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)의 SFR01부터 SFR17까지를 구현 범위로 유지한다.

| 구분 | 원문 요구 |
| --- | --- |
| 검색 | 관리자 승인 완료 돌보미를 노출하고 신청 일정에 확정 돌봄이 있는 인력은 제외한다 |
| 신청 | 최종 확정 전 동일 자녀·동일 일정에 최대 3명의 돌보미에게 요청한다. 확정 후 신규 요청을 제한한다 |
| 돌보미 승인 | 돌보미가 받은 요청을 승인하거나 취소한다. 승인하면 사용자에게 돌보미 전화번호를 안내한다 |
| 사용자 확정 | 사용자가 돌보미가 승인한 요청을 확정한다 |
| 돌보미 최종 확정 | 협의 후 최종 확정하고 일정에 반영한다. 사용자 연락처·계약 서식 안내와 해당 돌봄·아이 상세정보 접근을 제공한다 |
| 미확정 처리 | 돌보미 승인 후 익일까지 미확정이면 확정 안내, 3영업일 내 미확정이면 자동 취소 안내를 제공한다 |
| 관리자 | 신청·승인·취소·확정 내역을 조회하고 정정한다 |

프로필의 관리자 심사 승인과 돌봄 요청의 돌보미 승인은 서로 다른 동작이다. 심사 항목의 APPROVE 한 건으로 회원의 검색 자격을 확정하지 않는다. 필수 심사 집합·유효기간·승인 공개본은 별도 정책으로 연결해야 한다.

## 확정 순서 결정

사용자 확정 후 돌보미 최종 확정을 진행하는 순서를 제안한다. 원문은 두 기능을 요구하지만 순서를 명시하지 않아 선택이 필요하다. 순서와 무관하게 양측 증거를 모으는 방식도 비교 대상이다.

| 선택 | 사용자 확정 전 돌보미 최종 확정 | 사용자 확정 후 상태 | 일정과 상세정보 공개 시점 |
| --- | --- | --- | --- |
| 사용자 다음 돌보미 | 허용하지 않는다 | 돌보미 최종 확정 대기 | 돌보미 최종 확정까지 완료된 때 |
| 순서 없이 양측 증거 | 사용자 확정 증거가 없어도 돌보미 증거를 기록한다 | 상대 증거가 없으면 대기 | 두 증거가 모두 기록된 때 |

두 방식 모두 확정 증거의 주체·시각·당시 조건 사본을 보존하는 안이다. 사용자의 중간 확정만으로 CONFIRMED 상태나 민감정보 접근을 만들지는 않는 것을 제안한다. 한쪽만 확정한 요청의 취소 가능 여부와 미확정 안내 대상도 함께 결정해야 한다.

## 매칭 상태 전이 현황 — ICARE-22 상태 정책 정리

> [!IMPORTANT]
> **정책 확정 및 구현 경계 안내**:
> - 미확정 정책을 확정 사실로 표현하지 않는다. 아래 표의 전이·코드·검사 규칙 중 일부는 개발 착수를 위한 **구현 가정 v0**이며, 공단과의 최종 합의 문안에 따라 변경될 수 있다.
> - **구현 사실**: ICARE-21(매칭 요청 생성·자녀별 최대 3명 제한·본인 취소), ICARE-23(돌보미 승인/거절 API 및 일정 충돌 검사), ICARE-25(돌보미 수신함 목록 API 및 화면), ICARE-24(양측 확정 API·일정 점유·`CONFIRMED` 전이), ICARE-10(확정 돌보미 민감정보 접근 게이트 stub, SHA `8bd1536`)는 현재 코드베이스에 구현(v0 개발가정)되어 있다.
> - **미구현 사실**: ICARE-26(익일 안내 및 3영업일 자동 취소 기한 처리), ICARE-27(확정 후 취소·변경 및 점유 해제)은 **미구현** 상태이며, “합의 완료”로 단정하지 않는다.

### 1. 현재 코드에 구현된 상태 전이 사실 (ICARE-21, ICARE-23, ICARE-24, ICARE-25, ICARE-10)

현재 저장소의 `MatchRequest`, `MatchEvent`, `MatchRequestService`에 실제 구현된 상태 및 전이 규칙은 다음과 같다.

| 시작 상태 | 행동 / 주체 | 전이 상태 | `cancelCause` | 발생 이벤트 (`MatchEvent`) | 슬롯 및 점유 효과 | 구현 이슈 |
| --- | --- | --- | --- | --- | --- | --- |
| (신청 없음) | 매칭 요청 등록<br>(USER) | `REQUESTED` | `null` | `from=null`<br>`to=REQUESTED`<br>`role=USER` | 원천 자녀 정렬 행 잠금. 동일 자녀·일정 기준 활성 돌보미 수 ≤ 3 검사 후 1슬롯 점유 | ICARE-21 |
| `REQUESTED` | 본인 요청 취소<br>(USER) | `CANCELLED` | `null` | `from=REQUESTED`<br>`to=CANCELLED`<br>`role=USER` | 원천 자녀 잠금 후 요청 행 잠금. 슬롯 즉시 반환 (재요청 가능) | ICARE-21 |
| `REQUESTED` | 매칭 승인<br>(CAREGIVER) | `APPROVED` | `null` | `from=REQUESTED`<br>`to=APPROVED`<br>`role=CAREGIVER` | 동일 돌보미의 `CONFIRMED` 일정과 시작·종료 시각 정확 동등 시 409 `MATCH_SCHEDULE_CONFLICT` 차단. 슬롯 유지 (활성 3명 카운트에 포함) | ICARE-23 |
| `REQUESTED` | 매칭 거절<br>(CAREGIVER) | `CANCELLED` | `CAREGIVER_DECLINED` | `from=REQUESTED`<br>`to=CANCELLED`<br>`role=CAREGIVER` | 슬롯 즉시 반환 (동일 돌보미 재요청 허용) | ICARE-23 |
| `REQUESTED` 또는 `APPROVED` | 양측 확정 완료<br>(USER 및 CAREGIVER) | `CONFIRMED` | `null` | `to=CONFIRMED`<br>`role=USER/CAREGIVER`<br>(증거 스냅샷 기록) | `MatchConfirmedSchedule`의 `(caregiverId, careStartAt, careEndAt)` unique 제약으로 원자적 일정 점유. 중복 일정 시 409 `MATCH_SCHEDULE_CONFLICT` 차단. `remainingSlots=0` 처리. 확정 돌보미 민감접근 게이트(ICARE-10) 적용, 자동취소(ICARE-26)·확정후취소(ICARE-27)는 후속. | ICARE-24, ICARE-10 |

- **목록·수신함 조회**:
  - 이용자 신청 내역(`GET /api/match-requests` 및 `/user/match-requests` 화면, ICARE-21)
  - 돌보미 받은 신청 수신함(`GET /api/caregiver/match-requests` [CSRF 헤더 필수] 및 `/caregiver/match-requests` 화면, ICARE-25)
  - 조회 응답은 모두 `Cache-Control: no-store` 및 주소·아이 민감정보가 배제된 비민감 view 필드(`matchRequestId`, `demandSnapshotId`, `caregiverId`, `status`, `careStartAt`, `careEndAt`, `createdAt`, `demandId`, `updatedAt`, `cancelCause`, `max=3`, `activeCount`, `remainingSlots`)만 반환한다.

### 2. 구현 사실 vs 미구현 범위 비교

| 업무 기능 구분 | 관련 Plane 이슈 | 현재 코드 반영 상태 | 상세 구현 / 미구현 사실 |
| --- | --- | --- | --- |
| 매칭 요청 등록 및 3명 제한 | ICARE-21 | **구현됨** | 불변 사본(`CareDemandSnapshot`) 참조, 자녀별 최대 3명 활성 제한, 중복 요청 차단 |
| 이용자 본인 요청 취소 | ICARE-21 | **구현됨** | `POST /api/match-requests/{id}/cancel`, `REQUESTED` 취소 및 슬롯 즉시 반환 |
| 이용자 신청 내역 화면 | ICARE-21 | **구현됨** | `/user/match-requests` Thymeleaf SSR 목록 및 취소 폼 (브라우저 미검수) |
| 돌보미 매칭 승인·거절 | ICARE-23 | **구현됨** | `POST /api/caregiver/match-requests/{id}/approve` 및 `/decline`, `APPROVED` / `CANCELLED(CAREGIVER_DECLINED)` 전이 |
| 돌보미 받은 신청 수신함 | ICARE-25 | **구현됨** | `GET /api/caregiver/match-requests` (CSRF 헤더 필수) 및 `/caregiver/match-requests` 화면 (브라우저 미검수) |
| 매칭 상태 전이 정책 결정 | ICARE-22 | **진행 중 (초안)** | 구현된 상태(v0)와 미합의 전이 쟁점을 정리 중이며 공단 최종 합의 전 |
| 양측 확정 및 최종 확정 | ICARE-24 | **구현됨 (v0)** | `POST /api/match-requests/{id}/confirm`, `POST /api/caregiver/match-requests/{id}/confirm`, 양측 증거 수집 및 `CONFIRMED` 전이, `MatchConfirmedSchedule` 원자적 점유 구현됨. |
| 민감정보 접근 게이트 | ICARE-10 | **구현됨 (v0)** | `POST /api/caregiver/match-requests/{id}/sensitive-access`, `CONFIRMED` + 본인 caregiverId + 양측확정 검사, `SENSITIVE_ACCESS_ALLOWED` MatchEvent 기록, 키/복호화 미연결 stub |
| 미확정 자동 취소 및 기한 처리 | ICARE-26 | **미구현** | 익일 안내, 3영업일 미확정 자동 취소(`AUTO_CANCEL`), 영업일 기산점 배치 미구현 |
| 확정 후 취소 및 변경 | ICARE-27 | **미구현** | `CONFIRMED` 후 취소 주체/시한, 일정 점유 해제, 취소 사유 코드, 후속 영향 미구현 |

### 3. 미합의 항목 및 후속 상태 전이 후보

공단 정책 합의 및 후속 슬라이스 개발을 위해 반드시 결정해야 하는 미합의 쟁점과 전이 후보는 다음과 같다. 단순 날짜 경과나 한쪽 일방 신고만으로 이용완료·노쇼·바우처 대상 상태를 확정하지 않는다.

| 현재 상태 | 전이 후보 (목표 상태) | 트리거 및 주체 | 함께 처리할 사항 | 미합의 핵심 쟁점 (결정 필요) | 관련 이슈 |
| --- | --- | --- | --- | --- | --- |
| `APPROVED` | `APPROVED` (중간 확정 대기) | 첫 번째 주체의 확정 증거 기록 | 선택한 순서 검증, 당사자·시각·조건 사본 유지 | **상호 확정 순서**: 사용자 확정 후 돌보미 최종 확정 순서로 강제할 것인지, 순서 없이 양측 증거를 모을 것인지 결정 필요. 한쪽만 확정한 상태에서 상대방 또는 본인의 취소 허용 여부. | ICARE-22, ICARE-24 |
| `APPROVED` | `CONFIRMED` | 두 번째 주체의 최종 확정 증거 기록 | 전체 겹침 검사, 캘린더 일정 점유 확정, 상세주소/아이 민감정보 접근 권한 개방, 타 대기 요청 취소/정리 | **최종 확정 시 타 요청 처리**: 동일 자녀·일정의 다른 돌보미에 대한 대기 요청(`REQUESTED`/`APPROVED`)을 자동 취소할지 여부. 돌보미 일정 캘린더 실제 점유(`BLOCKED`/`CONFIRMED`) 연동 규약. 상세주소·아이 민감정보 복호화 키 개방 시점. | ICARE-24 |
| `APPROVED` | `CANCELLED`<br>(또는 `AUTO_CANCEL`) | 미확정 기한 도과<br>(스케줄러/배치) | 자동 취소 사유 기록, 양측 안내 이벤트 발송, 슬롯 즉시 반환 | **영업일 기산점 및 마감 시각**: 돌보미 승인 당일을 영업일 산입할지 여부, 토·일·공휴일 판정 기준(공공 데이터 연계 여부), 익일 안내 발송 시점, 3영업일 만료 시점(자정 vs 18시 업무종료 등). 기한 만료 직전 확정 시도와의 동시성 우선순위. | ICARE-26 |
| `CONFIRMED` | `CANCELLED` 또는 변경 상태 | 확정 후 취소 신청<br>(사용자 또는 돌보미) | 캘린더 점유 해제, 상세정보 열람 권한 회수, 취소 사유 코드 보존, 알림 발송 | **확정 후 취소 허용 시한 및 영향**: 돌봄 시작 전 몇 시간/며칠 전까지 취소 가능한지, 당일 취소 시 위약금/페널티 정책, 이미 연결된 일지/실적/바우처 청구 영향. | ICARE-27 |
| `CONFIRMED` | `COMPLETED` 또는 `NO_SHOW` | 돌봄 일정 종료 후 당사자 확인 | 돌보미 활동 실적, 사용자 이용 내역 및 후기, 바우처 청구 자격 부여 | **이용완료 판정 기준**: 단순 날짜/시간 경과로 자동 완료 처리하지 않음. 돌보미 활동/미활동과 사용자 이용/미이용을 각각 독립 기록하는 방안과, 양측 신고 불일치 시 관리자 개입 기준. | ICARE-31~35 |
| 모든 상태 | 관리자 정정 상태 | 관리자 정정 액션<br>(ADMIN) | `AdminAuditLog` 기록, 변경 사유 및 전후 사본 보존, 점유·권한 정합성 유지 | 관리자의 상태 강제 정정 권한 범위 및 감사 증적 보존 규약. | ICARE-28 |

## 자녀가 일부 겹치는 요청 제한

같은 시간 구간에 다음 네 요청이 있다고 가정한다. A부터 D까지는 서로 다른 원천 자녀 ID이고 각 요청의 돌보미는 서로 다르다.

| 요청 | 포함 자녀 | 대상 돌보미 | 자녀 집합별 카운트 |
| --- | --- | --- | --- |
| 1 | A | 돌보미 1 | 1 |
| 2 | A와 B | 돌보미 2 | 1 |
| 3 | A와 C | 돌보미 3 | 1 |
| 4 | A와 D | 돌보미 4 | 1 |

집합 네 개는 서로 다른 키지만 A에게 요청한 인력은 4명이다. 자녀 집합별 카운트만으로는 A의 3명 제한을 보장할 수 없다. 자녀별 제한을 적용한다면 네 번째 요청을 거절해야 한다. 집합 전체를 하나의 제한 단위로 해석하려면 원문과의 관계를 명시해 합의해야 한다.

각 원천 자녀 ID와 합의된 동일 일정 기준으로 대상 인력을 검사하는 방식을 제안한다. 요청에 포함된 모든 자녀가 제한·중복·확정 조건을 통과해야 저장한다. 새 수요/사본 ID나 동반 자녀 변경으로 제한이 초기화되지 않아야 한다. 같은 실제 자녀를 다시 등록했을 때의 식별 규칙과 취소 후 슬롯 재사용도 결정 대상이다.

## 결정이 필요한 항목

| 항목 | 정할 내용 | 연결 이슈 |
| --- | --- | --- |
| 동일 자녀와 일정 | 원천 자녀 식별, 각 자녀/전체 집합 단위, 정확 시간 동등/겹침 판정, 활성 요청 상태, 취소 후 재사용 | ICARE21과 ICARE22 |
| 양측 확정 | 확정 순서, 한쪽만 확정한 요청의 취소/안내/기한 처리 | ICARE22와 ICARE24 |
| 다른 대기 요청 | 한 요청 최종 확정 시 다른 요청을 취소할지 별도 종료할지, 겹치는 자녀 집합 처리, 안내 대상 | ICARE21과 ICARE24 |
| 영업일과 기한 | 업무 시간대, 승인일 포함 여부, 휴일 원천, 익일 안내 시각, 3영업일 마감 시각과 기한 직전 확정의 우선순위 | ICARE26 |
| 확정 후 취소와 변경 | 허용 주체/시한, 요청 수정/새 버전 구분, 점유와 접근 회수, 실적/후기/청구 영향 | ICARE27과 ICARE28 |
| 동의 철회와 만료 | 진행 요청/기존 확정/종료 내역의 접근과 조치, 재동의·재승인의 영향 | ICARE9와 ICARE15 |
| 이용완료 판정 | 양측 신고 조합, 불일치/미신고 처리, 만족도/후기 공개와 청구 조건 | ICARE31부터 ICARE35 및 ICARE39 |
| 회원과 안내 연계 | 검증된 회원/역할·연락처 조회, 플랫폼 신청내역 링크, 승인된 서식/템플릿/발송업체와 수신 동의 | ICARE1과 ICARE25 및 ICARE42 |

SFR12의 확정 후 취소·변경 문장은 미완이다. 삭제하거나 기본값으로 처리하지 않고 위 항목의 허용 전이와 효과를 기록해야 한다. 현재 정보공개 작성본 저장은 실제 공개 적용이 아니며 검색/상세와 배지의 적용 기준도 승인된 공개 정책이 필요하다.

## 구현 전에 확정할 검수 사례

1. 동일 자녀·일정에 3명이 요청된 상태에서 서로 다른 수요 ID를 사용한 네 번째 요청을 거절한다. 자녀 일부만 겹치는 위 반례도 포함한다.
2. 한 사용자의 두 요청이 동시에 마지막 한 슬롯을 차지하려 해도 제한을 초과하지 않는다. 복수 자녀의 하나라도 한도를 넘으면 요청·사본·모든 제한 변경을 함께 롤백한다.
3. 동일 돌보미의 겹치는 두 건을 동시에 최종 확정해도 하나만 점유한다. 요청별 잠금만으로 서로 다른 요청의 점유를 보장했다고 판단하지 않는다.
4. 반복 클릭/같은 확정 증거의 재전송은 중복 상태·점유·발송 이벤트를 만들지 않는다. 다른 조건 사본에 대한 오래된 확정은 충돌로 처리한다.
5. 한쪽 증거만 있을 때 상세주소·아이 민감정보를 공개하지 않는다. 취소/정정 후 접근은 합의된 현재 관계와 회수 정책을 다시 검사한다.
6. 기한 작업과 확정이 동시에 실행될 때 합의된 우선순위로 하나의 결과를 저장한다. 작업 재실행으로 같은 취소/안내 이벤트가 중복되지 않는다.
7. 전후 상태·양측 증거·조건 사본·점유·접근 기록·업무 이벤트를 한 트랜잭션으로 보존한다. 외부 발송은 커밋 후 처리하며 전송 실패를 매칭 미저장으로 바꾸지 않는다.
8. 실제 선정 DB에서 잠금/격리·최초 키 생성·동시성·마이그레이션을 검사한다. JPA 도입과 합성 H2 검증만으로 운영 제약을 보장하지 않는다.

## 구현 가정 v0 — 최대 3명 요청 (ICARE-21, 2026-10-14)

공단 최종 합의 전 **개발 착수용 가정**이다. 운영 정책이 바뀌면 코드·테스트를 이 절과 함께 개정한다. “합의 완료”로 취급하지 않는다. v0 기준 구현 및 영속성·REST 계약은 [매칭 요청 계약](match-requests.md)을 따른다.

| 항목 | 구현 가정 v0 |
| --- | --- |
| 제한 단위 | 요청에 포함된 **각 원천 `childId`** × **일정**마다 활성 대상 돌보미 수 ≤ 3. 자녀 집합 전체를 단일 키로 쓰지 않는다(부분 겹침 반례 방지). |
| 동일 일정 | 사본 `conditionPayload`의 `careStartAt`·`careEndAt`(epoch ms) **정확 동등**. 구간 겹침 판정은 v0에 넣지 않는다. |
| 활성 상태 | `REQUESTED`, `APPROVED`만 슬롯 집계. `CANCELLED`는 슬롯 재사용. 본인 취소 API(`POST /api/match-requests/{id}/cancel`)가 구현되어 즉시 슬롯을 반환하며, 돌보미 승인·거절은 아래 ICARE-23 가정 v0를 적용하며 양측 확정은 아래 ICARE-24 가정 v0를 적용한다. |
| 확정 후 | 동일 자녀·일정에 `CONFIRMED`가 있으면 신규 요청 거부. |
| 중복 | 동일 `(childId, careStartAt, careEndAt, caregiverId)` 활성 요청 금지. |
| 사본 참조 | `MatchRequest.demandSnapshotId` → `CareDemandSnapshot`(+ `DemandChildSnapshot`). 원천 `CareDemand` 직접 조건 비교 금지. |
| 알림·검색 | v0 슬라이스는 요청 생성·제한·잔여 슬롯까지. 승인 검색(ICARE-19)·알림 실발송(ICARE-42)·ICARE-22 최종 합의와 전체 상태머신은 후속. |
| 돌보미 자격 | v0는 `caregiverId`(돌보미 memberId) 문자열 필수 + 서버에서 형식/본인요청 금지. 승인·활동가능 자격 검사는 검색 이슈 연동 후 강화. |

검수 최소: 동일 자녀·일정 3건 후 4번째 거부; 자녀 일부 겹침으로 4번째 거부; 동일 돌보미 중복 거부; 취소 후 재요청 허용; 동시 요청에도 ≤3.

## 구현 가정 v0 — 돌보미 승인·거절 (ICARE-23 A, 2026-10-14)

ICARE-22 최종 합의 전 개발 가정이며 공단 합의 완료를 의미하지 않는다. [매칭 요청 계약](match-requests.md#돌보미-승인거절--icare-23-a)을 따른다.

- 본인 CAREGIVER·필수 동의·CSRF로 REQUESTED만 승인(APPROVED) 또는 거절(CANCELLED, cancelCause=CAREGIVER_DECLINED)한다. 각 전이에 CAREGIVER MatchEvent를 추가하고 자녀 정렬 잠금 후 요청 행 잠금을 유지한다.
- 승인 시 동일 caregiverId의 CONFIRMED 중 시작·종료 epoch ms가 모두 정확히 같은 요청이 있으면 MATCH_SCHEDULE_CONFLICT로 거부한다. APPROVED끼리의 겹침과 구간 부분 겹침은 이 가정에서 차단하지 않는다.
- 이미 처리된 요청은 재처리하지 않는다. 타인/없음은 동일 404이며 비CAREGIVER는 403이다. 거절은 슬롯을 반환한다.
- 연락처 원천·공개 stub이 없어 승인 응답에 연락처를 넣지 않는다. SMS·외부 발송·구간 점유는 구현하지 않는다. 양측 확정은 아래 ICARE-24 가정 v0를 따르며 구간 겹침 정책은 별도 정해야 한다.

## 구현 가정 v0 — 양측 확정 (ICARE-24 A, 2026-10-14)

ICARE-22 최종 합의 전 개발 가정이며 공단 합의 완료를 의미하지 않는다. 이번 범위는 양측 증거와 돌보미의 **정확 동등 일정** 충돌 방지까지다.

- `POST /api/match-requests/{id}/confirm`은 본인 USER, `POST /api/caregiver/match-requests/{id}/confirm`은 해당 caregiverId의 본인 CAREGIVER가 호출한다. 본문은 없고 필수 동의·CSRF를 검사한다. 타인/없음은 404 `MATCH_REQUEST_NOT_FOUND`, 비해당 역할은 403, 잘못된 UUID는 400이다.
- REQUESTED와 APPROVED에서 어느 쪽이 먼저 증거를 제출해도 된다. 첫쪽은 현재 상태를 유지하고 서버 시각의 `userConfirmedAt` 또는 `caregiverConfirmedAt`을 저장한다. 양쪽 증거가 모이면 CONFIRMED와 `confirmedAt`을 저장한다. CANCELLED 등은 409 `MATCH_NOT_CONFIRMABLE`이다.
- 같은 쪽의 증거 재전송은 저장된 시각·상태를 유지하고 이벤트를 추가하지 않는다. 양측 증거가 보존된 CONFIRMED의 재전송도 같은 계약이다. 서버가 actorMemberId/actorRole을 기록하며 클라이언트가 증거 시각이나 타인의 역할을 지정하지 않는다.
- 원천 childId 정렬 잠금 후 요청 행을 잠근다. 최종 확정은 `MatchConfirmedSchedule`의 `(caregiverId, careStartAt, careEndAt)` DB unique 제약과 요청 FK로 원자적으로 보호한다. 서로 다른 자녀·수요의 동시 확정도 정확히 같은 돌보미·일정이면 하나만 성공한다. 기존 CONFIRMED도 조회로 검사한다. 충돌은 409 `MATCH_SCHEDULE_CONFLICT`이며 실패한 호출의 추가 증거·상태·일정 기록·이벤트는 모두 롤백한다.
- 증거·서버 시각·불변 demandSnapshotId를 MatchEvent.evidenceSnapshot에 append하고 전후 상태와 실제 actor를 보존한다. 한쪽 증거만 추가되면 같은 상태 사이의 증거 이벤트가 기록된다. 현재 수요의 조건·자녀 연결 변경은 확정 기준을 바꾸지 않는다.
- 성공 200은 기존 비민감 view·슬롯과 양측 증거 플래그/시각·confirmedAt을 반환하며 no-store다. ICARE-10 적용 전까지는 `sensitiveAccessAvailable=false`였으나, ICARE-10에 따라 확정된 돌보미 본인 호출 시 `sensitiveAccessAvailable=true`를 반환한다(이용자 응답은 항상 false). 주소·아이 상세/암호문·소유자 ID·연락처는 복호화하거나 반환하지 않는다.
- 정확 동등 이외의 구간 겹침, 같은 자녀·일정의 다른 돌보미 최종 선택 제약, 확정 후 취소/일정 해제, 기한, 연락처/민감 공개, CalendarOccupancy, 알림 실발송과 UI 확정 CTA는 이번에 추가하지 않는다. 기존 REQUESTED 취소·거절 계약은 유지되며 취소된 요청의 이미 저장된 증거는 감사 이력으로 남는다.
- H2 TDD: `/tmp/gcare-mutual-confirm-red.log` 35건/실패8, `/tmp/gcare-mutual-confirm-green.log` 35건/실패0/오류0. 양쪽 순서·REQUESTED/APPROVED·재전송·권한/동의/CSRF·민감 제외·정확 일정 경쟁·양측 동시 호출·감사 삽입 실패 롤백을 포함한다. 운영 DB의 unique/FK·잠금/격리·예외 변환과 기존 CONFIRMED 데이터의 일정 기록 이관은 별도 검증·마이그레이션이 필요하다.

## 구현 가정 v0 — 민감정보 접근 게이트 (ICARE-10, 2026-10-14)

ICARE-22 최종 합의 전 개발 가정이며 공단 합의 완료를 의미하지 않는다. 상세 REST 명세는 [REST API](rest-api.md#매칭-민감정보-접근-게이트--icare-10-구현됨)를 따른다.

- **접근 제어**: `POST /api/caregiver/match-requests/{id}/sensitive-access`는 본인 CAREGIVER·필수 동의·CSRF를 검사한다.
- **게이트 조건**: 요청 상태가 `CONFIRMED`이고 본인 `caregiverId`와 일치하며 양측 확정(`userConfirmed && caregiverConfirmed`)이 모두 성립한 경우에만 접근을 허용하고 `{"sensitiveAccessAvailable": true}`를 반환한다.
- **존재 은닉**: 부재/타인/비CONFIRMED 요청에 대해 404/403 대신 동일한 200과 `{"sensitiveAccessAvailable": false}`를 반환해 매칭 존재 여부 유출을 차단한다.
- **감사 및 복호화 비연결**: 접근 허용 시 `MatchEvent`에 `SENSITIVE_ACCESS_ALLOWED` 감사 이벤트를 기록한다. 키 관리 및 상세주소/아이 민감정보 복호화는 연결되지 않은 stub 상태를 유지하며 원천 사본 스냅샷은 암호화된 채 열람되지 않는다.

## 합의 기록과 다음 구현

각 결정에는 선택, 적용 상태/대상, 적용 시각, 예외, 합의 근거와 버전을 남긴다. 위 **구현 가정 v0**는 개발 진행용이며, 공단 합의 문안이 나오면 이 절을 대체·버전 올린다. MatchRequest/MatchEvent·점유·접근·알림의 전체 완료는 합의·검수까지 포함한다.

코드·운영 설정·실제 발송·금전 처리에 미합의 값을 운영 기본으로 단정하지 않는다. ICARE-22와 관련 구현 이슈의 완료 기준은 운영 합의 및 해당 동작의 검수까지 포함한다.
