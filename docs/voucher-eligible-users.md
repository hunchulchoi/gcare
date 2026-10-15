# 지원 대상자 등록·명단 업로드 — ICARE-36 슬라이스 A

[data-model VoucherEligibleUser](data-model.md#vouchereligibleuser--vouchercategory--voucheramountrule)의 최소 필드만 적용한 개발 체크포인트다. 공단 최종 합의·운영 검수 완료를 의미하지 않는다.

## API 계약

- `POST /api/admin/voucher-eligible-users` JSON `{ "memberId", "categoryCode" }`. typed ADMIN·CSRF·`Cache-Control: no-store`.
- 성공 201. `memberId`, `categoryCode`, `eligibilityStatus=APPROVED`, `approvedAt`(epoch ms). Location은 `/api/admin/voucher-eligible-users/{memberId}`.
- `memberId`는 1~255자 `[A-Za-z0-9][A-Za-z0-9._@:-]*`. `categoryCode`는 기존 분류와 동일 `[A-Za-z0-9_-]{1,64}`이며 **미보관(STORED) 분류만** 허용한다.
- 동일 `memberId` 재등록은 409 `DUPLICATE_ELIGIBLE_USER`. 없는/보관 분류는 404 `VOUCHER_CATEGORY_NOT_FOUND`. 필수값 누락 400 `REQUIRED_ELIGIBLE_FIELD`, 형식 오류 400.
- 익명(+CSRF) 401 `AUTHENTICATION_REQUIRED`, 비ADMIN·CSRF 없음 403.

## CSV 명단 업로드

- `POST /api/admin/voucher-eligible-users/uploads` multipart 필드 `file`.
- UTF-8 Excel CSV(선택 BOM). 헤더 `memberId,categoryCode` 후 데이터 행. 공통 `BoundedMultipart`(최대 262144 bytes)와 `FileTransferResponses.parseExcelCsv`를 사용한다. POI/xlsx 없음.
- 응답 200: `accepted`, `rejected`, `errors[{row,code,memberId?}]`. 행별 오류는 다른 행 수용을 막지 않는다. 행 번호는 헤더를 1로 둔다.
- 업로드 행마다 append-only `gcare_voucher_eligible_event`(action=`UPLOAD`)를 남긴다. 개별 등록은 `REGISTER`.

## 저장

- `gcare_voucher_eligible_user`: `member_id` PK, `category_code`, `eligibility_status`, `approved_at`. data-model의 최소 속성만.
- 회원 SSO 디렉터리·승인 유효기간·청구 메뉴 게이트·수정/삭제는 이번 슬라이스에 없다. Plane 정책의 “존재하지 않는 회원” 행별 안내는 회원 디렉터리(ICARE-1) 연계 후 추가한다.
- 승인 대상 본인의 입금계좌·동의·계좌사본 경계 초안은 [ICARE-38](bank-accounts.md)을 본다. 본 문서는 명단 등록만 다루며 계좌 API를 포함하지 않는다.

## 검증

- JDK8 RED/GREEN: `VoucherEligibleUserApiTest` · `/tmp/gcare-icare36-red.log`, `/tmp/gcare-icare36-green.log`.
- `FileTransferResponsesTest` BOM/헤더 skip 파싱. H2 합성 검증이며 운영 DB·SSO·화면·청구 연계는 미검증.
