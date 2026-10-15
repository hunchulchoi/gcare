# 다건 바우처 청구 — ICARE-39 정책·계약 초안

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 정책·API/화면 계약 **초안** (구현·검수 완료 아님) |
| 이슈 | [ICARE-39](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/issues/45d5c967-64e9-4dba-aed0-f9afec5fb06a/) |
| 원문 | SFR-16 |
| 논리 모델 | [data-model — VoucherClaim / ClaimItem](data-model.md#voucherclaim-헤더) |
| 상태 | 미합의 쟁점 포함. 공단 최종 합의·운영 검수를 단정하지 않음. 본인 청구 API v0은 [§8](#8-구현-결과--icare-39)과 같이 구현함 |
| 기준 HEAD | `084458a` |

## 1. 목적과 범위

지원 대상 **본인**이 만족도·후기 작성 완료(`SatisfactionReview.completed = true`)인 돌봄 이용내역을 **다건 선택**해, 입금계좌·증빙과 함께 바우처를 청구한다. 청구는 **헤더(`VoucherClaim`)와 이용내역별 명세(`ClaimItem`)**로 분리한다.

이번 문서는 청구 제출 정책·경계·미합의만 정리한다. REST 구현·관리자 심사·지급·엑셀·Maven 검증은 포함하지 않는다.

### 수용 기준 (Plane ICARE-39, 검수 전)

1. **지원 대상**과 **후기 작성완료**를 서버에서 확인한다.
2. 다건 선택 시 각 이용내역과 적용금액을 **청구명세(`ClaimItem`)**로 저장한다.
3. 이미 청구된 **동일 이용내역**·타인 내역은 거절하고, 미이용 등 제외 규칙은 **합의된 범위에서만** 적용한다(§5 미합의와 구분).

### 제외 (이번 문서)

- 후기 등록·수정·게시 (ICARE-32 — 링크만)
- 지원 대상 명단 CRUD (ICARE-36)
- 분류·금액 규칙 CRUD (ICARE-37)
- 입금계좌·동의·사본 등록 (ICARE-38)
- 관리자 청구 상세·증빙 다운로드·엑셀 (ICARE-40)
- 지급·정정 상태머신 (ICARE-41)
- `bank-accounts.md` / `data-model.md` / `satisfaction-reviews.md` 본문 수정

---

## 2. 선행·경계

| 경계 | 문서·이슈 | 청구에서의 역할 | 넘지 않는 것 |
| --- | --- | --- | --- |
| 후기 완료 | [ICARE-32](satisfaction-reviews.md) | 명세에 넣을 `matchRequestId`마다 본인 `SatisfactionReview.completed = true`를 재검사한다. | 후기 API·척도·수정 기한·게시 정책 확정 |
| 지원 대상 | [ICARE-36](voucher-eligible-users.md) | 청구자 `memberId`가 `VoucherEligibleUser` 승인 상태인지 서버 검사. | 명단 업로드·유효기간·디렉터리 존재 검사 구현 |
| 분류·금액 | [ICARE-37](voucher-categories.md) | 명세에 `amountRuleId`·`amountVersion`·`categoryCodeSnapshot`·`lineAmount`를 기록. 산식·한도·적용일은 **미확정**. | 분류/금액규칙 CRUD 재정의 |
| 계좌·증빙 | [ICARE-38](bank-accounts.md) | 제출 시 현재 `VoucherAccount` → `VoucherAccountSnapshot` 캡처 후 `VoucherClaim.accountSnapshotId` 연결([data-model §5.4](data-model.md#54-중복-청구-차단)). | 계좌 등록 API·은행코드·마스킹·보존 합의 |

권한은 SSO `MemberPrincipal`만 신뢰한다. 클라이언트가 보낸 `memberId`·역할로 청구 자격을 부여하지 않는다.

---

## 3. 논리 데이터 계약 (초안)

속성은 [data-model §3.7](data-model.md#37-voucher)을 따른다. 물리 DDL·DB 제품은 미확정이다.

### 3.1 헤더 — `VoucherClaim`

| 속성 | 필수 | 설명 |
| --- | --- | --- |
| claimId | Y | 청구 헤더 ID |
| memberId | Y | 청구자(지원 대상 본인) |
| accountSnapshotId | Y | 제출 시점 계좌·증빙 불변 사본 |
| status | Y | 상태 목록 **미확정**(ICARE-41 등과 합의) |
| claimedAt | Y | 제출 시각 |

헤더에 단일 금액 버전을 두지 않는다. 금액은 명세 단위다.

### 3.2 명세 — `ClaimItem`

| 속성 | 필수 | 설명 |
| --- | --- | --- |
| claimId | Y | 헤더 FK (복합 PK 일부) |
| matchRequestId | Y | `MatchRequest` FK. **전역 UNIQUE** — 동일 이용내역 중복 청구 차단 |
| amountRuleId | Y | 적용 `VoucherAmountRule` |
| amountVersion | Y | 규칙 버전 스냅샷 |
| categoryCodeSnapshot | Y | 청구 시점 분류 코드 사본 |
| lineAmount | Y | 적용 금액 스냅샷 |

한 청구에 여러 `ClaimItem`을 둘 수 있다. 분류·규칙이 명세마다 달라도 재현 가능해야 한다. **산식 자체는 미확정**.

### 3.3 청구 트랜잭션 후보 순서

1. 행위자·지원 대상·필수 동의(계좌 관련 포함)·CSRF 검사.
2. 요청된 각 `matchRequestId`에 대해 소유권·후기 완료·중복 청구·합의된 이용 조건 검사.
3. 현재 `VoucherAccount` → `VoucherAccountSnapshot` 생성.
4. `VoucherClaim` INSERT + 각 `ClaimItem` INSERT (동일 트랜잭션).
5. 중간 실패 시 전부 롤백. 부분 성공 청구를 남기지 않는다.

계좌 snapshot 캡처 시점·재사용은 [ICARE-38 미합의](bank-accounts.md#55-청구-시-계좌-스냅샷)와 맞출 것. 이 문서가 그 결정을 대신하지 않는다.

---

## 4. 제출 계약 초안 (구현 전)

### 4.1 행위자·게이트

| 검사 | 기대 |
| --- | --- |
| 인증·역할 | 본인 `USER` |
| 지원 대상 | 동일 `memberId`의 승인 `VoucherEligibleUser` (ICARE-36) |
| 후기 | 각 명세 대상 `SatisfactionReview.completed = true` (ICARE-32) |
| 소유권 | 각 `matchRequestId`가 본인 이용내역 |
| 계좌 | 유효 현재 계좌·사본·동의 버전 존재 (ICARE-38) |
| 중복 | `ClaimItem.matchRequestId` 전역 UK — 이미 명세에 있으면 거절 |
| CSRF / 캐시 | 쓰기 CSRF, 응답 `Cache-Control: no-store` 후보 |

### 4.2 다건 선택

- 요청 본문에 `matchRequestId` 목록(가칭). 빈 목록 거부.
- 한 건이라도 게이트 실패 시 **전체 거부**(부분 청구 없음)를 기본 후보로 둔다. 부분 수용은 미합의.
- 타인·없는 ID는 404(존재 누설 최소화) 후보.
- 금액은 클라이언트가 임의 지정하지 않고, 서버가 승인된 `VoucherAmountRule`로 `lineAmount`를 산정·스냅샷한다. **산정 공식은 미확정**.

### 4.3 제외·차단 (수용 방향 vs 미합의)

| 조건 | 처리 방향 |
| --- | --- |
| 이미 `ClaimItem`에 있는 `matchRequestId` | **차단** (전역 UK). 합의 완료로 단정할 수 있는 최소 규칙 |
| 타인 이용내역 | **차단** |
| 후기 미완료 | **차단** |
| 지원 대상 아님 | **차단** |
| `usageFlag = UNUSED` | 제외 후보는 [ICARE-32](satisfaction-reviews.md)와 같으나, data-model은 합의 전 강제하지 않음 → **§5와 함께 확정** |
| 활동/이용 불일치 | **§5.1 미합의** |
| 실적(`ActivityReport`) 미등록 | **§5.2 미합의** |

### 4.4 응답·노출

| 주체 | 허용 | 금지 |
| --- | --- | --- |
| 본인 USER | 본인 청구 헤더·명세 요약 | 타회원 청구, 계좌 평문 URL |
| ADMIN | 후속 ICARE-40 범위의 조회 | 일반 회원·돌보미 공개 |
| 타 USER / CAREGIVER | 없음 | 청구·명세·계좌 스냅샷 |

### 4.5 API·화면 자리표시 (미구현)

| 후보 | 설명 |
| --- | --- |
| `POST /api/voucher-claims` (가칭) | 다건 청구 제출 |
| `GET /api/voucher-claims` · `/{claimId}` | 본인 목록·상세 |
| 화면 `/user/voucher-claims` (가칭) | KRDS·선택 표·SweetAlert2 확인 |

`docs/rest-api.md`에 구현 완료 행을 넣지 않는다.

---

## 5. 미합의 쟁점

아래는 **합의 완료로 단정하지 않는다**.

### 5.1 활동/이용 불일치

- 돌보미 `ActivityReport.activityFlag`와 이용자 `SatisfactionReview.usageFlag`가 어긋날 때 청구 허용 여부.
- 예: 돌보미 `ACTIVE` vs 이용자 `UNUSED`, 또는 그 반대.
- 후보: 즉시 차단 / 관리자 중재 후 허용 / 이용자 후기만으로 청구 가능.
- 관련: [activity-reports.md 불일치](activity-reports.md), [satisfaction-reviews.md §6](satisfaction-reviews.md), ICARE-22.

### 5.2 실적 미등록 시 청구

- `ActivityReport` 행이 없어도 후기 완료·지원 대상이면 청구 가능한지.
- 후보: 실적 필수 / 후기만 필수 / 일정 도과 후 N일 대기 후 후기만으로 허용.
- 실적 안내([ICARE-33](next-day-notices.md))와 청구 마감의 선후 관계.

### 5.3 취소·재청구

- 제출 후 이용자 취소 가능 여부·시한·ADMIN 승인 필요 여부.
- 취소 시 `ClaimItem` UK 해제(재청구 허용) vs 이력 유지하며 재청구 불가.
- 지급(`VoucherPayout`) 진행·완료 후 취소/재청구 금지 범위.
- 부분 명세만 취소(헤더 유지) vs 헤더 단위 전체 취소.
- 상태 코드·전이표는 ICARE-41과 함께 확정.

### 5.4 기타 (청구와 맞물리나 타 이슈 소유)

| 쟁점 | 소유 후보 |
| --- | --- |
| 금액 산식·한도·적용일 | ICARE-37/41 |
| 계좌 snapshot 캡처·증빙 참조 | ICARE-38 |
| 미이용·노쇼의 바우처 자격 | ICARE-22 / ICARE-32 |
| 관리자 정정·환수 | ICARE-40/41 · `AdminAuditLog` |

---

## 6. 교차 링크 (읽기 전용)

| 문서 | 관계 |
| --- | --- |
| [data-model — VoucherClaim](data-model.md#voucherclaim-헤더) | 헤더 속성 |
| [data-model — ClaimItem](data-model.md#claimitem-이용내역-명세) | 명세·전역 UK |
| [data-model — §5.4 중복 청구 차단](data-model.md#54-중복-청구-차단) | 트랜잭션·snapshot 순서 |
| [satisfaction-reviews.md](satisfaction-reviews.md) | ICARE-32 후기 완료 전제 |
| [voucher-eligible-users.md](voucher-eligible-users.md) | ICARE-36 지원 대상 |
| [voucher-categories.md](voucher-categories.md) | ICARE-37 분류·금액 규칙 |
| [bank-accounts.md](bank-accounts.md) | ICARE-38 계좌·snapshot |
| [activity-reports.md](activity-reports.md) | 실적·불일치 쟁점 원천 |

이 체크포인트에서 위 문서를 수정하지 않는다. 역방향 교차링크는 별도 지시 시 반영한다.

---

## 7. 잔여·다음

1. §5.1–5.3 공단/사업 합의.
2. ICARE-32 구현·`completed` 정의와 ICARE-36/37/38 게이트 정합.
3. 합의 후 RED→GREEN 본인 다건 청구 API/화면(구현은 별도 지시).
4. ICARE-40/41과 상태·지급·관리자 조회 계약 맞춤.

이 문서만으로 ICARE-39 Done·운영 배포·합의 완료를 주장하지 않는다.

---

## 8. 구현 결과 — ICARE-39

본인 다건 청구 API v0을 구현했다. 계약은 [rest-api — 다건 바우처 청구](rest-api.md#다건-바우처-청구--icare-39-구현-v0), 저장 구조는 [data-model — VoucherClaim 구현 매핑](data-model.md#voucherclaim--voucherclaimitem-구현-매핑--icare-39)에 있다. §4.5의 가칭 경로는 `/api/user/voucher-claims`로 확정했다. 공단 합의·운영 검수·ICARE-40/41은 완료되지 않았다. §3~§5의 "전역 UNIQUE" 서술은 초안이며 취소·재청구 임시 구현으로 [§8.6](#86-정책-인터페이스와-취소재청구)의 잠금 테이블 방식으로 대체됐다.

### 8.1 게이트 순서와 중복 청구 보장

1. USER 역할 → 요청 형식 → 필수 동의 → 같은 Idempotency-Key 재전송이면 기존 결과 반환.
2. 지원 대상자(`VoucherEligibleUserService.isEligible`, Asia/Seoul 오늘) 아니면 403 `VOUCHER_CLAIM_NOT_ELIGIBLE`.
3. 입금계좌 없음 409 `VOUCHER_ACCOUNT_REQUIRED`, 현재 계좌 버전의 최신 사본이 CLEAN이 아니면 409 `VOUCHER_ACCOUNT_PROOF_REQUIRED`. 청구 가능 목록 조회는 계좌 미준비에도 200이며 `account.reason`으로 안내한다.
4. 분류 금액 규칙 없음 409 `VOUCHER_AMOUNT_RULE_MISSING`.
5. 선택한 본인 `MatchRequest` 행을 ID 순서로 `PESSIMISTIC_WRITE` 잠근 뒤 청구 조건(`CONFIRMED`·양측 확정·돌봄 종료·본인 완료 `USED` 후기)과 기존 명세를 다시 확인한다. 한 건이라도 실패하면 전체 거절한다.
6. 헤더와 명세를 한 트랜잭션에 저장한다.

중복 청구 방어는 3중이다. (a) 서비스의 행 잠금 후 재확인, (b) `gcare_voucher_claim_usage_lock.match_request_id` PK(활성 청구 중복의 최종 방어선, §8.6), (c) 같은 회원·같은 키의 `uk_voucher_claim_request`. 유니크 위반이 나면 컨트롤러가 새 트랜잭션에서 같은 키의 기존 청구를 찾아 200으로 재생하고, 없으면 409 `VOUCHER_USAGE_ALREADY_CLAIMED`를 반환한다. 동시 제출 테스트에서 같은 이용내역을 4개 스레드가 다른 키로 제출해도 청구 1건·명세 2건만 남고 나머지는 409이며, 같은 키 3개 동시 재전송은 청구 1건과 같은 `claimId`를 반환한다.

**제출과 다른 변경의 직렬화 (증명됨)**: 청구 제출은 청구자의 `MatchRequest` 행을 id 순으로 `PESSIMISTIC_WRITE` 잠근 뒤 청구 가능 조건과 잠금 테이블을 다시 읽는다. 확정 후 취소(`MatchRequestService`, 관리자 취소)와 실적·후기 수정(`source(id, actor, true)`)도 같은 요청 행을 먼저 잠근 뒤 `isClaimed`/`claimed`를 확인하므로 모두 같은 행에서 직렬화된다. `VoucherClaimConcurrencyTest`가 시작 게이트와 라운드별 시작 지연(양쪽 순서 모두)으로 각 10라운드를 검증한다. (1) 관리자 확정 취소와 제출: 제출 201이면 취소 409 `MATCH_VOUCHER_CLAIMED`, 취소 200이면 제출 409이며 `CANCELLED` 요청에는 명세·잠금이 없다. (2) 만족도 후기 수정과 제출: 제출이 먼저면 수정은 409 `REPORT_EDIT_LOCKED`이고 후기는 `USED` 그대로이며, 수정이 먼저면 제출이 409다. (3) 돌보미 활동 실적을 `INACTIVE`로 수정하는 경우도 같고, `INACTIVE` 실적의 이용내역이 청구 명세에 남지 않는다. 당사자(이용자·돌보미) 확정 취소는 시작 전에만 가능하고 청구는 종료 후에만 가능하므로 기본 정책에서 겹치지 않아 경쟁 대상이 아니다. 이 검증에는 운영 코드 변경이 없었다. 미검증: 운영 DB 제품에서의 잠금 동작(테스트는 H2).

### 8.2 금액·스냅샷 규칙 (개발 가정)

- 명세 금액은 **제출 시점**에 청구자의 지원 분류에서 가장 높은 버전의 미보관(`archivedAt` 없음) `VoucherAmountRule`로 정해 `amountRuleId`·`amountVersion`·`lineAmount`로 저장한다. 이용일 기준 버전 선택은 적용기간 정책이 없어 하지 않았다. 한 이용내역당 규칙 금액 1회(고정 금액, 시간·자녀 수 산식 없음)이며 헤더 `totalAmount`는 합계다.
- 지원 대상자 분류 코드와 유효기간, 확인한 날짜, 입금계좌 버전 ID, 돌봄 기간·돌보미 식별자를 제출 시점 값으로 보존해 이후 변경과 무관하게 청구 조건을 재현한다.
- 한 청구는 최대 50건이다.
- 이용(`usageFlag=USED`) 후기만 청구할 수 있다. 미이용은 제외한다. 돌보미가 해당 건을 미활동(`INACTIVE`)으로 등록했으면 청구할 수 없고, 실적 등록은 필수가 아니다(임의 결정, §8.6).
- 제출 시 입금계좌 수집 동의(철회 여부)와 최신 통장 사본 CLEAN을 다시 확인한다. 동의가 철회됐으면 403 `VOUCHER_ACCOUNT_CONSENT_REQUIRED`다.
- 제출 때 선택 메모(`note`)를 보내면 업무 단계별 메모(`VOUCHER_CLAIM`, 단계 `VOUCHER_CLAIM_SUBMITTED`)로 연결한다. 청구자와 관리자만 읽는다([work-notes 체크포인트 4](work-notes.md#체크포인트-4--바우처-청구-연결-icare-58--icare-39)).
- 청구 상태는 `SUBMITTED`, `CANCELLED`, `APPROVED`, `REJECTED`, `PAID`다. 청구자는 `SUBMITTED` 청구를 취소할 수 있고 취소한 이용내역은 다시 청구할 수 있다(§8.6). 승인·반려·지급 전이는 정책 메서드만 있고 관리자 엔드포인트는 ICARE-40/41에서 연결한다.

### 8.3 화면과 메뉴

- `/user/voucher-claims`(USER, 지원 대상자·필수 동의 미충족 시 403 안내만 렌더링): 청구 가능 이용내역 표(TanStack Table Core, 서버 검색·정렬·페이지, 행 선택·현재 페이지 전체 선택·선택 해제, 선택 건수와 예상 금액 미리보기), 선택 메모와 공개 범위, SweetAlert2 확인 후 제출, 내 청구 내역 표와 명세 보기.
- 입금계좌가 없거나 계좌사본이 CLEAN이 아니면 안내문을 보이고 제출 버튼을 막는다(서버도 409로 다시 막는다). 한 번에 선택할 수 있는 건수는 서버가 알려 주는 최대치(50)다.
- 제출은 같은 선택이면 응답을 못 받았을 때 같은 Idempotency-Key로 다시 보내 중복 청구를 만들지 않는다. 선택이 바뀌면 새 키를 쓴다. 409·404 응답이면 선택을 비우고 목록을 다시 불러온다.
- 내 청구 내역의 `SUBMITTED` 청구 행과 명세에 "청구 취소" 버튼이 있다. SweetAlert2 확인을 기다린 뒤 취소 API를 호출하고, 처리 중에는 버튼을 막아 중복 요청을 방지하며, 완료 후 청구 가능 목록·내 청구 내역·열린 명세를 다시 조회한다. 확인 창을 닫으면 요청하지 않고 버튼으로 초점을 돌려준다. 상태 라벨은 제출됨·취소됨·승인됨·반려됨·지급 완료다.
- 메뉴: 이용자 메뉴·서비스 전체 메뉴의 "바우처 청구"와 "입금계좌 관리"(`/user/voucher-account`)를 연결했다.
- 미검증: 실제 브라우저·키보드·스크린리더·모바일 검수. 단위 테스트는 가짜 DOM 기준이다.

### 8.4 후기 연계

후기 응답의 `voucherClaimEligible`은 지원 대상자(오늘)이고 청구 가능 판정 정책을 만족하며(완료 `USED` 후기, 미활동 아님) 활성 청구가 없을 때 true다. 계좌 준비 여부는 이용내역 단위 사실이 아니므로 반영하지 않는다.

### 8.5 미검증

운영 DB 제품·DDL, 실제 DB에서의 잠금·유니크 동작(테스트는 H2), 브라우저 실제 조작, 공단 정책 합의는 검증하지 않았다.

### 8.6 정책 인터페이스와 취소·재청구

사용자 지시(2026-10-15)에 따라 정책 결정 지점을 인터페이스로 분리하고 기본 구현은 임시 결정이다. 확정 전 값은 [정책 협의 목록 §2](policy-consultation.md)에 있고 협의 결과가 나오면 기본 구현만 바꾼다. 이 절은 §5.1~5.3의 미합의 쟁점을 임시 기준으로 구현했다는 뜻이며 합의 완료를 의미하지 않는다.

| 인터페이스 | 기본 구현 | 임시 결정 |
| --- | --- | --- |
| `VoucherAmountPolicy` (`ruleFor`, `lineAmount`) | `DefaultVoucherAmountPolicy` | 이용 1건당 고정 금액. 제출 시점에 청구자 지원 분류의 최신 미보관 금액 규칙을 쓴다(이용일 기준 아님). |
| `VoucherClaimabilityPolicy` (`condition`, JPQL 조건) | `DefaultVoucherClaimabilityPolicy` | 양측 확정·돌봄 종료·본인 후기 완료이고 `USED`. 돌보미가 `INACTIVE`로 등록한 건은 제외. 실적 등록은 필수 아님. 청구 가능 목록, 제출 재검사, 후기 `voucherClaimEligible`이 같은 조건을 쓴다. |
| `VoucherClaimStatusPolicy` (`allows`, `releasesUsages`) | `DefaultVoucherClaimStatusPolicy` | `SUBMITTED→CANCELLED`(청구자), `SUBMITTED→APPROVED/REJECTED`(관리자), `APPROVED→PAID`(관리자). 취소만 이용내역을 해제하고 반려·승인·지급은 잠금을 유지한다. |

제출 재검사(한 곳, `VoucherClaimService.requireAccountReady`): 입금계좌 수집 동의가 철회되지 않았고 현재 계좌 버전의 최신 사본이 CLEAN이어야 한다.

**취소 API**: `POST /api/user/voucher-claims/{claimId}/cancel` (USER 본인, CSRF). `SUBMITTED`만 `CANCELLED`로 바꾸고 `cancelledAt`을 기록한다. 이미 취소된 청구에 다시 보내면 200으로 같은 취소 결과를 돌려준다(멱등). 다른 상태는 409 `VOUCHER_CLAIM_NOT_CANCELLABLE`, 타인·없는 청구는 404 `VOUCHER_CLAIM_NOT_FOUND`다. 청구 행을 `PESSIMISTIC_WRITE`로 잠그고 처리하므로 동시 취소는 한 번만 반영된다.

**재청구와 스키마 변경**: 명세의 `match_request_id` 전역 UNIQUE를 `(claim_id, match_request_id)` UNIQUE로 바꾸어 취소된 청구와 명세를 이력으로 보존한다. 활성 청구의 중복 차단은 새 테이블 `gcare_voucher_claim_usage_lock`(PK `match_request_id`, `claim_id` FK, `locked_at`)이 맡는다. 제출 트랜잭션에서 청구와 함께 잠금 행을 넣고 취소 때 삭제한다. 표준 JPA 매핑이라 DB 제품에 의존하지 않는다. 청구 헤더에는 `cancelled_at` 열이 추가됐다. 운영 DB는 이 변경을 승인된 마이그레이션으로 반영해야 한다(ICARE-54, 미반영). 같은 이용내역을 동시에 제출하면 행 잠금 뒤 잠금 테이블 확인과 PK로 한 건만 성공한다. 취소와 신규 제출이 경쟁하면 신규 제출은 취소가 커밋된 뒤에만 성공하고 아니면 409다.

같은 `Idempotency-Key`를 취소된 청구에 다시 보내면 취소된 청구를 그대로 돌려주므로 재청구에는 새 키가 필요하다. 미검증: 운영 DB에서의 잠금·동시성(테스트는 H2), 마이그레이션 스크립트.

### 8.7 관리자 승인·반려 (ICARE-40)

[정책 협의 목록 §2](policy-consultation.md)의 임시 결정을 구현했다. 합의 완료가 아니며 협의 결과에 따라 정책 인터페이스와 이 절을 고친다.

- **전이**: `VoucherClaimStatusPolicy`의 `SUBMITTED→APPROVED/REJECTED`(ADMIN)만 쓴다. 청구 행을 `PESSIMISTIC_WRITE`로 잠그고 현재 상태를 다시 읽으므로 승인과 반려, 청구자 취소가 동시에 와도 하나만 반영되고 나머지는 409 `VOUCHER_CLAIM_STATE_CONFLICT`다. 이미 목표 상태인 청구에 다시 보내면 200과 `changed=false`로 답하고 감사·알림·메모를 만들지 않는다.
- **반려 사유**: 필수, 공백 제외 1~500자. 청구의 `reject_reason_enc`에 `SensitiveFieldCipher`로 암호화해 저장한다(청구 id와 청구자 id에 결합). 청구자 본인 상세와 관리자 상세만 복호화해 보여 주고 목록·감사·알림에는 넣지 않는다. `decided_at`에 승인·반려 시각을 남긴다.
- **이용내역 잠금**: 승인·반려·지급은 잠금을 유지한다(취소만 해제). 반려된 이용내역의 재청구는 정책 협의 대상이다.
- **감사**: 전이마다 `AdminAuditLog`(`entity_type=VOUCHER_CLAIM`, `entity_id=claimId`, `action=APPROVE|REJECT`, 처리자, 시각, `before_status`, `after_status`)를 같은 트랜잭션에 쓴다. 사유·금액 등 값은 넣지 않는다. 청구별 처리 순번(`before_revision`/`after_revision`)과 유니크 키가 같은 단계의 중복 기록을 막는다.
- **알림**: `VOUCHER_CLAIM_APPROVED`, `VOUCHER_CLAIM_REJECTED` 이벤트를 청구자에게 만든다. 업무 키는 `VOUCHER_CLAIM_APPROVED:{claimId}` / `VOUCHER_CLAIM_REJECTED:{claimId}`(유니크). 데모 발송기일 때 응답의 `notificationPreviews`에 내용을 싣는다. 이벤트 열 `voucher_claim_id`는 신규 nullable 열이다(운영 마이그레이션 필요, ICARE-54).
- **업무 메모**: 본문 `note`(`{body,visibility}`)를 보내면 단계 `VOUCHER_CLAIM_APPROVED`/`VOUCHER_CLAIM_REJECTED`로 청구에 연결한다(작성자 ADMIN).
- **일괄 승인**: `POST /api/admin/voucher-claims/approvals`, 최대 100건·중복 불가. 한 트랜잭션에서 id 순서로 잠그고 건별 결과(`APPROVED`, `ALREADY_APPROVED`, `CONFLICT`, `NOT_FOUND`)를 돌려준다. 처리 가능한 건은 반영하고 나머지는 결과에 표시한다(전부 되돌리지 않음).
- 계약은 [rest-api — 관리자 바우처 청구 처리](rest-api.md). 미검증: 운영 DB에서의 행 잠금 동작(테스트는 H2), 브라우저 화면.
