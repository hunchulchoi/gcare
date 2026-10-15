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
> - **구현 사실**: ICARE-21(매칭 요청 생성·자녀별 최대 3명 제한·본인 취소), ICARE-23(돌보미 승인/거절 API 및 일정 충돌 검사), ICARE-25(돌보미 수신함 목록 API 및 화면), ICARE-24(양측 확정 API·일정 점유·`CONFIRMED` 전이), ICARE-10·52(확정 돌보미 민감정보 상세 조회, 게이트 SHA `8bd1536`, 상세 조회 dd6efb3)는 현재 코드베이스에 구현(v0 개발가정)되어 있다.
> - **미구현 사실**: [ICARE-26(익일 안내 및 3영업일 자동 취소 기한 처리)](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전), [ICARE-27(확정 후 취소·변경 및 점유 해제)](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전)은 **미구현 (정책 쟁점 정리)** 상태이며, “합의 완료”로 단정하지 않는다.

### 1. 현재 코드에 구현된 상태 전이 사실 (ICARE-21, ICARE-23, ICARE-24, ICARE-25, ICARE-10)

현재 저장소의 `MatchRequest`, `MatchEvent`, `MatchRequestService`에 실제 구현된 상태 및 전이 규칙은 다음과 같다.

| 시작 상태 | 행동 / 주체 | 전이 상태 | `cancelCause` | 발생 이벤트 (`MatchEvent`) | 슬롯 및 점유 효과 | 구현 이슈 |
| --- | --- | --- | --- | --- | --- | --- |
| (신청 없음) | 매칭 요청 등록<br>(USER) | `REQUESTED` | `null` | `from=null`<br>`to=REQUESTED`<br>`role=USER` | 원천 자녀 정렬 행 잠금. 동일 자녀·일정 기준 활성 돌보미 수 ≤ 3 검사 후 1슬롯 점유 | ICARE-21 |
| `REQUESTED` | 본인 요청 취소<br>(USER) | `CANCELLED` | `null` | `from=REQUESTED`<br>`to=CANCELLED`<br>`role=USER` | 원천 자녀 잠금 후 요청 행 잠금. 슬롯 즉시 반환 (재요청 가능) | ICARE-21 |
| `REQUESTED` | 매칭 승인<br>(CAREGIVER) | `APPROVED` | `null` | `from=REQUESTED`<br>`to=APPROVED`<br>`role=CAREGIVER` | 동일 돌보미의 `CONFIRMED` 일정과 시작·종료 시각 정확 동등 시 409 `MATCH_SCHEDULE_CONFLICT` 차단. 슬롯 유지 (활성 3명 카운트에 포함) | ICARE-23 |
| `REQUESTED` | 매칭 거절<br>(CAREGIVER) | `CANCELLED` | `CAREGIVER_DECLINED` | `from=REQUESTED`<br>`to=CANCELLED`<br>`role=CAREGIVER` | 슬롯 즉시 반환 (동일 돌보미 재요청 허용) | ICARE-23 |
| `REQUESTED` 또는 `APPROVED` | 양측 확정 완료<br>(USER 및 CAREGIVER) | `CONFIRMED` | `null` | `to=CONFIRMED`<br>`role=USER/CAREGIVER`<br>(증거 스냅샷 기록) | `MatchConfirmedSchedule`의 `(caregiverId, careStartAt, careEndAt)` unique 제약으로 원자적 일정 점유. 중복 일정 시 409 `MATCH_SCHEDULE_CONFLICT` 차단. `remainingSlots=0` 처리. 확정 돌보미 민감접근 게이트(ICARE-10) 적용, 자동취소([ICARE-26](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전))·확정후취소([ICARE-27](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전))는 미합의 쟁점 정리 후속. | ICARE-24, ICARE-10 |

- **목록·수신함 조회**:
  - 이용자 신청 내역(`GET /api/match-requests` 및 `/user/match-requests` 화면, ICARE-21)
  - 돌보미 받은 신청 수신함(`GET /api/caregiver/match-requests` [CSRF 헤더 필수] 및 `/caregiver/match-requests` 화면, ICARE-25)
  - 조회 응답은 모두 `Cache-Control: no-store` 및 주소·아이 민감정보가 배제된 비민감 view 필드(`matchRequestId`, `demandSnapshotId`, `caregiverId`, `status`, `careStartAt`, `careEndAt`, `createdAt`, `demandId`, `updatedAt`, `cancelCause`, `max=3`, `activeCount`, `remainingSlots`)만 반환한다.

### 2. 구현 사실 vs 미구현 범위 비교

