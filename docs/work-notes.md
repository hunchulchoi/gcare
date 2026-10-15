# 업무 단계별 메모 기록 — ICARE-58 체크포인트 1

2026-10-15 사용자 지시로 추가한 범위다. PRD 원문에 없는 기능이므로 PRD 반영 여부는 범위 합의가 필요하다. 체크포인트 1은 공통 기록 모듈·열람 권한·API·타임라인 화면 조각과 돌보미 심사 제출·결정 연결(메모만)이다. 첨부 파일, 매칭·바우처·관리자 정정 연결은 포함하지 않는다.

## 데이터

`WorkNote`(`gcare_work_note`)는 추가 전용 기록이다. 모든 컬럼은 `updatable=false`이고 수정·삭제 API가 없다. 정정은 새 기록으로 남긴다.

| 컬럼 | 의미 |
| --- | --- |
| `note_id` | UUID(서버 생성) |
| `subject_type` / `subject_id` | 대상 업무. `PROFILE_SUBMISSION`, `REVIEW_DECISION`, `MATCH_REQUEST`, `VOUCHER_CLAIM`(체크포인트 4)을 연결했다. `ADMIN_CORRECTION`은 열거값만 예약했고 API는 400으로 거절한다. |
| `case_key` | 한 타임라인으로 묶는 업무 건. 제출과 그 제출의 결정은 `PROFILE_SUBMISSION:{submissionId}`를 공유한다. |
| `stage` | `NOTE`(독립 메모), `PROFILE_SUBMITTED`, `REVIEW_APPROVE`/`REVIEW_SUPPLEMENT`/`REVIEW_REJECT`. 전이 단계 코드는 서버만 기록한다. |
| `linked_event_id` | 연결된 전이 식별자(제출 ID, 결정 ID). 독립 메모는 null이며 클라이언트가 지정할 수 없다. |
| `author_member_id` / `author_role` | 인증 주체에서 서버가 결정한다. 요청 본문의 작성자·역할은 400이다. |
| `visibility` | `PUBLIC`(해당 건 당사자+관리자), `INTERNAL`(관리자+작성자 본인) |
| `body_enc` | `SensitiveFieldCipher`(AES-GCM, AAD=noteId·subjectId·`workNoteBody`)로 저장한다. 평문 컬럼은 없다. |
| `request_key` | 작성자별 멱등 키(유니크 `author_member_id, request_key`). 전이 연결 메모는 note_id를 사용한다. |
| `created_at` | 서버 시각 |

인덱스: `(case_key, created_at)`, `(subject_type, subject_id, created_at)`. 운영 스키마는 자동 생성하지 않는다. DB 확정 후 위 컬럼·유니크·인덱스를 승인된 마이그레이션으로 만들어야 한다(미작성). 표준 JPA 매핑·JPQL만 사용했다.

첨부(체크포인트 3)는 별도 `WorkNoteAttachment`가 `note_id`를 참조하는 방식으로 추가할 수 있게 본 엔티티에는 첨부 컬럼을 두지 않았다.

## 열람·작성 권한

`WorkNoteSubjectResolver`가 대상별로 존재 여부·당사자·당사자 역할·당사자 작성 가능 여부·case_key를 돌려준다.

- `PROFILE_SUBMISSION`: 당사자 = 제출한 돌보미(CAREGIVER 역할 필요). 조회 시 case 전체(제출 메모 + 해당 제출의 결정 메모)를 보여준다.
- `REVIEW_DECISION`: 당사자 = 결정 대상 제출의 돌보미. 조회 시 해당 결정의 메모만 보여준다.
- ADMIN은 모든 메모를 열람·작성한다. 당사자는 PUBLIC 전체와 본인이 쓴 INTERNAL만 본다. 응답의 `authorMemberId`는 관리자에게만 포함한다.
- 당사자가 아닌 회원·없는 대상은 모두 404(`WORK_NOTE_SUBJECT_NOT_FOUND`)로 존재를 숨긴다. 단건 조회에서 열람 불가 INTERNAL 메모도 404다.
- 비관리자는 `consents.requireRequiredConsents`를 먼저 통과해야 한다(미동의 403 `REQUIRED_CONSENT_MISSING`).
- 작성 권한자는 PUBLIC/INTERNAL을 고를 수 있다. 당사자의 INTERNAL은 "관리자와 나만"을 의미한다.

## 본문 검증

