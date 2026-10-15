# ICARE-19 돌보미 검색·선행 갭 분석 (Caregiver Search Readiness)

## 1. 개요 및 ICARE-19 수용 기준

### 1.1 목적과 범위 (SFR-11)
- 지역·일자/시간·돌봄유형·자격·연령 등 조건과 일정 가용성을 적용하고, 투명한 조건충족도 정렬을 제공한다.

### 1.2 수용 기준 (Plane ICARE-19)
1. **승인 및 공개 조건 충족 인력 한정**: 관리자 심사를 통과하고 유효한 공개 조건을 충족한 인력만 검색된다.
2. **일정 충돌 배제**: 확정 일정이 겹치거나 활동 불가한 인력은 제외한다.
3. **재현 가능한 정렬 및 근거 명시**: 동일 조건의 정렬 결과를 재현할 수 있고, 정렬 규칙·동률 기준 및 조건충족도(선호/필수 구분) 산식을 문서화한다.

### 1.3 선행 작업 의존 체인
- `ICARE-14`: 심사 카테고리·프로필 공개 범위 설정 (In Progress)
- `ICARE-15`: 승인 만료자 조회·갱신·재승인 안내 (조회 API v0 구현 / 발송·자격반영 미완)
- `ICARE-17`: 돌봄 수요 기본정보 CRUD 및 불변 사본(`CareDemandSnapshot`) (완료)
- `ICARE-18`: 복수 아이정보 CRUD 및 민감정보 보호 (완료)
- `ICARE-29`: 돌보미 활동 가능·불가 일정 캘린더 관리(`CalendarSlot`) (In Progress)

---

## 2. 수용 기준 vs 현재 코드 갭 분석

### 2.1 ProfilePublic(공개 프로필)의 부재 (ICARE-14 연계 갭)
- **현재 구현 상태**:
  - 돌보미 사전정보는 `CaregiverProfileWorking`(작성본)과 `CaregiverProfileRevision`(제출본)으로 저장된다.
  - 관리자 공개 필드 설정은 `ProfileVisibilityRule` 엔티티와 API/화면이 구현되어 있으나, 응답에서 `effectiveForSearch=false`, `effectiveForDetail=false`로 고정되어 있다 (`ProfileVisibilityService`).
  - 일반 사용자(USER)가 조회 가능한 공개용 엔티티/프로젝션인 `CaregiverProfilePublic`(가칭)은 현재 코드베이스에 존재하지 않는다.
- **갭**:
  - 심사 승인된 제출본에서 공개 허용 필드만 추출하여 비민감 형태로 안전하게 읽어오는 JPA 프로젝션/테이블이 없어 검색 API(`GET /api/caregivers`)의 조회 원천이 부재하다.

### 2.2 CalendarSlot의 가용성 미연동 (ICARE-29 연계 갭)
- **현재 구현 상태**:
  - `CalendarSlot` 테이블에 본인 가능(`AVAILABLE`) 및 불가(`BLOCKED`) 일정 구간 등록·수정·이력 관리가 구현되어 있다.
  - 그러나 모든 슬롯 응답에서 `effectiveForMatching=false`가 하드코딩되어 있다 (`CalendarSlotService`).
  - 확정 매칭에 따른 점유를 관리하는 `CalendarOccupancy`나 실제 점유 테이블은 아직 없다.
- **갭**:
  - 검색 요청의 돌봄 희망 일정(`careStartAt`, `careEndAt`)에 돌보미가 `AVAILABLE` 상태인지, `BLOCKED` 구간과 겹치는지, 또는 이미 다른 매칭이 `CONFIRMED`되어 점유되었는지를 판정하는 쿼리 및 서비스 로직이 미구현 상태다.

### 2.3 승인 상태 집계 및 만료 판정 부재 (ICARE-14 / ICARE-15 갭)
- **현재 구현 상태**:
  - `ReviewDecision`에 개별 항목별 심사 결정(`result=APPROVED/SUPPLEMENT/REJECTED`, `validFrom`, `validTo`)이 불변 이력으로 기록된다.
  - 그러나 돌보미 전체 단위의 종합 활동 승인 판정(모든 필수 심사 항목 충족 여부) 및 승인 만료일 관리 로직은 구현되어 있지 않다 (`ICARE-15` 미착수).
- **갭**:
  - 검색 풀에 포함될 "활동 가능한 유효 승인 돌보미"를 선별하는 일관된 기준/플래그가 없다.

### 2.4 MatchRequest의 `caregiverId` stub 한계 (ICARE-21 분석)
- **현재 구현 상태 (`MatchRequestService.validate`)**:
  - `caregiverId` 입력값에 대해 non-null, 문자열 정규식 `[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}`, 및 `!owner.equals(caregiverId)`(본인 요청 금지)만 검사하는 **Stub** 수준이다.