| 업무 기능 구분 | 관련 Plane 이슈 | 현재 코드 반영 상태 | 상세 구현 / 미구현 사실 |
| --- | --- | --- | --- |
| 매칭 요청 등록 및 3명 제한 | ICARE-21 | **구현됨** | 불변 사본(`CareDemandSnapshot`) 참조, 자녀별 최대 3명 활성 제한, 중복 요청 차단 |
| 이용자 본인 요청 취소 | ICARE-21 | **구현됨** | `POST /api/match-requests/{id}/cancel`, `REQUESTED` 취소 및 슬롯 즉시 반환 |
| 이용자 신청 내역 화면 | ICARE-21 | **구현됨** | `/user/match-requests` 화면: TanStack 목록 모듈 `match-requests.js`(fetch 조회)와 취소 폼 (브라우저 미검수) |
| 돌보미 매칭 승인·거절 | ICARE-23 | **구현됨** | `POST /api/caregiver/match-requests/{id}/approve` 및 `/decline`, `APPROVED` / `CANCELLED(CAREGIVER_DECLINED)` 전이 |
| 돌보미 받은 신청 수신함 | ICARE-25 | **구현됨** | `GET /api/caregiver/match-requests` (CSRF 헤더 필수) 및 `/caregiver/match-requests` 화면 (브라우저 미검수) |
| 매칭 상태 전이 정책 결정 | ICARE-22 | **진행 중 (초안)** | 구현된 상태(v0)와 미합의 전이 쟁점을 정리 중이며 공단 최종 합의 전 |
| 양측 확정 및 최종 확정 | ICARE-24 | **구현됨 (v0)** | `POST /api/match-requests/{id}/confirm`, `POST /api/caregiver/match-requests/{id}/confirm`, 양측 증거 수집 및 `CONFIRMED` 전이, `MatchConfirmedSchedule` 원자적 점유 구현됨. |
| 민감정보 접근 게이트 | ICARE-10 | **구현됨 (v0)** | `POST /api/caregiver/match-requests/{id}/sensitive-access`(boolean 게이트)와 `POST .../sensitive-details/views`(상세 조회). `CONFIRMED` + 본인 caregiverId + 양측확정 검사. 실제 데이터를 반환할 때만 `SENSITIVE_DETAILS_VIEWED` MatchEvent 기록(ICARE-52) |
| 미확정 자동 취소 및 기한 처리 | ICARE-26 | **미구현 (정책 쟁점 정리)** | 익일 안내, 3영업일 미확정 자동 취소(`AUTO_CANCEL`), 영업일 기산점 배치 미구현 ([ICARE-26 쟁점 절](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전) 참조) |
| 확정 후 취소 및 변경 | ICARE-27 | **미구현 (정책 쟁점 정리)** | `CONFIRMED` 후 취소 주체/시한, 일정 점유 해제, 취소 사유 코드, 후속 영향 미구현 ([ICARE-27 쟁점 절](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전) 참조) |

### 3. 미합의 항목 및 후속 상태 전이 후보

공단 정책 합의 및 후속 슬라이스 개발을 위해 반드시 결정해야 하는 미합의 쟁점과 전이 후보는 다음과 같다. 단순 날짜 경과나 한쪽 일방 신고만으로 이용완료·노쇼·바우처 대상 상태를 확정하지 않는다.

| 현재 상태 | 전이 후보 (목표 상태) | 트리거 및 주체 | 함께 처리할 사항 | 미합의 핵심 쟁점 (결정 필요) | 관련 이슈 |
| --- | --- | --- | --- | --- | --- |
| `APPROVED` | `APPROVED` (중간 확정 대기) | 첫 번째 주체의 확정 증거 기록 | 선택한 순서 검증, 당사자·시각·조건 사본 유지 | **상호 확정 순서**: 사용자 확정 후 돌보미 최종 확정 순서로 강제할 것인지, 순서 없이 양측 증거를 모을 것인지 결정 필요. 한쪽만 확정한 상태에서 상대방 또는 본인의 취소 허용 여부. | ICARE-22, ICARE-24 |
| `APPROVED` | `CONFIRMED` | 두 번째 주체의 최종 확정 증거 기록 | 전체 겹침 검사, 캘린더 일정 점유 확정, 상세주소/아이 민감정보 접근 권한 개방, 타 대기 요청 취소/정리 | **최종 확정 시 타 요청 처리**: 동일 자녀·일정의 다른 돌보미에 대한 대기 요청(`REQUESTED`/`APPROVED`)을 자동 취소할지 여부. 돌보미 일정 캘린더 실제 점유(`BLOCKED`/`CONFIRMED`) 연동 규약. 상세주소·아이 민감정보 복호화 키 개방 시점. | ICARE-24 |
| `APPROVED` | `CANCELLED`<br>(또는 `AUTO_CANCEL`) | 미확정 기한 도과<br>(스케줄러/배치) | 자동 취소 사유 기록, 양측 안내 이벤트 발송, 슬롯 즉시 반환 | **영업일 기산점 및 마감 시각**: 돌보미 승인 당일을 영업일 산입할지 여부, 토·일·공휴일 판정 기준(공공 데이터 연계 여부), 익일 안내 발송 시점, 3영업일 만료 시점(자정 vs 18시 업무종료 등). 기한 만료 직전 확정 시도와의 동시성 우선순위. | [ICARE-26](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전) |
| `CONFIRMED` | `CANCELLED` 또는 변경 상태 | 확정 후 취소 신청<br>(사용자 또는 돌보미) | 캘린더 점유 해제, 상세정보 열람 권한 회수, 취소 사유 코드 보존, 알림 발송 | **확정 후 취소 허용 시한 및 영향**: 돌봄 시작 전 몇 시간/며칠 전까지 취소 가능한지, 당일 취소 시 위약금/페널티 정책, 이미 연결된 일지/실적/바우처 청구 영향. | [ICARE-27](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전) |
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
| 영업일과 기한 | 업무 시간대, 승인일 포함 여부, 휴일 원천, 익일 안내 시각, 3영업일 마감 시각과 기한 직전 확정의 우선순위 | [ICARE-26](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전) |
| 확정 후 취소와 변경 | 허용 주체/시한, 요청 수정/새 버전 구분, 점유와 접근 회수, 실적/후기/청구 영향 | [ICARE-27](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전) 및 ICARE-28 |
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
- 승인 시 동일 caregiverId의 CONFIRMED와 구간 `[start,end)`가 겹치면 MATCH_SCHEDULE_CONFLICT로 거부한다(ICARE-47). APPROVED끼리의 겹침은 차단하지 않는다.
- 이미 처리된 요청은 재처리하지 않는다. 타인/없음은 동일 404이며 비CAREGIVER는 403이다. 거절은 슬롯을 반환한다.
- 연락처 원천·공개 stub이 없어 승인 응답에 연락처를 넣지 않는다. SMS·외부 발송·캘린더 점유는 구현하지 않는다. 양측 확정은 아래 ICARE-24 가정 v0를 따르며 경계 시각 판정은 합의가 필요하다.

