# 돌보미 사전정보 작성본 — ICARE-11 / SFR-08

## 구현 범위

원문의 성별·생년월·자격·경력·가능 연령대·돌봄 유형·지역·활동 시간·희망시급·긴급돌봄·자기소개를 본인 Working 버퍼에 저장한다. 현재는 작성본·심사 제출 불변 revision API 체크포인트다. 격리 증빙·현재 선택·제출 파일 FK를 연결했다. 관리자 심사·승인 공개본은 아직 구현하지 않았다. 작성본은 현재 revision의 제출 여부에 따라 writeStatus=DRAFT 또는 SUBMITTED를 반환하며 입력의 writeStatus/승인/소유자 필드는 허용하지 않는다.

| 경로 | 메서드 | 계약 |
| --- | --- | --- |
| /api/caregiver/profile | GET | 본인 작성본 또는 exists=false, revision=-1 초기 상태. ETag/no-store |
| /api/caregiver/profile | PUT | JSON 전체 교체, expectedRevision 필수. 초기 생성은 -1. 200 + ETag |
| /api/caregiver/profile | DELETE | 강한 If-Match revision, 승인된 CLEAR_WORKING 설정 필요. 204 |

CAREGIVER 역할과 typed principal/authority, 최신 필수 동의, CSRF 및 안전한 오류 응답을 적용한다. 회원 ID는 인증 principal에서만 얻는다. 다른 회원 ID를 지정하는 API는 제공하지 않는다. 승인 전 작성 내용은 공개 검색 API에 연결하지 않는다.

## 입력과 저장

문자열: gender(16), birthYearMonth(0001~9999 YYYY-MM), activityTime(512), selfIntroduction(4000). 배열: qualifications, experiences, availableAgeBands, careTypes, regionCodes. 각 배열 최대 50개, 항목 최대 256자이며 null/공백/중복 항목은 거부한다. 누락 배열은 빈 배열, 누락 문자열은 null로 전체 교체한다. Unicode UTF-8 인코딩 가능 여부를 검사한다.

desiredHourlyRate는 BigDecimal로 0~999999999.99, 소수점 최대 2자리다. 이는 현재 입력 자원/정밀도 경계이며 통화·최저시급·허용시급·바우처 산식을 확정하지 않는다. emergencyCareAvailable은 nullable Boolean이다. 성별·자격·연령·지역·유형의 기관 코드 사전과 활동 시간 입력/검색용 구조는 미확정이다. 임의 코드값을 공식 자격으로 인정하거나 실제 검색에 사용하지 않는다.

DB 전용 JSON 타입을 사용하지 않는다. 표준 JPA gcare_profile_working은 member_id PK, profile_id UUID/UNIQUE, payload_enc LOB, revision @Version, updated_at으로 구성한다. 기술 원천은 검증된 외부 회원 ID이며 별도 Caregiver 역할/심사 엔티티 연계는 남아 있다. 작성본 전체를 JSON 직렬화 후 AES-GCM으로 암호화하며 암호문 AAD는 profile ID·회원 ID·profilePayload다. 직렬화 UTF-8 합계 32768bytes 초과는 400으로 거부한다. 키 실패/변조 시 503이며 평문 대체를 하지 않는다. 희망시급은 직렬화 전 trailing zero를 정규화한다.

서비스 트랜잭션과 기존 행 PESSIMISTIC_WRITE 잠금, PK/@Version을 사용한다. 동일 현재 payload의 현재/직전 revision 재시도는 revision 증가 없이 반환한다. 다른 값의 오래된 revision은 409다. 최초 생성 경쟁·DB별 잠금/격리 검증은 남아 있다.

## 삭제 정책

gcare.profile.deletion-mode=CLEAR_WORKING이 명시된 경우에만 현재 작성 payload를 null로 지운다. 미설정/다른 설정은 503이다. 삭제는 작성본만 대상으로 하며 향후 제출·심사·공개본을 자동 삭제하지 않는다. PK/revision/시각 tombstone은 유지하여 오래된 수정이 삭제된 데이터를 복원하지 못하게 한다. 삭제 후 GET은 exists=false와 현재 revision을 제공하고, 그 revision으로 새 작성본을 저장한다. 삭제 재시도는 현재/직전 revision에 대해 204다. 물리 파기·보존 기간·승인본 철회 정책은 기관 확인이 필요하다.

## 검증과 남은 작업

테스트 도구의 import 오류를 먼저 수정했다. API가 없는 상태에서 6건 모두 의도한 404로 실패함을 확인했다. 구현 후 최초 persist 전에 필수 필드를 채우도록 수정하여 6건 통과했다. 전체 교체·타인 분리·동의 철회 후 조회 차단·삭제 후 재작성 경계를 2건 추가했다.

