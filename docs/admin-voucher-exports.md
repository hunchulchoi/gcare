# 관리자 청구 상세·계좌사본·엑셀 — ICARE-40 정책·계약 초안

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 정책·API/화면 계약 **초안** + 9절 구현 결과 (공단 합의·브라우저 검수 미완료) |
| 이슈 | ICARE-40 (SFR-16 관리자 청구 조회·증빙·엑셀) |
| 논리 모델 | [data-model — VoucherClaim / ClaimItem](data-model.md#voucherclaim-헤더) |
| 제출 계약 | [voucher-claims.md — ICARE-39](voucher-claims.md) |
| 상태 | 미합의 쟁점 포함. 공단 최종 합의·운영 검수·Java/HTML 구현을 단정하지 않음 |
| 기준 HEAD | `e997f5c` |

## 1. 목적과 범위

관리자(ADMIN)가 제출된 바우처 청구를 **검색·상세 조회**하고, 청구에 묶인 **이용내역·후기·실적·계좌**를 한 화면(또는 동일 조회 계약)에서 확인하며, **동일 검색 조건**으로 엑셀 호환 CSV를 발췌한다. 계좌사본 다운로드는 **ADMIN만** 허용한다.

이번 문서는 관리자 조회·권한·엑셀 합계 정합·경계만 정리한다. **다운로드·화면·REST 구현 코드는 포함하지 않는다.**

### 수용 기준 (Plane ICARE-40, 검수 전)

1. 청구별로 **이용내역·후기·실적·계좌(스냅샷)** 연결을 조회할 수 있다.
2. **계좌사본**은 승인된 관리자만 받는다. 일반 회원·돌보미·타 역할은 불가.
3. 목록/상세에 쓴 **검색·필터 조건과 엑셀 행·합계 범위가 같다**.

### 제외 (이번 문서)

- 이용자 다건 청구 제출 (ICARE-39 — [voucher-claims.md](voucher-claims.md) 링크만)
- 지급·정정 상태머신 (ICARE-41 — [voucher-payouts.md](voucher-payouts.md) 링크만)
- 계좌 등록·수정 (ICARE-38 — [bank-accounts.md](bank-accounts.md))
- 후기·실적 등록 (ICARE-32 / ICARE-31)
- POI/xlsx, 임의 다운로드 엔드포인트 구현
- `voucher-claims.md` / `data-model.md` 본문 수정

---

## 2. 선행·경계

| 경계 | 문서 | 관리자 조회에서의 역할 | 넘지 않는 것 |
| --- | --- | --- | --- |
| 청구 원천 | [ICARE-39](voucher-claims.md) | `VoucherClaim` 헤더 + `ClaimItem` 명세를 읽기 전용으로 표시 | 청구 제출·중복 UK·취소/재청구 정책 확정 |
| 논리 필드 | [data-model §3.7](data-model.md#37-voucher) | 헤더·명세·`accountSnapshotId`·금액 스냅샷 필드 해석 | 물리 DDL·산식 확정 |
| 계좌·사본 | [ICARE-38](bank-accounts.md) | 상세는 `VoucherAccountSnapshot` 메타; 사본 바이트는 ADMIN 전용 | 은행코드·마스킹·보존 합의·이용자 계좌 API |
| 후기 | [ICARE-32](satisfaction-reviews.md) | 명세 `matchRequestId` → `SatisfactionReview` 연결 표시 | 후기 수정·게시·척도 |
| 실적 | [ICARE-31](activity-reports.md) | 동일 `matchRequestId` → `ActivityReport` 연결 표시(없으면 미등록으로 표기) | 실적 필수 여부(청구 게이트는 ICARE-39 미합의) |
| 파일·CSV | [file-transfer.md](file-transfer.md) | 구현 시 `FileTransferResponses.attachment` / `excelCsv`·`file-transfer.js` 재사용 후보 | 이 문서에서 모듈 재작성·다운로드 구현 |
| 지급 | [ICARE-41](voucher-payouts.md) | 상세에 지급 상태 요약 연결은 후속 합의 | 지급 실행·환수 |

관리자 조회는 typed `ADMIN`을 URL ACL과 서비스에서 모두 검사한다. 메뉴 숨김으로 권한을 대신하지 않는다. 다른 회원의 로그인 세션·동의 토큰을 대입하지 않는다.

---

## 3. 청구별 연결 계약 (읽기)

한 `claimId` 상세는 아래를 **서버에서 조인·권한 검사 후** 구성한다. 클라이언트가 임의 `memberId`로 타 청구를 열지 못한다.

```
VoucherClaim (header)
  ├─ memberId                    → 청구자(지원 대상)
  ├─ accountSnapshotId           → VoucherAccountSnapshot (계좌·evidenceRef)
  ├─ status / claimedAt
  └─ ClaimItem[] (lines)
        └─ matchRequestId
              ├─ MatchRequest / 수요·일정 요약 (비민감)
              ├─ SatisfactionReview (이용·후기·completed)
              └─ ActivityReport (활동/미활동, 없을 수 있음)
```

### 3.1 표시 후보 필드

| 영역 | 후보 | 비고 |
| --- | --- | --- |
| 헤더 | claimId, memberId, claimedAt, status, 명세 건수, 명세 `lineAmount` 합 | status 코드 **미확정** |
| 계좌 | 은행/예금주/계좌 **마스킹 표시**, evidenceRef 존재 여부, consentDocVersion, capturedAt | 평문 전체·URL 노출 금지. 마스킹 규칙은 [ICARE-38 미합의](bank-accounts.md#53-마스킹) |
| 명세 행 | matchRequestId, categoryCodeSnapshot, amountVersion, lineAmount | |
| 이용 | 매칭 상태·일정 구간 등 비민감 요약 | 상세주소·아이 민감정보 제외 |
| 후기 | usageFlag, score, completed, reviewedAt 후보 | 본문 공개 범위 **미합의** |
| 실적 | activityFlag, reportedAt, 미등록 | 불일치 시 배지 후보는 §5 |

### 3.2 계좌사본 접근

| 주체 | 메타(마스킹·존재) | 사본 바이트 다운로드 |
| --- | --- | --- |
| ADMIN | 허용(업무 화면) | **허용 후보** — typed ADMIN + CSRF(쓰기성 GET 정책은 기존 관리자 패턴과 정합) |
| 청구 본인 USER | 본인 청구 맥락은 ICARE-39/38 | 관리자 경로로 받지 않음 |
| 타 USER / CAREGIVER | 거부 | 거부 |
| 익명 | 401 | 401 |

- 다운로드 URL에 계좌번호·평문 증빙을 넣지 않는다. 리소스 ID만 경로에 둔다.
- 응답 `Cache-Control: no-store`.
- 격리·악성검사·보존기간은 [credentials](credentials.md)·[ICARE-38 보존](bank-accounts.md#54-보존기간)과 맞출 것. **이 문서는 다운로드를 구현하지 않는다.**

---

## 4. 검색·목록·엑셀 합계 정합

### 4.1 원칙

**화면 목록에 적용한 검색·필터·기간과 엑셀(CSV) 추출 행 집합·합계가 동일해야 한다.**  
목록만 좁히고 엑셀은 전체이거나, 엑셀만 다른 필터를 쓰는 계약을 두지 않는다.

### 4.2 검색 조건 후보 (미확정 목록)

| 조건 | 설명 |
| --- | --- |
| 기간 | `claimedAt` from–to (타임존·영업일 **미확정**) |
| 회원 | `memberId` 정확/부분 검색 |
| 상태 | `VoucherClaim.status` (코드 합의 후) |
| 분류 | 명세 `categoryCodeSnapshot` |
| 청구 ID | `claimId` |
| 이용내역 | `matchRequestId`로 헤더 역조회 |

페이지네이션은 목록 UI용이다. **엑셀은 동일 필터의 전체 결과**를 대상으로 하며, 현재 페이지만 내보내지 않는다(후보). 상한·비동기 대용량은 §5.3.

### 4.3 합계 계약 후보

| 합계 | 정의 후보 |
| --- | --- |
| 청구 건수 | 필터에 걸린 `VoucherClaim` 수 |
| 명세 건수 | 필터에 걸린 헤더에 속한 `ClaimItem` 수 |
| 금액 합 | 동일 집합의 `lineAmount` 합 |

목록 푸터·엑셀 요약 행·JSON summary 필드가 **같은 필터 스코프**의 같은 산식을 쓴다. 클라이언트에서 페이지 행만 합산하지 않는다.

### 4.4 엑셀(CSV) 형식 후보

구현 시 [file-transfer.md](file-transfer.md)의 UTF-8 BOM + RFC 4180 CSV를 재사용한다. POI/xlsx 없음.

| 열 후보 | 출처 |
| --- | --- |
| claimId, claimedAt, memberId, claimStatus | 헤더 |
| matchRequestId, categoryCodeSnapshot, amountVersion, lineAmount | 명세 |
| usageFlag, reviewCompleted | 후기(조인) |
| activityFlag / 미등록 | 실적(조인) |

계좌번호 평문·사본 바이너리는 CSV에 넣지 않는다. 마스킹 값 포함 여부는 §5.2.

---

## 5. 미합의 쟁점

아래는 **합의 완료로 단정하지 않는다**.

### 5.1 상세 민감 노출 범위

- 후기 본문(`reviewText`)·실적 사유 코드를 관리자 상세에 넣을지.
- 활동/이용 불일치 시 강제 배지·정렬·엑셀 별도 시트 여부.
- 지급액·청구액 차이 표시는 [ICARE-41](voucher-payouts.md)과 경계.

### 5.2 계좌사본·마스킹

- 관리자 화면 기본 마스킹 자릿수 vs 사본 열람 시 전체 복호화.
- 다운로드 감사 로그(`AdminAuditLog`) 필수 여부·보존.
- snapshot `evidenceRef`가 파기된 과거 청구의 404 vs 안내 문구.

### 5.3 엑셀 규모·성능

- 동기 즉시 다운로드 상한 행 수.
- 초과 시 거부 vs 비동기 작업(범위 밖일 수 있음).
- 헤더 단위 1행 vs 명세 단위 1행(권장 후보: **명세 단위**, 합계는 §4.3).

### 5.4 정정·반려 UI

- 이 이슈에서 상태 변경(반려/승인) 버튼을 넣을지, ICARE-41 전용인지.
- 정정 시 엑셀 재발췌와 감사 이력 필수 여부.

---

## 6. API·화면 자리표시 (미구현)

경로·화면은 **확정 명세가 아니다**. 다운로드 핸들러·컨트롤러를 이 체크포인트에서 추가하지 않는다.

| 후보 | 설명 |
| --- | --- |
| `GET /api/admin/voucher-claims` | 검색·페이지·summary 합계 |
| `GET /api/admin/voucher-claims/{claimId}` | 헤더+명세+후기/실적/계좌 메타 |
| `GET .../account-evidence` (가칭) | ADMIN 전용 사본 — **구현 금지(이번)** |
| `GET .../export.csv` (가칭) | 동일 쿼리 → CSV — **구현 금지(이번)** |
| `/admin/voucher-claims` | KRDS·TanStack live fetch·합계 푸터 |

`docs/rest-api.md`에 구현 완료 행을 넣지 않는다.

---

## 7. 교차 링크 (읽기 전용)

| 문서 | 관계 |
| --- | --- |
| [voucher-claims.md](voucher-claims.md) | 이용자 제출·중복 차단·게이트 |
| [data-model — VoucherClaim](data-model.md#voucherclaim-헤더) | 헤더·명세 필드 |
| [data-model — §5.4](data-model.md#54-중복-청구-차단) | snapshot·명세 생성 순서 |
| [bank-accounts.md](bank-accounts.md) | 계좌·사본·마스킹 미합의 |
| [satisfaction-reviews.md](satisfaction-reviews.md) | 후기 연결 |
| [activity-reports.md](activity-reports.md) | 실적 연결 |
| [voucher-payouts.md](voucher-payouts.md) | 지급·차이 조회 경계 |
| [file-transfer.md](file-transfer.md) | CSV·첨부 헤더 재사용 |
| [operational-statistics.md §2.8](operational-statistics.md#28-바우처voucher-청구-및-집행-지표-후보-icare-3741) | 통계 지표와 혼동 금지 |

이 체크포인트에서 `voucher-claims.md`·`data-model.md`를 수정하지 않는다.

---

## 8. 잔여·다음

1. §5 쟁점 공단/사업 합의.
2. ICARE-39 제출 데이터·ICARE-38 snapshot이 읽기 가능한 뒤 관리자 조회 TDD(별도 지시).
3. 구현 시 file-transfer CSV/attachment만 재사용. POI 금지.
4. ICARE-41 지급 상태와 상세/엑셀 컬럼 맞춤.

이 문서만으로 ICARE-40 Done·다운로드 제공·합의 완료를 주장하지 않는다.

---

## 9. 구현 결과 — ICARE-40 (v0)

6절의 가칭 경로를 아래로 확정해 구현했다. 공단 합의와 실제 브라우저·스크린리더 검수는 하지 않았다. 계약은 [rest-api — 관리자 바우처 청구](rest-api.md#관리자-바우처-청구--icare-40-구현-v0)에 있다.

### 9.1 개발 가정

- 최초 구현(v0)은 `SUBMITTED`만 다뤘다. 승인·반려·지급 처리가 붙은 뒤(9.3)에는 상태 필터가 `SUBMITTED`, `CANCELLED`, `APPROVED`, `REJECTED`, `PAID`를 받는다.
- 분류 필터는 청구 헤더의 지원 분류 코드이며 `q`는 청구 번호 앞부분(대소문자 무시)이다.
- 엑셀은 명세 단위 1행이다. 목록·합계·엑셀이 같은 필터 빌더를 쓴다. 엑셀에는 합계 행을 넣지 않고 화면의 합계(`summary`)가 같은 필터의 건수와 금액을 보여 준다.
- 행 상한은 10,000행(`gcare.voucher-claim.export-max-rows`)이며 넘으면 잘라 내지 않고 413 `VOUCHER_CLAIM_EXPORT_TOO_LARGE`로 거절한다. 비동기 대용량 작업은 없다.
- 엑셀에는 마스킹된 계좌번호·예금주만 넣는다. 지급용 전체 계좌번호 공개는 ICARE-41 정책이다. 파일명에는 개인정보를 넣지 않는다(`voucher-claims-YYYYMMDD.csv`, Asia/Seoul).
- `=`, `+`, `-`, `@`, 탭, CR로 시작하는 셀은 앞에 `'`를 붙여 스프레드시트 수식 실행을 막는다.
- 후기 본문·실적 사유·활동/이용 불일치 배지는 넣지 않았다(5.1 미합의). 계좌사본 열람의 `AdminAuditLog` 기록과 파기된 사본의 안내 문구도 미합의라 만들지 않았다.
- 계좌사본은 기존 `GET /api/admin/voucher-accounts/{memberId}/proofs/{proofId}/content`를 그대로 쓰며 상세는 링크 정보만 준다. 업무 메모는 기존 `GET /api/work-notes?subjectType=VOUCHER_CLAIM`을 관리자 화면에서 읽는다.

### 9.2 미검증

운영 DB에서의 정렬·집계 성능, 대용량 엑셀, 실제 Excel 열기, 브라우저·키보드·스크린리더·모바일 화면은 검증하지 않았다. 단위·통합 테스트는 H2와 가짜 DOM 기준이다.

### 9.3 처리 연결과 집계 기준 (ICARE-40/41, 임시 결정)

[정책 협의 목록 §2](policy-consultation.md)의 임시 결정에 따라 같은 화면에서 승인·반려·일괄 승인과 지급 기록을 처리한다([청구 §8.7](voucher-claims.md#87-관리자-승인반려-icare-40), [지급 기록](voucher-payouts.md#9-구현-결과--icare-41)).

- **합계 기준**: `summary.claimCount`와 `total`은 필터에 맞는 모든 청구(취소 포함) 수다. `summary.itemCount`와 `summary.amountSum`은 `CANCELLED` 청구를 제외한다. 취소분은 `summary.byStatus.CANCELLED`에서 별도로 본다. 상태별 건수·금액은 `byStatus`에 모두 들어 있어 화면이 표시한다. 엑셀에는 합계 행이 없고, 취소 청구도 상태 `CANCELLED`로 행에 남는다(엑셀 행 수는 취소를 포함한 명세 수).
- **엑셀 열**: 기존 열 뒤에 `paidOn`(지급일 `yyyy-MM-dd`), `paidAmount`(유효 지급 기록의 지급액)를 추가했다. 지급 기록이 없으면 빈 칸이다. `claimStatus`는 기존 열이다.
- **상세**: `decidedAt`, `rejectReason`(복호화), `payouts[]`(순번 순), `payout{payoutId,sequenceNo,paidOn,amount,difference}`(유효 기록, `difference`=청구 총액-지급액)를 추가했다.
- 미검증: 운영 DB에서의 집계 성능과 실제 Excel 열기.


### 9.4 화면 처리 (ICARE-40/41)

`/admin/voucher-claims`에서 다음을 처리한다. 모든 쓰기는 SweetAlert2 확인(`Swal.fire`)을 기다린 뒤에만 요청하고 취소하면 요청하지 않으며, CSRF 헤더를 보내고, 처리 중에는 버튼·입력을 잠가 중복 요청을 막는다.

- **승인·반려**: 상세 패널(상태 `SUBMITTED`)의 "승인", "반려". 반려는 대화상자의 텍스트 입력에서 사유(필수, 500자 이하)를 받는다.
- **일괄 승인**: 표의 체크박스(제출됨 행만)와 머리글의 현재 페이지 전체 선택으로 고르고 "선택 승인"으로 보낸다(최대 100건). 결과는 건별로 집계해 상태줄에 보여 준다. 조회가 다시 일어나면 선택은 비운다.
- **지급 기록·정정**: 상세 패널의 폼(승인됨은 "지급 기록", 지급 완료는 "지급 정정 기록 추가"). 지급액은 청구 금액(정정은 현재 유효 지급액)으로 채워지고 금액이 청구 금액과 다르면 차액 사유 입력이 나타나 필수가 된다. 같은 내용의 재시도에는 같은 `Idempotency-Key`를 쓰고 내용이 바뀌면 새 키를 쓴다. 상세에는 지급 이력(순번, 유효/대체됨)이 표시된다.
- **처리 후**: 목록과 열린 상세를 다시 조회하고(화면 이동 없음), 서버가 준 `notificationPreviews`를 데모 알림 대화상자로 보여 준 뒤 상태줄로 초점을 돌려 결과를 읽게 한다. 409/404는 안내 후 같은 방식으로 다시 조회한다.
- 요청한 사용자 화면(`/user/voucher-claims`)의 청구 상세는 반려 사유와 지급일·지급액을 텍스트로 보여 준다.
- 미검증: 실제 브라우저·키보드·스크린리더·모바일 화면. 테스트는 소스 계약과 가짜 DOM 기준이다.