## 구현 가정 v0 — 양측 확정 (ICARE-24 A, 2026-10-14)

ICARE-22 최종 합의 전 개발 가정이며 공단 합의 완료를 의미하지 않는다. 이번 범위는 양측 증거와 돌보미의 **겹치는 일정** 충돌 방지까지다(ICARE-47에서 정확 동등 → 구간 겹침으로 확장).

- `POST /api/match-requests/{id}/confirm`은 본인 USER, `POST /api/caregiver/match-requests/{id}/confirm`은 해당 caregiverId의 본인 CAREGIVER가 호출한다. 본문은 없고 필수 동의·CSRF를 검사한다. 타인/없음은 404 `MATCH_REQUEST_NOT_FOUND`, 비해당 역할은 403, 잘못된 UUID는 400이다.
- REQUESTED와 APPROVED에서 어느 쪽이 먼저 증거를 제출해도 된다. 첫쪽은 현재 상태를 유지하고 서버 시각의 `userConfirmedAt` 또는 `caregiverConfirmedAt`을 저장한다. 양쪽 증거가 모이면 CONFIRMED와 `confirmedAt`을 저장한다. CANCELLED 등은 409 `MATCH_NOT_CONFIRMABLE`이다.
- 같은 쪽의 증거 재전송은 저장된 시각·상태를 유지하고 이벤트를 추가하지 않는다. 양측 증거가 보존된 CONFIRMED의 재전송도 같은 계약이다. 서버가 actorMemberId/actorRole을 기록하며 클라이언트가 증거 시각이나 타인의 역할을 지정하지 않는다.
- 원천 childId 정렬 잠금 후 같은 돌보미의 구간이 겹치는 활성 요청(REQUESTED·APPROVED·CONFIRMED, 자기 자신 포함)을 matchRequestId 순서로 `PESSIMISTIC_WRITE` 잠그고 요청 행을 잠근다. 따라서 겹치는 두 확정은 직렬화되고, 나중 호출은 기존 CONFIRMED와의 구간 겹침 조회에서 거부된다(ICARE-47). `MatchConfirmedSchedule`의 `(caregiverId, careStartAt, careEndAt)` unique 제약은 동일 구간에 대한 마지막 방어선으로 유지한다. 충돌은 409 `MATCH_SCHEDULE_CONFLICT`이며 실패한 호출의 추가 증거·상태·일정 기록·이벤트는 모두 롤백한다.
- 증거·서버 시각·불변 demandSnapshotId를 MatchEvent.evidenceSnapshot에 append하고 전후 상태와 실제 actor를 보존한다. 한쪽 증거만 추가되면 같은 상태 사이의 증거 이벤트가 기록된다. 현재 수요의 조건·자녀 연결 변경은 확정 기준을 바꾸지 않는다.
- 성공 200은 기존 비민감 view·슬롯과 양측 증거 플래그/시각·confirmedAt을 반환하며 no-store다. ICARE-10 적용 전까지는 `sensitiveAccessAvailable=false`였으나, ICARE-10에 따라 확정된 돌보미 본인 호출 시 `sensitiveAccessAvailable=true`를 반환한다(이용자 응답은 항상 false). 주소·아이 상세/암호문·소유자 ID·연락처는 복호화하거나 반환하지 않는다.
- 같은 자녀·일정의 다른 돌보미 최종 확정은 ICARE-48에서 409 `MATCH_ALREADY_CONFIRMED`로 차단한다(아래 ICARE-48 절). 다른 대기 요청 자동 정리, 확정 후 취소/일정 해제, 기한, 연락처/민감 공개, CalendarOccupancy, 알림 실발송과 UI 확정 CTA는 이번에 추가하지 않는다. 기존 REQUESTED 취소·거절 계약은 유지되며 취소된 요청의 이미 저장된 증거는 감사 이력으로 남는다.
- H2 TDD: `/tmp/gcare-mutual-confirm-red.log` 35건/실패8, `/tmp/gcare-mutual-confirm-green.log` 35건/실패0/오류0. 양쪽 순서·REQUESTED/APPROVED·재전송·권한/동의/CSRF·민감 제외·정확 일정 경쟁·양측 동시 호출·감사 삽입 실패 롤백을 포함한다. 운영 DB의 unique/FK·잠금/격리·예외 변환과 기존 CONFIRMED 데이터의 일정 기록 이관은 별도 검증·마이그레이션이 필요하다.

## 구현 가정 v0 — 민감정보 접근 게이트 (ICARE-10, 2026-10-14)

