# 관심 돌보미·공개프로필 계약/갭 — ICARE-20 A

[데이터 모델 FavoriteCaregiver](data-model.md#35-consent--consenthistory--favoritecaregiver)와 [돌보미 검색 선행 갭(ICARE-19)](caregiver-search-readiness.md)을 전제로 한 **문서 우선 계약 초안**이다. 공단 최종 합의·운영 검수·구현 완료를 의미하지 않는다.

> **구현 상태(ICARE-20)**: 선행 갭이던 ICARE-14·19가 구현되어 아래 [7. 구현 결과](#7-구현-결과--icare-20-개발-가정)의 v0를 구현했다. 본문 2~6절의 `/api/me/...` 경로와 미구현 표기는 초안 당시 기록이며 현재 경로는 7절을 따른다. 공단 합의·운영 검수는 완료되지 않았다.
>
> **(초안 당시) 구현 경계**: ICARE-14(공개 범위·ProfilePublic)·ICARE-19(승인 검색)가 미완이므로 이 문서만으로 Favorite/공개프로필 REST를 강제 구현하지 않는다. 가짜 엔드포인트·임의 공개 프로젝션·검색 우회를 추가하지 않는다. [REST 경로 표의 관심 돌보미 행](rest-api.md)은 설계 후보이며 구현된 endpoint 목록이 아니다.

---

## 1. 범위와 선행 의존

| 구분 | 내용 | 상태 |
| --- | --- | --- |
| FavoriteCaregiver 저장·해제·명단 | 이용자 본인 관심 목록의 쓰기/읽기 계약 초안 | **미구현** (계약 문서만) |
| 공개 요약/상세 필드 | ProfilePublic + 공개범위 적용 사본 | **선행 갭** — [ICARE-14](review-categories.md#프로필-공개-범위-작성본-api--icare-14), [검색 갭 §2.1](caregiver-search-readiness.md#21-profilepublic공개-프로필의-부재-icare-14-연계-갭) |
| 승인·검색 풀 연동 | 관심 등록 대상이 검색 가능 인력인지 | **선행 갭** — [ICARE-19](caregiver-search-readiness.md) |
| 화면·메뉴 링크 | USER「관심 돌보미」 | **미연결** (준비 중 격리 유지) |

---

## 2. FavoriteCaregiver 저장·해제·명단 계약 초안 (v0)

논리 모델은 data-model의 `(memberId, caregiverId)` 복합 PK·`createdAt`·중복 방지를 따른다. 아래는 개발 착수용 **제안**이며 구현·합의 완료가 아니다.

### 2.1 등록 (저장)

- **후보 경로**: `PUT /api/me/favorite-caregivers/{caregiverId}` (본문 없음) — [REST 후보 표](rest-api.md)와 동일 계열.
- **인가**: 본인 `USER`·필수 동의·CSRF. 클라이언트가 보낸 memberId는 소유권 증거가 아니다.
- **식별자**: `caregiverId`는 1~255자 `[A-Za-z0-9][A-Za-z0-9._@:-]*`. 본인 ID 등록 거절.
- **중복 금지**: 동일 `(memberId, caregiverId)` 재등록은 추가 행을 만들지 않는다. 응답은 멱등 성공(200) 또는 409 `DUPLICATE_FAVORITE` 중 하나로 **합의 후** 고정한다. PK로 물리 중복을 차단한다.
- **대상 검증**: “승인·활동 가능·공개 가능한 돌보미만 등록”은 ICARE-19/14 선행 모델 없이는 강제할 수 없다. 선행 완료 전 stub/미구현을 유지하고, 검색·공개 판정이 준비되면 동일 기준으로 연결한다.

### 2.2 해제

- **후보 경로**: `DELETE /api/me/favorite-caregivers/{caregiverId}`.
- **인가**: 본인 USER·필수 동의·CSRF.
- **부재**: 본인 목록에 없는 대상은 204(멱등) 또는 404 중 하나로 합의한다. 타인 관심 행은 노출하지 않는다.

### 2.3 명단 조회

- **후보 경로**: `GET /api/me/favorite-caregivers?page&size&sort`.
- **인가**: 본인 USER·필수 동의. `Cache-Control: no-store`.
- **응답 후보**: `items` / `total` / `page` / `size`. 항목은 최소한 `caregiverId`, `createdAt`과 **공개 요약 프로젝션**(있을 때만)을 포함한다.
- **정렬 후보**: `createdAt,desc` 기본, 동률 `caregiverId` 오름차순. 검색 조건충족도·거리 정렬은 ICARE-19 범위이며 관심 명단에 임의 이식하지 않는다.

### 2.4 화면 (후속)

- HTML `/user/favorite-caregivers`(가칭)와 메뉴 링크는 Favorite API·공개 요약이 준비된 뒤 연결한다. 현재 NavigationCatalog는 미구현 메뉴를 링크로 올리지 않는다.

---

## 3. 공개 요약·상세 — ProfilePublic / 공개범위 / 검색 선행 갭

관심 명단 카드·상세 진입은 **공개 가능 필드만** 보여야 한다. 원천은 논리 모델 [CaregiverProfilePublic](data-model.md#caregiverprofilepublic-현재-공개본)과 관리자 [ProfileVisibilityRule 작성본](review-categories.md#프로필-공개-범위-작성본-api--icare-14)이다.

| 선행 | 현재 사실 | 관심 돌보미에 미치는 영향 |
| --- | --- | --- |
| ICARE-14 공개 범위 | 작성본 API/화면 존재. `effectiveForSearch`·`effectiveForDetail`은 false 고정. 실제 발행·적용 사본 미완 | 관심 목록에 붙일 공개 필드 집합이 확정·적용되지 않음 |
| CaregiverProfilePublic | 논리 모델만 존재. USER 조회용 엔티티/프로젝션·발행 경로 **코드 부재** ([검색 갭 §2.1](caregiver-search-readiness.md#21-profilepublic공개-프로필의-부재-icare-14-연계-갭)) | 요약/상세 DTO를 관심 API에 합성할 원천 없음 |
| ICARE-19 검색 | 승인 인력 한정·일정 가용·정렬 근거 미구현 | 관심 등록 대상을 “검색 가능 인력”으로 검증하거나 상세 딥링크를 검색과 동일 기준으로 맞출 수 없음 |
| 승인 만료·종합 승인 | 항목별 `ReviewDecision`만 존재. 돌보미 단위 활동 가능 플래그 미완 ([검색 갭 §2.3](caregiver-search-readiness.md#23-승인-상태-집계-및-만료-판정-부재-icare-14--icare-15-갭)) | 관심에 남은 인력의 유효/만료 표현을 서버에서 일관 판정 불가 |

**단정 금지**: ProfileVisibility 작성본 존재나 data-model 표를 “공개프로필·관심 API 구현 완료”로 해석하지 않는다. Working/Revision·심사 결정만으로 USER에게 프로필을 열어 주지 않는다.

---

## 4. 미합의 쟁점

### 4.1 만료·비공개 인력 표현

관심에 이미 저장된 돌보미가 이후 **승인 만료**, **필수 항목 반려**, **공개 범위에서 제외**, **검색 비공개**가 되면 명단·상세를 어떻게 보일지 공단 합의가 필요하다.

후보(미채택):

1. 목록에 남기되 `availability=UNAVAILABLE` 등 비민감 상태만 표시하고 상세/신청 CTA 차단.
2. 목록에서 자동 제거(삭제 이벤트·안내 필요).
3. 행은 유지하되 공개 요약을 비우고 “현재 공개되지 않음”만 표시.

어느 후보도 운영 기본으로 단정하지 않는다. ICARE-15 만료 조회·ICARE-19 검색 풀 판정과 같은 정의를 공유해야 한다.

### 4.2 평균 만족도(ICARE-35) 연계 시점

벤치마킹 UX의 카드「평균만족」은 [운영 통계 초안의 평균 돌봄 만족도](operational-statistics.md) / `SatisfactionReview`와 연관되나, **관심·검색 카드에 평점을 붙이는 시점·산식·비공개 후기 제외 규칙은 미합의**다.

- ICARE-20 A는 Favorite 저장/명단·공개 요약 갭 정리에 한정한다.
- 평균만족도 노출은 ICARE-35(후기·집계)와 ICARE-19(검색 카드) 합의 후 별도 슬라이스로 연결한다.
- 후기 미구현 상태에서 가짜 평점·임의 기본값을 관심 API에 넣지 않는다.

---

## 5. 교차 문서

| 문서 | 관계 |
| --- | --- |
| [data-model §3.5 FavoriteCaregiver](data-model.md#35-consent--consenthistory--favoritecaregiver) | 논리 PK·중복 방지 |
| [data-model CaregiverProfilePublic](data-model.md#caregiverprofilepublic-현재-공개본) | 공개 요약/상세 원천(논리) |
| [caregiver-search-readiness (ICARE-19)](caregiver-search-readiness.md) | 검색·승인·ProfilePublic 선행 갭 |
| [review-categories 공개 범위 (ICARE-14)](review-categories.md#프로필-공개-범위-작성본-api--icare-14) | 공개 필드 작성본·effectiveFor* false |
| [rest-api 경로 표](rest-api.md) | Favorite PUT/DELETE 설계 후보 |
| [operational-statistics ICARE-35](operational-statistics.md) | 평균만족 지표 후보(관심 카드 연계는 미합의) |

---

## 6. 잔여·다음

1. ICARE-14: 공개 적용 사본·ProfilePublic 읽기 모델·effectiveForSearch/Detail 정책 합의.
2. ICARE-19: 승인 검색 풀·일정 가용·정렬 근거 확정 후 Favorite 대상 검증 연결.
3. ICARE-20 후속: 합의된 Favorite REST·명단 화면·만료/비공개 표현.
4. ICARE-35: 평균만족 산식·카드 노출 시점 합의 후 검색/관심 표시 연결.

문서 체크포인트만으로 Favorite·공개프로필·검색 API 구현이나 메뉴 연결을 완료 처리하지 않는다.

---

## 7. 구현 결과 — ICARE-20 (개발 가정)

- 경로(USER 전용, 필수 동의): `PUT|DELETE /api/user/favorite-caregivers/{caregiverId}`, `GET /api/user/favorite-caregivers`. 상세 계약은 [rest-api.md](rest-api.md#관심-돌보미--icare-20-구현-v0). 화면은 `/user/favorite-caregivers`(USER 메뉴 "관심 돌보미")이며 돌보미 찾기 표에도 관심 토글(`aria-pressed`)과 "관심 돌보미만" 조건이 있다.
- 저장: `gcare_favorite_caregiver`(행 id, member_id, caregiver_id, created_at, member/caregiver 유니크). 초안의 복합 PK 대신 대리 키와 유니크 제약을 썼다. 마이그레이션 `V2__favorite_caregiver.sql`.
- 등록 대상 검증(2.1): 현재 승인(`CaregiverApprovalService`)되고 공개본이 있는 돌보미만 등록한다. 아니면 404 `FAVORITE_CAREGIVER_NOT_FOUND`이며 본인 식별자도 같다. 재등록은 409가 아니라 200(멱등)으로 정했다.
- 해제(2.2): 목록에 없어도 204(멱등). 승인이 끝난 돌보미도 해제할 수 있다.
- 만료·비공개 표현(4.1): 후보 1을 개발 가정으로 채택했다. 목록에 남기되 `status=UNAVAILABLE`로 표시하고 공개 필드·승인 정보·상세 링크를 제공하지 않는다. 공단 합의 전 가정이다.
- 개수 제한: 사용자당 최대 100명(초과 409 `FAVORITE_LIMIT_REACHED`)은 개발 가정이다.
- 목록 정렬 기본값 `createdAt,desc`, 동률은 돌보미 식별자 오름차순. 검색·필터·정렬·페이지는 서버에서 처리한다. 평균 만족도 노출(4.2)은 하지 않는다.
- 매칭 요청은 돌보미 찾기 화면의 기존 기능을 사용한다(관심 돌보미 화면에서 링크). 관심 돌보미 화면에서 직접 요청하지 않는다.
- 동시 등록 경합은 유니크 제약이 한 행만 남기고 컨트롤러가 한 번 재시도하는 방식이나, 자동 테스트로는 확인하지 않았다.
- 미검증: 실제 브라우저·접근성·스테이지 DB 적용.
