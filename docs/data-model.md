# 아이돌봄 매칭 서비스 — 공통 논리 데이터 모델

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 논리 설계 (ERD · 데이터 사전 · 제약 · 보호/보존) |
| 이슈 | [ICARE-46](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/issues/c3d0c23a-d7b1-45d3-b028-7bca9dd9409e/) |
| 범위 | SFR-01~17 구현을 위한 논리 모델. SFR-18·채팅·송금·좌표·반복일정·일지 본문·전자계약은 필수 엔티티로 강제하지 않음 |
| 참고 | [PRD](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/), [docs/벤치마킹-데이터구조-UX.md](벤치마킹-데이터구조-UX.md) |
| 협업 계약 | `MemberPrincipal` = SSO 검증된 `memberId` + `displayName` + role 집합 `{ADMIN, USER, CAREGIVER}` 만 신뢰 |
| API·UI 참고 | 업무 경계는 REST 리소스 API를 우선한다. 프론트엔드 라이브러리는 CDN 로드를 전제로 하며, 본 문서는 리소스 식별자·소유권·상태 필드만 정의한다(엔드포인트·CDN URL 명세 아님). |
| 작성일 | 2026-10-13 |
| 개정 | 2026-10-15 ICARE-38 `bank-accounts.md` 교차링크. 2026-10-13 검토 보완(프로필 revision·계좌/금액 snapshot·알림 dispatch/attempt·수요 snapshot·실적/후기 필드) |
| 상태 | 논리 초안. 물리 DDL·DB 제품·미확정 운영 정책은 확정하지 않음 |
| 영속성 | JPA(`javax.persistence`) 사용. DB 제품은 미확정이며 `.env`의 PostgreSQL 정보는 운영 DB 선정 근거가 아님. |

## 1. 설계 원칙

1. **수요와 요청 분리**: `CareDemand`(현재 편집본)와 `MatchRequest`(돌보미별 요청)를 분리한다. 요청·통계·심사는 **제출/요청 시점 snapshot**을 우선한다.
2. **복수 자녀**: 자녀 원천은 `Child`, 현재 수요 연결은 `DemandChild`, 요청에 묶인 불변 연결은 `DemandChildSnapshot`으로 표현한다.
3. **작성 버퍼 / 제출 revision / 공개본 분리**: 돌보미 프로필은 편집 버퍼(`CaregiverProfileWorking`)와 제출 불변 revision(`CaregiverProfileRevision`)과 승인 공개본을 분리한다. 증빙 파일도 버전 행으로 보존한다.
4. **사실 분리**: 활동/미활동(`ActivityReport`)과 이용/미이용(`SatisfactionReview`)은 서로 다른 사실이다. 불일치 시 업무 진실값은 **미확정(ICARE-22)**.
5. **상태 코드 (ICARE-22 합의 전 후보)**:
   - `CareDemand.writeStatus = DRAFT` 후보는 **수요 작성 중**을 뜻한다. `MatchRequest` 상태 후보 목록에는 넣지 않는다.
   - 자동취소 후보는 `MatchRequest.status = CANCELLED` + `cancelCause = AUTO_UNCONFIRMED` 형태다. 별도 `AUTO_CANCEL` 상태 코드는 후보로 두지 않는다. 코드·기산 확정은 ICARE-22.
   - `NO_SHOW`는 상태 후보이며 채택·판정 주체·바우처 영향은 **미확정**.
6. **시간대**: 업무 시각·기한 계산의 논리 기준은 `Asia/Seoul`을 **제안**한다. 영업일·기산점·저장 시각 정규화는 **미확정**.
7. **신뢰 경계**: `MemberPrincipal`은 SSO가 검증한 값만 사용한다. 클라이언트가 보낸 memberId·role은 권한 결정에 쓰지 않는다.
8. **제외 범위**: 채팅, 송금/정산 이체, 지도 좌표, 반복일정 템플릿, 활동일지 본문/체크리스트, 전자계약 본문은 필수 엔티티로 두지 않는다.
9. **논리 타입 표기**: 아래 `timestamptz`, `json`, `bytes`, `decimal`, `date`, `boolean`, `string`, `int`는 **추상 논리 타입**이다. 특정 DB 제품의 네이티브 타입·DDL을 확정하지 않는다.
10. **JPA와 DB 독립성**: 표준 엔티티 매핑·JPQL/Criteria를 우선하고 트랜잭션은 서비스에서 관리한다. DB 전용 타입·SQL·ID 생성 전략은 필요성을 확인하여 분리한다. 드라이버·dialect는 환경 설정으로 제공하며, 운영 스키마 자동 변경은 금지한다. DB 확정 후 타입·인덱스·잠금·동시성 제약과 마이그레이션을 실제 DB에서 검증한다. [JPA 초기 설정](persistence.md)과 [동의 매핑·API](consent.md)를 구현했으며 실제 DB 연동은 아직 미구현/미검증이다.

## 2. 논리 ERD (Mermaid)

```mermaid
erDiagram
    MEMBER ||--o{ MEMBER_ROLE : has
    MEMBER ||--o{ CHILD : owns
    MEMBER ||--o{ CARE_DEMAND : creates
    MEMBER ||--o| CAREGIVER : "may be"
    MEMBER ||--o{ CONSENT : current
    MEMBER ||--o{ CONSENT_HISTORY : history
    MEMBER ||--o{ FAVORITE_CAREGIVER : favorites
    MEMBER ||--o| VOUCHER_ELIGIBLE_USER : "may be"
    MEMBER ||--o| VOUCHER_ACCOUNT : "current account"
    MEMBER ||--o{ VOUCHER_ACCOUNT_SNAPSHOT : "claim snapshots"
    MEMBER ||--o{ VOUCHER_CLAIM : claims
    MEMBER ||--o{ NOTIFICATION_DISPATCH : receives
    MEMBER ||--o{ ADMIN_AUDIT_LOG : "acts as admin"

    CARE_DEMAND ||--|{ DEMAND_CHILD : "current link"
    CARE_DEMAND ||--o{ CARE_DEMAND_SNAPSHOT : freezes
    CHILD ||--o{ DEMAND_CHILD : linked
    CARE_DEMAND_SNAPSHOT ||--|{ DEMAND_CHILD_SNAPSHOT : "frozen children"
    CARE_DEMAND_SNAPSHOT ||--o{ MATCH_REQUEST : "request uses"

    CAREGIVER ||--|| CAREGIVER_PROFILE_WORKING : edits
    CAREGIVER ||--o{ CAREGIVER_PROFILE_REVISION : submits
    CAREGIVER ||--o| CAREGIVER_PROFILE_PUBLIC : publishes
    CAREGIVER ||--o{ AVAILABILITY_SLOT : offers
    CAREGIVER ||--o{ BLOCKED_SLOT : blocks
    CAREGIVER ||--o{ CREDENTIAL_DOC : submits
    CAREGIVER ||--o{ REVIEW_DECISION : reviewed
    CAREGIVER ||--o{ MATCH_REQUEST : receives
    CAREGIVER ||--o{ CALENDAR_OCCUPANCY : occupies

    CAREGIVER_PROFILE_REVISION ||--o{ REVIEW_DECISION : "profile source"
    CAREGIVER_PROFILE_REVISION ||--o| CAREGIVER_PROFILE_PUBLIC : "publish source"
    CREDENTIAL_DOC ||--o{ REVIEW_DECISION : "credential source"

    MATCH_REQUEST ||--o{ MATCH_EVENT : emits
    MATCH_REQUEST ||--o| ACTIVITY_REPORT : "activity fact"
    MATCH_REQUEST ||--o| SATISFACTION_REVIEW : "usage fact"
    MATCH_REQUEST ||--o| CALENDAR_OCCUPANCY : "confirmed hold"
    MATCH_REQUEST ||--o{ NOTIFICATION_DISPATCH : notifies
    MATCH_REQUEST ||--o{ CLAIM_ITEM : "may be claimed"

    VOUCHER_ELIGIBLE_USER }o--|| VOUCHER_CATEGORY : categorized
    VOUCHER_CATEGORY ||--o{ VOUCHER_AMOUNT_RULE : versions
    VOUCHER_ACCOUNT ||--o{ VOUCHER_ACCOUNT_SNAPSHOT : "captures from"
    VOUCHER_CLAIM }o--|| VOUCHER_ACCOUNT_SNAPSHOT : "uses snapshot"
    VOUCHER_CLAIM ||--|{ CLAIM_ITEM : lines
    VOUCHER_CLAIM ||--o| VOUCHER_PAYOUT : payout
    CLAIM_ITEM }o--|| VOUCHER_AMOUNT_RULE : "applies rule"

    NOTIFICATION_DISPATCH ||--|{ NOTIFICATION_ATTEMPT : attempts
    NOTIFICATION_ATTEMPT ||--o| NOTIFICATION_ATTEMPT : "parent retry of"

    CONSENT_ITEM_DEF ||--o{ CONSENT : typed
    CONSENT_ITEM_DEF ||--o{ CONSENT_HISTORY : typed
    REVIEW_CATEGORY_DEF ||--o{ REVIEW_DECISION : categorizes
    PROFILE_VISIBILITY_RULE ||--o{ CAREGIVER_PROFILE_PUBLIC : scopes

    MEMBER {
        string memberId PK
        string displayName
        string externalSsoSubject UK
        string contactPhone
        timestamptz createdAt
        timestamptz updatedAt
    }

    MEMBER_ROLE {
        string memberId PK, FK
        string roleCode PK
    }

    CHILD {
        string childId PK
        string memberId FK
        string gender
        string relation
        string birthYearMonth
        bytes allergyEnc
        bytes medicationEnc
        bytes disabilityDiseaseEnc
        bytes notesEnc
        string writeStatus
        timestamptz createdAt
        timestamptz updatedAt
    }

    CARE_DEMAND {
        string demandId PK
        string memberId FK
        string writeStatus
        bytes addressDetailEnc
        string regionCode
        string preferredPool
        string contactableTime
        string careType
        timestamptz careStartAt
        timestamptz careEndAt
        boolean multiChildCare
        boolean cctvPresent
        timestamptz createdAt
        timestamptz updatedAt
    }

    DEMAND_CHILD {
        string demandId PK, FK
        string childId PK, FK
    }

    CARE_DEMAND_SNAPSHOT {
        string demandSnapshotId PK
        string demandId FK
        int snapshotNo
        json conditionPayload
        bytes addressCiphertext
        int sourceRevision
        string memberId
        timestamptz capturedAt
    }

    DEMAND_CHILD_SNAPSHOT {
        string demandSnapshotId PK, FK
        string childId PK
        json childPayload
    }

    CAREGIVER {
        string caregiverId PK
        string memberId FK, UK
        string approvalStatus
        date approvalExpiresOn
        string jobTypeCode
        string regionCode
        string ageBandCode
        timestamptz createdAt
        timestamptz updatedAt
    }

    CAREGIVER_PROFILE_WORKING {
        string caregiverId PK, FK
        json profilePayload
        timestamptz updatedAt
    }

    CAREGIVER_PROFILE_REVISION {
        string profileRevisionId PK
        string caregiverId FK
        int revisionNo
        json profilePayload
        timestamptz submittedAt
    }

    CAREGIVER_PROFILE_PUBLIC {
        string caregiverId PK, FK
        int publicVersion
        string sourceProfileRevisionId FK
        json publicPayload
        timestamptz publishedAt
    }

    AVAILABILITY_SLOT {
        string slotId PK
        string caregiverId FK
        timestamptz startAt
        timestamptz endAt
    }

    BLOCKED_SLOT {
        string slotId PK
        string caregiverId FK
        timestamptz startAt
        timestamptz endAt
        string source
        string reason
    }

    CALENDAR_OCCUPANCY {
        string occupancyId PK
        string caregiverId FK
        string matchRequestId FK, UK
        timestamptz startAt
        timestamptz endAt
        string status
    }

    CREDENTIAL_DOC {
        string credentialDocId PK
        string caregiverId FK
        string docType
        int docVersion
        string storageRef
        string contentChecksum
        timestamptz submittedAt
        boolean immutable
    }

    REVIEW_DECISION {
        string decisionId PK
        string caregiverId FK
        string categoryCode FK
        string result
        string sourceProfileRevisionId FK
        string credentialDocId FK
        string reviewerMemberId FK
        string reason
        date validFrom
        date validTo
        timestamptz decidedAt
    }

    MATCH_REQUEST {
        string matchRequestId PK
        string demandId FK
        string demandSnapshotId FK
        string caregiverId FK
        string status
        string cancelCause
        string cancelReasonText
        boolean userConfirmed
        boolean caregiverConfirmed
        timestamptz userConfirmedAt
        timestamptz caregiverConfirmedAt
        timestamptz approvedAt
        timestamptz autoCancelDeadlineAt
        timestamptz caregiverContactRevealedAt
        timestamptz userContactRevealedAt
        timestamptz sensitiveGrantedAt
        timestamptz sensitiveRevokedAt
        timestamptz createdAt
        timestamptz updatedAt
    }

    MATCH_EVENT {
        string eventId PK
        string matchRequestId FK
        string fromStatus
        string toStatus
        string actorMemberId
        string actorRole
        string reasonCode
        string reasonText
        json evidenceSnapshot
        timestamptz occurredAt
    }

    CONSENT_ITEM_DEF {
        string itemCode PK
        int documentVersion PK
        boolean required
        string bodyRef
        date effectiveFrom
    }

    CONSENT {
        string memberId PK, FK
        string itemCode PK
        int documentVersion
        string state
        timestamptz stateChangedAt
    }

    CONSENT_HISTORY {
        string historyId PK
        string memberId FK
        string itemCode
        int documentVersion
        string action
        timestamptz actedAt
    }

    FAVORITE_CAREGIVER {
        string memberId PK, FK
        string caregiverId PK, FK
        timestamptz createdAt
    }

    ACTIVITY_REPORT {
        string matchRequestId PK, FK
        string activityFlag
        string inactiveReasonCode
        string reporterMemberId FK
        timestamptz createdAt
        timestamptz updatedAt
        timestamptz reportedAt
    }

    SATISFACTION_REVIEW {
        string matchRequestId PK, FK
        string usageFlag
        int score
        string reviewText
        boolean completed
        string reviewerMemberId FK
        timestamptz createdAt
        timestamptz updatedAt
        timestamptz reviewedAt
        timestamptz completedAt
    }

    VOUCHER_ELIGIBLE_USER {
        string memberId PK, FK
        string categoryCode FK
        string eligibilityStatus
        timestamptz approvedAt
    }

    VOUCHER_CATEGORY {
        string categoryCode PK
        string name
        boolean active
    }

    VOUCHER_AMOUNT_RULE {
        string amountRuleId PK
        string categoryCode FK
        int amountVersion
        decimal amount
        date effectiveFrom
        date effectiveTo
    }

    VOUCHER_ACCOUNT {
        string accountId PK
        string memberId FK, UK
        bytes accountEnc
        string evidenceRef
        int consentDocVersion
        timestamptz updatedAt
    }

    VOUCHER_ACCOUNT_SNAPSHOT {
        string accountSnapshotId PK
        string memberId FK
        string sourceAccountId FK
        bytes accountEnc
        string evidenceRef
        int consentDocVersion
        timestamptz capturedAt
    }

    VOUCHER_CLAIM {
        string claimId PK
        string memberId FK
        string accountSnapshotId FK
        string status
        timestamptz claimedAt
    }

    CLAIM_ITEM {
        string claimId PK, FK
        string matchRequestId PK, FK, UK
        string amountRuleId FK
        int amountVersion
        string categoryCodeSnapshot
        decimal lineAmount
    }

    VOUCHER_PAYOUT {
        string payoutId PK
        string claimId FK, UK
        string status
        decimal paidAmount
        timestamptz paidAt
    }

    NOTIFICATION_DISPATCH {
        string dispatchId PK
        string businessSendKey UK
        string businessEventId
        string channel
        string templateCode
        int templateVersion
        string recipientMemberId FK
        string matchRequestId FK
        string sendMode
        timestamptz createdAt
    }

    NOTIFICATION_ATTEMPT {
        string attemptId PK
        string dispatchId FK
        string parentAttemptId FK
        int attemptNo
        string result
        string errorDetail
        string providerResponseRef
        timestamptz requestedAt
        timestamptz finishedAt
    }

    ADMIN_AUDIT_LOG {
        string auditId PK
        string adminMemberId FK
        string entityType
        string entityId
        string action
        json beforeSnapshot
        json afterSnapshot
        string reason
        timestamptz occurredAt
    }

    REVIEW_CATEGORY_DEF {
        string categoryCode PK
        string name
        string targetKind
        boolean active
    }

    PROFILE_VISIBILITY_RULE {
        string ruleId PK
        json visibleFieldSet
        int ruleVersion
        timestamptz effectiveAt
    }
```