- **한계**:
  1. **실제 회원/역할 부존재 허용**: 플랫폼에 존재하지 않거나 `CAREGIVER` 역할이 없는 식별자로도 요청이 생성된다.
  2. **심사 미승인/활동 정지 돌보미 차단 불가**: 심사 승인을 받지 않았거나 반려/만료된 돌보미에게도 요청이 전송된다.
  3. **일정 가용성 무검증**: 돌보미의 실제 활동 가능 일정이나 기존 확정 일정과 무관하게 요청이 생성된다.
  4. **결론**: `ICARE-21` 슬라이스는 3명 제한·원자적 동시성·요청/취소 상태 전이에 집중하였으며, 승인·활동 가능 돌보미 검증은 `ICARE-19` 구현 시 통합되어야 한다.

---

## 3. 최소 착수 가능한 다음 API 슬라이스 제안 (구현 제외)

전체 검색 엔진이나 복잡한 점수 산식을 한 번에 도입하지 않고, TDD로 점진적 구현이 가능한 최소 슬라이스 2개를 제안한다.

### 제안 슬라이스 1: 승인 돌보미 기본 공개 목록 API (`GET /api/caregivers`)
- **목적**: 복잡한 조건 필터링 전, 승인된 돌보미의 비민감 공개 정보를 안전하게 페이징 조회하는 최소 읽기 모델 도입.
- **핵심 요구사항**:
  - 대상: 종합 승인 판정(또는 필수 심사 승인 완료)된 돌보미 한정.
  - 필드: `ProfileVisibilityRule` 허용 필드(성별, 생년월, 활동지역, 희망시급, 돌봄유형 등)만 노출, 민감정보(상세주소/연락처/실명 등) 완전 배제.
  - 권한/캐시: USER 역할 요구(또는 회원 공통), `Cache-Control: no-store`.
  - 정렬: deterministic 기본 정렬(최근 승인일 내림차순, 동률 시 `caregiverId` 오름차순).

### 제안 슬라이스 2: 일정·지역 가용성 필터 연계 (`GET /api/caregivers?regionCode=&careStartAt=&careEndAt=`)
- **목적**: 수요의 필수 조건인 지역과 일정을 기준으로 활동 가능한 돌보미를 필터링하는 쿼리 슬라이스.
- **핵심 요구사항**:
  - 지역: `regionCode` 일치 검사.
  - 일정: 요청 구간 `[careStartAt, careEndAt)` 내에 `AVAILABLE` 슬롯이 온전히 포함되고, `BLOCKED` 슬롯이 없으며, `CONFIRMED` 매칭이 없는 돌보미 선별 (`effectiveForMatching` 평가 로직 도입).
  - 결과: 가용 돌보미 목록 및 각 돌보미의 기본 메타데이터 반환.

### 후속 연계 슬라이스 (선택): MatchRequest caregiverId 검증 강화
- 슬라이스 1에서 확립된 승인 돌보미 조회 로직을 `MatchRequestService.validate`에 연결하여, 존재하지 않거나 미승인된 `caregiverId`에 대해 `400 / INVALID_MATCH_CAREGIVER` 또는 `404 / CAREGIVER_NOT_FOUND`로 거절하도록 stub을 보강.

---

## 4. 관심 돌보미(ICARE-20)와의 관계

관심 등록·명단은 검색/공개 요약과 **같은 승인·공개 기준**을 써야 한다. Favorite 저장/해제/명단 초안·만료·비공개 표현·평균만족(ICARE-35) 연계 시점의 미합의는 [관심 돌보미·공개프로필 계약(ICARE-20 A)](favorite-caregivers.md)에 기록한다. ICARE-19/14 미완 상태에서 Favorite·공개프로필 API를 강제 구현하지 않는다.

## 5. 결론 및 권장 진행 방향
1. `ProfilePublic` 읽기 모델 및 승인 판정 기준이 확정되어야 `GET /api/caregivers`를 안전하게 구현할 수 있다.
2. `CalendarSlot`의 `effectiveForMatching`을 활성화하기 위해 확정 매칭과의 구간 겹침 판정 로직이 선행되어야 한다.
3. 점진적 진행을 위해 **제안 슬라이스 1(기본 승인 돌보미 목록/공개 프로필 DTO)**부터 단계적으로 착수하는 것을 권장한다.
4. 관심 돌보미(ICARE-20)는 위 공개/검색 원천이 준비된 뒤 동일 기준으로 대상 검증·요약 카드를 연결한다.