필수, 공백만 불가, 최대 2,000자, UTF-8 인코딩 가능(단독 surrogate 불가), 줄바꿈·탭 외 제어 문자 불가. 메모 본문은 URL·로그에 넣지 않는다(본문은 JSON 본문으로만 전달, 오류 응답은 코드만 반환).

## 정책 결정 상태

- 보존: 현재 영구 보관한다. 보존 기간 만료·파기 로직은 만들지 않았다. 보존 정책은 추후 결정한다(2026-10-15 사용자 결정).
- 민감정보 기재: 공개 메모에 연락처·상세주소 등을 적는 것을 시스템에서 차단하거나 패턴 검사하지 않는다(2026-10-15 사용자 결정). 화면에는 기재 금지 안내만 표시한다. 민감정보 기재 제한 여부는 정책 결정 사항(미결)이다.

## 화면

`work-note-fragments :: timeline(subjectType, subjectId, headingId)` 조각과 `work-notes.js`(native ES module, `app.js`의 page-modules 등록 한 줄)를 관리자 심사 화면(`/admin/profile-submissions/{id}/review`)과 돌보미 본인 결과 화면(`/caregiver/profile/submissions/{id}/review-results`)에 배치했다. 돌보미 화면은 기존 결과 화면이 열리는 조건(결과 공개 정책 설정·소유·동의)에서만 보인다.

- 공개 범위 라디오: "당사자·관리자 공개" / "관리자 전용(내부) · 관리자와 작성자 본인만 열람", 공개 메모에 상세주소·연락처를 적지 말라는 안내.
- 시간순(오래된 순) 20건 페이지, 로딩·빈 결과·오류·다시 불러오기 상태. 오래된 응답은 요청 순번으로 무시한다.
- 추가 전 SweetAlert2 확인(입력 내용을 `text`로 표시), 취소 시 요청하지 않음, 처리 중 중복 제출 차단, 결과·실패 안내 후 초점 복귀. 네트워크 실패 재시도는 같은 멱등 키를 재사용한다.
- 렌더링은 `textContent`만 사용한다(innerHTML 금지). 401은 로그인으로, 403/404는 타임라인을 비우고 잠근다. htmx 교체·pagehide 시 요청·이벤트·입력을 정리한다.
- 심사 결정 편집기 UI에서 결정과 함께 메모를 보내는 입력은 이번 체크포인트에 추가하지 않았다(API는 지원).

## TDD 기록

- RED(Java): `./mvnw -B -q -Dtest=WorkNoteApiTest test` → 7건 중 실패5·오류2(엔드포인트 404, `note` 필드 미지원 400, 테이블 없음, 화면 조각 없음). 이후 USER 역할 동의 문서가 없으면 503이 되는 기존 동의 계약을 확인해 테스트 픽스처에 USER 동의 문서를 추가했다. 단건 조회가 없어 PUT/DELETE가 405 대신 404가 되는 것을 확인하고 `GET /api/work-notes/{noteId}`를 추가했다.
- RED(JS): `node --test tools/work-notes.test.mjs` → 9건 중 app.js 등록 1건 실패.
- GREEN: `WorkNoteApiTest` 7건, `tools/work-notes.test.mjs` 9건 통과.
- 회귀(2026-10-15, JDK8): `./mvnw -B verify` Java 352건 중 실패 1건(기존 실패 `WebBoundaryTest.adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions`, 이 변경과 무관), `npm run -s test:ui` 111건 통과.
- 정리: 다른 테스트 클래스가 남긴 캐시 컨텍스트 데이터(필수 동의 문서 등)에 영향받지 않도록 픽스처가 현재 필수 동의를 모두 동의하고 결정·알림 건수를 제출 범위나 전후 차이로 비교한다. `BEFORE_EACH_TEST_METHOD`는 다음 클래스에 데이터를 남겨 다른 테스트를 깨뜨려 사용하지 않았다.
- 검증 항목: 추가 전용(PUT/DELETE 405·건수 유지), 당사자/관리자/작성자/타인 404 열람 필터, 동의·CSRF·역할, 멱등 재전송·다른 내용 409, 결정·제출과 같은 트랜잭션(메모 저장 실패 시 결정·알림 이벤트·제출 롤백), 본문 검증, 저장 컬럼 평문 부재.

## 미검증·남은 작업