## 3. 데이터 사전

공통 표기:

- **PK / FK**: 논리 키. 물리 타입·시퀀스·인덱스 문법은 미확정.
- **필수**: Y=항상 필수, C=상태·역할·대상 종류 조건부, N=선택.
- **시간**: 업무 기준 제안 `Asia/Seoul`. 속성명 `*At` / `*On`.
- **버전·revision·snapshot**: 과거 심사·청구·요청 조건을 재현하기 위한 불변 사본.
- **논리 타입**: `timestamptz`/`json`/`bytes`/`decimal` 등은 §1.9 추상 타입. DB 제품 확정 아님.
- **보존/삭제**: 논리 분리. 기간·파기 절차는 **미확정(공단 정책)**.

### 3.1 Member · MemberRole

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| memberId | PK | Y | string | canonical. `MemberPrincipal.memberId`와 동일 |
| displayName | | Y | string | SSO 검증 displayName |
| externalSsoSubject | UK | Y | string | SSO 주체. 프로토콜·클레임 매핑 **미확정** |
| contactPhone | | C | string | 알림·승인 공개용. 저장 보호 방식 **미확정** |
| createdAt / updatedAt | | Y | timestamptz | |

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| memberId | PK, FK→Member | Y | string | |
| roleCode | PK | Y | string | `ADMIN` \| `USER` \| `CAREGIVER` 후보. 집합 보유 |

관계: Member 1 — N MemberRole.  
권한: REST 리소스 요청마다 서버에서 role + 소유권 검사. 메뉴 숨김으로 대체하지 않는다.

### 3.2 Child · CareDemand · DemandChild · Snapshot

#### Child (현재 원천)

