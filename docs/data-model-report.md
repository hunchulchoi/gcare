# ICARE-46 데이터 모델 작업 보고

| 항목 | 값 |
| --- | --- |
| 이슈 | [ICARE-46](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/issues/c3d0c23a-d7b1-45d3-b028-7bca9dd9409e/) — 공통 데이터 모델·관계·감사 이력 설계 |
| 작업자 | 병행 개발 담당 (공유 작업 트리 `main`) |
| 초안 | 2026-10-13 |
| 검토 보완 | 2026-10-13 |
| Mermaid 문법 수정 | 2026-10-13 — Mermaid 11.4.1 browser parse 실패 대응 |
| 산출물 | `docs/data-model.md`, `docs/data-model-report.md` |
| 편집 소유권 | 위 두 파일만. 코드·테스트·빌드·README·타 문서·Plane 상태·commit/push 없음 |

## 0. Mermaid parse 실패 · 문법 수정

| 항목 | 내용 |
| --- | --- |
| 발견 | Mermaid **11.4.1** browser parse 실패. `member_role` 근처: `Expecting ATTRIBUTE_WORD, got ATTRIBUTE_KEY` |
| 원인 | ERD 속성 키에 비공식 토큰 `PK_FK` / `FK_UK` / `PK_FK_UK` 사용 |
| 수정 | Mermaid 공식 표기 `PK, FK` / `FK, UK` / `PK, FK, UK` 로 치환(§2 Mermaid block만). 데이터 사전 문장·표의 PK/FK 설명은 유지 |
| 재검증 | **coordinator가 수행**. 본 담당은 문법 수정·보고만 하고 browser/CI 재parse는 위임 |

## 1. 결과 요약

논리 Mermaid ERD·데이터 사전을 검토 6건 반영해 개정했다.

| # | 보완 | 결과 |
| --- | --- | --- |
| 1 | 프로필/증빙 불변 revision | `CaregiverProfileWorking`(가변) + `CaregiverProfileRevision`(PK=`profileRevisionId`, immutable). `ReviewDecision.sourceProfileRevisionId` / `credentialDocId` FK. `CredentialDoc`는 파일 버전별 PK |
| 2 | 계좌 현재값 vs 청구 snapshot | `VoucherAccount`(현재) ≠ `VoucherAccountSnapshot`(불변). `VoucherClaim.accountSnapshotId` FK 필수. ERD의 Claim→Account 직접 N관계 제거 |
| 3 | 금액 규칙 명세 단위 | 헤더 단일 amount 버전 제거. `ClaimItem.amountRuleId` + `amountVersion` + `lineAmount` + `categoryCodeSnapshot` |
| 4 | 알림 멱등/재시도 | `NotificationDispatch`(`businessSendKey` UK, `businessEventId`, `templateVersion`) + `NotificationAttempt`(`parentAttemptId`, `attemptNo`) |
| 5 | 수요·자녀 snapshot·통계 슬롯 | `CareDemandSnapshot` / `DemandChildSnapshot`, `MatchRequest.demandSnapshotId`. Caregiver `jobTypeCode`/`regionCode`/`ageBandCode`(원천 미확정) |
| 6 | 실적·후기 필드 표 | ActivityReport·SatisfactionReview PK/FK·필수·createdAt/updatedAt/reportedAt·completedAt 명시 |

추가 표기: `timestamptz`/`json`/`bytes`/`decimal` = 추상 논리 타입(DB 제품 아님). DRAFT·자동취소·NO_SHOW = ICARE-22 합의 전 **후보**. REST 리소스 API 우선·프론트 CDN은 문서 참고 한 줄만(엔드포인트 명세 아님).

## 2. 수용 기준 추적 (ICARE-46)

| 수용 기준 | 반영 | 점검 |
| --- | --- | --- |
| ERD·사전 PK/FK·카디널리티·필수/선택·시간대·버전·삭제/보존 | §2, §3, §6 | 통과. 논리 타입 추상 명시 |
| CareDemand–Child, 3요청, 양측 확정, 겹침, 중복 청구 | §3.2 snapshot, §5 | 사본 관계 반영. 3요청은 부분 겹침 자녀 집합 반례로 §5.1 보완. 정책·실제 잠금/요청/청구 검수 미완료 |
| MatchEvent/AdminAuditLog·공개 시각·철회/암호화 | §3.4, §3.8, §4.3, §6 | 통과. 공개 시각은 별도 엔티티 필드가 아니라 `MatchRequest.confirmedAt`을 응답 `sensitiveGrantedAt`으로 노출한다(ICARE-24/52). 종료·키는 미확정 |
| 활동/이용 불일치·AUTO/DRAFT/NO_SHOW ↔ ICARE-22 | §1, §3.6, §4 | 통과. **후보**로 재표기, 확정 단정 제거 |
| 일지·채팅·송금·좌표·반복 비강제 | §1.8, §8 | 통과 |

## 3. ERD · 사전 일치 · 보존 가능성 재점검