- 실제 브라우저 검수, 키보드·스크린리더, 운영 DB의 잠금·인덱스·LOB 매핑은 미검증이다.
- 체크포인트 2: 매칭 단계 연결(ICARE-48·49 통합 후). 3: 첨부(ICARE-50 통합 후, 기존 증빙 업로드 규칙 재사용). 4: 바우처 청구·관리자 정정.

## 체크포인트 2 — 매칭 단계 연결 (ICARE-58)

`MATCH_REQUEST` 대상을 연결했다. `VOUCHER_CLAIM`은 체크포인트 4에서 연결했고 `ADMIN_CORRECTION`은 여전히 예약만 되어 있고 400이다.

- **당사자·열람**: 신청한 이용자(memberId, 역할 USER)와 대상 돌보미(caregiverId, 역할 CAREGIVER), 관리자. 당사자별 역할을 가지므로 `WorkNoteSubjectResolver.Subject`가 당사자별 역할 맵을 지원한다. 그 외 회원과 없는 요청은 404 `WORK_NOTE_SUBJECT_NOT_FOUND`다. `case_key = MATCH_REQUEST:{matchRequestId}`이며 요청 하나가 타임라인 하나다. 공개 범위 규칙(PUBLIC은 당사자·관리자, INTERNAL은 관리자·작성자)은 체크포인트 1과 같다. 독립 메모(`POST /api/work-notes`)는 두 당사자 모두 쓸 수 있다.
- **전이 연결 메모**: 신청 생성 `POST /api/match-requests`는 본문 `note`로, 취소·승인·거절·확정은 선택 JSON 본문 `{ "note": { "body", "visibility" } }`로 메모를 함께 받는다. 본문이 없는 기존 호출은 그대로 동작한다. 메모는 전이와 같은 트랜잭션에서 그 전이가 만든 MatchEvent id(`linked_event_id`)에 연결되어 저장되며, 메모 저장이 실패하면 전이·알림 이벤트까지 롤백된다(409 `MATCH_WRITE_CONFLICT`). 메모가 잘못되면 400 `INVALID_MATCH_NOTE`이고 아무것도 쓰지 않는다.
- **단계 코드**: `MATCH_REQUESTED`, `MATCH_CANCELLED`, `MATCH_APPROVED`, `MATCH_DECLINED`, `MATCH_CONFIRMED_USER`, `MATCH_CONFIRMED_CAREGIVER`. 작성자 역할은 USER/CAREGIVER다.
- **재전송**: 확정 전이가 이미 반영된 뒤 같은 쪽이 다시 확정하면 새 전이·메모를 만들지 않는다. 재전송에 메모를 실으면 원 확정에 연결된 메모와 같아야 하며(`matchesLinked`) 다르면 409 `MATCH_NOTE_CONFLICT`다. 메모 없이 재전송하는 것은 허용한다. 취소·승인·거절은 전이 자체가 멱등이 아니므로 재전송은 기존대로 409다.
- **화면**: 신청 내역(`/user/match-requests`)과 받은 신청(`/caregiver/match-requests`)의 취소·승인·거절·확정 SweetAlert2 확인창에 선택 메모(`textarea`)와 공개 범위(당사자·관리자 공개 / 관리자 전용(내부))를 두었다. 공개 메모에 연락처·상세주소·아이 민감정보를 적지 말라는 안내만 표시하고 차단하지 않는다(정책 미결). 입력이 잘못되면 대화상자 안에서 안내하고 요청하지 않는다. 메모를 비우면 본문 없이 보낸다. 행마다 "업무 기록" 링크가 있고 `/user/match-requests/{id}/work-notes`, `/caregiver/match-requests/{id}/work-notes` 페이지가 같은 타임라인 조각(`work-note-fragments :: timeline('MATCH_REQUEST', …)`)을 보여준다. 페이지는 당사자가 아니면 404이고 API가 다시 검사한다.
- **TDD 기록(체크포인트 2)**: RED `MatchRequestApiTest` 51건 중 5건 실패(`note` 본문 400, 연결 메모 없음 등) 후 구현으로 GREEN. 화면 모듈 테스트는 구현 후 작성했다(JS 모듈과 테스트를 같은 단계에서 작성). 결과는 이슈 댓글에 기록한다.
- **남은 작업**: 체크포인트 3 첨부(ICARE-50 통합 후), 4 바우처 청구·관리자 정정. 실제 브라우저·키보드·스크린리더 검수는 미검증이다.

## 체크포인트 3 — 첨부 파일 (ICARE-58)