구현 체크포인트: [아이 JPA·REST 계약](children.md)에서 Child 엔티티·본인 CRUD와 [민감필드 저장 보호](sensitive-storage.md)의 versioned binary envelope를 연결했다. `/api/children/**`의 USER URL ACL 및 인가 경계는 [아이정보 접근 경계](access-control.md#아이정보-rest-접근-경계--icare-18)를 따른다. revision·등록 요청 키·보관 시각은 구현 보강 필드다. H2 합성 데이터로 경계를 검증했으며 수요 연결·확정 후 공개·운영 DB/키/정책 승인은 아직 완료하지 않았다.

| 속성 | PK/FK | 필수 | 보호 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- | --- |
| childId | PK | Y | | string | |
| memberId | FK→Member | Y | | string | 소유 사용자 |
| gender | | C | 일반 | string | 작성완료 시 필수 여부는 폼 정책 |
| relation | | C | 일반 | string | |
| birthYearMonth | | C | 일반 | string | |
| allergyEnc | | N | 민감·암호화 | bytes | 확정 전 돌보미 API 반환 금지 |
| medicationEnc | | N | 민감·암호화 | bytes | |
| disabilityDiseaseEnc | | N | 민감·암호화 | bytes | |
| notesEnc | | N | 민감·암호화 | bytes | |
| writeStatus | | Y | | string | 후보: `DRAFT` \| `COMPLETE` (ICARE-22·폼 정책과 정합) |
| createdAt | | Y | | timestamptz | |
| updatedAt | | Y | | timestamptz | |

#### CareDemand (현재 편집본)

구현 체크포인트: [수요 API 계약](care-demands.md)에서 현재 작성본·아이 연결·주소 암호화·본인 CRUD 및 [불변 사본·REST·화면](care-demands.md#complete-불변-사본--icare-17-슬라이스-a)을 연결했다. `/api/care-demands/**` 및 화면의 USER URL ACL/인가 경계는 [수요·사본 접근 경계](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17)를 따른다. 매칭 요청(`MatchRequest`) 연계·확정 공개·운영 환경은 아직 남아 있다.

| 속성 | PK/FK | 필수 | 보호 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- | --- |
| demandId | PK | Y | | string | |
| memberId | FK→Member | Y | | string | |
| writeStatus | | Y | | string | 후보: `DRAFT`(작성 중) \| `COMPLETE`. MatchRequest 상태 아님 |
| addressDetailEnc | | C | 민감·암호화 | bytes | 확정 후 해당 매칭 돌보미만 열람 |
| regionCode | | C | 일반 | string | 검색·통계용 |
| preferredPool | | C | | string | |
| contactableTime | | C | | string | |
| careType | | C | | string | |
| careStartAt / careEndAt | | C | | timestamptz | 작성완료·요청 시 유효 구간 |
| multiChildCare | | N | | boolean | |
| cctvPresent | | N | | boolean | |
| createdAt / updatedAt | | Y | | timestamptz | |

#### DemandChild (현재 연결, 가변)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| demandId | PK, FK→CareDemand | Y | string | |
| childId | PK, FK→Child | Y | string | 동일 member 소유 Child만 |

#### CareDemandSnapshot (제출/요청 시점 불변)

구현 체크포인트: [수요 API 계약 — COMPLETE 불변 사본](care-demands.md#complete-불변-사본--icare-17-슬라이스-a), [본인 사본 이력 REST](care-demands.md#본인-사본-이력-rest--icare-17-슬라이스-b), [본인 사본 이력 화면 계약](care-demands.md#본인-사본-이력-화면-계약--icare-17), [REST API 명세](rest-api.md#본인-돌봄-수요-불변-사본-조회--icare-17-슬라이스-b-구현됨)를 연결했다.

| 속성 | PK/FK | 필수 | 보호 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- | --- |
| demandSnapshotId | PK | Y | | string | 사본 UUID |
| demandId | FK→CareDemand | Y | | string | 원천 수요(수정·삭제되어도 snapshot 불변, CASCADE 없음) |
| snapshotNo | | Y | | int | demandId 내 1부터 증가. UK(demandId, snapshotNo) |
| conditionPayload | | Y | 일반 | json | 요청 시점 조건 사본: 지역·희망인력풀·연락가능시간·돌봄유형·일시(UTC)·동시돌봄·CCTV (상세주소 제외) |
| addressCiphertext | | C | 민감·암호화 | bytes | snapshot ID / owner / addressDetail AAD로 재암호화한 별도 BLOB |
| sourceRevision | | Y | | int | 동결 당시 원천 CareDemand @Version |
| memberId | | Y | | string | 원천 작성 회원 ID |
| capturedAt | | Y | | timestamptz | 동결 시각 (UTC epoch millisecond) |

* **생성 트리거 (슬라이스 A 구현됨)**: 실제 등록/수정으로 `writeStatus = COMPLETE` 값이 저장되면 같은 서비스 트랜잭션에서 원천 @Version 갱신과 함께 `CareDemandSnapshot`과 선택된 모든 `DemandChildSnapshot`을 삽입한다. `DRAFT`에는 생성하지 않는다. 무변경 재시도(동일 등록 키/동일 PUT)는 사본을 추가하지 않는다.
* **불변성 및 삭제 방지**: 모든 컬럼은 `updatable=false`이며 사본 수정·삭제 API/메서드를 제공하지 않는다. 현재 수요/자녀 수정·연결 교체·보관 삭제가 발생해도 과거 사본은 유지되며, `demandId` FK에 삭제 CASCADE가 없다.
* **암호화 및 AAD**: 상세주소는 conditionPayload JSON에 넣지 않고 `snapshot ID / owner / addressDetail` AAD로 재암호화하여 `addressCiphertext`에 저장한다.

#### DemandChildSnapshot

| 속성 | PK/FK | 필수 | 보호 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- | --- |
| demandSnapshotId | PK, FK→CareDemandSnapshot | Y | | string | 사본 FK (CASCADE 없음) |
| childId | PK | Y | | string | 원천 childId 참조값 (원천 Child 삭제·변경과 무관하게 이력 키로 유지, Child FK 제약 없음) |
| childPayload | | Y | 혼합 | json | 성별·관계·생년월·작성상태·원천 revision 및 childId/owner/field AAD 유지된 민감필드 암호문 |

카디널리티: CareDemand 1 — N DemandChild(현재). CareDemand 1 — N CareDemandSnapshot — N DemandChildSnapshot. MatchRequest는 `demandSnapshotId`로 불변 조건·자녀 집합을 가리킨다.

#### 사본 조회 REST 및 사용자 화면 계약 요약

* **본인 read-only REST (슬라이스 B 구현됨)**:
  - `GET /api/care-demands/{demandId}/snapshots?page=0&size=20`: 목록 조회 (`items`, `total`, `page`, `size`), `snapshotNo` 내림차순 정렬.
  - `GET /api/care-demands/{demandId}/snapshots/{snapshotId}`: 특정 사본 단건 상세 조회.
  - **민감정보 배제**: 상세주소는 마스킹 없이 응답에서 완전히 제외하며, 아이 민감정보 평문/암호문, memberId, 원본 payload는 반환하지 않는다. 자녀 목록(`children`)은 비민감 일반 정보인 `childId`, `gender`, `relation`, `birthYearMonth` 4종만 제공한다.
  - **권한 및 소유권**: 본인 USER 권한과 필수 동의를 검사하며 보관된 수요 사본도 조회 가능하다. 타인/없는 수요나 다른 수요의 사본 요청은 404를 반환한다.
  - 상세 명세: [수요 API 계약 — 본인 사본 이력 REST](care-demands.md#본인-사본-이력-rest--icare-17-슬라이스-b), [REST API 명세](rest-api.md#본인-돌봄-수요-불변-사본-조회--icare-17-슬라이스-b-구현됨).
* **사용자 화면 경로 (구현됨)**:
  - `/user/care-demands/{demandId}/snapshots`: 본인 돌봄 수요 불변 사본 목록 및 상세 확인 화면. Thymeleaf SSR + Alpine.js, KRDS 표준 UI 적용, 비민감 필드만 렌더링.
  - `/user/care-demands`: 등록 돌봄 수요 목록 각 항목에 `사본 이력` 진입 링크 제공.
  - 사이트맵(`/sitemap`) 및 워크스페이스(`/user`)의 `돌봄·아이정보` 그룹에서 `돌봄 수요 관리`(`/user/care-demands`) 진입 보장.
  - 상세 명세: [수요 API 계약 — 본인 사본 이력 화면 계약](care-demands.md#본인-사본-이력-화면-계약--icare-17).
* **미구현 및 잔여 경계**:
  - 사본 키워드 검색·필터, 사용자 선택 정렬(헤더 클릭), `MatchRequest`와의 실제 연계, 확정 돌보미 공개, 운영 DB/JNDI/SSO/키 수명 및 실제 동시성 경쟁 검증은 남아 있다.

### 3.3 Caregiver · Profile revision · 증빙 · 심사 · 일정

#### Caregiver

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| caregiverId | PK | Y | string | |
| memberId | FK→Member, UK | Y | string | 1:1 |
| approvalStatus | | Y | string | 후보 예: `NONE` \| `PENDING` \| `APPROVED` \| `SUPPLEMENT` \| `REJECTED` \| `EXPIRED` |
| approvalExpiresOn | | C | date | 만료 후 검색 노출 정책 **미확정** |
| jobTypeCode | | N | string | 검색·통계용 직종. **원천(SSO/프로필/관리자입력) 미확정** |
| regionCode | | N | string | 활동 지역 집계용. 원천·코드체계 **미확정** |
| ageBandCode | | N | string | 나이대 집계용. 산출 방식 **미확정** |
| createdAt / updatedAt | | Y | timestamptz | |

`jobTypeCode` 등은 SFR-17 통계 항목 수용을 위한 **논리 슬롯**이다. 값이 어디서 채워지는지는 합의 전 강제하지 않는다.

#### CaregiverProfileWorking (가변 편집 버퍼)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| caregiverId | PK, FK→Caregiver | Y | string | 돌보미당 현재 작성 버퍼 1행 |
| profilePayload | | Y | json | 성별·생년월·자격·경력·가능연령·유형·지역·시간·희망시급·긴급·자기소개 등 |
| updatedAt | | Y | timestamptz | |

임시저장은 이 행을 갱신한다. **과거 제출본을 덮어쓰지 않는다.**

#### CaregiverProfileRevision (제출 불변 revision)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| profileRevisionId | PK | Y | string | 심사·공개본이 참조하는 실제 FK 대상 |
| caregiverId | FK→Caregiver | Y | string | UK(caregiverId, revisionNo) |
| revisionNo | | Y | int | 제출 순서. 1부터 증가 |
| profilePayload | | Y | json | 제출 시점 전체 사본. 제출 후 변경 금지(immutable) |
| submittedAt | | Y | timestamptz | |

심사 제출 시 Working 내용을 복사해 Revision을 **append**한다. ReviewDecision·공개본은 `revisionNo` 단독이 아니라 `profileRevisionId`로 연결한다.

#### CaregiverProfilePublic (현재 공개본)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| caregiverId | PK, FK→Caregiver | Y | string | 현재 검색/상세에 쓰는 공개 스냅샷 1행 |
| publicVersion | | Y | int | 공개본 발행 순번 |
| sourceProfileRevisionId | FK→CaregiverProfileRevision | Y | string | 어느 제출 revision에서 발행했는지 |
| publicPayload | | Y | json | `ProfileVisibilityRule`로 걸러진 필드 |
| publishedAt | | Y | timestamptz | |

구현 체크포인트(ICARE-14): 실제 테이블 `gcare_profile_public`은 논리 설계와 달리 caregiverId당 1행이 아니라 `(memberId, versionNo)` 이력 행을 append한다. 컬럼은 publicId PK, memberId, submission FK, versionNo, ruleRevision, rulePolicyVersion, 암호화된 공개 필드 JSON, publishedAt이며 수정하지 않는다. 제공 여부는 행 상태가 아니라 조회 시 [현재 승인 판정](review-categories.md#공개-범위-적용과-승인-공개본--icare-14)으로 결정한다. 읽기 API는 [REST](rest-api.md#승인-돌보미-공개-프로필--icare-14)를 본다. 승인 뱃지·검색 목록·연락처 공개 시점은 아직 구현하지 않았다.

검색·상세 REST 리소스는 공개본만 반환한다. (이전 상태 메모: 관심 명단·검색 카드와의 선행 갭은 ICARE-14 구현으로 읽기 모델 부분이 해소되었다.) 관심 명단·검색 카드와의 선행 갭은 [관심 돌보미 계약(ICARE-20 A)](favorite-caregivers.md#3-공개-요약상세--profilepublic--공개범위--검색-선행-갭) 및 [검색 준비 문서](caregiver-search-readiness.md#21-profilepublic공개-프로필의-부재-icare-14-연계-갭)를 본다. 논리 표만으로 공개프로필 구현 완료로 단정하지 않는다.

#### CredentialDoc (증빙 파일 버전 행, immutable)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| credentialDocId | PK | Y | string | 파일 버전마다 새 PK. 교체 시 이전 행 유지 |
| caregiverId | FK→Caregiver | Y | string | |
| docType | | Y | string | 자격·경력·범죄사실 등 |
| docVersion | | Y | int | 동일 caregiverId+docType 내 증가. UK(caregiverId, docType, docVersion) |
| storageRef | | Y | string | 저장 키. URL 추측 다운로드 금지 |
| contentChecksum | | N | string | 무결성 검증용(알고리즘 **미확정**) |
| submittedAt | | Y | timestamptz | |
| immutable | | Y | boolean | 제출 후 true. 내용 변경 금지 |

#### ReviewDecision

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| decisionId | PK | Y | string | |
| caregiverId | FK→Caregiver | Y | string | |
| categoryCode | FK→ReviewCategoryDef | Y | string | |
| categoryPublicationId | FK→ReviewCategoryPublication | Y | string | 실제 심사에 사용한 불변 기준 사본. 코드와 사본의 일치 검사 필요 |
| result | | Y | string | 후보: `APPROVE` \| `SUPPLEMENT` \| `REJECT` |
| sourceProfileRevisionId | FK→CaregiverProfileRevision | C | string | `targetKind=PROFILE`이면 Y. 과거 심사 재현 키 |
| credentialDocId | FK→CredentialDoc | C | string | `targetKind=CREDENTIAL`이면 Y. 해당 버전 파일 연결 |
| reviewerMemberId | FK→Member | Y | string | |
| reason | | C | string | |
| validFrom / validTo | | C | date | 항목별 유효기간 |
| decidedAt | | Y | timestamptz | |

불변조건: PROFILE 심사는 `sourceProfileRevisionId` 필수·`credentialDocId` 비움. CREDENTIAL 심사는 `credentialDocId` 필수이며, 필요 시 동일 제출 묶음의 `sourceProfileRevisionId`도 함께 둘 수 있다(묶음 규칙 **미확정**, FK 자리만 확보).

#### ReviewCategoryDef · ProfileVisibilityRule

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| categoryCode | PK | Y | string | |
| name | | Y | string | |
| targetKind | | Y | string | `PROFILE` \| `CREDENTIAL` \| `OTHER` 후보 |
| active | | Y | boolean | 사용 중 삭제 영향 **미확정** |

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| ruleId | PK | Y | string | |
| visibleFieldSet | | Y | json | 공개 허용 필드 집합 |
| ruleVersion | | Y | int | |
| effectiveAt | | Y | timestamptz | |

심사 정의 구현 체크포인트: [카테고리 REST·적용 사본](review-categories.md)에서 초안 CRUD·불변 변경 이력과 정책 설정에 따른 ReviewCategoryPublication을 구현했다. 사본은 독립 UUID PK·정의 FK·원본/적용 후 revision·이름/대상/정책/관리자/시각과 코드+원본 revision unique를 가진다. [항목별 결정 API](admin-review.md#항목별-결정불변-이력-api-체크포인트)는 ReviewDecision의 정확한 기준 사본·제출본·증빙·직전 결정 FK와 append 이력, 암호화 사유·유효기간/심사자/정책 사본을 구현했다. 현재 API는 제출본 안에서 PROFILE/CREDENTIAL을 처리하며 OTHER·독립 증빙 심사/묶음 정책·기존 승인 영향·ProfileVisibilityRule·결과 집계/공개/발송은 남아 있다. 이벤트 이력은 범용 AdminAuditLog 전체 구현과 구분한다.

#### AvailabilitySlot · BlockedSlot · CalendarOccupancy

| 엔티티 | PK | FK | 필수 속성 | 설명 |
| --- | --- | --- | --- | --- |
| AvailabilitySlot | slotId | caregiverId | startAt, endAt (startAt &lt; endAt) | 가능 구간 |
| BlockedSlot | slotId | caregiverId | startAt, endAt, source(`CAREGIVER`\|`ADMIN`), reason(N) | 불가 구간. 관리자 변경 시 AdminAuditLog 병행 |
| CalendarOccupancy | occupancyId | caregiverId, matchRequestId(UK) | startAt, endAt, status(`ACTIVE`\|`RELEASED`) | 확정 점유 권위. 가능/불가 편집으로 삭제하지 않음 |

일정 저장 구현 체크포인트: [본인 일정 API](calendar-slots.md)에서 CalendarSlot(가능/불가 유형 분리)과 불변 CalendarSlotSnapshot을 구현했다. 소유권/동의·UTC epoch millisecond·암호화 사유·revision·조건부 보관·사본 실패 롤백을 연결했다. 논리 AvailabilitySlot/BlockedSlot은 한 유형 컬럼의 JPA 테이블로 표현하며 CalendarOccupancy는 포함하지 않는다. KRDS 본인 캘린더·편집·TanStack 목록/Swal 사본과 live fetch를 연결했다. 인력 검색·확정 점유와 미확정 충돌 정책은 남아 있다.

### 3.4 MatchRequest · MatchEvent · CalendarOccupancy

| MatchRequest 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| matchRequestId | PK | Y | string | |
| demandId | FK→CareDemand | Y | string | 원천 수요(목록·소유권용) |
| demandSnapshotId | FK→CareDemandSnapshot | Y | string | **요청 조건·복수 아이 불변 사본** |
| caregiverId | FK→Caregiver | Y | string | 승인·검색 가능 인력만(서버 검사) |
| status | | Y | string | §4.1 후보 |
| cancelCause | | C | string | CANCELLED일 때 §4.2 후보 |
| cancelReasonText | | N | string | |
| userConfirmed | | Y | boolean | 양측 확정 증거 |
| caregiverConfirmed | | Y | boolean | |
| userConfirmedAt | | C | timestamptz | |
| caregiverConfirmedAt | | C | timestamptz | |
| approvedAt | | C | timestamptz | 자동취소 기산 앵커 후보 |
| autoCancelDeadlineAt | | C | timestamptz | 영업일 정의 **미확정** |
| caregiverContactRevealedAt | | C | timestamptz | 승인 시 사용자←돌보미 연락처 |
| userContactRevealedAt | | C | timestamptz | 최종 확정 시 돌보미←사용자 연락처 |
| sensitiveGrantedAt | | C | timestamptz | 상세주소·아이 민감 접근 허용 |
| sensitiveRevokedAt | | C | timestamptz | 회수. 이후 열람 정책 **미확정** |
| createdAt / updatedAt | | Y | timestamptz | |

| MatchEvent 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| eventId | PK | Y | string | append-only |
| matchRequestId | FK | Y | string | |
| fromStatus / toStatus | | Y | string | |
| actorMemberId | | C | string | 시스템이면 비우거나 SYSTEM 관례 |
| actorRole | | C | string | `USER` \| `CAREGIVER` \| `ADMIN` \| `SYSTEM` 후보 |
| reasonCode / reasonText | | C | string | |
| evidenceSnapshot | | C | json | 확정 플래그·기한·공개 시각·demandSnapshotId 등 |
| occurredAt | | Y | timestamptz | |

확정 전이 성공 시에만 CalendarOccupancy `ACTIVE` 생성. 취소·해제는 `RELEASED` + MatchEvent.

### 3.5 Consent · ConsentHistory · FavoriteCaregiver

| 엔티티 | PK/FK | 필수 | 버전 | 설명 |
| --- | --- | --- | --- | --- |
| ConsentItemDef | (itemCode, documentVersion) PK | Y | 문안 버전 | required, bodyRef, effectiveFrom |
| Consent | (memberId, itemCode) PK | Y | 현재 documentVersion | state 후보 `AGREED` \| `WITHDRAWN` \| `DISAGREED`, stateChangedAt |
| ConsentHistory | historyId PK; memberId FK | Y | 당시 documentVersion | action, actedAt. append-only |
| FavoriteCaregiver | (memberId, caregiverId) PK | Y | | createdAt. 중복 방지. 저장·해제·명단·공개요약 선행갭은 [관심 돌보미 계약(ICARE-20 A)](favorite-caregivers.md) |

필수 동의 미충족·철회 시 서비스 잠금. 진행 중 매칭·삭제/보존 효과는 **미확정(ICARE-8/9)**.

### 3.6 ActivityReport · SatisfactionReview

동일 매칭에 대해 각 0..1행. PK = `matchRequestId`로 중복 행 방지. 상세 수용기준, 등록·조회 API 계약 및 미합의 쟁점은 [ActivityReport 정책 및 계약 초안](activity-reports.md)을 참조한다.

#### ActivityReport

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| matchRequestId | PK, FK→MatchRequest | Y | string | 확정·일정 도과 건만 등록(서버 검사). 상세 계약은 [ActivityReport 초안](activity-reports.md) 참조 |
| activityFlag | | Y | string | 후보: `ACTIVE` \| `INACTIVE` |
| inactiveReasonCode | | C | string | INACTIVE일 때. 코드목록 **미확정** |
| reporterMemberId | FK→Member | Y | string | 해당 매칭 돌보미 memberId |
| createdAt | | Y | timestamptz | 최초 작성 |
| updatedAt | | Y | timestamptz | 내용 변경 시 |
| reportedAt | | Y | timestamptz | 업무상 “실적 등록 시각”(최초 제출). 정정 정책 **미확정** |

#### SatisfactionReview

상세 수용기준, 등록·조회 API 계약 및 미합의 쟁점은 [SatisfactionReview 정책 및 계약 초안](satisfaction-reviews.md)을 참조한다.

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| matchRequestId | PK, FK→MatchRequest | Y | string | 확정·일정 도과 건만 등록(서버 검사). 상세 계약은 [SatisfactionReview 초안](satisfaction-reviews.md) 참조 |
| usageFlag | | Y | string | 후보: `USED` \| `UNUSED` |
| score | | C | int | 이용(USED) 시 필수 후보. 척도 **미확정** |
| reviewText | | N | string | |
| completed | | Y | boolean | 후기 작성완료. 바우처 청구 전제 |
| reviewerMemberId | FK→Member | Y | string | 해당 매칭 사용자 memberId |
| createdAt | | Y | timestamptz | 최초 작성 |
| updatedAt | | Y | timestamptz | 변경 시 |
| reviewedAt | | Y | timestamptz | 최초 제출 시각 |
| completedAt | | C | timestamptz | completed=true가 된 시각 |

활동 vs 이용 불일치 시 진실값·바우처 영향은 **미확정(ICARE-22)**.

### 3.7 Voucher*

#### VoucherEligibleUser · VoucherCategory · VoucherAmountRule

| 엔티티 | PK/FK | 핵심 속성 | 설명 |
| --- | --- | --- | --- |
| VoucherEligibleUser | memberId PK; categoryCode FK | eligibilityStatus, approvedAt | 관리자 승인 대상. ICARE-36 A: `gcare_voucher_eligible_user` + append-only `gcare_voucher_eligible_event`. 계약은 [지원 대상자](voucher-eligible-users.md). |
| VoucherCategory | categoryCode PK | name, active | 지원 카테고리 |
| VoucherAmountRule | amountRuleId PK; categoryCode FK | amountVersion, amount, effectiveFrom/To | 카테고리별 금액 버전. UK(categoryCode, amountVersion) 제안 |

#### VoucherAccount (회원 현재 계좌)

정책·권한·동의·증빙·미합의 쟁점 초안: [입금계좌 계약 — ICARE-38](bank-accounts.md).

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| accountId | PK | Y | string | |
| memberId | FK→Member, UK | Y | string | 회원당 현재 계좌 1 |
| accountEnc | | Y | bytes | 암호화 계좌 |
| evidenceRef | | Y | string | 계좌 사본 저장 키 |
| consentDocVersion | | Y | int | 개인정보이용동의 문안 버전 |
| updatedAt | | Y | timestamptz | 현재값 갱신 시각 |

현재 계좌를 수정해도 **과거 청구는 바뀌지 않는다**(snapshot 분리). 은행코드·예금주 확인·마스킹·보존기간·청구 시 캡처 세부는 [미합의 쟁점](bank-accounts.md#5-미합의-쟁점).

#### VoucherAccount 구현 매핑 — ICARE-38 (구현됨)

논리 `VoucherAccount`는 추가 전용 버전과 현재 포인터로 구현했다. 상세 정책·가정은 [입금계좌 계약 §10](bank-accounts.md#10-구현-결과--icare-38).

| 테이블 | 키 | 속성 | 설명 |
| --- | --- | --- | --- |
| gcare_voucher_account | member_id PK | current_version_id, revision(@Version), updated_at | 회원당 현재 버전 포인터. 변경 시 포인터만 이동 |
| gcare_voucher_account_version | version_id PK; UK(member_id, version_no) | bank_code, account_number_enc, holder_name_enc, consent_doc_version, created_at | 불변 버전. 계좌번호·예금주는 SensitiveFieldCipher 패킷 |
| gcare_voucher_account_proof | proof_id PK; UK(version_id, proof_no) | member_id, filename_enc, content_enc, content_checksum, media_type, byte_size, scan_status(QUARANTINED/CLEAN/REJECTED), revision | 계좌사본. 버전에 추가 전용으로 연결하며 최신 번호가 유효 |
| gcare_image_derivative | owner_kind=VOUCHER_PROOF, owner_ref=proof_id | variant(DISPLAY/THUMBNAIL) | 이미지 증빙의 암호화 파생본 |

`VoucherAccountService.currentVersionId(memberId)`가 청구 시점 snapshot(ICARE-39)이 가리킬 현재 버전 id를 돌려준다. 청구 snapshot 테이블은 ICARE-39 범위다.

#### VoucherAccountSnapshot (청구 제출 시점 불변)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| accountSnapshotId | PK | Y | string | |
| memberId | FK→Member | Y | string | |
| sourceAccountId | FK→VoucherAccount | C | string | 캡처 당시 현재 계좌. 이후 계좌 삭제되어도 snapshot 유지 |
| accountEnc | | Y | bytes | 제출 시점 사본 |
| evidenceRef | | Y | string | 제출 시점 증빙 키 |
| consentDocVersion | | Y | int | |
| capturedAt | | Y | timestamptz | |

#### VoucherClaim (헤더)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| claimId | PK | Y | string | |
| memberId | FK→Member | Y | string | |
| accountSnapshotId | FK→VoucherAccountSnapshot | Y | string | **청구에 실제 연결된 계좌/증빙 키** |
| status | | Y | string | 상태 목록 **미확정(ICARE-37/41)** |
| claimedAt | | Y | timestamptz | |

헤더에 단일 `amountRuleVersion`을 두지 않는다. 금액 규칙은 명세(ClaimItem) 단위다.

#### ClaimItem (이용내역 명세)

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| claimId | PK, FK→VoucherClaim | Y | string | |
| matchRequestId | PK, FK→MatchRequest, **전역 UK** | Y | string | 동일 이용내역 중복 청구 차단 |
| amountRuleId | FK→VoucherAmountRule | Y | string | 적용 규칙 행 |
| amountVersion | | Y | int | 규칙의 스냅샷(조인 보조·감사) |
| categoryCodeSnapshot | | Y | string | 청구 시점 카테고리 코드 사본 |
| lineAmount | | Y | decimal | 적용 금액 스냅샷 |

다건 청구에서 카테고리·규칙이 달라도 명세별로 재현 가능하다. 금액 **산식** 자체는 **미확정**.

#### VoucherPayout

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| payoutId | PK | Y | string | |
| claimId | FK→VoucherClaim, UK | Y | string | |
| status | | Y | string | **미확정** |
| paidAmount | | C | decimal | |
| paidAt | | C | timestamptz | |

청구 조건(논리 후보): 대상 승인 + 후기 `completed` + 합의된 이용 조건. 미이용·노쇼 제외는 정책 합의 전 강제하지 않는다.

### 3.8 NotificationDispatch · NotificationAttempt · AdminAuditLog

업무 발송 멱등 키와 개별 시도 행을 분리한다.

#### NotificationEvent (구현된 업무 변경 이벤트)

ICARE-42의 첫 생산자로 항목별 심사 결정을 연결했다. `gcare_notification_event`는 UUID event_id PK, business_send_key unique, event_kind, review_decision_id FK/unique, recipient_member_id, created_at을 저장한다. 모든 필드는 updatable=false다. 현재 event_kind는 REVIEW_ITEM_DECIDED, business_send_key는 REVIEW_ITEM_DECIDED:{decisionId}, 업무 원천은 정확한 ReviewDecision FK다. recipient_member_id는 해당 제출 회원의 참조를 보존하며 실제 발송업체 수신처/연락처가 아니다. 기존 플랫폼 Member FK·다른 업무 이벤트 원천은 후속 연계 대상이다.

새 심사 결정과 이벤트는 ReviewDecisionService.save의 같은 트랜잭션으로 저장한다. 이벤트 저장 실패는 심사까지 롤백한다. 같은 결정 재전송은 이벤트를 추가하지 않는다. 이벤트가 없는 과거 심사도 재전송으로 임의 소급 생성하지 않으며 실제 새로운 결정에만 새 이벤트를 기록한다. 결정 ID·업무 키 unique와 기존 제출 잠금으로 동시 중복을 제한한다.

이 이벤트는 NotificationDispatch/Attempt나 업체 발송 성공 기록이 아니다. 채널/승인 템플릿/연락처/메시지/성공 상태의 임시값을 저장하지 않고 업체를 호출하지 않는다. 내부 사유/프로필/파일을 복사하지 않고 불변 원천 FK를 사용한다. 다음 Dispatch 생성/작업자는 승인된 수신자·동의/권한/공개 정책·템플릿/연락처·최신 결과/이벤트 처리 순서·재시도 명세를 확인해야 한다. 항목 결정을 회원 승인으로 통지하지 않는다. 실제 완료된 발송은 아래 Dispatch/Attempt와 업체 응답으로 별도 증명해야 한다.

관리자 API GET `/api/admin/notification-events`, GET `/{eventId}`는 typed ADMIN·no-store·JSON produces를 확인하고 메타데이터만 scalar query로 읽는다. 생성/수정/삭제/재발송 API는 없다. q는 업무 키/제출 ID/대상 회원 ID escaped LIKE, sort는 createdAt/eventId/recipientMemberId asc/desc, page 0~1000000/size 1~100이다. 잘못된 입력400·없는 ID404·role403·미인증401이다. 공개 프로필·내부 사유/본문·연락처·암호문은 반환하거나 검색하지 않는다.

RED는 이벤트 조회 경로404였다. 추가 API3건 및 기존 동시성 테스트 확장에서 생성/동일 요청 재전송1건·후속 변경2건·검색/전체 페이지/LIKE escape·서비스 ADMIN 검사·비지원 Accept406·read-only405·이벤트 실패의 전체 롤백/재시도 원래 체인 유지·과거 기록 재전송의 소급 생성 방지를 확인했다. 동시 같은 심사 요청201/200은 심사1/이벤트1, 다른 후속 요청201/409는 심사2/이벤트2였다. 최신 JDK8 clean verify Java144건 실패/오류/스킵0·WAR, 기존 JS52건 통과. WAR 새 엔티티/관리자 컨트롤러 포함·H2/fixture 제외를 확인했다.

검증은 합성 H2/MVC/Security/JPA이며 운영 스키마/DB 잠금·다중 인스턴스/기관 명세·관리자 화면/브라우저·Dispatch/Attempt·작업자·발송업체/연락처 조회·승인 템플릿/SMS 대체·재시도/비용·실제 발송 검수는 남아 있다. 새 테이블은 선정 DB의 승인된 마이그레이션으로 도입하며 운영 자동 DDL을 사용하지 않는다. `.env`/운영 DB를 사용하지 않았고 실제 알림을 보내지 않았다.

**후속 관리자 화면 체크포인트**: `/admin/notification-events`와 관리자 메뉴의 발송 업무 이벤트 링크를 추가했다. 기존 알림 발송 이력 메뉴와 구분하고 이벤트가 발송 성공을 의미하지 않는다고 안내한다. typed ADMIN·no-store·서비스 미설정503을 유지하며 목록/상세만 제공한다. API에 eventKind(현재 REVIEW_ITEM_DECIDED/전체)와 recipientMemberId exact 필터를 추가했고 잘못된 종류/길이/앞뒤 공백은400이다. 목록/count에 같은 조건을 적용한다.

KRDS·고정 CDN·기존 profile-history/TanStack으로 검색/필터·서버 정렬/전체 페이지·debounce/abort/sequence·live fetch·로딩/빈/오류/재조회·striped/hover·aria-sort/가로 스크롤을 제공한다. 표는 이벤트 ID/종류/업무 키/대상 회원 참조/시각·Swal 상세·원본 제출 심사 링크다. 상세는 text로 표시하고 실제 채널/템플릿/업체/성공 정보를 추측하지 않는다. 확인 뒤 초점을 복원하고 401/403에 행/원본 링크/소유 대화상자를 지우며 조회를 잠근다. 기존 이탈 정리·캐시 복귀 reload를 재사용한다.

화면 RED는404와 회원 exact 필터 기대0/실제2였다. 최초 GREEN에서 관리자 메뉴 카탈로그에 항목이 없어 링크가 나오지 않는 실패를 확인해 카탈로그도 갱신했다. 페이지1·JS 사본2건과 기존 필터/API 검증을 확장했다. 최신 JDK8 clean verify Java145건 실패/오류/스킵0·WAR, JS54건 통과. WAR 새 페이지·최신 profile-history 원본 byte 일치·H2/fixture 제외를 확인했다.

Orca WebKit 합성 fixture에서 초기23건의 첫20/다음3·원본 심사 링크, 합성 다른 회원 심사를201로 준비한 뒤 대상 회원 필터1/첫 페이지 복귀·내부 사유 미노출·상세 경고/원본 ID·확인 후 원래 버튼 초점 복귀를 확인했다. 원본 링크는 정확한 다른 회원 제출 심사로 이동했다. 종류/업무 키 검색24·대상 회원 ascending/aria-sort·debounce `%` 검색0·지운 뒤24를 확인했다. 문서 가로 넘침 없음·최종 이미지·확인 구간 콘솔 메시지0을 확인했다. 목록 GET403을 fetch wrapper로 주입하면 행/원본 링크/열린 상세 내용이 비워지고 조회 컨트롤이 잠겼다. wrapper는 복원했고 실제 SSO 권한 변경 시험은 아니다.

재현은 BrowserFixtureServer의 `--seed-profiles --enable-review-decisions --seed-review-decisions`로 출력 origin의 `/gcare/admin/notification-events`를 연다. 합성 H2/인증/문안/기준/키·MockMvc HTTP bridge와 DOM input/change/click/requestSubmit·Swal API/screenshot을 사용했다. 실제 기관 데이터/업체/템플릿·SSO·전체 물리 키보드/스크린리더/모바일/BFCache·느린 응답/운영 동시성 검수는 아니다. 관리자 화면 체크포인트만으로 NotificationDispatch/Attempt·작업자·실제 발송 수용 기준을 완료하지 않는다.

#### NotificationTemplateDraft · NotificationTemplateSnapshot (작성본 구현)

ICARE-42의 템플릿 작성본 API는 `/api/admin/notification-templates` 아래에 구현했다. UUID template_id PK와 `(template_code, template_version)` unique, 이름/채널/이벤트 종류·암호화 본문·작성자 참조·JPA revision/시각·보관 상태를 저장한다. 채널은 작성 시 ALIMTALK/SMS를 명시하고 현재 업무 종류는 REVIEW_ITEM_DECIDED다. 기본 메시지·업체·변수 문법·승인 코드를 임의로 생성하지 않는다. DRAFT/ARCHIVED만 제공하며 승인/발행/발송 API는 없다.

| 경로·메서드 | 계약 |
| --- | --- |
| GET 기본 경로 | 코드/이름 q·channel/status 필터·서버 정렬/전체 페이지. 본문 제외 |
| GET/PUT `/{code}/versions/{version}` | 상세/전체 교체. expectedRevision=-1 신규201/Location, 변경/동일 요청200·ETag |
| DELETE `/{code}/versions/{version}` | strong If-Match 보관204. 불일치412·보관 버전 재사용/수정409 |
| GET `/{code}/versions/{version}/history` | 불변 변경 메타데이터 목록. 이름/관리자 q·channel/status·정렬/페이지 |
| GET `/{code}/versions/{version}/history/{snapshotId}` | 정확한 버전의 불변 상세/본문. 다른 버전 사본404·UUID 오류400 |

입력은 name/channel/eventKind/body/expectedRevision이며 code/version은 URI에서 받는다. 코드64자(영문/숫자/underscore/hyphen), 양수 int 버전, 이름128자·앞뒤 공백/제어문자 금지, 본문4000자·유효 UTF-8·줄바꿈/탭을 허용한다. 본문 제한은 작성본의 기술 한도이며 업체 SMS/알림톡 길이·비용 검수가 아니다. 본문/미지정 변수 표기는 문자 그대로 저장하고 해석하거나 실제 수신 메시지를 렌더링하지 않는다. approved/status/업체 응답 같은 추가 입력은400이다.

본문은 기존 AES-GCM으로 암호화한다. 작성본 AAD는 template_id·최초 작성자 ID·notificationTemplateBody, 사본은 독립 snapshot_id·변경 관리자 ID·notificationTemplateSnapshot이다. 목록/이력 메타데이터는 scalar projection으로 본문을 읽거나 복호화하지 않고 검색하지 않는다. typed ADMIN을 서비스에서 다시 검사하며 상세/저장 응답만 본문을 읽는다. CSRF·no-store·JSON consumes/produces·unknown property 거절을 유지한다. 원문/암호문을 로그/Plane에 남기지 않는다.

수정/보관은 작성본의 PESSIMISTIC_WRITE와 revision을 확인한다. 동일 내용의 현재/직전 revision 반복 요청은 암호문/시각/revision/이력을 다시 쓰지 않는다. 실제 변경만 작성본과 NotificationTemplateSnapshot을 한 트랜잭션으로 저장한다. 사본은 UUID PK·작성본 FK·작성본+source_revision unique·당시 이름/채널/업무 종류/상태/본문·행위/관리자/시각과 updatable=false 필드를 가진다. 사본 실패는 수정/보관까지 롤백한다. 보관은 본문/사본을 보존하며 코드+버전을 다시 사용하지 않고 다른 양수 버전은 별도로 작성한다.

RED는 API404였다. 구현 중 Java8 Criteria from의 서로 다른 Class 조건식 타입 추론 문제를 분리했고, 필수 필드/본문을 설정하기 전에 persist하여 신규409가 발생하던 순서를 수정했다. 추가 API5건에서 literal/줄바꿈/미지정 변수 보존·본문 암호화·독립 버전·과거 사본/다른 버전404·수정/보관 재전송·stale412·역할/서비스 권한/CSRF/Accept406/unknown field·검색/필터/페이지·본문 손상 시 메타데이터 유지/상세503·사본 실패 롤백을 확인했다. 동시 다른 수정 요청은200/409, 생성+실제 변경 사본2건이었다.

최신 JDK8 clean verify Java150건 실패/오류/스킵0·WAR, 기존 JS54건 통과. WAR 작성본/사본/컨트롤러 포함·H2/fixture/테스트 제외를 확인했다. 합성 H2/MVC/Security/JPA 검증이고 운영 DB/잠금/마이그레이션·관리자 작성 UI/브라우저·기관/업체 승인·변수/본문 렌더링·불변 적용 템플릿·Dispatch/Attempt/연락처/업체/재시도·실제 발송은 남아 있다. 작성본을 실제 발송 템플릿으로 참조하지 않는다. 운영 자동 DDL·`.env`/운영 DB 접속·실제 발송은 수행하지 않았다.

#### 키 규약: Event · Dispatch · Attempt (ICARE-42 구현)

- **Event** = 업무 발생 1건. `gcare_notification_event.business_send_key`(UK)는 이벤트 단위 멱등 키이며 수신자·채널을 구분하지 않는다. 예: `REVIEW_ITEM_DECIDED:{decisionId}`.
- **Dispatch** = (event, 수신자, 채널)당 1건의 전달. `gcare_notification_dispatch`의 유일 제약 `uk_notification_dispatch_target(event_id, recipient_member_id, channel)`가 Dispatch 단위 멱등 키다. 같은 이벤트·수신자·채널의 두 번째 Dispatch는 DB가 막는다. 재시도·재처리는 새 Dispatch를 만들지 않는다.
- **Attempt** = Dispatch의 시도 1회. `gcare_notification_attempt`는 append-only이며 `uk_notification_attempt_no(dispatch_id, attempt_no)`로 순번을 보장하고 `parent_attempt_id`로 직전 시도를 잇는다.
- **SMS 대체발송** = 실패한 ALIMTALK Dispatch를 `fallback_of_dispatch_id`로 가리키는, 채널 SMS의 새 Dispatch. 같은 (event, 수신자, SMS)는 유일 제약으로 1건뿐이다.

위 규약에 따라 앞서 이 문서와 [알림 발송 정책 초안](notification-dispatch.md)이 Dispatch에 둔다고 적은 `businessSendKey` UK는 Event의 UK(이벤트 단위)와 Dispatch의 복합 UK(전달 단위)로 나누어 해석한다.

**NotificationDispatch** 컬럼: dispatch_id(PK), event_id(FK, 불변), channel(`ALIMTALK`\|`SMS`, 불변), recipient_member_id(회원 참조만, 연락처 미저장, 불변), fallback_of_dispatch_id(FK, 선택), status(`PENDING`\|`SENDING`\|`SENT`\|`FAILED`\|`GIVEN_UP`), attempt_count(업체에 실제로 보낸 횟수), next_attempt_at, claimed_at, last_result_code, last_result_message, version(낙관적 잠금), created_at, updated_at.

- `PENDING` 미시도 또는 발송기 비활성 대기, `SENDING` 작업자가 선점, `FAILED` 실패 후 재시도 대기, `SENT` 종료(성공), `GIVEN_UP` 종료(영구 실패·최대 횟수 초과·연락처 없음).

**NotificationDispatchAttempt** 컬럼: attempt_id(PK), dispatch_id(FK), attempt_no, parent_attempt_id, result(`SENT`\|`FAILED`\|`NOT_SENT`), result_code, result_message(번호열·이메일 마스킹 후 200자), vendor_ref, requested_at, finished_at. `NOT_SENT`는 업체 미설정으로 아무것도 보내지 않은 기록이며 재시도 횟수에 포함하지 않는다. 연락처·메시지 본문은 어떤 컬럼에도 저장하지 않는다.

Dispatch는 이벤트와 같은 트랜잭션에서 생성한다(outbox, `NotificationEventRepository.insert`). 이벤트가 롤백되면 Dispatch도 롤백된다. 발송은 이 트랜잭션 밖의 `NotificationDispatchService.processDue`가 수행한다. 동작·설정·가정은 [발송 정책 초안 6절](notification-dispatch.md#6-구현-체크포인트-icare-42-dispatch-attempt-발송기)을 따른다.

#### AdminAuditLog

| 속성 | PK/FK | 필수 | 논리 타입 | 설명 |
| --- | --- | --- | --- | --- |
| auditId | PK | Y | string | |
| adminMemberId | FK→Member | Y | string | |
| entityType / entityId | | Y | string | |
| action | | Y | string | |
| beforeSnapshot / afterSnapshot | | C | json | |
| reason | | C | string | |
| occurredAt | | Y | timestamptz | |

MatchEvent = 매칭 상태 전이 감사. AdminAuditLog = 관리자 운영 정정 감사. 연락처/민감 **공개 시각**은 MatchRequest 컬럼(+ MatchEvent evidence). 열람 행위 감사는 확장 가능하나 필수 채택 전 강제하지 않는다.

## 4. 상태 · 공개 시점 · 해석 (후보)

ICARE-22 합의 전 **후보**다. 구현 고정값으로 단정하지 않는다.

### 4.1 MatchRequest.status 후보

| 코드 | 의미 | 비고 |
| --- | --- | --- |
| REQUESTED | 사용자 신청 | |
| APPROVED | 돌보미 승인(협의/확정 대기) | caregiverContactRevealedAt 설정 후보 |
| CONFIRMED | 양측 확정 | 일정 점유·민감 공개 후보 |
| CANCELLED | 취소 | cancelCause로 원인 구분 후보 |
| COMPLETED | 이용완료 | 판정 조건 **미확정** |
| NO_SHOW | 노쇼 | 채택·주체·바우처 **미확정** |

`DRAFT`는 MatchRequest status 후보가 아니다. 수요·아이·프로필 편집 버퍼의 작성 상태 후보로만 쓴다.

### 4.2 cancelCause 후보 (status=CANCELLED일 때)

| 후보 코드 | 의미 |
| --- | --- |
| USER_CANCEL | 사용자 취소 |
| CAREGIVER_CANCEL | 돌보미 취소/거절 |
| AUTO_UNCONFIRMED | 승인 후 기한 내 미확정 자동취소 후보 |
| ADMIN_CORRECT | 관리자 정정 |
| OTHER | 기타 |

자동취소 표현 후보: `status=CANCELLED` + `cancelCause=AUTO_UNCONFIRMED` + MatchEvent. ICARE-22에서 코드명을 바꿀 수 있다.

### 4.3 연락처·민감정보 공개 시각

| 시점 후보 | 공개 대상 | 필드 | 기록 |
| --- | --- | --- | --- |
| 돌보미 승인 | 사용자 ← 돌보미 연락처 | caregiverContactRevealedAt | MatchEvent |
| 양측 최종 확정 | 돌보미 ← 사용자 연락처 | userContactRevealedAt | MatchEvent |
| 양측 최종 확정 | 돌보미 ← 상세주소·아이 민감 | sensitiveGrantedAt | MatchEvent |
| 취소 등 회수 | 접근 종료 | sensitiveRevokedAt | 정책 **미확정** |

확정 전: 암호화 저장 + API 거부. 확정 후에도 저장 보호 유지. 알고리즘·키·보존/파기 **미확정**.

## 5. 트랜잭션 · 동시성 제약

물리 락/인덱스 문법은 DB 미확정이므로 **논리 불변조건 + 트랜잭션 경계**만 정의한다.

### 5.1 동일 자녀·동일 일정 최대 3요청

- **자녀 집합과 제한 기준의 구분**: 정렬한 childId 집합은 불변 요청 조건을 비교하는 데 사용할 수 있다. 이 집합만을 3명 제한의 키로 사용하면 `[A]`, `[A,B]`, `[A,C]`, `[A,D]`가 서로 다른 슬롯이 되어 A에게 4명을 요청하는 것을 막지 못한다. 따라서 집합별 카운트만으로 원문의 동일 자녀 제한을 충족했다고 판단하지 않는다.
- **구현 판정(ICARE-48)**: 요청에 포함된 각 원천 childId마다 **시작·종료가 정확히 같은** 일정의 활성 요청(REQUESTED/APPROVED) 돌보미 수를 세어 3명 이상이면 409 `MATCH_LIMIT_REACHED`로 거부한다. 같은 자녀·같은 일정에 CONFIRMED가 있으면 409 `MATCH_ALREADY_CONFIRMED`다. 새 demandId/demandSnapshotId나 다른 동반 자녀를 추가해 같은 자녀의 제한을 초기화하지 않는다. 부분 겹침 자녀 집합의 해석과 요청 슬롯 재사용(취소 후 포함)은 **미확정(T21/22)**이다.
- **활성 요청 후보**: status ∈ {REQUESTED, APPROVED}. 어떤 상태를 집계하고 취소 후 슬롯을 재사용할지는 정책 합의가 필요하다.
- **검증할 불변조건**: 합의된 기준의 각 자녀·일정에서 활성 대상 돌보미 수 ≤ 3; 해당 자녀·일정 최종 확정 후 신규 요청 제한; 같은 자녀·일정·돌보미의 활성 중복 차단. 자녀 집합 전체를 하나의 단위로 적용하려면 원문 해석을 별도로 합의한다.
- **트랜잭션 후보**: 관련 자녀/일정에 대해 서로 다른 수요의 요청도 함께 직렬화 → 모든 자녀의 제한·중복/확정 검사 → 불변 수요/자녀 사본 및 MatchRequest → MatchEvent/발송 이벤트를 한 트랜잭션으로 저장한다. 복수 자녀 잠금 순서는 원천 childId 순으로 통일한다. DB별 잠금·최초 키 생성 경쟁은 실제 선정 DB에서 검증한다. 외부 발송은 커밋된 이벤트 이후 별도 작업으로 처리한다.

정책 선택과 부분 겹침 반례는 [매칭 정책 결정 초안](matching-policy-draft.md)에 기록한다. 이 절은 구현된 요청 API나 합의 완료 정책을 뜻하지 않는다.

### 5.2 양측 확정 · 캘린더 점유 · 동시 확정

1. MatchRequest 행 잠금.  
2. 양측 확정 플래그 갱신. 양쪽 true일 때만 CONFIRMED 후보 전이(순서 **미확정·ICARE-22**).  
3. 돌보미의 `[start,end)` 반개구간과 겹치는 활성 요청을 id 순으로 잠그고(`lockCaregiverWindow`), CONFIRMED 일정과 겹치면 409 `MATCH_SCHEDULE_CONFLICT`로 롤백한다(ICARE-47).  
4. `MatchConfirmedSchedule` 기록(유니크 제약을 최종 가드로 사용), `confirmedAt` 기록, MatchEvent.  
5. 다른 대기 요청 정리 방식은 상태 정책 합의 후.

### 5.3 승인 단계 겹침 차단

APPROVED 전이 전과 최종 확정 시 돌보미의 CONFIRMED 일정과 `[start,end)` 반개구간이 겹치면 409 `MATCH_SCHEDULE_CONFLICT`로 거부한다(ICARE-47 구현).

### 5.4 중복 청구 차단

- ClaimItem.matchRequestId 전역 고유.  
- 청구 트랜잭션: 현재 `VoucherAccount` → `VoucherAccountSnapshot` 생성 → Claim.accountSnapshotId 연결 → 각 이용내역에 대해 `amountRuleId`/`amountVersion`/`lineAmount` 명세 INSERT.  
- 이후 현재 계좌·금액 규칙 변경이 과거 Claim/ClaimItem을 변경하지 않음.  
- 산식·지급 상태머신 **미확정**. 계좌 snapshot 캡처 시점·재사용·증빙 참조 방식은 [ICARE-38 미합의](bank-accounts.md#55-청구-시-계좌-스냅샷).

### 5.5 알림·자동취소 멱등

- Dispatch.businessSendKey 고유 → 업무 발송 1회.  
- 재시도는 Attempt append + parentAttemptId.  
- 자동취소 배치 후보: deadline 경과·미확정만 CANCELLED(AUTO_UNCONFIRMED). CONFIRMED 오취소·중복 MatchEvent/Dispatch 금지.

### 5.6 프로필·증빙 심사 재현

- 제출 시 Revision/CredentialDoc append only.  
- ReviewDecision은 `sourceProfileRevisionId` 및/또는 `credentialDocId`로 당시 제출본을 가리킴.  
- Working·현재 공개본을 바꿔도 과거 decision 행의 FK 대상 행은 삭제·변경하지 않음.

## 6. 삭제 · 보존 · 보호 (논리)

| 구분 | 논리 정책 | 확정 여부 |
| --- | --- | --- |
| Soft vs Hard delete | 감사·청구·심사 재현 대상은 비활성/상태 전환을 **제안** | 기간·파기 **미확정** |
| ProfileRevision / CredentialDoc / DemandSnapshot / AccountSnapshot | immutable. 현재 편집본과 분리 | |
| ConsentHistory / MatchEvent / AdminAuditLog / NotificationAttempt | append-only | |
| 민감필드 | 저장 암호화. 평문 로그 금지 | 알고리즘·키 **미확정** |
| 증빙·계좌사본 | storageRef + 권한 다운로드 | 보존 기간 **미확정** ([ICARE-38](bank-accounts.md#54-보존기간)) |
| 동의 철회 후 | 서비스 잠금 + 이력 보존 | 진행 매칭 처리 **미확정** |
| 취소·완료 후 민감 열람 | sensitiveRevokedAt 이후 거부 방향 제안 | 종료 시점 **미확정** |

## 7. MemberPrincipal 내부 계약 (ICARE-2 정합)

```
MemberPrincipal {
  memberId: string      // canonical, SSO-verified only
  displayName: string   // SSO-verified only
  roles: Set<Role>      // subset of {ADMIN, USER, CAREGIVER}, SSO-verified only
}
```

- `Member.memberId` / `MemberRole.roleCode`와 동일 식별 공간.
- REST 리소스 핸들러는 Principal.memberId로 소유권을 비교한다.
- SSO 프로토콜·세션·클레임 이름은 **미확정(ICARE-1)**.

## 8. SFR · 이슈 요구 매핑

| 요구 | 모델 반영 |
| --- | --- |
| SFR-05/07 회원·역할 | Member, MemberRole |
| SFR-06 동의 | ConsentItemDef, Consent, ConsentHistory |
| SFR-08/09 프로필·심사 | Working / Revision / Public, CredentialDoc, ReviewDecision(+revision·doc FK) |
| SFR-10 수요·복수 아이 | CareDemand, Child, DemandChild, Demand*Snapshot |
| SFR-11 검색·관심·3요청 | ProfilePublic, Favorite, MatchRequest+snapshot 제약 |
| SFR-12 승인·확정·취소·감사 | MatchRequest, MatchEvent, 공개시각, AdminAuditLog |
| SFR-13 캘린더 | Availability, Blocked, CalendarOccupancy |
| SFR-14/15 실적·후기 | [ActivityReport](activity-reports.md), [SatisfactionReview](satisfaction-reviews.md) 필드 표 |
| SFR-16 바우처 | Account vs AccountSnapshot, Claim.accountSnapshotId, ClaimItem.amountRuleId |
| SFR-17 알림·통계 | NotificationDispatch/Attempt, Caregiver 통계 슬롯(원천 미확정) |
| ICARE-46 수용 | §2–6 |
| 제외: 채팅·송금·좌표·반복·일지 | 엔티티 없음 |

## 9. 미확정 정책 (추측 확정 금지)

1. DB 제품 · 물리 DDL · 인덱스/exclusion 문법(`timestamptz`/`json` 네이티브 매핑 포함)  
2. SSO 프로토콜 · 클레임 · 일반국민/돌보미 자격 확인 (ICARE-1)  
3. 양측 확정 순서 · 이용완료 · NO_SHOW · DRAFT/CANCELLED 코드 최종명 (ICARE-22)  
4. 확정 후 취소·변경 주체/시한/접근 회수  
5. 영업일 정의·기산점·자동취소 시각  
6. 동의 철회 시 진행 매칭·보존/파기  
7. 승인 만료 후 검색/기존 확정 건 유지  
8. 바우처 금액 산식·지급 상태·정정 (ICARE-37/41)  
9. 암호화 알고리즘·키 관리·보존 기간  
10. 동일 일정 슬롯 키 최종 정의·취소 후 슬롯 재사용  
11. 직종·나이대 등 통계 필드의 원천 시스템  
12. 알림 성공 후 동일 businessSendKey 재발송 허용 여부  

## 10. 문서 작업과 TDD

논리 설계 문서다. 실행 코드·스키마·테스트 RED-GREEN을 적용하지 않는다(AGENTS.md 문서 체크포인트 TDD 예외).  
검증은 요구 매핑, ERD↔사전 일치, revision/snapshot 보존 가능성, 제약·공개 시점 자체 점검으로 수행한다. 결과는 `docs/data-model-report.md`에 기록한다.

### 템플릿 작성본 관리자 화면 체크포인트

`/admin/notification-templates`에 KRDS 작성 폼과 TanStack Core 목록을 연결했다. 관리자 메뉴에서 접근하며 코드·양수 버전·이름·채널·업무 종류·본문을 검증한다. 저장된 코드/버전은 변경하지 않고 현재 revision을 PUT 본문으로 보낸다. 보관 DELETE는 If-Match를 사용하고 보관 버전의 편집·재사용을 막는다. 새 버전은 별도 작성본으로 등록한다. 승인/발행/발송은 수행하지 않는다.

목록은 코드/이름 검색·채널/보관 필터·정렬·페이지와 저장/보관 후 live fetch를 제공한다. 변경 이력 페이지는 이름/변경 관리자 검색과 같은 채널/보관 조건·정렬·페이지를 제공한다. 공유 테이블의 debounce·요청 취소/응답 순서·로딩/빈 목록/오류/재시도·striped/hover·aria-sort를 재사용한다. 현재 본문은 선택한 상세만 조회하고 변경 사본은 SweetAlert2의 텍스트로 표시한다. 본문과 변수 표기는 해석하거나 HTML로 삽입하지 않는다.

저장·보관·미저장 입력 교체는 Swal 확인 후 수행하며 취소하면 요청하지 않는다. 처리 중 중복 동작을 막고 초점을 복귀한다. 저장 성공 후 상세 재조회가 400/404를 포함한 오류면 완료 안내를 유지하면서 폼을 잠그고 본문을 지운다. 동시 변경/알 수 없는 결과도 재작업을 잠근다. 401/403은 폼·테이블 메타데이터·소유한 대화상자를 비우며 화면 이탈/htmx 정리 시 요청·이벤트를 해제하고 늦은 확인의 쓰기를 막는다. 권한 상실 시 목록에는 안전한 오류 placeholder만 남는다.

TDD: 페이지 RED는 404, 입력/사본 RED는 미구현 결과, 저장 성공 뒤 상세 404 RED는 templateBlocked=false였다. 최소 구현과 잠금 조건 수정 후 JDK8 `./mvnw -B clean verify` Java151건 실패/오류/스킵0·WAR, `node --test tools/*.test.mjs` JS60건 실패0을 확인했다. WAR의 app/profile-history/notification-templates 원본 ES module 바이트 일치·템플릿 포함·H2/브라우저 fixture 제외를 확인했다. 운영 DB와 `.env`는 사용하지 않았다.

로컬 합성 H2/MockMvc fixture를 Orca 브라우저에서 검증했다. 초기 작성본 23건의 20/3 페이지, 등록/수정/보관 확인·취소, 보관 버전 읽기 전용, 입력 교체 취소, 변경 사본22건의 20/2 페이지와 검색, revision0의 원본 literal/변수 표기를 확인했다. 저장 성공 뒤 상세404는 서버 revision0 유지·완료 안내·잠금·본문 제거를 확인했다. 확인 중 다른 관리자 합성 수정 후 보관 시도는 서버412로 거절되고 DRAFT/revision1을 유지했다. 목록403 응답 주입 시 현재 본문·행 메타데이터·대화상자를 지우고 실제 원본 DRAFT/revision1을 유지했다. 합성 pagehide 후 늦은 확인은 미등록404·본문 제거·버튼 잠금을 확인했다. 마지막 콘솔 메시지0, 데스크톱 문서 가로 넘침 없음, 화면 스크린샷과 목록을 확인했다.

브라우저 테스트의 권한 오류/재조회 실패는 해당 탭의 fetch 응답 주입이며 운영 권한 전환을 검증한 것이 아니다. pagehide는 합성 이벤트이며 실제 BFCache/전체 지원 브라우저·모바일·전체 접근성은 남아 있다. 운영 DB/JNDI/마이그레이션·SSO·기관/업체 승인·변수 렌더링·불변 적용 템플릿·연락처/Dispatch/Attempt·작업자/업체/재시도·실제 발송 검수도 남아 있다. ICARE-42는 In Progress를 유지한다.

## Voucher Category 분류 정의 API 체크포인트

원문 SFR-16은 중점 지원 분류 추가/수정/삭제와 분류별 바우처 금액 등록/수정/삭제를 별도로 요구한다. 원문 페이지와 ICARE-37을 다시 확인했으며 계산 단위·한도·적용일은 여전히 미확정이다. 사용자의 금액 정책 답변을 요청했고 독립적인 코드/이름 분류 정의를 구현했다. 금액·대상자 승인·청구 계산을 이 CRUD로 대신하지 않는다.

VoucherCategory는 gcare_voucher_category의 immutable category_code PK·name·@Version·updated_at·archived_at다. active는 미보관 분류인지 나타내는 값이고 지원 대상자 승인 상태가 아니다. VoucherCategoryEvent는 별도 UUID·원본 FK·source_revision unique·당시 name/status/action/actor_member_id/occurred_at를 보존하고 updatable=false다. 분류 코드와 기존 변경 사본을 삭제하지 않는다. 운영 DB는 미정이며 JPA 표준 매핑을 사용하고 새 운영 DDL/자동 변경은 추가하지 않았다.

REST /api/admin/voucher-categories 아래에 GET 목록, /{code} GET/PUT/DELETE, /{code}/history GET을 제공한다. typed ADMIN을 URL과 서비스에서 검사하고 CSRF·JSON consumes/produces·no-store를 적용한다. 신규 PUT은 expectedRevision=-1과 code/name으로201+Location/ETag, 변경/정확한 재전송은200이다. name은 공백 양끝 없이 비어 있지 않은 최대128자·정상 UTF-8·제어 문자 없음, code는 ASCII 문자/숫자/밑줄/하이픈1~64자를 받는다. 본문은 name/expectedRevision만 받고 amount/active/actor 입력은 거절한다.

수정은 PESSIMISTIC_WRITE/@Version으로 기존 행을 잠근다. 같은 name과 현재/직전 revision의 재전송은 원본/시각/이력을 바꾸지 않는다. 다른 내용의 오래된 revision은409다. DELETE는 If-Match로 보관하고 stale412·정확한 재전송204를 처리하며 같은 code 재사용/보관 원본 수정은409다. 분류와 이벤트는 같은 서비스 트랜잭션이고 이벤트 실패면 수정/보관 모두 롤백한다.

목록은 q의 name/code 검색(와일드카드 escape)·STORED/ARCHIVED/ALL·code/name/updatedAt의 asc/desc·page0~100000·size1~100 기본20을 검증한다. 이력은 당시 name/actor 검색·status·revision/occurredAt/action 정렬·같은 페이지 범위를 사용한다. 정렬 동률은 code/eventId로 고정한다. 단일 분류는 effectiveForClaims=false를 반환한다. 필터/분류 정의의 active를 바우처 자격/금액 적용으로 해석하지 않는다.

TDD RED: 신규201/지원하지 않는 Accept406 대신404. GREEN: 등록/수정/정확한 재전송·당시 이름/처리자 보존·stale 보관/재전송/코드 재사용 거절·익명401/USER403/서비스 직접403/CSRF403·코드/빈값/양끝 공백/초과/금액 unknown field400·XML406·퍼센트 문자 검색/페이지·이력 제약 실패의 수정/보관 롤백·동시 수정200/409/revision1/이력2건을 확인했다. 검색 테스트의 URI template 이중 인코딩을 실제 q parameter 값으로 바로잡았으며 운영 코드의 percent escape는 유지했다.

JDK8 ./mvnw -B clean verify Java166건 실패/오류/스킵0·WAR 성공, node --test tools/*.test.mjs JS66건 실패0. WAR 분류 컨트롤러/엔티티/이력 포함·H2/fixture/test 제외 확인. 합성 H2/MVC/Security/JPA 검증이며 관리자 화면/브라우저·금액 규칙 버전/유효기간·단위/한도/적용일·청구 당시 불변 금액 참조·지원 대상자/회원 디렉터리·실제 운영 DB/마이그레이션/잠금·기관 정책 검수는 남아 있다. .env/운영 DB/실제 알림/금전 처리는 사용하지 않았다. ICARE-37은 In Progress 유지.


### Voucher Category 관리자 화면 체크포인트

분류 코드/이름 등록·수정·보관과 변경 이력 화면을 연결했다. 기존 심사 분류 모듈을 재사용하며 심사 대상/발행 제어는 지원 분류 화면에 제공하지 않는다. KRDS/TanStack 서버 검색·상태·정렬·페이지/live fetch·Swal 확인/취소·권한 오류 정리·늦은 JSON 차단을 확인했다. Java167/JS67·WAR 통과. [화면 계약·검증·잔여 작업](voucher-categories.md)을 참고한다. 금액/정책/지원 대상자/청구 연계와 운영 검수는 남아 있으며 ICARE-37은 In Progress를 유지한다.


### 관리자 불가 일정 정정 감사 구현 체크포인트

ICARE-30에서 기존 BLOCKED 시간 정정/보관과 AdminAuditLog의 불가 일정 부분을 구현했다. CalendarSlot/CalendarSlotSnapshot의 change_source로 현재/당시 변경 주체를 보존하고 gcare_admin_audit는 이전 시간/상태/revision·후속 불변 사본 FK·관리자/종류/시각·별도 암호화 정정 사유·entityId+afterRevision unique를 기록한다. 슬롯/사본/감사를 한 서비스 트랜잭션으로 저장하고 실패/돌보미 동시 수정에서도 일관성을 검증했다. Java171/JS68·WAR, 실제 합성 브라우저 API/본인·관리자 변경 주체 표시를 확인했다. [계약·검증·잔여 범위](calendar-slots.md#관리자-불가-구간-시간-정정보관-api와-감사--icare-30)를 참고한다. 범용 모든 관리자 감사/관리자 편집·감사 UI/신규 등록·회원 연계/확정 점유·인력 검색/운영 DB·마이그레이션은 남아 있다.


### 관리자 불가 시간 정정·감사 UI 체크포인트

ICARE-30 기존 BLOCKED 시간 정정/조건부 보관 폼·관리자 정정 이력 페이지를 연결했다. 기존 본인 일정 모듈을 재사용하고 별도 changeReason을 입력하며 관리자 감사는 scalar 서버 검색/종류/정렬/페이지와 슬롯에 바인딩한 Swal 상세로 제공한다. 시간 사본은 millisecond/UTC offset을 표시한다. Java172/JS72·WAR, 실제 합성 브라우저 취소/저장/보관/이력23건20+3행·정렬/검색/필터·403 정리/늦은 JSON 차단/저장 후 조회 실패·390/820/1280px 레이아웃을 확인했다. [현재 화면/검증/잔여 범위](calendar-slots.md#관리자-시간-정정보관감사-화면--icare-30)를 참고한다. 신규 관리자 등록/회원 디렉터리·확정 점유/인력 검색/범용 관리자 감사·운영 DB/마이그레이션/전체 접근성은 남아 있다.

### ProfileVisibilityRule 설정 작성본 구현 체크포인트

ICARE-14의 [공개 범위 작성본 REST](review-categories.md#프로필-공개-범위-작성본-api--icare-14)를 구현했다. 현재 `gcare_profile_visibility_rule`은 고정 current 키·JPA revision·필드 이름 목록·정책 버전·수정 시각이며, `gcare_profile_visibility_event`는 UUID·원본 FK·source_revision unique·당시 필드/정책·변경 관리자/시각을 보존한다. 필드 목록은 11개 기술 사전 내 환경 허용 부분집합이고 제한 CSV/String 매핑을 사용한다. 빈 목록은 [] 표식이며 운영 JSON 전용 타입/DDL을 추가하지 않았다. 원본/불변 이력의 원자 저장·동시 수정·재전송·감사 실패 롤백을 검사했다. 최초 설계의 effectiveAt/실제 발행 ruleVersion은 아직 구현하지 않은 공개 적용 계약이다.

작성본 저장 시점에는 공개본에 연결되지 않았으나 ICARE-14 이후 규칙 저장이 승인된 돌보미의 `CaregiverProfilePublic` 재발행을 일으키며 두 effectiveFor 플래그는 true다(검색 목록·배지는 미구현). 관리자 UI·승인된 공개 항목/필수 심사/만료/기존 승인 영향·불변 공개 적용 버전/FK·회원 디렉터리/연락처·운영 DB/마이그레이션/잠금 검수는 남아 있다. Java 192건/JS 86건/WAR 및 합성 브라우저 세션 REST 검수를 기록했고 운영 DB/.env·외부 발송·배포는 사용하지 않았다.

## WorkNote 업무 단계별 메모 — ICARE-58 체크포인트 1

`gcare_work_note`: note_id(UUID), subject_type(PROFILE_SUBMISSION·REVIEW_DECISION·MATCH_REQUEST·VOUCHER_CLAIM 연결, ADMIN_CORRECTION 예약), subject_id, case_key(한 타임라인 묶음, 예: `PROFILE_SUBMISSION:{submissionId}`), stage, linked_event_id(전이 ID), author_member_id, author_role, visibility(PUBLIC/INTERNAL), body_enc(SensitiveFieldCipher), request_key(작성자별 유니크), created_at. 모든 컬럼 수정 불가·추가 전용. 인덱스 `(case_key, created_at)`, `(subject_type, subject_id, created_at)`. 첨부는 별도 `gcare_work_note_attachment`가 note_id를 참조한다(아래). 현재 영구 보관하며 보존 정책은 추후 결정한다. 상세: [업무 기록](work-notes.md).

## WorkNoteAttachment 업무 메모 첨부 — ICARE-58 체크포인트 3

`gcare_work_note_attachment`: attachment_id(UUID), note_id(FK→gcare_work_note), uploader_member_id, request_key(노트별 유니크 `uk_work_note_attachment_request(note_id, request_key)`), filename_enc(원본 파일명, AES-GCM), content_enc(AES-GCM 암호문, AAD=attachment_id·uploader·`workNoteAttachmentContent`), content_checksum(SHA-256), media_type(PDF/PNG/JPEG만), byte_size, scan_status(`QUARANTINED`→`CLEAN`|`REJECTED`), inspection_outcome(`AV_PASSED`·`MALWARE_FOUND`·`SCANNER_UNAVAILABLE`·`INTEGRITY_FAILED`·`FILE_VALIDATION_FAILED`), inspected_at, created_at, revision(낙관적 잠금). 메모(`gcare_work_note`)는 바뀌지 않고, 첨부 행에서 scan_status와 검사 결과 컬럼만 바뀌며 QUARANTINED에서만 전이한다. 인덱스 `(note_id, created_at)`. 이미지는 CLEAN 이후 `gcare_image_derivative`에 `owner_kind=WORK_NOTE_ATTACHMENT`, `owner_ref=attachment_id`로 DISPLAY·THUMBNAIL을 만든다. 운영 스키마는 승인된 마이그레이션이 필요하다(미작성, DB 미확정). 상세: [업무 기록](work-notes.md#체크포인트-3--첨부-파일-icare-58).

## ImageDerivative 이미지 파생본 — ICARE-59

`gcare_image_derivative`: derivative_id(UUID), owner_kind(현재 `CREDENTIAL`, 이후 업무 메모 첨부 등), owner_ref(원본 파일 식별자. 증빙은 버전별 `credential_id`), variant(`DISPLAY`·`THUMBNAIL`), media_type, width, height, byte_size, content_checksum(SHA-256), content_enc(원본과 같은 AES-GCM 암호문), created_at. 고유 제약 `uk_image_derivative_variant(owner_kind, owner_ref, variant)`가 동시 생성의 중복을 막는다. 소유 파일 FK는 여러 원본 테이블을 공유하기 위해 두지 않았으며 조회 권한은 원본 파일의 서비스 검사를 먼저 통과해야 한다. 원본은 변경하지 않는다. 스키마 자동 생성은 테스트 전용이고 운영 DB는 승인된 마이그레이션이 필요하다(미확정). 자세한 규칙은 [증빙 문서](credentials.md#이미지-표시용-리사이즈본섬네일--icare-59)를 따른다.

## VoucherClaim · VoucherClaimItem 구현 매핑 — ICARE-39

`gcare_voucher_claim`(헤더, 제출 시 스냅샷): claim_id(UUID PK), member_id, request_key(Idempotency-Key)와 `uk_voucher_claim_request(member_id, request_key)`, request_fingerprint(정렬한 이용내역 ID의 SHA-256, 같은 키 재전송 검증), status(`SUBMITTED`·`CANCELLED`·`APPROVED`·`REJECTED`·`PAID`), cancelled_at(취소 시각, 취소 전 null; 이 두 열만 제출 후 바뀐다), submitted_at, category_code·eligible_valid_from·eligible_valid_to·eligible_checked_on(제출 시 지원 대상자 스냅샷), account_version_id(제출 시 `VoucherAccount` 현재 버전 ID), total_amount, item_count. 헤더에 단일 금액 버전은 두지 않는다.

`gcare_voucher_claim_item`(명세): claim_item_id(UUID PK), claim_id, `uk_voucher_claim_item_usage(claim_id, match_request_id)` UNIQUE(한 청구 안에서 한 번만; 취소된 청구의 명세는 이력으로 남으므로 같은 이용내역이 여러 청구에 나올 수 있다), caregiver_id, care_start_at, care_end_at(돌봄 기간 스냅샷), category_code, amount_rule_id, amount_version, line_amount(제출 시 금액 스냅샷). 이후 금액 규칙·지원 분류가 바뀌어도 기존 명세는 변하지 않는다.

`gcare_voucher_claim_usage_lock`(활성 청구 잠금): **match_request_id PK**(동일 이용내역의 동시 활성 청구를 막는 최종 DB 방어선), claim_id FK, locked_at. 제출 트랜잭션에서 청구와 함께 넣고 청구 취소 시 삭제한다. 승인·반려·지급 청구는 잠금을 유지한다(임시 결정). 표준 JPA 매핑이며 DB 제품 전용 기능을 쓰지 않는다. 기존 환경에서 이 구조로 바꾸려면 명세의 전역 UNIQUE 삭제와 `cancelled_at` 열·잠금 테이블 추가를 승인된 마이그레이션으로 반영해야 하며(ICARE-54, 미반영) 기존 명세는 잠금 행으로 채워야 한다. 정책 인터페이스는 [바우처 청구 §8.6](voucher-claims.md#86-정책-인터페이스와-취소재청구)을 따른다.

논리 모델의 `VoucherAccountSnapshot`은 만들지 않았다. 입금계좌 버전(`gcare_voucher_account_version`)이 이미 불변이므로 헤더가 그 버전 ID를 참조한다(개발 가정, 계좌 증빙 참조 정책 합의 시 재검토). FK 제약과 운영 DDL은 DB 확정 후 마이그레이션에서 정한다.