CaregiverProfileApiTest는 실제 Spring MVC/Security/JPA와 무작위 키·합성 회원/문안·H2 메모리 DB를 사용한다. 운영 DB나 .env 접속정보는 사용하지 않는다. 현재 화면/브라우저는 검증하지 않았다. 후속 체크포인트는 운영 제출 정책 승인·심사 상태 연결·KRDS 사전정보 폼·증빙이다. ICARE-11은 In Progress다.


## 불변 심사 제출본 체크포인트

| 경로 | 메서드 | 계약 |
| --- | --- | --- |
| /api/caregiver/profile/form-policy | GET | submissionAvailable·requiredFields·clearAvailable. 정책 미설정/잘못된 항목은 제출 불가 |
| /api/caregiver/profile/submissions | POST | UUID Idempotency-Key, JSON expectedRevision. 현재 작성본 제출, 201 + Location |
| /api/caregiver/profile/submissions | GET | 본인 제출 요약 items/total/page/size. 최신 제출 번호 내림차순, 내용 미포함 |
| /api/caregiver/profile/submissions/{submissionId} | GET | 본인 제출 내용과 정책 사본. 타인은 404 |

제출에는 gcare.profile.required-fields(입력 필드명 쉼표 목록 또는 명시적 NONE)와 gcare.profile.submission-policy-version(1~64자 영문/숫자/_/-) 설정이 필요하다. 미설정/잘못된 설정은 503이다. 필수 문자열은 공백을 거부하고 필수 배열은 비어 있으면 거부한다. false Boolean과 0 시급은 입력 존재로 인정한다. 합성 테스트의 필수 설정/버전은 기관 정책이 아니다.

제출은 Working 행을 잠그고 expectedRevision을 검사한 뒤 평문 작성 내용을 새로운 제출 ID/회원/ submittedProfilePayload AAD로 다시 암호화한다. 암호문 bytes를 다른 AAD 문맥으로 복사하지 않는다. gcare_profile_revision은 Working FK, 제출 ID, 제출 순번, 원본 Working revision, 등록 키, 암호문 payload, 제출 시각, 적용 정책 버전·필수항목 사본을 가진다. 모든 컬럼은 updatable=false이고 변경 메서드·수정/삭제 API를 제공하지 않는다. Working에는 cascade 삭제를 두지 않는다.

UK(member,submissionNo), UK(member,requestKey), UK(member,sourceRevision)를 사용한다. 같은 키와 원본 revision은 작성본 수정/삭제/정책 변경 후에도 기존 제출 메타데이터를 반환한다. 다른 revision에 키를 재사용하면 409다. 같은 Working revision을 다른 키로 제출하면 PROFILE_ALREADY_SUBMITTED 409로 거부한다. 수락한 제출 키가 기록되지 않은 별칭으로 처리되는 것을 막는다. 같은 키 재시도는 201/같은 Location이며 추가 제출 행을 생성하지 않는다.

제출 이후 Working을 변경하면 DRAFT가 된다. 이전 제출 snapshot은 그대로 남는다. 삭제는 Working payload만 지우며 제출 행을 삭제하지 않는다. SUBMITTED는 제출 기록 존재를 나타내며 관리자 접수/심사 대기/승인 결과를 대신하지 않는다. 실제 심사 큐·ReviewDecision·승인 공개본 연결은 ICARE-13/14에서 구현해야 한다.

이력 page는 0~1000000, size는 1~100이며 기본 20이다. 모든 요청에 본인 역할·최신 필수 동의를 적용하고 no-store를 반환한다. 제출 상세는 본인 확인 후 복호화한다. 목록에는 프로필 개인정보·암호문·등록 키·회원 ID를 반환하지 않는다. 정책 버전/필수 목록은 제출마다 불변 사본으로 남지만 코드 사전·증빙의 적용 버전은 후속 연계가 필요하다.

추가 RED: 프로필 테스트 12건 중 제출 API 4건이 의도한 404로 실패했다. 구현 후 12건 통과, 중복키 별칭 문제를 409 기대/201 실제로 재현하여 다른 키의 동일 revision 제출을 거부하도록 수정했다. 정책 변경 후 원본 유지·암호문을 다른 제출로 옮기면 503 거부를 추가하여 프로필 14건을 검증한다. 실제 운영 DB의 잠금/동시 제출 경쟁·브라우저/운영 SSO·공단 정책·증빙·심사는 미검증이다.


## KRDS 사전정보 화면 체크포인트

/caregiver/profile과 돌보미 메뉴의 프로필·심사 링크를 연결했다. 영속성 서비스 부재는 503으로 안내하고 동작 가능한 폼을 렌더링하지 않는다. 권한·필수 동의 실패는 403이다. no-store와 공통 KRDS/CDN 리소스를 유지한다. 화면 처음에는 필드를 잠그고 본인 form-policy/작성본/최근 제출 요약을 가져온 후 활성화한다.

