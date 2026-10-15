# 지원 대상자 등록·명단 업로드·수정·삭제 — ICARE-36

[data-model VoucherEligibleUser](data-model.md#vouchereligibleuser--vouchercategory--voucheramountrule)를 따르는 개발 체크포인트다. 공단 최종 합의·운영 검수 완료를 의미하지 않는다.

## API 계약

모든 경로는 typed ADMIN·CSRF(쓰기)·`Cache-Control: no-store`. 익명(+CSRF) 401 `AUTHENTICATION_REQUIRED`, 비ADMIN·CSRF 없음 403.

| 메서드·경로 | 설명 |
| --- | --- |
| `GET /api/admin/voucher-eligible-users` | 목록. `page,size,q,categoryCode,status(APPROVED 기본|DELETED|ALL),validOn(yyyy-MM-dd),sort(approvedAt|memberId|categoryCode|validFrom|validTo,asc|desc)` |
| `GET .../{memberId}` | 상세, `ETag: "<revision>"` |
| `POST ...` | 개별 등록. `{memberId,categoryCode,validFrom?,validTo?}` → 201 |
| `POST .../uploads` | multipart CSV 업로드 |
| `PUT .../{memberId}` | 수정. `{expectedRevision,categoryCode,validFrom?,validTo?}` 전체 교체(유효기간 null은 해제) → 200, 새 `ETag` |
| `DELETE .../{memberId}` | 삭제(보관). `If-Match: "<revision>"` → 204 |

응답 필드: `memberId, categoryCode, eligibilityStatus(APPROVED|DELETED), approvedAt, validFrom, validTo, revision, updatedAt, deletedAt`(시각은 epoch ms, 날짜는 `yyyy-MM-dd` 또는 null).

- `memberId`는 1~255자 `[A-Za-z0-9][A-Za-z0-9._@:-]*`, `categoryCode`는 `[A-Za-z0-9_-]{1,64}`이며 **미보관 분류만** 허용(수정은 분류를 바꿀 때만 검사).
- 활성 대상자 재등록은 409 `DUPLICATE_ELIGIBLE_USER`. 삭제된 회원을 다시 등록하면 같은 행을 재승인(`REGISTER`/`UPLOAD` 이벤트, `approvedAt` 갱신)한다.
- 유효기간 형식 오류, 종료일이 시작일보다 앞서면 400 `INVALID_ELIGIBLE_VALIDITY`. `validOn` 형식 오류도 같다.
- 수정: 낡은 `expectedRevision` 409 `ELIGIBLE_REVISION_CONFLICT`, 없음 404 `ELIGIBLE_USER_NOT_FOUND`, 삭제된 대상 409 `ELIGIBLE_USER_DELETED`, 값이 같고 `expectedRevision`이 현재 또는 직전 revision이면 변경·이벤트 없이 200(재시도 멱등).
- 삭제: `If-Match` 누락·형식 오류 400, 낡은 revision 412 `ELIGIBLE_REVISION_CONFLICT`, 이미 삭제됐고 revision이 현재 또는 직전이면 204(멱등). 행은 지우지 않고 `eligibilityStatus=DELETED`·`deletedAt`을 기록한다. 이 규칙은 바우처 분류 API(PUT 409, DELETE 412)와 같다.

## 이력

`gcare_voucher_eligible_event`는 append-only이며 action `REGISTER, UPLOAD, UPDATE, DELETE`, 처리 관리자, 시각, 변경 후 값(`category_code, eligibility_status, valid_from, valid_to, source_revision`)과 변경 전 값(`before_category_code, before_status, before_valid_from, before_valid_to`)을 남긴다. 최초 등록은 변경 전 값이 null이다. 이력 조회 API·화면은 아직 없다.

## 승인 유효기간과 `isEligible` 게이트 (개발 가정)

- `VoucherEligibleUserService.isEligible(memberId, LocalDate at)`는 행이 있고 삭제되지 않았으며 `validFrom <= at <= validTo`일 때만 true다. 경계일은 **포함**, 한쪽이 null이면 그쪽은 제한 없음, 회원/날짜가 null이면 false다.
- 날짜 기준은 **Asia/Seoul 달력 날짜**를 호출자가 전달한다. 시각(시분)·UTC 경계는 다루지 않는다. 포함/제외, 기준 시간대, 청구일·이용일 중 어느 날짜로 판정할지는 공단 합의 전 가정이다.
- 승인 취소(삭제) 시 즉시 자격을 잃는다. 이미 접수된 청구에 대한 영향은 미합의이며 이 서비스는 청구를 알지 못한다. 바우처 메뉴/API(ICARE-38/39)는 아직 이 메서드를 호출하지 않는다.
- 목록의 `validFrom/validTo` 정렬에서 null의 순서는 DB 제품에 따라 다르다(운영 DB 미확정).

## CSV 명단 업로드

- `POST /api/admin/voucher-eligible-users/uploads` multipart 필드 `file`. UTF-8 Excel CSV(선택 BOM), 헤더 `memberId,categoryCode` 후 데이터 행. 최대 262144 bytes, 최대 1000행. 업로드로는 유효기간을 지정하지 않는다(null).
- 응답 200: `accepted`, `rejected`, `errors[{row,code,memberId?}]`. 행 번호는 헤더가 1이다.
- **단일 트랜잭션**: 업로드 전체가 하나의 트랜잭션이다. 검증 실패(중복·필수값·형식·없는 분류)는 행별 오류로 보고되고 나머지 행은 수용된다. 그러나 DB 오류(제약 위반 등)가 중간에 나면 예외가 전파되어 이미 수용한 행과 이벤트까지 모두 롤백되고 409 `ELIGIBLE_WRITE_CONFLICT`(저장소 장애는 503)를 반환한다. `uploadIsSingleTransactionAndDatabaseErrorRollsBackAcceptedRows`가 이 동작을 고정한다. 부분 수용이 필요하면 별도 합의 후 행 단위 트랜잭션으로 바꾼다.

## 저장

- `gcare_voucher_eligible_user`: `member_id` PK, `category_code`, `eligibility_status`, `approved_at`, `valid_from`, `valid_to`, `revision`(`@Version`), `updated_at`, `deleted_at`. `valid_from/valid_to`는 `DATE`, 나머지 추가 열은 필수(`revision`, `updated_at`) 또는 nullable이다.
- `hbm2ddl=validate` 환경이므로 운영 DB에는 승인된 마이그레이션으로 열(위 사용자 테이블 5개, 이벤트 테이블 `valid_from, valid_to, before_category_code, before_status, before_valid_from, before_valid_to, source_revision`)을 추가해야 한다. 기존 행의 `revision/updated_at` 초기값 이관은 미검증이다.
- `category_code`는 FK가 아니다(분류 보관 후에도 기존 대상자 행 유지). FK 여부는 미결정이다.

## 화면

`/admin/voucher-eligible-users`: 상태·기준일·분류·검색·정렬 필터와 TanStack Table live fetch, 행별 수정/삭제 버튼, 수정 패널, 등록·CSV 업로드. 수정·삭제는 SweetAlert2 확인을 기다린 후에만 요청하며 처리 중 모든 쓰기 컨트롤을 비활성화한다. 낡은 revision·삭제 충돌은 안내 후 목록을 다시 조회한다. 결과는 상태 영역에 안내하고 초점을 옮긴다(수정 취소는 해당 행의 수정 버튼으로 복귀). 이전 개별 등록 코드의 미선언 변수 `sent` 참조(모듈 모드에서 ReferenceError)를 제거했다.

## TDD 기록

- RED: `VoucherEligibleUserApiTest` 신규 8건과 `AdminVoucherEligibleUserPageTest` 1건을 먼저 추가했다. `isEligible` 등 미구현으로 테스트 컴파일 단계에서 실패했다(RED는 컴파일 오류).
- GREEN: `VoucherEligibleUserApiTest` 13/0, `AdminVoucherEligibleUserPageTest` 4/0. 템플릿의 스크립트에 `<` 비교를 쓰면 Thymeleaf 파싱이 실패하여 `>` 비교로 바꿨다.
- 롤백 테스트는 현재 동작을 고정하는 특성화 테스트라 추가 즉시 통과했다.
- H2 합성 검증이다. 운영 DB·SSO·청구 연계, 실제 브라우저 동작은 미검증이다.

## 남은 작업

- “존재하지 않는 회원” 행별 안내(회원 디렉터리·SSO, ICARE-1 필요).
- 유효기간·삭제 시 기존 청구 영향, 기준 날짜/시간대 합의, 명단 파일의 유효기간 열.
- 이력 조회 API·화면, 운영 DB 마이그레이션.
- 바우처 메뉴/API 게이트 연결(`isEligible` 호출, ICARE-38/39). 계좌 경계는 [ICARE-38](bank-accounts.md)을 본다.
