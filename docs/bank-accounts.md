# 사용자 입금계좌·동의·계좌사본 — ICARE-38 정책·계약 초안

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 정책·API/화면 계약 **초안** (구현·검수 완료 아님) |
| 이슈 | [ICARE-38](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/issues/652e68a7-59cc-4577-a5dd-5a7406ab9178/) |
| 원문 | SFR-16 |
| 논리 모델 | [data-model — VoucherAccount / VoucherAccountSnapshot](data-model.md#voucheraccount-회원-현재-계좌) |
| 상태 | 미합의 쟁점 포함. §10에 구현 결과(개발 가정)를 기록했다. 공단 최종 합의·운영 검수는 완료되지 않았다 |
| 기준 HEAD | `812acad` (문서 착수 시점) |

## 1. 목적과 범위

지원 대상 사용자에게 **입금계좌 등록·수정**, **개인정보 이용(계좌) 필수 동의**, **계좌사본 첨부**를 제공한다. 계좌·사본은 공개 프로필·일반 회원 정보와 분리하고, 청구에 쓰는 계좌는 현재값과 구분한다.

이번 문서는 계약·경계·미합의 쟁점만 정리한다. REST 경로·화면·엔티티 구현·Maven 검증은 포함하지 않는다.

### 수용 기준 (Plane ICARE-38, 검수 전)

1. **승인 대상 본인만** 계좌·증빙을 등록·수정한다.
2. **필수 동의·계좌 형식·증빙 검증**을 수행한다(구체 규칙 중 일부는 아래 미합의).
3. 계좌와 사본은 **승인된 관리자 외 다른 회원에게 노출되지 않는다**.

### 제외 (이번 문서)

- 바우처 청구 제출·지급·엑셀·관리자 청구 화면 (ICARE-37/39/40/41)
- 지원 대상자 명단 CRUD 자체 (ICARE-36)
- 동의 문안 승인·seed·철회 후 업무 잠금 전체 정책 (ICARE-8/9)
- 돌보미 자격 증빙 업로드 파이프라인 재구현 (ICARE-3/12)
- Java/HTML/NavigationCatalog 및 매칭·통계 화면

---

## 2. 선행·경계 (ICARE-36 / ICARE-8 / ICARE-3)

| 경계 | 이슈 | 이 문서에서의 역할 | 넘지 않는 것 |
| --- | --- | --- | --- |
| 지원 대상 게이트 | [ICARE-36](voucher-eligible-users.md) | 계좌 등록·수정은 **`VoucherEligibleUser`로 승인된 본인 USER**만 허용하는 전제로 둔다. `eligibilityStatus=APPROVED` 여부를 서버에서 재검사한다. | 명단 등록·CSV 업로드·수정·삭제·유효기간·회원 디렉터리 존재 검사 구현 |
| 필수 동의 | [ICARE-8](consent.md) | 계좌 쓰기 전 **계좌·개인정보 이용 관련 필수 동의 항목**의 최신 문안 `AGREED`를 요구한다. 문안 코드·버전은 `ConsentDocument` 공개본을 따르며, 저장 시 `consentDocVersion`을 현재 계좌에 기록한다. | 동의 문안 작성·승인·seed, 선택 동의 효과, 철회 후 청구/보존 전체 정책 확정 |
| 업로드·저장 보호 | [ICARE-3](credentials.md), [민감 저장](sensitive-storage.md), [파일 전송](file-transfer.md) | 계좌사본은 **형식·용량·시그니처·BoundedMultipart·암호화/격리** 등 ICARE-3 업로드 보호를 재사용한다. 계좌번호 등 민감값은 URL/로그 평문 금지, 저장은 암호화 후보(`accountEnc`). | 돌보미 `CredentialDoc` 유형 체계를 계좌사본에 그대로 강제하는 것, 운영 허용 형식/크기·보존 기간·물리 파기 확정 |

권한 결정은 클라이언트가 보낸 `memberId`·역할이 아니라 SSO 검증 `MemberPrincipal`만 신뢰한다 ([data-model MemberPrincipal](data-model.md#7-memberprincipal-내부-계약-icare-2-정합)).

---

## 3. 논리 데이터 계약 (초안)

논리 모델은 [data-model §3.7 Voucher*](data-model.md#37-voucher)를 따른다. 물리 DDL·DB 제품은 미확정이다.

### 3.1 현재 계좌 — `VoucherAccount`

| 속성 | 필수 | 설명 |
| --- | --- | --- |
| accountId | Y | 현재 계좌 식별자 |
| memberId | Y | 회원당 **현재 계좌 1** (UK). 본인만 쓰기 |
| accountEnc | Y | 암호화된 계좌 정보(은행·계좌번호·예금주 등 표현 방식은 미합의) |
| evidenceRef | Y | 계좌사본 저장 키(권한 있는 다운로드만) |
| consentDocVersion | Y | 등록/수정 시점 개인정보이용(계좌) 동의 문안 버전 |
| updatedAt | Y | 현재값 갱신 시각 |

현재 계좌를 바꿔도 **이미 제출된 청구는 변경하지 않는다** ([VoucherAccountSnapshot](data-model.md#voucheraccountsnapshot-청구-제출-시점-불변)).

### 3.2 청구 시점 사본 — `VoucherAccountSnapshot`

청구 헤더 `VoucherClaim.accountSnapshotId`가 가리키는 **제출 시점 불변** 행이다. `accountEnc`·`evidenceRef`·`consentDocVersion`·`capturedAt`을 캡처한다. `sourceAccountId`는 캡처 당시 현재 계좌 참조 후보이며, 이후 현재 계좌 삭제·교체와 무관하게 snapshot을 유지한다.

청구 트랜잭션 후보 순서([data-model §5.4](data-model.md#54-중복-청구-차단)): 현재 `VoucherAccount` → snapshot 생성 → Claim 연결 → ClaimItem 명세. **캡처 시점·재사용·수정 중 청구** 규칙은 §5 미합의.

---

## 4. 등록·수정 계약 초안 (구현 전)

### 4.1 행위자·게이트

| 검사 | 기대 |
| --- | --- |
| 인증 | 미인증 → 거부(401 후보) |
| 역할 | 본인 `USER` (관리자 대리 등록은 범위 밖·미합의) |
| 지원 대상 | 동일 `memberId`의 `VoucherEligibleUser` 승인 상태 (ICARE-36) |
| 필수 동의 | 계좌 관련 필수 항목 최신 문안 동의 (ICARE-8). 일반 필수 동의와 항목 코드 분리는 운영 승인 후 |
| CSRF | 쓰기 요청은 CSRF 통과 |
| 캐시 | 응답 `Cache-Control: no-store` 후보 |

### 4.2 입력·검증 (합의 전 후보)

- **등록**: 회원에 현재 계좌가 없을 때 1건 생성.
- **수정**: 기존 현재 계좌를 갱신. 과거 snapshot·청구 행은 덮어쓰지 않음.
- 계좌번호·은행·예금주는 **요청 본문/multipart**로만 전달. **URL·query·로그 평문 금지**.
- 형식·자리수·체크디지트·은행코드 허용 목록은 **§5.1 미합의**.
- 예금주가 회원 실명과 일치해야 하는지는 **§5.2 미합의**.
- 계좌사본 첨부는 등록·수정 모두 **필수**로 두는 것이 수용 기준 방향이다. 형식·용량은 ICARE-3 정책 설정을 재사용하되, 계좌사본 전용 허용 목록이 필요하면 별도 설정 키를 둔다(미확정).

### 4.3 응답·노출

| 주체 | 허용 | 금지 |
| --- | --- | --- |
| 본인 USER | 본인 현재 계좌 메타·마스킹(또는 제한된) 표시, 본인 사본 다운로드(정책 합의 후) | 평문 전체 계좌를 URL에 넣기, 타인 계좌 ID로 열람 |
| ADMIN | 승인된 관리 업무 범위에서 조회·다운로드(화면/API는 후속) | 일반 회원·돌보미에게 동일 데이터 공개 |
| 타 USER / CAREGIVER | 없음 | 계좌·사본·증거 키 일체 |

본인 화면에서도 **마스킹 규칙이 합의되기 전** 전체 평문 상시 표시를 기본으로 두지 않는다(§5.3).

### 4.4 오류·감사 (후보)

- 지원 대상 아님 / 필수 동의 미충족 → 403 계열.
- 타인·없는 계좌 → 404(존재 여부 누설 최소화).
- 형식·증빙 검증 실패 → 400/413 등 ICARE-3과 정합.
- 계좌·증빙 변경은 필요 시 `AdminAuditLog` 또는 전용 이력으로 추적하는 방안을 후속 합의한다. 본 초안은 이력 스키마를 확정하지 않는다.

---

## 5. 미합의 쟁점

아래는 **합의 완료로 단정하지 않는다**. 구현·검수 전에 공단/사업 확정이 필요하다.

### 5.1 은행코드

- 국내 은행·증권 코드 체계(금융결제원 등) 채택 여부.
- 코드 마스터 저장 위치(앱 설정 vs DB)·갱신 절차.
- 사용자 입력: 코드 선택만 / 은행명 자유 입력 / 둘 다.
- 폐지·합병 은행 코드의 과거 청구 snapshot 표시 방식.

### 5.2 예금주 확인

- 예금주명과 SSO·회원 실명 일치 강제 여부.
- 본인 명의만 허용 vs 법정대리인·공동명의 예외.
- 외부 계좌점유·실명확인(예: 1원 인증) 연동 여부 — **현재 범위에 외부 연동 명세 없음. 추측 구현 금지**.
- 불일치 시 저장 거부 vs 경고 후 관리자 확인.

### 5.3 마스킹

- 본인 UI·관리자 UI·로그·알림 각각에서 계좌번호 노출 자릿수.
- 예금주·은행명 마스킹 여부.
- API JSON에 복호화 평문 포함 범위(본인 전용 한시 표시 등).
- 다운로드한 계좌사본 파일명에 식별정보 포함 금지 수준.

### 5.4 보존기간

- 현재 계좌·계좌사본·snapshot·청구 연계 증빙의 법적/기관 보존 기간.
- 동의 철회·회원 탈퇴 후: 즉시 서비스 잠금 vs 청구 재현용 snapshot 유지 범위 ([data-model §6](data-model.md#6-삭제--보존--보호-논리)도 보존 기간 **미확정**).
- 물리 파기 vs 논리 비활성, 키 폐기와 snapshot 복호화 가능 기간.

### 5.5 청구 시 계좌 스냅샷

논리 후보는 data-model과 같다. 아직 확정하지 않은 세부:

| 쟁점 | 선택지 예시(미채택) |
| --- | --- |
| 캡처 시점 | 청구 제출 트랜잭션 내 1회 / 초안 저장 시 / 관리자 승인 시 |
| 동일 계좌 재청구 | 기존 snapshot 재사용 vs 청구마다 새 snapshot |
| 수정 경합 | 청구 중 현재 계좌 변경 시 409 / 제출 시점 값 고정 |
| evidenceRef | 파일 바이트 복사 vs 동일 저장 키 참조(참조 파기 시 과거 청구 영향) |
| 지급 실패 후 계좌 변경 | 새 청구만 새 계좌 / 동일 claim 재스냅샷 허용 여부 |

벤치마킹 메모: 입금계좌·계좌사본은 공개 프로필과 분리하고, **청구 제출 시 적용 계좌의 변경 추적 방식**을 정해야 한다. 이 문서는 그 결정을 대신하지 않는다.

---

## 6. 동의·증빙 연계 초안

### 6.1 동의 (ICARE-8)

- 계좌 등록/수정 API·화면은 `ConsentService.requireRequiredConsents` 또는 **계좌 전용 필수 항목** 검사를 통과해야 한다.
- 저장 행의 `consentDocVersion`은 당시 동의한 문안 버전이다. 이후 문안이 올라가면 **재동의 전까지 수정 금지** 여부는 미합의(일반 필수 동의 게이트와 정합 필요).
- 철회(`WITHDRAWN`) 후 신규 등록·수정·청구 제출 차단은 ICARE-8/9·청구 이슈와 함께 합의한다. 철회 저장만으로 과거 snapshot 파기를 의미하지 않는다.

### 6.2 계좌사본 (ICARE-3)

- 업로드는 multipart + CSRF, BoundedMultipart 실측 용량, 승인 형식(PDF/JPEG/PNG 후보)·시그니처 검사.
- 저장 키는 서버 생성. 원본 파일명을 경로로 쓰지 않음.
- 내용 조회는 본인·ADMIN 권한·동의·(합의된) 검사 상태 후에만. 타 회원 404.
- 돌보미 자격 `CredentialDoc`과 **리소스 경로·유형 코드를 혼용하지 않는다**. 공통은 암호·검증·전송 유틸뿐이다.
- 격리(`QUARANTINED`)·악성 검사·관리자 다운로드 해제 절차를 계좌사본에 동일 적용할지는 운영 합의 대상이다.

---

## 7. API·화면 자리표시 (초안 — 실제 경로는 §10)

경로·화면은 **확정 명세가 아니다**. 후속 슬라이스에서 TDD로 고정한다.

| 후보 | 설명 |
| --- | --- |
| `GET/PUT /api/me/voucher-account` (가칭) | 본인 현재 계좌 조회·등록/수정 |
| multipart 사본 필드 | 수정과 동일 트랜잭션 또는 선행 업로드 후 `evidenceRef` 연결 |
| 사용자 화면 `/account/voucher-account` (가칭) | KRDS 폼·SweetAlert2 확인·live 재조회 |
| ADMIN 조회 | 청구·지원 대상 업무 화면과 연계 후 별도 이슈 |


---

## 8. 교차 링크

| 문서 | 관계 |
| --- | --- |
| [data-model — VoucherAccount](data-model.md#voucheraccount-회원-현재-계좌) | 현재 계좌 논리 속성 |
| [data-model — VoucherAccountSnapshot](data-model.md#voucheraccountsnapshot-청구-제출-시점-불변) | 청구 시점 불변 사본 |
| [data-model — 중복 청구 차단 §5.4](data-model.md#54-중복-청구-차단) | 청구 트랜잭션 내 snapshot 생성 후보 |
| [data-model — 삭제·보존 §6](data-model.md#6-삭제--보존--보호-논리) | 계좌사본 보존 기간 미확정 |
| [voucher-eligible-users.md](voucher-eligible-users.md) | ICARE-36 지원 대상 게이트 |
| [voucher-categories.md](voucher-categories.md) | 분류·금액 규칙(계좌와 분리) |
| [consent.md](consent.md) | ICARE-8 동의 API·필수 게이트 |
| [credentials.md](credentials.md) / [file-transfer.md](file-transfer.md) | ICARE-3 업로드·전송 보호 |
| [sensitive-storage.md](sensitive-storage.md) | 민감필드 암호·평문 금지 |
| [access-control.md](access-control.md) | 역할·본인/타인 URL 경계 패턴 |

---

## 9. 잔여·다음

1. §5 다섯 쟁점 공단/사업 합의.
2. 동의 항목 코드·문안 승인(ICARE-8)과 지원 대상 유효 조건(ICARE-36 잔여) 확정.
3. 합의 후 RED→GREEN으로 본인 API/화면 슬라이스(구현은 별도 지시).
4. 청구(ICARE-39 등)와 snapshot 캡처 규칙을 한 계약으로 맞출 것.

이 문서만으로 ICARE-38 Done·운영 배포·합의 완료를 주장하지 않는다.

---

## 10. 구현 결과 — ICARE-38

구현 범위는 본인 계좌 등록·수정, 필수 동의 게이트, 계좌사본 업로드·검사·내려받기, ADMIN 단건 읽기 조회다. 계약은 [REST API](rest-api.md#입금계좌계좌사본--icare-38), 저장 구조는 [데이터 모델](data-model.md)을 본다. §5의 합의 항목은 아래 **개발 가정**으로만 채웠고 합의로 취급하지 않는다.

| 쟁점 | 개발 가정(구현값) | 상태 |
| --- | --- | --- |
| 은행코드 | 영숫자 2~8자 자유 입력, 공식 코드표·마스터 없음 | 정책 대기 |
| 계좌번호 형식 | 숫자 8~20자(공백·하이픈 제거 후), 체크디지트 검사 없음 | 정책 대기 |
| 예금주 확인 | 형식만 검사(문자 1~50자). 실명 일치·외부 실명확인은 구현하지 않음 | 정책 대기 |
| 마스킹 | 본인·ADMIN·모든 API에서 계좌번호는 끝 4자리만, 예금주는 첫·끝 글자만 노출. 전체 값을 돌려주는 API는 없고 지급용 엑셀 공개 범위는 ICARE-40/41에서 정한다 | 정책 대기 |
| 보존기간·파기 | 구현하지 않음. 버전과 사본은 삭제하지 않고 남긴다 | 정책 대기 |
| 청구 snapshot | `currentVersionId(memberId)`만 제공. snapshot 테이블과 캡처 규칙은 ICARE-39 | 후속 |

- 게이트: USER 역할, ICARE-36 `isEligible(memberId, 오늘(Asia/Seoul))`, 일반 필수 동의, 계좌 전용 동의 항목(`gcare.consent.voucher-account-item-code`)의 최신 문안 동의. 동의 철회 후 신규 저장·조회가 막힌다. 과거 버전·청구 보존은 건드리지 않는다. 문안 재동의 시 기존 저장분 처리는 미합의다.
- 저장: 변경마다 새 버전(`gcare_voucher_account_version`)을 만들고 현재 포인터만 옮긴다. 계좌번호·예금주는 SensitiveFieldCipher로 암호화하며 레코드 id는 버전 id다. 같은 값을 다시 보내면 새 버전을 만들지 않는다. 동시 수정은 포인터 행 잠금과 revision으로 직렬화한다.
- 계좌사본: 업로드 검증은 `CredentialFileValidation`을 그대로 재사용한다(별도 검증기 추출 없음, 자격 증빙 동작 불변). `gcare.credential.*` 형식·용량·이미지 픽셀·저장 방식(JPA_BLOB)·ClamAV 연결 설정을 공유한다. 파일은 QUARANTINED로 암호 저장하고 소유자 검사 요청으로 CLEAN 또는 REJECTED가 되며 CLEAN만 내려받는다. 검사 이력 테이블은 만들지 않았다(증빙당 1회 동기 검사, 개발 가정). 사본은 계좌 버전에 추가 전용으로 붙고 최신 사본이 유효하다. 계좌를 수정하면 새 버전에는 사본이 없으므로 `proofReady`는 다시 false가 된다.
- 이미지 파생본: CLEAN이 된 PNG/JPEG는 `ImageDerivativeService`로 DISPLAY·THUMBNAIL을 만들어 `gcare_image_derivative`(owner_kind `VOUCHER_PROOF`)에 암호 저장한다. 생성 실패는 CLEAN 결과를 되돌리지 않고 첫 variant 요청에서 다시 시도한다. PDF는 파생본이 없다.
- 접근: 소유자와 ADMIN만 사본을 열 수 있다. 다른 회원의 사본 id는 404, 지원 대상이 아니거나 동의가 없는 본인은 403이다. 다운로드 파일명은 식별 정보 없이 `bank-book.*`이며 원본 파일명은 암호화 저장만 한다.
- 화면: 본인 `/user/voucher-account`(마스킹 요약, 저장 전 SweetAlert2 확인, 사본 업로드·검사·미리보기·내려받기), ADMIN `/admin/voucher-accounts`(회원 식별값 단건 조회, 읽기 전용). ADMIN 목록 화면은 만들지 않았고 청구 현황(ICARE-41)과 함께 정한다. NavigationCatalog에는 입금계좌 자리표시가 없어 메뉴를 추가하지 않았다(주소로만 접근).
- 미검증: 실제 운영 DB 스키마 검증·동시 최초 등록 경합, 실제 ClamAV 연동, 브라우저 실사용 검수.