전체 원문 필드를 작성·수정하고 임시저장, 저장된 현재 revision의 심사 제출, 정책에 따른 작성본 삭제를 제공한다. 복수 항목은 개별 textarea와 추가/삭제 버튼을 사용하여 항목 안의 줄바꿈을 보존한다. 저장하지 않은 변경이 있으면 제출을 거부하고 임시저장을 안내한다. 새로고침은 미저장 변경의 폐기 확인을 받는다. 확인은 SweetAlert2이며 사용자 입력은 text로 표시한다.

처리 중 입력/중복 요청을 잠그고 JSON/CSRF/Idempotency-Key/If-Match를 전송한다. 저장·제출·삭제 후 live fetch로 정책·작성본·최근 제출을 다시 가져온다. 충돌과 처리 결과 불명확은 재조회 전 편집을 잠근다. 권한 실패·pagehide·htmx 정리에서 입력을 지우고 요청을 취소한다. 화면 정리 시 이 모듈이 연 대화상자의 텍스트도 지우고 닫는다. 마지막 대화상자 정리 보강은 구문/회귀 검증을 했으며 실제 BFCache 검수는 별도다. 저장소에 프로필 내용을 기록하지 않는다. BFCache 복원·실제 운영 세션 만료·실패/경쟁의 전체 브라우저 검수는 남아 있다.

현재는 가장 최근 제출 사본을 SweetAlert2로 확인할 수 있다. 전체 제출 이력의 TanStack Table·검색/필터/정렬은 아래 체크포인트에서 연결했다. 심사 결정 상태 표시는 후속 작업이다. 기록 존재(SUBMITTED)를 심사 대기/승인으로 표시하지 않는다. 사본 확인은 필드별 줄바꿈·빈값 안내·텍스트 인코딩·스크롤을 적용했다.