| 점검 | 결과 |
| --- | --- |
| ERD 엔티티 ⊂ 사전 | Working/Revision/Public, CredentialDoc, Demand*Snapshot, Account/AccountSnapshot, Dispatch/Attempt, ClaimItem.amountRuleId 모두 §3 설명 |
| 사전 관계 ⊂ ERD | Claim→AccountSnapshot→(source)Account. ReviewDecision→Revision·CredentialDoc. MatchRequest→DemandSnapshot. Dispatch→Attempt(parent self-FK) |
| 과거 심사 재현 | Decision이 Working이 아닌 Revision/CredentialDoc PK를 참조. 제출 후 immutable |
| 과거 청구 재현 | Claim→AccountSnapshot, Item→AmountRule+lineAmount. 현재 계좌/규칙 변경과 분리 |
| 과거 요청 조건 재현 | MatchRequest.demandSnapshotId + DemandChildSnapshot |
| 알림 추적 | businessSendKey 멱등 + Attempt 체인. 재시도가 멱등 키를 덮어쓰지 않음 |
| 고정 단정 문장 | 상태·자동취소를 “후보/제안/미확정”으로 완화 |
| 제외 범위 | 채팅/송금/좌표/반복/일지 테이블 없음 |
| REST/CDN | 헤더 참고만. 리소스 필드·소유권과 충돌 없음 |

이슈 엔티티 대조: User→Member/Role; Child/DemandChild(+Snapshot); Caregiver/Profile(Working·Revision·Public); Availability/Blocked(+Occupancy); CredentialDoc/ReviewDecision; MatchRequest/MatchEvent; Consent/History; Favorite; Activity/Satisfaction; Voucher*+AccountSnapshot; NotificationDispatch/Attempt; AdminAuditLog.

## 4. TDD 예외

문서 전용. RED→GREEN 테스트·빌드·코드 변경 없음.  
검증: 검토 6건 반영 대조, ERD↔사전, revision/snapshot 보존 경로 점검.

## 5. 미확정 정책 (추측하지 않음)

DB 제품/DDL, SSO, ICARE-22 상태 최종명, 확정 후 취소, 영업일, 동의 철회 효과, 승인 만료, 바우처 산식/지급, 암호·보존, 슬롯 키 세부, 통계 필드 원천, 알림 성공 후 동일 키 재발송.  
상세: `docs/data-model.md` §9.

## 6. 변경 파일

| 파일 | 동작 |
| --- | --- |
| `docs/data-model.md` | 검토 보완 개정 + Mermaid 속성키 공식 문법 수정 |
| `docs/data-model-report.md` | 본 보고 갱신(parse 실패·수정·재검증 위임 기록) |

그 외·Plane·commit/push: 없음.

## 7. 다음(범위 밖)

ICARE-22 상태표 합의 후 §4 후보→확정 표기. ICARE-1/2·8/9·37/41 정책 해소. 물리 DDL 별도 이슈.

## 8. 대기

Mermaid 문법 수정·보고 완료. browser/CI 재parse는 coordinator 담당. 추가 지시 대기.

## 9. 동일 자녀 요청 제한 설계 보완

2026-10-14 원문 SFR-11/12 및 §5.1을 재대조했다. 집합 전체를 슬롯으로만 묶는 방식은 `[A]`, `[A,B]`, `[A,C]`, `[A,D]` 각각에 다른 돌보미 한 명을 요청했을 때 집합별 카운트 1이지만 A의 대상 인력은 4명인 반례가 있다. 정렬한 집합은 사본 비교에 사용할 수 있으나 자녀별 제한을 보장하는 근거가 아니다.

§5.1에서 집합 식별과 제한 검사 범위를 분리하고 각 원천 자녀/일정에 대한 검사·수요 간 직렬화·복수 자녀 잠금 순서·이벤트 원자 저장의 검증 조건을 명시했다. 동일 자녀/일정의 정확한 판정·활성 상태·취소 후 슬롯 재사용·다른 대기 요청 정리는 합의 전 후보다. [매칭 정책 결정 초안](matching-policy-draft.md)에 선택/검수 사례를 정리한다.

문서 전용 보완이다. 실행 코드나 DB 제약을 구현한 것으로 판단하지 않으며 기존 Java/JS/WAR 결과를 요청 제한의 실제 증거로 사용하지 않는다. 원문·문서 대조와 반례 수량 계산을 수행했고 새로운 동작 테스트/빌드는 추가하지 않았다.

## 10. ICARE-17 사본·이력 화면 연계 동기화

2026-10-14 `docs/data-model.md` §3.2에 `CareDemandSnapshot`·`DemandChildSnapshot`의 슬라이스 A(불변 저장·AAD 암호화·cascade 없음), 슬라이스 B(본인 read-only REST·민감제외), 화면 경로(`/user/care-demands/{demandId}/snapshots`) 및 [수요 API 상세 계약](care-demands.md), [REST API 명세](rest-api.md) 교차 링크를 동기화했다.

