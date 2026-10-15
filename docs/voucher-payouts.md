# 바우처 지급기록 정책 초안 — ICARE-41 A

청구(`VoucherClaim`)에 대한 **지급 입력·조회·정정·금액 차이** 경계를 정리한 문서 전용 체크포인트다. 공단 최종 합의·운영 검수·지급 API/화면 구현 완료를 의미하지 않는다.

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 정책·계약 **초안** (구현·검수 완료 아님) |
| 이슈 | ICARE-41 |
| 원문 | SFR-16 |
| 논리 모델 | [data-model — VoucherPayout](data-model.md#voucherpayout) |
| 선행 청구 | [voucher-claims.md (ICARE-39)](voucher-claims.md) |
| 계좌·스냅샷 | [bank-accounts.md (ICARE-38)](bank-accounts.md) |

> **상태(2026-10-15)**: 9절에 임시 결정에 따른 구현 결과를 추가했다. 1~8절은 최초 초안이며 9절과 충돌하는 후보(청구당 지급 헤더 1행 UK, `status` 코드 후보 등)는 9절로 대체됐다. 공단 합의·운영 검수는 완료되지 않았다.

> **구현·범위 경계**: 자동송금·실시간 이체·금융기관(은행/지급대행) API 연동·잔액 조회·전자서명 송금은 **이번 범위 밖**이다. 이 문서는 공단/관리자가 기록하는 **지급 사실의 입력·조회·정정**과 청구 대비 금액 차이 확인에 한정한다. 가짜 송금 엔드포인트·임의 지급 상태머신을 구현하지 않는다. 합의 완료로 단정하지 않는다.

본 체크포인트는 `data-model.md`·`bank-accounts.md`·`voucher-claims.md` 본문을 수정하지 않으며 링크로만 참조한다.

---

## 1. 목적과 범위

| 포함 (문서 범위) | 제외 |
| --- | --- |
| 지급 입력·조회 **책임**(누가 무엇을 쓰는지) | 자동송금·금융기관 연동 |
| `VoucherPayout` 필드·상태·정정 후보 | 청구 제출 API 구현 ([ICARE-39](voucher-claims.md)) |
| 청구–지급 **1:1 연결**·중복 지급 차단 후보 | 계좌 등록·snapshot 캡처 ([ICARE-38](bank-accounts.md)) |
| 청구 금액 vs 지급 금액 **차이 조회** 후보 | 관리자 청구 상세·엑셀 전체 (ICARE-40) |
| 미합의 목록 | 분류·금액 규칙 CRUD ([ICARE-37](voucher-categories.md)) |

---

## 2. 지급 입력·조회 책임

| 행위 | 책임 후보 | 비고 |
| --- | --- | --- |
| 지급 기록 등록·상태 변경·정정 | **ADMIN**(공단 지급 담당) | 이용자·돌보미는 지급 행을 쓰지 않음 |
| 지급 결과 조회(본인 청구 건) | **USER**(해당 `claim.memberId` 본인) — 범위·마스킹 **미합의** | 계좌 전문·증빙 원문 노출 금지 방향은 [bank-accounts](bank-accounts.md)와 정합 |
| 전체 지급·차이·정정 이력 조회 | **ADMIN** | 감사·정산용 |
| 클라이언트가 보낸 memberId/role | 소유권·지급 권한 증거 **아님** | SSO `MemberPrincipal`만 신뢰 |

입력은 “이미 외부에서 지급이 이뤄졌거나 공단 업무로 확정된 결과”를 **기록**하는 것이다. 시스템이 은행에 송금을 지시한다는 의미가 아니다.

---

## 3. 논리 필드·상태·정정 (초안)

상세 속성 표는 [data-model VoucherPayout](data-model.md#voucherpayout)을 따른다. 아래는 책임·미합의 보강이다.

| 속성 | 필수 | 설명·제약 후보 |
| --- | --- | --- |
| `payoutId` | Y | 지급 기록 PK |
| `claimId` | Y | [VoucherClaim](data-model.md#voucherclaim-헤더) FK. **UK** — 청구 1건당 지급 헤더 최대 1행(논리 후보) |
| `status` | Y | 코드 목록·전이 **미확정** (후보 예: `RECORDED` / `PAID` / `PARTIAL` / `FAILED` / `REVERSED` — 채택 전) |
| `paidAmount` | C | 실제 지급(또는 기록) 금액. 통화·소수 **미합의** |
| `paidAt` | C | 지급 확정·기록 시각. 서버/업무일 기준 **미합의** |
| 정정·감사 | — | 금액·상태 변경 시 `AdminAuditLog` 연결 후보. 과거 `paidAmount` 덮어쓰기 vs 정정 이벤트 append는 **미합의** |

### 3.1 상태·정정 미합의

1. 지급 실패(`FAILED`) 후 동일 `claimId`에 재기록 허용 여부 vs 새 payout 행(UK와 충돌 시 정책 필요).
2. `PARTIAL`(청구액 일부만 지급) 허용 여부·잔액 추적 방식.
3. 환수·취소(`REVERSED`) 시 청구([voucher-claims §5.3](voucher-claims.md#53-취소재청구)) 재오픈 여부.
4. 이용자 화면에서 상태 문구·실패 사유 공개 범위.

어느 코드도 운영 기본으로 단정하지 않는다. 청구 `status`와 지급 `status`의 연동 전이표는 ICARE-39/41 공동 합의 대상이다([voucher-claims §5.3](voucher-claims.md#53-취소재청구)).

---

## 4. 청구–지급 연결

1. **연결 키**: `VoucherPayout.claimId` → `VoucherClaim.claimId`. data-model의 claim당 UK 후보를 유지한다.
2. **선행**: 지급 기록 전 청구가 존재해야 한다. 청구 제출·적격(후기 완료·지원 대상·계좌 snapshot)은 [ICARE-39](voucher-claims.md)·[ICARE-38](bank-accounts.md) 범위이며 지급 문서가 재정의하지 않는다.
3. **입금 계좌 참조**: 지급 시점의 “어느 계좌로 보냈는지”는 청구에 묶인 [VoucherAccountSnapshot](data-model.md#voucheraccountsnapshot-청구-제출-시점-불변)을 읽는 것이 후보이다. 현재 `VoucherAccount`를 지급 증거로 바꾸지 않는다([bank-accounts 청구 시 스냅샷](bank-accounts.md#55-청구-시-계좌-스냅샷)).
4. **중복 지급 차단**: 동일 `claimId`에 두 번째 지급 헤더 INSERT는 UK/서비스로 거절 후보(409). 부분 지급·추가지급이 필요하면 상태·정정 모델 합의 후 확장한다.
5. **지급 후 청구 취소**: [voucher-claims 미합의](voucher-claims.md#53-취소재청구) — 지급 진행·완료 후 취소/재청구 금지 범위는 공단 합의 전 강제하지 않는다.

---

## 5. 금액 차이 조회 (후보)

정산·검수용으로 청구액과 지급액의 차이를 조회하는 **읽기** 계약을 후보다.

| 항목 | 후보 |
| --- | --- |
| 청구액 | `ClaimItem.lineAmount` 합(또는 합의된 헤더 합계 필드 — 헤더 단일 금액 필드는 data-model상 없음) |
| 지급액 | `VoucherPayout.paidAmount` (없으면 “미지급”) |
| 차이 | 청구액 − 지급액. 부호·절대값 표시는 UX 합의 |
| 필터 후보 | 차이 ≠ 0, 기간, `claim.status` / `payout.status`, 회원 ID(ADMIN) |
| 인가 | ADMIN 전용 후보. USER 본인 차이 노출 여부·마스킹 **미합의** |

산식·한도·자기부담([ICARE-37](voucher-categories.md), [운영 통계 바우처 지표](operational-statistics.md#28-바우처voucher-청구-및-집행-지표-후보-icare-3741))과 차이 조회는 별개다. 차이 조회 API·엑셀을 이 문서만으로 구현 완료 처리하지 않는다.

---

## 6. 범위 밖 — 자동송금·금융기관 연동

다음을 **포함하지 않는다**.

- 은행·지급대행 Open API, 실시간/배치 자동이체, 가상계좌 입금 매칭
- 송금 수수료 계산·이체 비밀번호·OTP·공동인증
- 금융기관 응답 코드 매핑을 지급 `status`로 자동 전이
- 잔액 부족·한도 초과의 기관측 거절을 시스템이 선제 차단하는 연동

외부에서 이체가 끝난 뒤 담당자가(또는 합의된 배치가 **기록만**) payout 행을 남기는 모델이 문서 범위다. “자동송금 완료”를 구현·합의된 사실로 적지 않는다.

---

## 7. 교차 문서 (읽기 전용 링크)

| 문서 | 관계 |
| --- | --- |
| [data-model VoucherPayout](data-model.md#voucherpayout) | 지급 논리 필드·claim UK |
| [data-model VoucherClaim / ClaimItem](data-model.md#voucherclaim-헤더) | 청구 헤더·명세·금액 스냅샷 |
| [data-model §5.4](data-model.md#54-중복-청구-차단) | 청구·계좌 snapshot 순서. 지급 상태머신 미확정 명시 |
| [voucher-claims.md](voucher-claims.md) | ICARE-39 청구·취소/재청구·지급 연동 미합의 |
| [bank-accounts.md](bank-accounts.md) | ICARE-38 계좌·snapshot·지급 제외 경계 |
| [voucher-categories.md](voucher-categories.md) | ICARE-37 금액 규칙(산식 미확정) |
| [operational-statistics.md §2.8](operational-statistics.md#28-바우처voucher-청구-및-집행-지표-후보-icare-3741) | 집행률 등 통계 후보(지급 기록과 동일 단정 금지) |

---

## 8. 잔여·다음

1. ICARE-39: 청구 제출·상태·취소/재청구 합의.
2. ICARE-41 후속: 지급 status 코드·전이·정정·차이 조회 합의 후 읽기/쓰기 계약.
3. ICARE-40: 관리자 청구·증빙·엑셀과 지급 화면 경계 정리.
4. 자동송금·금융기관 연동은 별도 범위·승인 없이는 착수하지 않는다.
5. 문서만으로 지급 API·송금·정산 완료 처리하지 않는다.

---

## 9. 구현 결과 — ICARE-41

[정책 협의 목록 §2](policy-consultation.md)의 임시 결정(지급 기록·지급 정정·처리 알림·처리 감사)을 구현했다. 합의 완료가 아니다. 자동송금·금융기관 연동은 만들지 않았다.

### 9.1 저장 구조

`VoucherPayout`(`gcare_voucher_payout`)은 추가 전용이다. 모든 열이 수정 불가이며 정정은 새 행이다. 3절의 "claim당 1행 UK" 후보는 정정을 위해 `(claim_id, sequence_no)` 유니크로 대체했다.

| 열 | 설명 |
| --- | --- |
| `payout_id` | PK(UUID) |
| `claim_id`, `sequence_no` | 청구와 순번(1부터). 순번이 가장 큰 행이 유효 기록. `(claim_id, sequence_no)` 유니크 |
| `paid_on` | 지급일(Asia/Seoul 기준 오늘 이전, 2000년 이후) |
| `amount` | 지급액(원, 1 이상) |
| `transfer_reference` | 이체 참조번호(선택, 64자 이하, 문자·숫자·공백·`._/#-`) |
| `difference_reason_enc` | 차액 사유, 암호화. 지급액이 청구 총액과 다를 때만 필수·저장(같으면 입력해도 저장하지 않음) |
| `request_key`, `request_fingerprint` | `Idempotency-Key`와 내용 지문. `(claim_id, request_key)` 유니크 |
| `actor_member_id`, `created_at` | 기록한 관리자와 시각 |
| `supersedes_payout_id` | 정정이 대체한 이전 기록 |

### 9.2 동작

- `POST /api/admin/voucher-claims/{claimId}/payouts` (ADMIN, CSRF, `Idempotency-Key` 필수 UUID). 본문 `{paidOn, amount, transferReference?, differenceReason?, note?}`.
- 청구 행을 `PESSIMISTIC_WRITE`로 잠근 뒤 처리한다. `APPROVED`이면 순번 1 기록을 만들고 청구가 `PAID`가 된다(정책 `APPROVED→PAID`). 이미 `PAID`이면 정정이며 청구 상태는 `PAID`로 남고 새 행이 직전 기록을 대체한다. 그 외 상태는 409 `VOUCHER_CLAIM_STATE_CONFLICT`.
- 같은 키와 같은 내용의 재전송은 200과 저장된 기록(`changed=false`)이며 새 행·감사·알림이 없다. 같은 키에 다른 내용은 409 `VOUCHER_PAYOUT_KEY_CONFLICT`. 다른 키로 동시에 보내면 잠금 덕분에 순번이 이어지는 별개 기록(첫 건 지급, 다음 건 정정)이 된다.
- 검증 실패는 400 `INVALID_VOUCHER_PAYOUT`, 차액 사유 누락은 400 `VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED`, 키 형식 오류는 400 `INVALID_VOUCHER_PAYOUT_REQUEST_KEY`.
- 감사: 최초 `PAY`(`APPROVED→PAID`), 정정 `CORRECT_PAYOUT`(`PAID→PAID`)를 `AdminAuditLog`에 처리자·시각·전후 상태와 함께 남긴다. 금액·사유·참조번호는 감사에 넣지 않는다.
- 알림: 최초 지급만 `VOUCHER_CLAIM_PAID`(`VOUCHER_CLAIM_PAID:{claimId}`)를 청구자에게 만든다. 정정은 알림이 없다(협의 목록 §2의 "승인·반려·지급 시").
- 업무 메모: `note`가 있으면 최초 지급은 단계 `VOUCHER_CLAIM_PAID`, 정정은 `PAYOUT_CORRECTED`(연결 id=payoutId)로 청구에 연결한다.
- 조회: 관리자 상세 `GET /api/admin/voucher-claims/{claimId}`의 `payouts[]`(전체 이력, 유효 기록에 `effective=true`, 차액 사유 복호화)와 `payout{...,difference}`. 청구자 `GET /api/user/voucher-claims/{claimId}`는 `payout{paidOn,amount}`(유효 기록)만 보며 참조번호·차액 사유·관리자 식별값은 주지 않는다.

### 9.3 임의 결정과 미검증

- 정정에는 별도 사유 입력을 요구하지 않는다. 금액이 청구 총액과 다르면 차액 사유가 필요하고, 정정 배경은 선택 메모로 남긴다.
- 지급액이 청구 총액보다 큰 경우도 허용한다(차액 사유 필수). 부분 지급 잔액 추적·환수 상태는 만들지 않았다(3.1 미합의 그대로).
- 지급 후 청구자 취소는 정책상 막혀 있다(`PAID`는 취소 불가).
- 미검증: 운영 DB의 행 잠금·유니크 동작(테스트는 H2), 운영 마이그레이션(ICARE-54), 브라우저 화면.

