# 평균만족·후기집계 정책 초안 — ICARE-35 A

돌보미 단위 **유효 후기 평균·건수**와 평점 없는 인력의 표시·정렬 후보를 정리한 문서 전용 체크포인트다. 공단 최종 합의·운영 검수·집계 API 구현 완료를 의미하지 않는다.

> **구현 경계**: 후기 원천은 [ICARE-32 SatisfactionReview 계약](satisfaction-reviews.md)에 종속한다. 공개 카드 노출은 [ICARE-20 관심·공개프로필 계약](favorite-caregivers.md#42-평균-만족도icare-35-연계-시점) 및 ICARE-14/19 공개·검색 선행과 맞춘다. 이 문서만으로 집계 REST·검색 정렬·관심 카드 필드를 강제 구현하지 않는다. 가짜 평점·임의 기본값·검색 API를 추가하지 않는다.

논리 필드 원천은 [data-model — SatisfactionReview](data-model.md#satisfactionreview)를 본다. 운영 대시보드용 지표 후보는 [운영 통계 §2.7](operational-statistics.md#27-만족도-및-후기review-지표-icare-35)과 구분하며, 여기의 돌보미 카드용 집계와 자동으로 동일하다고 단정하지 않는다.

---

## 1. 목적과 범위

| 포함 (문서 범위) | 제외 |
| --- | --- |
| 돌보미별 유효 후기 **평균·건수** 산식 후보 | SatisfactionReview 등록/수정 API 구현 (ICARE-32) |
| 평점 없는 인력의 **표시·정렬** 후보 | 검색 API·정렬 키 구현 (ICARE-19) |
| 분모·소수점·마스킹·노출제한 **미합의** 목록 | 관심/검색 카드 UI·NavigationCatalog 연결 |
| ICARE-32·ICARE-20 선행 의존 명시 | 바우처 청구 게이트·관리자 통계 대시보드 확정 |

---

## 2. 선행 의존

| 선행 | 역할 | 현재 사실 |
| --- | --- | --- |
| [ICARE-32 후기 원천](satisfaction-reviews.md) | 매칭 1건당 후기 1행·`score`·`usageFlag`·`completed` 등 | 계약 초안. 구현·합의 완료 아님 |
| [data-model SatisfactionReview](data-model.md#satisfactionreview) | 논리 PK=`matchRequestId`, `caregiverId` 집계 키 후보 | 논리 표만 |
| [ICARE-20 공개 카드](favorite-caregivers.md#42-평균-만족도icare-35-연계-시점) | 관심·공개 요약에 평균만족을 붙이는 시점 | **미합의**. 카드 노출 단정 금지 |
| ICARE-14/19 공개·검색 | 카드에 평점을 붙일 공개 인력 풀 | ProfilePublic·검색 미완 ([검색 갭](caregiver-search-readiness.md)) |

후기 행이 없거나 공개본이 없으면 집계·카드 필드를 “구현됨”으로 표현하지 않는다.

---

## 3. 유효 후기 평균·건수 (산식 후보, 미확정)

아래는 검토용 후보이며 운영 기본값이 아니다.

### 3.1 집계 키

- **단위**: `caregiverId`별 1개 요약(평균, 건수).
- **원천 행**: `SatisfactionReview` 중 공단이 정한 **유효 후기** 집합만 산입.

### 3.2 유효 후기 후보 조건 (전부 미합의)

산입에 포함할지 합의해야 할 후보 조건:

1. `usageFlag = 'USED'` 이고 `score`가 존재하는지.
2. `completed = true` 인 행만인지, 제출 직후(`reviewedAt`)부터인지.
3. 블라인드·신고·관리자 비공개 처리된 행을 분모·분자에서 제외하는지 ([ICARE-32 게시 정책 쟁점](satisfaction-reviews.md#4-미합의-쟁점-및-공단-정책-협의-필요-항목)).
4. `UNUSED` 행은 건수·평균에서 항상 제외하는지.
5. 척도(1~5 등)는 [ICARE-32 평점 척도 쟁점](satisfaction-reviews.md#4-미합의-쟁점-및-공단-정책-협의-필요-항목)과 동일 정의를 쓰는지.

### 3.3 평균·건수 정의 후보

| 지표 | 후보 정의 | 비고 |
| --- | --- | --- |
| `reviewCount` | 유효 후기 행 수 | 0 허용 |
| `averageScore` | 유효 행 `score` 합 ÷ `reviewCount` | `reviewCount=0`이면 값 없음(null) 후보 |
| 가중 평균 | 기간·유형별 가중 | **범위 밖 제안**. 채택 전 합의 필요 |

산식이 확정되기 전 검색·관심 API에 필드를 넣지 않는다.

---

## 4. 평점 없는 인력 — 표시·정렬 후보

`reviewCount = 0` 또는 `averageScore` 부재인 돌보미 처리도 **미합의**다.

### 4.1 표시 후보

1. 카드에 평점 영역 숨김.
2. 「후기 없음」 등 비민감 문구만 표시.
3. 「신규」 뱃지와 구분할지 여부(승인 신규 vs 후기 없음 — 혼동 방지 필요).

가짜 `0.0`·`5.0` 기본 평점을 넣지 않는 방향을 권고 후보로만 적는다. 채택·거부는 공단 합의 사항이다.

### 4.2 정렬 후보

평균만족 정렬을 검색(ICARE-19)에 넣을 경우의 후보(미채택):

1. 평점 있는 인력만 정렬 키 적용, 평점 없음은 목록 하단 고정.
2. 평점 없음을 정렬에서 제외(필터로만 조회).
3. 2차 키로 `caregiverId` 등 deterministic tie-break.

관심 명단([ICARE-20](favorite-caregivers.md)) 기본 정렬은 `createdAt` 후보이며, 평균만족 정렬을 관심 API에 임의 이식하지 않는다.

---

## 5. 미합의 — 분모·소수점·마스킹·노출제한

| 쟁점 | 내용 | 관련 |
| --- | --- | --- |
| **분모** | 유효 후기 정의(§3.2). 최소 건수(예: N건 미만이면 평균 비공개) 여부 | ICARE-32, ICARE-35 |
| **소수점** | 표시 자릿수(정수/소수 1자리/2자리), 반올림·버림, 내부 저장 정밀도 | ICARE-35 |
| **마스킹** | 작성자 식별·후기 본문·작성일 공개 범위. 집계만 공개할지 개별 후기 목록도 공개할지 | [ICARE-32 게시 정책](satisfaction-reviews.md#4-미합의-쟁점-및-공단-정책-협의-필요-항목) |
| **노출제한** | 검색 카드·관심 카드·돌보미 상세·관리자 통계에 각각 노출할지. 낮은 평점 숨김/소명 절차 | [ICARE-20 연계 시점](favorite-caregivers.md#42-평균-만족도icare-35-연계-시점), ICARE-19 |
| **재계산 시점** | 후기 제출 직후 동기 갱신 vs 배치. 수정·블라인드 반영 지연 | ICARE-32 수정 기한 쟁점과 연동 |

어느 항목도 운영 기본으로 단정하지 않는다.

---

## 6. 교차 문서 (읽기 전용 링크)

| 문서 | 관계 |
| --- | --- |
| [satisfaction-reviews.md (ICARE-32)](satisfaction-reviews.md) | 후기 원천·척도·게시·수정 미합의 |
| [data-model SatisfactionReview](data-model.md#satisfactionreview) | 논리 필드·집계 키 후보 |
| [favorite-caregivers.md (ICARE-20)](favorite-caregivers.md#42-평균-만족도icare-35-연계-시점) | 공개 카드 평균만족 연계 시점 미합의 |
| [caregiver-search-readiness.md (ICARE-19)](caregiver-search-readiness.md) | 검색 풀·정렬 선행 갭 |
| [operational-statistics.md §2.7](operational-statistics.md#27-만족도-및-후기review-지표-icare-35) | 관리자·통계용 평균만족 지표 후보(카드 집계와 동일 단정 금지) |

본 체크포인트는 위 문서를 수정하지 않는다.

---

## 7. 잔여·다음

1. ICARE-32: 후기 등록 구현·척도·유효 행·게시/블라인드 합의.
2. ICARE-35 후속: 분모·소수점·마스킹·노출제한·재계산 합의 후 읽기 전용 집계 계약.
3. ICARE-20/19: 공개 카드·검색 정렬에 집계 필드 연결(합의 후).
4. 문서만으로 집계 API·검색·관심 화면 완료 처리하지 않는다.

---

## 7. 구현 결과 — 평균 만족도 (ICARE-35)

공단 합의 전 임의 결정이다([정책 협의 §8](policy-consultation.md)). 위 3절의 후보 중 아래를 적용했다.

- 집계 대상: `completed = true`이고 `usageFlag = USED`이며 `score`가 있는 후기. 미이용·미완료·점수 없는 행은 제외한다. 블라인드·신고 제외는 해당 기능이 없어 적용하지 않는다.
- 표시 정책: `SatisfactionAggregatePolicy` 인터페이스, 기본 `DefaultSatisfactionAggregatePolicy`. 평균은 소수 첫째 자리 반올림(HALF_UP)이고 후기 3건 이상일 때만 평균을 낸다. 3건 미만이면 `average=null`, `insufficient=true`와 건수만 반환한다.
- 응답 필드 `satisfaction{average|null, count, insufficient}`: 공개 프로필(`GET /api/caregivers/{id}/public-profile`), 검색 항목(`GET /api/caregivers`), 관심 목록의 `AVAILABLE` 항목에 포함한다. 후기 본문·개별 점수는 노출하지 않는다.
- 검색 정렬 `rating,desc|asc`: 평균 순, 평균이 없는 돌보미는 마지막, 동률은 돌보미 식별자 오름차순이다.
- 일괄 집계: `SatisfactionAggregateService`가 대상 돌보미 식별자 묶음(500건 단위)을 한 번의 GROUP BY 질의로 집계한다. 돌보미별 조회는 없다. 검색은 `rating` 정렬일 때 필터 후 전체 대상에, 그 외에는 현재 페이지 항목에만 집계한다.
- 후기 수정(ICARE-32)은 즉시 집계에 반영된다. 별도 캐시나 집계 테이블이 없다(마이그레이션 없음).
- 화면: 검색 표 "평균 만족도" 열(정렬 가능)과 상세 패널, 관심 목록 열에 "평균 4.3 (12건)" 또는 "후기 부족 (2건)"을 표시한다.
- 미검증: 브라우저 검수, 운영 DB의 집계 질의 실행 계획, 후기 대량 데이터 성능.