화면 미구현 RED: 27건 중 2건이 의도한 404로 실패했다. 연결 후 Java 73건 통과, node --test tools/*.test.mjs 27건 통과, JS 구문 검사 통과. JS 추가 7건은 필수 false/0·빈항목·중복/크기·줄바꿈·사본 텍스트를 검사한다. 전체 실제 DOM/브라우저 이벤트 회귀 테스트를 대신하지 않는다.

Orca WebKit과 합성 BrowserFixtureServer에서 임시저장·필드/복수항목 복원·제출·미저장 변경 제출 차단·작성본 삭제/입력 지움·최근 제출 사본 보존을 확인했다. 일부 조작은 DOM click/input event와 Swal.clickConfirm을 사용했다. 검사 구간 콘솔 오류는 없었다. 최초 로드 상태 안내와 사본 줄바꿈 오류를 수정한 뒤 같은 fixture에서 재로드하여 안내와 pre-wrap/11개 필드 표시를 재확인했다. 운영 DB/SSO/실제 정책·모바일/전체 키보드·증빙·심사/승인 공개는 남아 있다.


## 전체 제출 이력·서버 조회 체크포인트

/caregiver/profile/submissions와 작성 화면의 전체 제출 이력 링크를 연결했다. TanStack Table Core 8.21.3 browser UMD를 기존 고정 CDN에서 로드한다. 원본 ES module은 server manual filter/sort/pagination, 300ms 검색 debounce, 즉시 필터/정렬 재조회, 취소/sequence 검증, 로딩/빈 결과/오류/재조회 상태를 제공한다. 표는 기존 KRDS 토큰의 striped/hover·aria-sort·스크롤 영역을 사용한다. 사본은 본인 상세 API와 SweetAlert2 text로 확인한다.

GET /api/caregiver/profile/submissions에는 q(최대 64자), policyVersion(정확히 일치), sourceRevision(0 이상의 Long), sort(필드,asc|desc), page/size를 전달한다. q는 제출 ID·정책 버전의 대소문자 없는 부분 검색이며 숫자로만 된 검색어는 제출 번호의 정확한 일치만 검색하며 Long 범위를 넘으면 빈 결과를 반환한다. 개인정보가 든 암호문 payload는 검색하지 않는다. LIKE의 !/%/_를 escape하여 바인딩한다.

정렬 허용 필드는 submissionNo/sourceRevision/submittedAt/policyVersion이다. 기본 submissionNo,desc, 동률 기준은 submissionNo,desc다. 본인 조건과 검색·필터를 count/list에 똑같이 적용하고 전체 결과에서 조건/정렬을 처리한 뒤 페이지를 나눈다. 허용하지 않은 정렬·음수 revision·잘못된 정책 버전은 400이다. 심사 승인/대기/보완 상태는 실제 결정 연계 전 검색 조건으로 꾸미지 않는다.

RED는 전체 이력 페이지 404와 검색 미반영 total 2(기대 1)로 프로필 17건 중 2건 실패였다. 연결 후 전체 Java 76건/프로필 18건 통과·WAR 빌드 성공. 전체 결과 검색/필터 후 페이지·정렬·LIKE wildcard escape·정렬 whitelist·타인 이력 제외와 페이지/CDN 연결을 검사했다. 실제 운영 DB의 query plan·격리/동시 조회와 전체 브라우저 오류/경쟁/모바일/BFCache 검수는 남아 있다.


브라우저 보강: 합성 REST로 제출 3건을 생성한 뒤 Orca WebKit에서 3/2/1 기본 정렬, 1/2/3 오름차순, sourceRevision=0의 1건, 다른 정책 버전의 0건, striped 색상을 확인했다. 도중 숫자 q=2가 UUID/정책 문자열 속 숫자에도 매칭되는 문제를 발견했다. 서버 실제 조회 total=2와 결정적인 정책 버전 12 테스트로 기대 1/실제 2를 재현한 후 숫자 단독 검색을 제출 번호 일치로 수정했다. 변경 코드 적용을 위해 소유한 fixture를 종료하고 새 합성 fixture에서 q=2가 제출 번호 2 한 건을 반환하고 해당 사본 version 2를 표시함을 확인했다. 사본 pre-wrap·이미지 검토·합성 pagehide 이벤트 후 행 정리·콘솔 메시지 없음을 확인했다.

관찰 중 Orca runtime_unavailable이 발생했다. 동일 도구 세션과 탭을 재조회하여 terminal 상태/같은 런타임을 확인한 후 이어서 검증했다. Orca나 기존 사용자 미리보기는 재시작하지 않았다. 일부 동작은 DOM click/requestSubmit과 REST 합성 데이터 생성으로 수행했다. 브라우저의 다중 페이지·의도적 늦은 응답/오류·전체 키보드/모바일·실제 BFCache는 아직 검증하지 않았다.


## 제출 증빙 FK 보강

증빙 새 버전의 현재 선택·선택 변경·선택 파일 보관 삭제는 Working.evidenceRevision을 변경하여 @Version을 갱신한다. 현재 프로필 내용이 같더라도 파일 선택이 바뀌면 DRAFT로 구분되고 오래된 제출 조건은 409다. Working 삭제는 현재 선택만 지우고 증빙 버전/제출 FK를 보존한다.

제출에는 선택된 각 파일의 소유자·유형·미보관·검사 CLEAN 상태와 최신 증빙 사용 동의를 요구한다. 신규 업로드는 QUARANTINED로 시작하고 검사 CLEAN 전환(ICARE-50)을 거친 파일만 제출할 수 있다. CLEAN이 아닌 파일의 제출은 423으로 차단된다. 격리 파일이 있어도 통과하던 201을 실패 테스트로 재현·수정했다. 선택 동의만 철회한 403 기대/201 실제도 재현·수정했다. form-policy의 credentialsBlocked/credentialsConsentMissing과 submissionAvailable로 화면 안내/버튼을 일치시킨다.

심사 제출 시 gcare_profile_submission_credential에 불변 파일 버전 FK를 보존한다. 이후 새 버전 업로드·현재 선택 변경·과거 파일 보관 삭제로 제출 FK를 바꾸지 않는다. 제출 응답/상세는 credentialIds를 제공한다. 목록 요약은 파일 참조를 조회하지 않아 행별 추가 쿼리를 만들지 않는다. blob을 읽지 않고 projection/getReference로 참조를 연결한다. 적용 DB query plan/경쟁은 별도 검수다.

테스트는 합성 DB fixture의 CLEAN 상태로 FK 보존 경로를 검사했다. 실제 파일 구조/악성 검사·신뢰 결과를 검증한 것은 아니다. 증빙 유형별 필수 기준·검사 정책/이력·관리자 심사 결과와 승인 공개·운영 DB/SSO/키·변경된 증빙 안내 화면의 브라우저 검수는 남아 있다.

## 제출과 함께 남기는 업무 메모 — ICARE-58

`POST /api/caregiver/profile/submissions` 본문에 선택 필드 `note: {body, visibility}`를 보낼 수 있다. 메모는 제출본과 같은 트랜잭션에서 `subjectType=PROFILE_SUBMISSION`, `stage=PROFILE_SUBMITTED`, `linkedEventId=submissionId`로 저장되고 실패 시 제출도 롤백된다. 검증 실패는 400 `INVALID_PROFILE_SUBMISSION_NOTE`다. 같은 Idempotency-Key 재전송은 메모까지 같아야 하며 다르면 409 `PROFILE_SUBMISSION_KEY_CONFLICT`다. 본인 제출 항목 결과 화면에 업무 기록 타임라인이 있다(해당 화면이 열리는 조건에서만). 제출 화면에서 메모를 함께 입력하는 UI는 아직 없다. 상세: [업무 기록](work-notes.md).