메모는 그대로 추가 전용이며 첨부는 별도 `WorkNoteAttachment`(`gcare_work_note_attachment`, [데이터 모델](data-model.md#worknoteattachment-업무-메모-첨부--icare-58-체크포인트-3))가 `note_id`를 참조한다. 증빙(ICARE-50)·이미지 파생본(ICARE-59)의 규칙을 재사용했고 새 업로드 규칙은 만들지 않았다.

### 선택한 방식과 개발 가정

- **별도 업로드 호출**: `POST /api/work-notes/{noteId}/attachments`(multipart, 파일 1개). 메모 생성 JSON 호출에 multipart를 섞지 않아 메모의 멱등 재전송 계약을 유지했다. 화면은 메모 저장 후 파일을 한 개씩 올린다. 파일마다 별도 `Idempotency-Key`를 쓴다.
- **누가·언제**: 그 메모의 작성자 본인만, 시간 제한 없이 올릴 수 있다. 작성자가 아닌 열람자는 403 `WORK_NOTE_ATTACHMENT_AUTHOR_ONLY`, 열람 불가 메모는 404다. 한도는 메모당 3개(`WorkNoteAttachmentService.MAX_PER_NOTE`)이며 정책 확정 전 개발 가정이다. 개수 검사는 같은 메모 동시 업로드에서 엄격하지 않다(가정, 필요하면 DB 제약으로 보강).
- **형식·크기**: 증빙과 같은 설정 `gcare.credential.allowed-formats`(PDF·PNG·JPEG), `max-bytes`, `image-max-pixels`를 `CredentialFileValidation`으로 검증한다(확장자·시그니처·이미지 디코딩/픽셀 한도, 파일명 규칙). 공통 검증기를 추출하지 않고 그대로 주입해 쓰며 `CredentialFailure` 코드를 업무 메모 코드(400/413/503)로 바꾼다. 설정이 없으면 503 `WORK_NOTE_ATTACHMENT_POLICY_UNAVAILABLE`.
- **저장**: 내용과 원본 파일명을 `SensitiveFieldCipher`(AES-GCM)로 암호화하고 SHA-256·크기·판정한 media type을 함께 저장한다. 파일명·내용은 URL과 로그에 넣지 않는다. 내려받기 파일명은 `Content-Disposition` 헤더로만 전달한다.

### 검사(안티바이러스)와 공개

- 업로드 직후 같은 요청 안에서 `ClamavScanner`로 검사를 시도한다(DB 트랜잭션 밖). 통과(`AV_PASSED`)하면 QUARANTINED→CLEAN, 검출(`MALWARE_FOUND`)이면 REJECTED다.
- 스캐너 미설정·장애·만료(`SCANNER_UNAVAILABLE`), 무결성 불일치(`INTEGRITY_FAILED`), 정책 변경 등으로 검증 실패(`FILE_VALIDATION_FAILED`)는 fail closed로 QUARANTINED에 남고 화면에 "검사 대기"로 표시한다. 업로드 응답은 201이며 상태로 판단한다.
- 작성자는 `POST .../attachments/{id}/inspection`(화면의 "검사 다시 시도")으로 QUARANTINED 파일 검사를 다시 시도할 수 있다. 검사기는 동시 1건만 받으며 바쁘면 429다. CLEAN·REJECTED는 되돌릴 수 없다(409).
- CLEAN이 된 이미지는 표시용(DISPLAY)·섬네일(THUMBNAIL) 파생본을 만든다(`owner_kind=WORK_NOTE_ATTACHMENT`, 암호화 저장, 실패해도 CLEAN은 유지하고 첫 variant 요청에서 다시 생성). 파생본은 모든 이미지 업로드에 적용된다는 사용자 지시를 따른다.

### 내려받기

`GET /api/work-notes/{noteId}/attachments/{id}/content[?variant=thumbnail|display]`는 먼저 메모 단건 조회와 같은 검사(동의, 당사자·관리자, INTERNAL은 관리자와 작성자)를 통과해야 하고, 첨부가 그 메모에 속하지 않거나 열람 불가면 404다. CLEAN이 아니면 423이며, 내려줄 때 복호화 후 크기·SHA-256을 다시 확인해 불일치면 503이다. 응답은 `Cache-Control: no-store`이다.

### 화면

메모 입력 폼에 선택 파일 입력(PDF·PNG·JPG, 최대 3개)을 두었다. 타임라인에는 첨부 목록(파일명은 텍스트 노드, 용량, 검사 상태)을 보이고 CLEAN 파일만 다운로드 링크(컨텍스트 경로 포함)와 이미지 섬네일을 표시한다. 일부 파일 업로드가 실패하면 메모는 저장되었다는 안내와 실패한 파일을 SweetAlert2로 알린다. 실패한 파일은 새 메모로 다시 첨부해야 한다.

### TDD 기록 (체크포인트 3)

- RED(Java): `WorkNoteAttachmentApiTest` 7건 모두 실패(엔드포인트·테이블 없음). GREEN: 7건 통과.
- RED(JS): `tools/work-notes.test.mjs`가 새 export 부재로 로드 실패. GREEN: 14건 통과.
- 검증 항목: 암호화 저장, 작성자 전용, 열람 규칙(PUBLIC/INTERNAL/타 메모/비당사자), QUARANTINED·REJECTED 423, 스캐너 미설정 fail closed와 재검사, 멱등 재전송·키 충돌, 3개 한도, 형식·크기 검증, 이미지 파생본과 variant 규칙, 무결성 불일치.

### 미검증·남은 작업

- 실제 ClamAV·실제 브라우저 파일 선택, 키보드·스크린리더 검수, 대용량 파일의 메모리 사용, 운영 DB의 LOB 매핑은 미검증이다. 운영 스키마 마이그레이션은 미작성이다.
- 첨부 삭제·교체 API는 없다(추가 전용 정책, 보존 정책 미결).
- 체크포인트 4: 바우처 청구·관리자 정정 연결.

## 체크포인트 4 — 바우처 청구 연결 (ICARE-58 · ICARE-39)

`VOUCHER_CLAIM` 대상을 연결했다. `ADMIN_CORRECTION`은 여전히 예약만 되어 있고 400이다.

- **당사자·열람**: 청구한 이용자(역할 USER)와 관리자. 그 외 회원과 없는 청구는 404 `WORK_NOTE_SUBJECT_NOT_FOUND`다. `case_key = VOUCHER_CLAIM:{claimId}`이며 청구 타임라인은 이 건의 메모를 모두 모아 보여 준다. 청구자는 독립 메모(`stage=NOTE`)를 추가할 수 있다(개발 가정, 관리자 처리 단계의 쓰기 제한은 ICARE-40/41에서 정한다).
- **제출 연결 메모**: `POST /api/user/voucher-claims` 본문의 선택 필드 `note`(`{ "body", "visibility" }`)를 청구 헤더·명세 저장과 같은 트랜잭션에서 `appendLinked`로 기록한다. 단계 코드 `VOUCHER_CLAIM_SUBMITTED`, `linked_event_id`는 청구 ID, 작성자 역할은 USER다. 메모가 형식에 맞지 않으면 청구를 만들지 않고 400 `INVALID_VOUCHER_CLAIM_NOTE`다. `note`를 생략한 기존 호출은 그대로 동작한다.
- **재전송**: 같은 Idempotency-Key 재전송은 같은 청구를 200으로 반환하며 새 메모를 만들지 않는다. 재전송 본문의 이용내역 목록이나 메모(`matchesLinked`)가 원 제출과 다르면 409 `VOUCHER_CLAIM_KEY_CONFLICT`다.
- **화면**: `/user/voucher-claims`의 청구 폼에 선택 메모(`textarea`)와 공개 범위(본인·관리자 공개 / 관리자 전용(내부))를 두고 SweetAlert2 확인 후 `note`로 보낸다. 연락처·상세주소·아이 민감정보를 적지 말라는 안내만 표시한다. 메모 타임라인 화면은 아직 연결하지 않았으며 API(`GET /api/work-notes?subjectType=VOUCHER_CLAIM&subjectId=`)로 읽는다.
- **TDD 기록(체크포인트 4)**: RED `VoucherClaimApiTest` 14건 중 메모 관련 2건 실패(메모 `note` 무시, VOUCHER_CLAIM 타임라인 400), 기존 `WorkNoteApiTest`의 "VOUCHER_CLAIM은 예약이라 400" 검증은 `ADMIN_CORRECTION`으로 바꿨다. 구현 후 GREEN.
- **남은 작업**: `ADMIN_CORRECTION`(관리자 정정, ICARE-41 이후), 청구 메모 타임라인 화면, 관리자 처리 단계 메모. 실제 브라우저 검수는 미검증이다.