ICARE-22 최종 합의 전 개발 가정이며 공단 합의 완료를 의미하지 않는다. 상세 REST 명세는 [REST API](rest-api.md#매칭-민감정보-접근-게이트--icare-10-구현됨)를 따른다.

- **접근 제어**: `POST /api/caregiver/match-requests/{id}/sensitive-access`는 본인 CAREGIVER·필수 동의·CSRF를 검사한다.
- **게이트 조건**: 요청 상태가 `CONFIRMED`이고 본인 `caregiverId`와 일치하며 양측 확정(`userConfirmed && caregiverConfirmed`)이 모두 성립한 경우에만 접근을 허용하고 `{"sensitiveAccessAvailable": true}`를 반환한다.
- **존재 은닉**: 부재/타인/비CONFIRMED 요청에 대해 404/403 대신 동일한 200과 `{"sensitiveAccessAvailable": false}`를 반환해 매칭 존재 여부 유출을 차단한다.
- **감사 및 복호화(ICARE-52 갱신)**: 상세 조회 `POST .../sensitive-details/views`가 요청의 불변 사본에서 상세주소와 아이 민감정보를 복호화해 반환하고, 반환할 때만 같은 트랜잭션에 `SENSITIVE_DETAILS_VIEWED` 감사 이벤트를 기록한다. boolean 게이트와 확정 응답은 더 이상 감사 이벤트를 쓰지 않는다. 기존 `SENSITIVE_ACCESS_ALLOWED` 이벤트는 삭제하지 않는다. 운영 키 관리는 미결이다.

## 미확정 자동취소 및 기한 처리 쟁점 — ICARE-26 (미합의·공단 합의 전)

원문 SFR12의 "돌보미 승인 후 익일까지 미확정이면 확정 안내, 3영업일 내 미확정이면 자동 취소 안내를 제공한다" 요건을 구현하기 위해 공단 정책 담당자와 사전에 합의해야 하는 핵심 미합의 쟁점이다. 개발 착수 전이며, 가짜 엔드포인트나 임의의 배치를 구현하지 않고 정책 결정을 선행한다. 기존 ICARE-21/23/24/10 구현 사실(원천 자녀 정렬 잠금, MatchEvent 불변 감사, 슬롯 계산)과 정합성을 유지한다.

### 1. 승인 익일 안내 기산점 (approvedAt vs calendar day)
- **쟁점**: `approvedAt`(타임스탬프) 기준 24시간 경과 시점인지, 아니면 승인일의 다음 달력일(calendar day) 특정 시각인지 여부.
- **고려사항**:
  - `approvedAt + 24시간`: 구현은 단순하나, 돌보미가 야간(예: 22시)에 승인하면 익일 안내 발송 시각도 야간(22시)이 되어 수신자 방해 및 확인 시간 부족 문제 발생.
  - **달력일 기준 특정 시각**(예: 승인 익일 10:00 KST): 이용자가 업무 시간대에 알림을 받고 당일 중 확정을 검토하기 유리하나, 야간(23시 50분) 승인 시 몇 시간 만에 '익일 안내'가 발송되는 역효과가 있으므로 승인 후 최소 유예 시간(예: 최소 12시간 경과 후 도래하는 첫 익일 10:00) 규칙 합의 필요.

### 2. 3영업일 정의·공휴일·마감 시각
- **초일 산입 여부**: 승인 당일을 1영업일로 산입하는지, 아니면 민법 원칙에 따라 승인 당일은 불산입하고 다음 영업일부터 1영업일로 기산하는지 결정 필요.
- **영업일 및 공휴일 판정**: 토요일·일요일 및 「관공서의 공휴일에 관한 규정」에 따른 법정공휴일/대체공휴일 제외 기준. 외부 공공데이터 특일 정보 연계 여부 또는 내부 휴일 캘린더 관리 방식 확정 필요.
- **마감 시각**: 3영업일째 되는 날의 업무종료 시각(18:00 KST)인지, 해당일 자정(23:59:59 KST)인지, 아니면 승인 시각으로부터 영업시간 기준 환산 시점인지 합의 필요.

### 3. 미확정 AUTO_CANCEL 대상 상태 (REQUESTED / APPROVED / 한쪽 증거만)
- **대상 상태 범위**:
  - `APPROVED` (무확정): 돌보미가 승인했으나 양측 모두 확정하지 않은 상태 (원문 기준 명백한 대상).
  - `한쪽 증거만 기록된 상태`: ICARE-24에 따라 어느 한쪽(이용자 또는 돌보미)만 확정 증거를 제출하고 상대방이 3영업일간 응답하지 않은 상태. 이 경우에도 미확정 취소 처리할지, 아니면 제출한 쪽에 별도 유예/안내를 둘지 결정 필요.
  - `REQUESTED` 방치 건: 원문은 "돌보미 승인 후"를 명시하므로 돌보미가 승인/거절하지 않고 방치한 `REQUESTED` 요청은 ICARE-26의 3영업일 자동취소 대상이 아니며, 별도 신청 유효기간 정책 필요.
- **전이 및 슬롯 효과**:
  - 자동 취소 시 상태는 `CANCELLED`, `cancelCause="AUTO_CANCEL"`(또는 `AUTO_EXPIRED`)로 기록.
  - `actorRole="SYSTEM"`으로 `MatchEvent`에 원자적 append.
  - 취소 즉시 점유 슬롯을 반환(`remainingSlots` 증가)하여 이용자가 다른 돌보미에게 재요청할 수 있도록 보장.

### 4. 확정 경쟁과 자동취소 우선순위
- **동시성 쟁점**: 자동취소 배치 작업이 대상을 조회하여 처리하는 순간, 당사자가 화면에서 확정(`POST .../confirm`)을 호출하는 경쟁(Race Condition) 발생 가능.
- **우선순위 규약**:
  - 원천 `childId` 정렬 잠금 후 요청 행 잠금을 획득하는 공통 규약 준수.
  - 확정 호출이 락을 먼저 선점하여 `CONFIRMED`로 전이되면 자동취소 배치는 해당 건을 대상에서 제외하고 건너뜀(확정 인정).
  - 자동취소 배치가 먼저 락을 획득하여 `CANCELLED`로 전이하면 직후의 확정 호출은 409 `MATCH_NOT_CONFIRMABLE`로 안전하게 거절됨.

### 5. 알림 실패 시 재시도 및 기한 유지
- **트랜잭션 격리 원칙**: 알림 발송(SMS/카카오톡 등 ICARE-42 연계)의 성공 여부가 매칭 상태 전이 트랜잭션의 커밋을 차단하거나 롤백시키지 않아야 함.
- **멱등성과 타임라인 보존**:
  - 알림 발송 실패로 재시도가 발생하더라도 매칭 상태 취소나 기한 마감 시각이 연장/변경되지 않음.
  - 발송 재시도 중복으로 인해 동일 안내가 중복 수신되지 않도록 업무 이벤트 기반 발송 멱등키 보장 필요.

## 확정 후 취소 정책 쟁점 — ICARE-27 (미합의·공단 합의 전)

아래는 정책 결정을 위한 질문이며 개발 가정이나 확정된 운영 규칙이 아니다. 현재 취소·거절 API는 REQUESTED만 처리하며 CONFIRMED 취소·변경 API는 없다. ICARE-26의 미확정 자동취소와 구분하고, 확정 증거·기존 감사 이력은 보존한다.

### 1. 취소 주체와 허용 시한
- USER와 CAREGIVER 각각 단독으로 취소할 수 있는지, 상대방 동의 또는 ADMIN 승인이 필요한지 결정해야 한다. ADMIN의 대리 취소·예외 처리 권한과 근거 기록도 별도로 합의해야 한다.
- 돌봄 시작 전·당일·시작 후에 적용할 시한과 시간대, 취소 신청 시각과 승인/효력 발생 시각 중 판정 기준을 정해야 한다. 일정 변경을 기존 건 취소와 신규 요청으로 처리할지 여부도 미합의다.
- 이미 연결된 이용 실적·후기·바우처가 있는 경우 취소 가능 범위와 영향, 중복 취소 요청의 응답 계약을 정해야 한다. 비용·불이익을 임의로 도입하지 않는다.

### 2. MatchConfirmedSchedule 점유 해제 시점
- 현재 MatchConfirmedSchedule은 확정 일정 기록이며 해제 경로는 없다. 구간 겹침은 확정 시 돌보미 구간 잠금과 CONFIRMED 조회로 막는다(ICARE-47). 일반 캘린더 점유(CalendarSlot 연계)를 구현한 것으로 해석하지 않는다.
- 취소 신청, 상대방 동의, ADMIN 승인, 취소 효력 발생 중 언제 일정 제한을 해제할지 결정해야 한다. 해제 후 동일 일정 재요청·재확정 허용 여부와 기존 확정 기록의 보존 방식도 합의 대상이다.
- 향후 취소 상태 전이·일정 제한 해제·감사 기록을 어떤 트랜잭션으로 묶을지, 재확정과 경쟁할 때 잠금 순서·우선순위를 어떻게 유지할지 정해야 한다. 상태만 바뀌고 일정 제한이 남거나, 취소 효력 전 다른 요청이 확정되는 경우를 검수해야 한다.

### 3. 민감접근(ICARE-10) 회수 시점
- 현재 ICARE-10 v0 게이트는 해당 돌보미·양측 확정 증거·CONFIRMED 상태를 모두 충족할 때만 허용한다. CONFIRMED를 벗어나면 게이트는 false, 상세 조회는 404다(ICARE-52, 공통 판정 sensitiveAccessGranted).
- 취소 신청 중에도 CONFIRMED를 유지한다면 그 기간에 접근을 계속 허용할지, 신청 즉시 차단할지 결정해야 한다. 취소 효력 시점·완료 후 종료 시점·분쟁 처리 예외를 구분해 합의해야 한다.
- 접근 허용과 취소가 동시에 진행될 때 판정 시점과 감사 순서를 정해야 한다. 향후 실제 복호화·다운로드가 연결되면 이미 전달된 데이터와 서버의 후속 접근 차단을 구분하고 키 접근·캐시·재열람 회수 범위를 별도 검수해야 한다.

### 4. 취소 사유 코드와 MatchEvent
- 확정 후 취소에 사용할 최종 상태, USER/CAREGIVER/ADMIN별 취소 사유 코드와 필수 입력을 결정해야 한다. 기존 REQUESTED 취소의 null 및 돌보미 거절의 CAREGIVER_DECLINED를 확정 후 취소 코드로 그대로 적용하지 않는다. ICARE-26 자동취소와도 구분한다.
- 취소 신청·승인·거절·효력 발생·일정 해제·접근 회수 중 어떤 동작을 별도 MatchEvent로 남길지 정해야 한다. 전후 상태, 실제 actor/role, 서버 시각, 사유 코드와 정책 버전을 어떻게 연결할지 합의해야 한다.
- 기존 양측 확정 증거와 SENSITIVE_ACCESS_ALLOWED·SENSITIVE_DETAILS_VIEWED 이벤트를 변경·삭제하지 않는 감사 계약을 유지한다. 자유 서술 사유에 개인정보가 포함될 수 있으므로 저장·노출 범위와 보호 정책을 결정해야 한다. 새 상태·코드·API가 구현된 것으로 문서화하지 않는다.

## 관리자 정정 v0 — ICARE-28 (2026-10-15)

개발 진행용 가정이며 공단 합의가 아니다. ICARE-22(매칭 정책)·ICARE-27(확정 후 취소) 합의 후 대체한다.

- **정정 범위**: 관리자 정정은 `POST /api/admin/match-requests/{id}/cancel` 하나뿐이다. REQUESTED·APPROVED·CONFIRMED 신청을 취소한다(CONFIRMED는 ICARE-27, 돌봄 시작 전후 모두). 확정 신청이면 돌보미의 확정 일정 점유를 해제하고, 바우처 청구가 잡고 있는 이용내역은 409 `MATCH_VOUCHER_CLAIMED`로 거부한다. 이용자·돌보미가 이미 취소·거절한 신청은 409 `MATCH_NOT_ADMIN_CANCELLABLE`이다.
- **취소 사유 코드**: `cancelCause=ADMIN_CORRECTION`. 이용자 취소(null), 돌보미 거절(`CAREGIVER_DECLINED`)과 구분하며 자동취소·확정 후 취소 코드와의 체계는 ICARE-26/27 합의 후 정한다.
- **사유 입력**: 필수, 공백 제거 후 1~500자. 개인정보가 들어갈 수 있어 `AdminAuditLog.reason_enc`에 암호화하여 저장하고 관리자 상세에서만 복호화한다. 알림·목록에는 사유를 싣지 않는다.
- **기록**: 같은 트랜잭션에서 MatchEvent(actor ADMIN, from -> `CANCELLED`), AdminAuditLog(entity_type `MATCH_REQUEST`, action `ADMIN_CANCEL`, 전후 상태, 수정 회차), 이용자·돌보미 알림 이벤트 `MATCH_ADMIN_CANCELLED`(업무 키 `MATCH_ADMIN_CANCELLED:{matchEventId}:USER|CAREGIVER`)를 만든다. 업무 메모는 선택이며 `WorkNoteSubjectType.MATCH_REQUEST`에 단계 `MATCH_ADMIN_CANCELLED`로 연결한다(ADMIN_CORRECTION 주제 유형은 쓰지 않는다. 신청 단위 사건 기록과 한 곳에 모으기 위함).
- **재전송·동시성**: 신청 행을 `PESSIMISTIC_WRITE`로 잠그고 이미 관리자가 취소했으면 200 `changed=false`로 아무것도 만들지 않는다. 선택 `expectedStatus`가 현재 상태와 다르면 409 `MATCH_STATE_CONFLICT`(오래된 화면 방지).
- **슬롯**: 취소는 활성 상태(REQUESTED·APPROVED·CONFIRMED) 집계에서 빠지므로 요청 슬롯이 반환된다. 같은 돌보미·같은 일정의 재요청이 가능하다.
- **알림 문구**: 취소 알림 템플릿(발송 문구)과 수신 채널은 미합의이며 기본 안내 문구로 표시한다.
- **정책대기 정정 유형**: 일정(돌봄 시각) 수정, 상태 강제 전환(예: 확정 처리·확정 해제), 돌보미 재배정, 취소 되돌리기, 정정 사유 코드 체계와 정정 가능 기간·승인 절차는 구현하지 않았다.
- **이름 검색**: 회원 이름 조회 원천이 없어 목록은 이름 검색을 계속 400으로 거부한다.

## 확정 마감·자동 취소 v0 — ICARE-26 (2026-10-15)

개발 진행용 가정이며 공단 합의가 아니다. 값은 [정책 협의 목록 §5](policy-consultation.md)와 같다.

- **마감**: 돌보미가 승인(APPROVED)한 시각의 다음 날부터 영업일(월~금, 공휴일은 `gcare.calendar.holidays` 목록 제외)을 세어 3영업일째 23:59:59.999(Asia/Seoul)까지 양측이 모두 확정하지 않으면 자동 취소한다. 마감 시각은 승인 때 `MatchRequest.confirmDeadlineAt`에 저장해 목록·상세에 `confirmDeadlineAt`(epoch ms, 승인 전 null)으로 보여 준다. 정책은 `ConfirmationDeadlinePolicy`, 영업일 판정은 `BusinessCalendar` 인터페이스(기본 `BusinessDayConfirmationDeadlinePolicy`, `ConfiguredBusinessCalendar`)에 있다.
- **대상**: APPROVED만. 돌보미가 응답하지 않은 REQUESTED는 자동 취소하지 않는다.
- **실행**: `POST /api/admin/match-confirmations/process`(ADMIN, CSRF, 시각 입력 없음. 서버 `Clock`이 시각을 정한다)와 스케줄러용 `MatchConfirmationProcessService.runScheduled(Instant)`만 있다(`@Scheduled` 없음, 실행 시각은 익일 안내 `NextDayNoticeSchedule`을 재사용한다). 한 번의 실행이 (1) 마감이 지난 APPROVED를 자동 취소하고 (2) 전날 승인된 APPROVED의 미확정 쪽에 안내를 만든다.
- **자동 취소 효과**: 상태 `CANCELLED`, `cancelCause=AUTO_CANCEL`, MatchEvent(`APPROVED` -> `CANCELLED`, actor `SYSTEM`/role `SYSTEM`), 알림 `MATCH_AUTO_CANCELLED`(키 `MATCH_AUTO_CANCELLED:{matchEventId}:USER|CAREGIVER`), 활성 집계에서 빠져 슬롯 반환. 승인 상태에는 확정 일정 점유가 없어 해제할 것이 없다.
- **익일 안내**: 승인 다음 날 실행에서 `MATCH_CONFIRM_REMINDER`를 아직 확정하지 않은 쪽에만 만든다(키 `MATCH_CONFIRM_REMINDER:{matchRequestId}:USER|CAREGIVER`, 데모 미리보기). 야간 제한은 아직 적용하지 않는다(미결).
- **동시성**: 요청 행을 `PESSIMISTIC_WRITE`로 잠그고 상태·마감을 다시 확인한 뒤 바꾼다. 같은 요청에 대한 최종 확정과 자동 취소가 겹쳐도 결과는 하나이며(확정 또는 취소), 반복 실행은 새 이벤트·알림을 만들지 않는다.
- **임의 결정**: 마감이 지났어도 처리 실행 전의 확정은 받아들인다(마감 시각이 아니라 실행이 확정 창을 닫는다). 승인 이전에 저장된 행(마감 null)은 자동 취소하지 않는다.

## 확정 후 취소 v0 — ICARE-27 (2026-10-15)

개발 진행용 가정이며 공단 합의가 아니다. 값은 [정책 협의 목록 §6](policy-consultation.md)와 같다.

- **정책**: `PostConfirmationCancelPolicy`(기본 `DefaultPostConfirmationCancelPolicy`). 이용자·돌보미는 CONFIRMED 신청을 돌봄 시작 전에만 사유를 입력해 즉시 취소한다(상대 동의·관리자 승인·위약 조건 없음). 시작 후에는 관리자만 취소한다. 바우처 청구가 이용내역을 잡고 있으면(`VoucherClaimUsageLock`) 누구도 취소할 수 없다. 일정 변경은 취소 후 재요청이다.
- **API**: 이용자 `POST /api/match-requests/{id}/confirmed-cancel`, 돌보미 `POST /api/caregiver/match-requests/{id}/confirmed-cancel`. 본문 `{reason(필수, 공백 제거 후 1~500자), note(선택)}`. 오류는 [REST API](rest-api.md)를 따른다.
- **효과**: 상태 `CANCELLED`와 `cancelCause=USER_CONFIRMED_CANCEL|CAREGIVER_CONFIRMED_CANCEL`, 사유는 `MatchRequest.cancel_reason_enc`에 암호화(관리자 상세에서만 복호화, 알림·목록에 싣지 않음), 돌보미 확정 일정 점유(`MatchConfirmedSchedule`) 삭제(이력은 MatchEvent에 남음), MatchEvent(`CONFIRMED` -> `CANCELLED`, 실제 actor/role), 상대방 알림 `MATCH_CONFIRMED_CANCELLED`(키 `MATCH_CONFIRMED_CANCELLED:{matchEventId}`), 선택 업무 메모(단계 `MATCH_CONFIRMED_CANCELLED`). 상세주소·아이 민감정보 열람은 접근 판정이 CONFIRMED 상태를 요구하므로 상태 변경과 동시에 막힌다.
- **관리자**: 위 관리자 정정이 CONFIRMED도 취소한다(시작 전후). 같은 효과에 AdminAuditLog(`ADMIN_CANCEL`, 전후 상태 `CONFIRMED` -> `CANCELLED`)와 `MATCH_ADMIN_CANCELLED` 알림 2건을 만든다. 청구된 이용내역은 409 `MATCH_VOUCHER_CLAIMED`.
- **겹침 판정(ICARE-47)**: 겹침은 CONFIRMED 상태의 요청과 반열린 구간 `[시작, 종료)`로 판정하므로, 취소된 확정 일정은 새 요청·승인·확정을 막지 않는다. 일정 점유 행의 유니크 키도 삭제로 풀린다.
- **잔여 위험**: 취소와 바우처 청구 제출이 동시에 일어나는 경우의 순서 보장은 청구 제출이 신청 행을 잠그지 않아 완전히 닫지 못했다(청구 쪽 변경 필요). 취소 사유 보존 기간·공개 범위는 미합의.

## 합의 기록과 다음 구현

각 결정에는 선택, 적용 상태/대상, 적용 시각, 예외, 합의 근거와 버전을 남긴다. 위 **구현 가정 v0**는 개발 진행용이며, 공단 합의 문안이 나오면 이 절을 대체·버전 올린다. MatchRequest/MatchEvent·점유·접근·알림의 전체 완료는 합의·검수까지 포함한다.

특히 [ICARE-26(미확정 자동취소 및 기한 처리)](#미확정-자동취소-및-기한-처리-쟁점--icare-26-미합의공단-합의-전) 및 [ICARE-27(확정 후 취소 정책)](#확정-후-취소-정책-쟁점--icare-27-미합의공단-합의-전) 쟁점은 공단 사전 정책 합의가 필수적인 선행 조건이며, 임의의 개발 가정을 운영 기본값으로 단정하거나 가짜 REST 엔드포인트·스케줄러 배치를 사전에 구현하지 않는다. 향후 공단과의 정식 합의 결과에 따라 상태 전이 규칙, 취소 사유 코드, 캘린더 점유 해제 및 민감정보 접근 회수 규약을 확정하여 단계별로 반영한다.

코드·운영 설정·실제 발송·금전 처리에 미합의 값을 운영 기본으로 단정하지 않는다. ICARE-22와 관련 구현 이슈의 완료 기준은 운영 합의 및 해당 동작의 검수까지 포함한다.

## ICARE-47 확정 일정 구간 겹침 차단 (2026-10-15)

- 변경: 요청 생성·돌보미 승인·양측 확정에서 같은 돌보미의 CONFIRMED 일정과 **구간 겹침**을 409 `MATCH_SCHEDULE_CONFLICT`로 거부한다. 기존에는 시작·종료 시각이 정확히 같을 때만 거부했다.
- 판정: 반열린 구간 `[careStartAt, careEndAt)`. `기존.start < 신규.end and 기존.end > 신규.start`이면 겹침이며 맞닿은 일정(10–12시, 12–14시)은 허용한다. 경계 판정은 ICARE-22 합의 전 개발 가정이다.
- 동시성: 확정 호출은 자녀 잠금 → 돌보미 겹침 구간 활성 요청 잠금(id 순) → 요청 행 잠금 순서로 진행한다. H2에서 부분 겹침 동시 확정 1건 성공/1건 409를 검증했다. 운영 DB의 잠금·격리 동작은 DB 확정 후 다시 검증해야 한다(ICARE-54).
- 범위 밖: 요청 3명 제한의 "동일 일정"(정확 동등)과 같은 자녀 이중 확정(ICARE-48)은 바꾸지 않았다.
- TDD: RED `MatchRequestApiTest` 40건/실패4(부분 겹침 승인 200, 부분 겹침 확정 200, 동시 부분 겹침 [200,200], 겹치는 요청 생성 201). GREEN 40건/실패0을 3회 반복했다.

## ICARE-48 같은 자녀·일정 이중 확정 차단 (2026-10-15)

- 변경: 양측 확정의 마지막 증거로 `CONFIRMED`가 되는 시점에, 요청의 자녀 중 하나라도 같은 일정에 이미 `CONFIRMED` 요청(다른 돌보미 포함)이 있으면 409 `MATCH_ALREADY_CONFIRMED`로 거부한다. 요청 생성 단계의 같은 코드와 판정 기준을 공유한다. 실패한 호출의 증거·상태·일정 기록·이벤트는 모두 롤백한다.
- 판정: "같은 일정"은 요청 생성 3명 제한과 같은 사본 `careStartAt`·`careEndAt` **정확 동등**이다. 자녀 집합이 일부만 겹쳐도 차단한다. 같은 자녀의 구간 겹침(정확 동등이 아닌 일정)은 차단하지 않으며, 같은 자녀의 겹치는 일정 처리 기준은 ICARE-22 정책 합의가 필요하다.
- 첫 번째 증거(한쪽 확정)는 차단하지 않고 최종 확정만 차단한다. 같은 자녀·일정의 다른 대기 요청(REQUESTED·APPROVED)은 자동 취소하지 않는다. 자동 정리 여부·사유 코드·알림은 ICARE-22/26 합의 전이라 구현하지 않았다.
- 동시성: 확정 호출은 원천 자녀 행을 childId 순서로 `PESSIMISTIC_WRITE` 잠근 뒤 검사한다. 같은 자녀를 가진 두 확정은 돌보미가 달라도 자녀 잠금에서 직렬화되고, 나중 호출은 먼저 커밋된 `CONFIRMED`를 조회해 거부된다. H2에서 서로 다른 돌보미의 동시 최종 확정 1건 200/1건 409를 3회 반복 검증했다. 운영 DB의 잠금·격리 동작은 DB 확정 후 다시 검증해야 한다(ICARE-54).
- TDD: RED `MatchRequestApiTest` 42건/실패2(순차 이중 확정 200, 동시 이중 확정 [200,200]). GREEN 42건/실패0을 3회 반복했다.

## ICARE-49 매칭 요청 대상 돌보미 승인 검증 (2026-10-15)

- 변경: `POST /api/match-requests`가 대상 돌보미의 심사 승인 상태를 서버에서 검사한다. 기존에는 caregiverId 형식과 본인 여부만 검사했다.
- 기존 데이터 원천: 항목별 불변 `ReviewDecision`(result `APPROVE`/`SUPPLEMENT`/`REJECT`, `validFrom`/`validTo`)과 프로필 제출본(`CaregiverProfileRevision`)만 있다. 돌보미 단위 종합 승인 플래그, 필수 심사 항목 목록, 활동 가능·정지 플래그, 승인 공개 프로필은 없다.
- 개발 가정 v0: 결정이 있는 가장 최근 제출본의 항목별 최신 결정이 1건 이상이고 모두 `APPROVE`이며 서버 날짜가 유효기간(양끝 포함) 안이면 요청 가능하다. 그 외(미존재 포함)는 409 `MATCH_CAREGIVER_NOT_ELIGIBLE`. 공단 합의 완료가 아니다.
- 정책대기/미구현: 필수 심사 항목 집합, 활동 가능 여부(ICARE-19/29), 승인 공개 프로필(ICARE-14), 돌보미 동의 상태 반영, 날짜 판정 시간대, 승인·확정 시점 재검사, 승인 취소와 요청 생성의 동시성(심사 결정 행을 잠그지 않음).
- TDD: RED `MatchRequestApiTest` 44건/실패2(미승인·만료 대상 201, 재제출 후 반려 대상 201). GREEN `MatchRequestApiTest,AdminMatchRequestApiTest` 48건/실패0을 3회 반복했다. 기존 요청 fixture는 `ApprovedCaregiverFixture`로 실제 프로필 제출·관리자 심사 서비스를 통해 승인 돌보미를 만든 뒤 요청하며 테스트 의도는 바꾸지 않았다.
