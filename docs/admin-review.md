# 관리자 제출 사전정보 조회 — ICARE-13

## 현재 구현

관리자 메뉴의 돌보미 심사에서 `/admin/profile-submissions`로 이동한다. 현재는 제출 사전정보의 조회 체크포인트이며 승인·보완·반려를 처리하는 화면은 아니다. 제출 상태 `SUBMITTED`를 심사 대기/승인 상태로 바꿔 표시하지 않는다.

REST 조회 API:

- `GET /api/admin/profile-submissions`: 전체 제출 사본의 메타데이터를 서버 검색·필터·정렬·페이지로 조회한다.
- `GET /api/admin/profile-submissions/{submissionId}`: 해당 불변 제출 사본과 연결 증빙 메타데이터를 조회한다.

Spring Security 경로 검사와 서비스의 typed `ADMIN` 역할 검사를 모두 적용한다. 비회원 API는 401, 돌보미 등 다른 역할은 403이다. UUID 형식 오류는 400, 없는 제출은 404다. 모든 응답은 `Cache-Control: no-store`이며 등록·수정·삭제 API를 제공하지 않는다. 관리자 조회에 다른 회원의 로그인 세션이나 동의 토큰을 대입하지 않는다.

## 목록 계약

`items`, `total`, `page`, `size`를 반환한다. 각 항목은 submissionId/memberId/submissionNo/sourceRevision/policyVersion/submittedAt/submissionStatus만 포함한다. 목록은 Criteria scalar projection으로 조회하며 암호화 프로필 본문·이름·생년월·증빙 내용·파일명·해시·등록 요청 키를 반환하거나 복호화하지 않는다. count/list에 동일 조건을 적용하고 페이지 분할 전에 검색·정렬한다.

| 조건 | 계약 |
| --- | --- |
| q | 최대 64자. 회원 ID·제출 ID·제출 기준 버전의 대소문자 없는 부분 검색. LIKE `!`, `%`, `_`는 문자 그대로 처리 |
| memberId | 최대 255자, 회원 ID 정확 일치 |
| policyVersion | 최대 64자 영문/숫자/underscore/hyphen, 정확 일치 |
| submittedFrom | YYYY-MM-DD, UTC 00:00 포함 |
| submittedBefore | YYYY-MM-DD, UTC 00:00 미포함. 시작일보다 뒤여야 함 |
| sort | memberId/submissionNo/sourceRevision/submittedAt/policyVersion 및 asc/desc. 기본 submittedAt,desc, 동률 submissionId,asc |
| page/size | page 0~1000000, size 1~100. 기본 0/20 |

날짜 필터의 UTC 경계는 화면에 명시한다. 발주기관의 업무 시간대·등록 기간 기산점 정책을 확정한 것으로 간주하지 않는다. 이름·생년월 필터는 아직 제공하지 않으며 비밀 필드를 검색 URL에 전달하지 않는다.

## 제출 사본과 증빙

상세는 현재 작성본을 읽지 않고 제출 ID·소유자·필드 AAD로 저장된 불변 제출 본문을 복호화한다. 이후 작성본 수정과 제출 기준 변경이 과거 제출 내용을 바꾸지 않는다. 원래 제출에 연결된 파일 ID/유형/버전/파일명/형식/용량과 현재 검사 상태·보관 시각을 반환한다. 새 파일이나 현재 선택 포인터로 과거 제출 증빙을 대체하지 않는다.

증빙 조회는 제출 FK·회원 소유자가 일치하는 projection을 사용한다. 파일 원문 LOB·해시·등록 요청 키는 조회 결과에 포함하지 않는다. 보관된 과거 파일 버전도 메타데이터를 확인할 수 있으며 보관·격리 상태를 숨기지 않는다. 다른 회원 파일이 잘못 연결된 경우 상세는 503으로 거절한다. 이 경로는 증빙 다운로드를 제공하지 않는다.

기존 제출 이력 TanStack Table Core/고정 CDN/원본 ES module을 재사용한다. 검색 debounce·조건 변경 live fetch·서버 페이지·정렬·KRDS striped/hover·aria-sort·스크롤 영역·로딩/빈 결과/오류/재조회·요청 취소/sequence 검사를 제공한다. 사본은 SweetAlert2의 text로 표시하여 입력 HTML을 실행하지 않는다. 이탈 정리에서 표·요청·이벤트·소유 대화상자 본문을 정리한다.

## 검증과 남은 범위

RED: 관리자 API/페이지가 없어 추가한 4개 테스트에서 기대 200/400 대신 404를 확인했다. GREEN 후 연결 증빙/잘못된 소유자 연결 거부 검증을 추가했다. 합성 H2/MVC/Security/JPA 테스트에서 전체 회원 필터·페이지·UTC 기간 경계·LIKE escape·정렬 whitelist·typed 서비스 역할·불변 사본·손상된 본문이 목록 조회를 막지 않음·연결/보관 증빙 메타데이터·원문 비노출을 확인했다.

최신 전체 JDK8 `./mvnw -B clean verify`: Java 110건, 실패/오류/스킵 0, WAR 성공. `node --test tools/*.test.mjs`: JS 34건 통과. 새 3개 JS 검증은 관리자 사본 텍스트/빈 증빙/다른 화면에서 초기화하지 않음을 확인한다. 운영 DB/JNDI·SSO·전체 접근성·부하·실제 이탈/BFCache·늦은 응답 경쟁은 별도 검수 대상이다.

Orca WebKit 브라우저에서 합성 제출 23건의 첫 페이지 20건·다음 페이지 3건, 회원 ID 필터 1건과 첫 페이지 복귀, UTC 제출 기간 필터 10건, 입력 이벤트/debounce 이후 `v2` 검색 1건, 회원 ID ascending aria-sort를 확인했다. 사본의 `<literal>` 문자열은 SweetAlert2 text로 표시됐고 HTML 노드로 생성되지 않았다. 초기 표의 짝수 행 배경은 rgb(244,245,246), 문서 가로 넘침은 없었으며 확인 구간 콘솔 메시지는 없었다. 화면 이미지도 검토했다.

일부 버튼은 DOM click/requestSubmit, 검색은 input 이벤트, 확인은 Swal.clickConfirm으로 실행했다. 물리 마우스/키보드 전체 검수를 뜻하지 않는다. 공통 모듈을 사용하는 돌보미 본인 이력에서도 총 22건/첫 페이지 20건, 기존 5개 열·제출 번호 기본 정렬·작성본 버전 필터가 유지됨을 확인했다. 현재 browser fixture는 MockMvc HTTP bridge로 운영 인증 검수를 대신하지 않는다.

재현은 [브라우저 도구](browser-verification.md)의 실행 명령에 `-Dexec.args=--seed-profiles`를 추가하고 출력 origin의 `/gcare/admin/profile-submissions`를 연다. `--seed-credentials` 검증과 별도로 실행한다. 합성 문안·회원·정책·암호화 키/H2만 사용하며 실제 회원/운영 DB/`.env`를 사용하지 않는다.

위 조회 체크포인트 당시 항목별 결정/사유/심사자/시각/유효기간은 남아 있었다. 후속 API는 아래에 기록한다. 이름·생년월 검색, 재직 직종·퇴직종류 연계, 심사큐 상태·재제출 CTA, 승인 공개본·검색 자격, 결과 알림/발송 이벤트는 남아 있다. 승인 권한 세분화·필수 심사 집합·기존 플랫폼/공개/만료/발송 명세를 확인해 후속 구현에 연결한다. ICARE-13은 In Progress를 유지한다.

## 항목별 결정·불변 이력 API 체크포인트

ReviewDecision에 정확한 제출 사본·ReviewCategoryPublication·증빙 버전·직전 결정의 JPA FK를 연결했다. 결정 UUID PK와 `(submission_id, item_key, decision_no)` unique를 사용한다. item_key는 기준 사본 ID와 PROFILE 또는 파일 ID의 조합으로 nullable unique의 DB별 차이에 의존하지 않는다. 모든 결정 필드는 updatable=false이고 수정/삭제 API는 없다. 새 판단은 과거 기록을 덮어쓰지 않고 append한다.

기본 경로는 `/api/admin/profile-submissions/{submissionId}/decisions`다.

| 메서드/경로 | 계약 |
| --- | --- |
| GET `/policy` | decisionAvailable·policyVersion·approvalValidityMode. 미설정/잘못된 정책은 false/null |
| PUT `/{decisionId}` | 클라이언트 UUID로 불변 결정 생성. 최초 201/Location, 동일 요청 재전송 200 |
| GET `/{decisionId}` | 정확한 결정과 사유. 다른 제출본의 ID는 404 |
| GET 기본 경로 | 서버 검색/필터/정렬/전체 페이지. 사유·프로필·파일 본문 제외 |

JSON 입력은 categoryCode·categoryPublicationId·credentialId·expectedPreviousDecisionId·result·reason·policyVersion·validFrom·validTo다. reviewerMemberId·decidedAt·decisionNo는 서버가 지정한다. result는 APPROVE/SUPPLEMENT/REJECT, 사유는 공백만 있는 값/잘못된 UTF-8/불필요한 제어 문자를 거절하고 4000자까지 허용한다. 사유는 AES-GCM으로 저장하며 AAD는 결정 ID·제출 회원 ID·reviewDecisionReason이다. 사유를 URL/검색 조건/목록에 넣지 않는다.

PROFILE은 credentialId를 비우고 CREDENTIAL은 해당 제출본에 연결된 동일 회원의 정확한 파일 ID를 요구한다. 현재 API는 제출본 안에서 심사하는 구현 경계이며 독립 증빙 심사나 공단의 묶음 정책을 확정하지 않는다. OTHER와 알 수 없는 기준 종류는 503이다. 이름/종류는 당시 기준 사본에서 읽으며 현재 정의 변경으로 과거 결과를 다시 쓰지 않는다.

### 명시적 정책·보호

- `gcare.review.decision-policy-version`: 승인된 심사 명세 참조 버전. 기본값 없음. 요청 버전 불일치는 409.
- `gcare.review.decision-authority=ROLE_ADMIN`: 기관이 해당 역할에 항목별 심사를 허용한 경우에만 설정한다. 기본값 없음. 다른/없는 설정에서는 처리·재전송 모두 503이다. 실제 기관 승인/SSO 연계를 검증하는 설정은 아니다.
- `gcare.review.approval-validity-mode`: EXPLICIT_RANGE 또는 NO_EXPIRY를 명시한다. EXPLICIT_RANGE의 APPROVE는 YYYY-MM-DD 시작/종료 쌍과 시작≤종료를 요구한다. NO_EXPIRY는 날짜를 모두 비운다. 보완/반려는 승인 날짜를 받지 않는다. 자동 기간/영업일/만료 정책은 계산하지 않는다.

typed ADMIN을 서비스에서 다시 검사하고 역할·CSRF·JSON consumes/produces·unknown field 거절·no-store를 유지한다. 같은 결정 ID에 다른 제출본/심사자/입력은 409다. 동일 요청은 현재 심사 정책 버전 변경 후에도 당시 사본을 반환하되 권한 설정은 계속 확인한다. 정책 미설정은 새 기록 503이며 조회 API는 계속 읽기 전용으로 제공한다.

제출의 모든 증빙 FK가 같은 회원인지 확인하며 타 회원 참조는 503, 미제출 파일은 404다. PROFILE 승인은 연결된 모든 증빙, CREDENTIAL 승인은 대상 증빙이 미보관/CLEAN이어야 한다. 격리/악성/보관 증빙의 승인은 423이다. 격리 상태의 보완/반려 기록은 가능하고 파일 본문/다운로드를 공개하지 않는다. CLEAN 전환은 ICARE-50의 검사 흐름이 부여한다. 합성 환경의 검사 결과가 실제 악성 검사 품질을 보증하지는 않으므로 운영 검사기·격리 해제 절차 검수는 남아 있다.

제출 행 PESSIMISTIC_WRITE 후 파일 ID 순서로 잠그고 최신 결정을 다시 읽는다. 최초 expectedPreviousDecisionId=null, 후속은 해당 기준/파일의 최신 결정 ID가 정확히 일치해야 한다. 오래된 값은 409다. 기록은 한 트랜잭션이며 실패 시 롤백하고 제출/기준 사본을 변경하지 않는다. 운영 DB 잠금/격리 수준·다중 인스턴스 검수는 별도다.

목록은 q(결정 ID/기준 코드/심사자 ID escaped LIKE), result, categoryCode 필터와 decisionNo/decidedAt/result/reviewerMemberId asc/desc, page 0~1000000/size 1~100을 지원한다. scalar projection으로 사유/프로필/파일 LOB를 읽거나 복호화하지 않으며 count와 같은 조건을 사용한다. 사유 손상 시에도 목록은 조회되고 상세/재전송은 503이다.

### 검증·후속 작업

RED는 미구현 경로 404였다. 테스트 fixture의 파일 버전 충돌/외부 회원 동의 누락을 수정했다. 추가 RED에서 알 수 없는 기준 종류가 기대 503 대신 201로 기록되는 오류를 재현·차단했다. 정책 조회 RED는 미구현 경로가 UUID로 해석되어 400을 반환하는 것이었다.

추가 API 7건에서 FK·당시 정의 보존·암호화 사유·재전송/정책 변경·입력/직전 결정 충돌·전체 검색/필터/페이지·다른 제출본/UUID·역할/CSRF/unknown field/Accept·날짜/정책/대상을 확인했다. 합성 증빙의 미제출/격리/보관/타 회원과 보완/반려·CREDENTIAL 승인 연결도 확인했다. CLEAN은 테스트 JDBC로만 만든 상태이며 실제 안전 검수의 증거가 아니다. 동시 동일 요청은 201/200와 기록 1건, 동시 다른 후속 요청은 201/409와 기록 2건이었다. 합성 DB 제약 실패의 append 롤백·사유 변조 시 목록 유지/상세 및 재전송 503을 확인했다.

최신 JDK8 `./mvnw -B clean verify` Java 134건 실패/오류/스킵 0·WAR 성공, `node --test tools/*.test.mjs` 기존 JS 43건 통과. 합성 H2/MVC/Security/JPA 검증이며 새 심사 화면/브라우저·운영 SSO/DB/기관 권한·실제 엔진 검수는 아니다. 정책은 테스트에서만 설정했고 `.env`·운영 DB·스키마를 사용/변경하지 않았다.

위 API 체크포인트 다음 작업이었던 KRDS 항목별 폼·TanStack 결정 이력은 아래에 기록한다. 제출 목록은 읽기 전용이며 별도 처리 화면으로 이동한다. 필수 심사 집합/결과 집계·승인 공개본/검색 자격·보완 재제출 CTA·만료·발송과 재직 직종/퇴직종류·이름/생년월 검색은 남아 있다. 항목 APPROVE만으로 회원을 승인하거나 검색/개인정보 공개 권한을 부여하지 않는다.

## 항목별 처리 화면·결정 이력

관리자 제출 목록의 항목별 심사 링크에서 `/admin/profile-submissions/{submissionId}/review`로 이동한다. 페이지는 typed ADMIN·no-store·제출 ID/존재 검사를 수행한다. 제출 사전정보/연결 증빙을 텍스트로 읽고 기준 목록에서 확인한 코드를 입력하여 정확한 불변 기준 사본을 불러온다. PROFILE 또는 제출에 연결된 CREDENTIAL을 선택하고 승인/보완/반려·사유·정책에 따른 날짜를 입력한다. 정책이 미설정이면 읽기만 가능하며 기록은 잠긴다. 기준/증빙 교체 전에 미저장 입력의 폐기를 Swal로 확인하고 취소하면 원래 기준/증빙·입력을 유지한다.

기존 profile-history 모듈을 확장해 TanStack 결정 이력을 제공한다. q/result/categoryCode·서버 정렬/전체 페이지·debounce·abort/sequence·live fetch·striped/hover·aria-sort·모바일 가로 스크롤을 재사용한다. 사본은 상세 GET 후 Swal text로 사유/기준 사본/심사자/기간을 표시한다. 기준 코드/당시 이름/증빙/판단/심사자/날짜/시각을 표에 표시하며 원래 제출 목록/본인 제출 이력도 유지한다.

정확한 직전 결정을 조회하기 위해 목록 API에 optional categoryPublicationId/credentialId UUID 필터를 추가했다. 미지정은 전체, 형식 오류는 400이며 기존 제출 경로/ADMIN 보호를 유지한다. 폼은 정확한 기준 사본/증빙 필터로 decisionNo descending·size1을 조회한다. 첫 증빙은 직전 결정을 읽기 전에 선택 가능하고 판단 입력은 선택 후 조회가 완료되어야 활성화된다. 저장 직전에 정책 버전/기간 모드·직전 결정이 같은지 재확인한다. 확인창은 당시 기준/대상/판단/사유/기간/정책을 보여 주고 확인 후에만 UUID·CSRF·JSON PUT을 보낸다. 다른 결정이 확인창 뒤 저장되는 경우도 서버 409로 거절한다.

저장 후 입력을 비우고 정책/직전 결정·현재 이력 조건을 다시 조회한다. 성공 후 조회 실패는 저장 완료와 재조회 필요를 따로 안내하고 추가 처리를 잠근다. 결과 불명확/충돌도 재조회 전에 기록을 잠근다. 취소·결과·오류의 초점을 직접 복원하고 상세 확인과 처리 확인의 대화상자 경쟁을 막는다. 401/403이면 사본/사유/증빙 목록/표/소유 대화상자를 지우고 입력을 잠근다. pagehide/htmx 정리는 요청·이벤트·민감 표시를 정리하고 남은 컨트롤을 잠근다. 기존 pageshow.persisted 서버 reload 규칙을 사용하며 실제 BFCache 전체 검수는 별도다.

RED는 페이지 404·새 UUID 필터 미적용으로 기대0/실제2·잘못된 UUID 필터 기대400/실제200이었다. JS는 유효 입력을 허용하지 않는 초기 조건, 처리 중 disabled 날짜가 JSON에서 사라지는 오류를 재현했다. 브라우저에서는 첫 증빙을 선택하기 전에 선택 상자가 잠기는 문제와 기준 교체 취소 뒤 코드가 복원되지 않는 문제를 재현·수정했다.

Orca WebKit 합성 fixture 결과:

- 미설정 정책에서 제출 사본/빈 이력을 읽고 저장 잠금/준비 중 안내를 확인했다.
- 적용된 PROFILE 기준의 직전 결정23을 읽고 명시적 날짜·literal 사유를 입력했다. 저장 취소 뒤 기록23·입력·저장 버튼 초점 유지, 확인 후 201·결정24/APPROVE·사유/기간 보존·입력 초기화·이력23→24 live fetch를 확인했다. 제출 상태는 SUBMITTED로 유지됐다.
- 이력 첫20/다음4·페이지 복귀·APPROVE 필터1·상세 사본의 사유/기간/정책/직전 ID·literal 노드0을 확인했다. 문서 가로 넘침은 없었고 확인 구간 콘솔 메시지는 없었다.
- 확인창 뒤 합성 외부 결정201/결정25를 저장한 뒤 원래 확인을 진행하면409·추가 기록 없음/총25·판단/저장 잠금·사유 제거·오류 초점이었다.
- 첫 증빙 선택 가능/판단 잠금 후 실제 Orca select로 격리 증빙을 선택했다. 승인 입력은 잠기고 반려로 바꾸면 날짜가 비워지며 반려201/정확한 파일 FK·이력1을 확인했다.
- 다음 반려201 뒤 정책 GET 하나에만 fetch wrapper로503을 주입하여 완료 안내/추가 처리 잠금·실제 이력2를 확인했다. 새 문서에서 이력 GET403을 주입하면 사본/사유/증빙/표와 열린 사본 대화상자가 비워졌다. wrapper는 복원했다. 실제 서버 장애/운영 권한 변경 시험이 아니다.
- 기준 교체 취소 후 기존 browser-profile 코드/사유/저장 가능 상태·원래 버튼 초점 복귀를 확인했다. 확인창을 연 뒤 pagehide.persisted를 주입하고 늦은 확인을 실행하면 사본/사유/표/대화상자 내용이 비워지고 모든 컨트롤이 잠겼으며 실제 기록2건은 늘지 않았다. 실제 BFCache 복귀 검수는 아니다. 최종 폼 화면 이미지도 확인했다.

재현은 BrowserFixtureServer에 `--seed-profiles --enable-review-decisions --seed-review-decisions`를 전달한다. 출력 REVIEW_SUBMISSION_ID/REVIEW_FILE_SUBMISSION_ID의 처리 페이지를 연다. 승인 정책/권한/기간과 기준/회원/파일은 테스트 전용이다. 증빙 FK 하나는 제출 후 재격리를 모사하려고 fixture JDBC로 연결했고 실제 제품의 제출/격리 해제 흐름으로 표현하지 않는다. MockMvc HTTP bridge·무작위 H2·합성 인증/문안/키이며 `.env`/운영 DB를 사용하지 않았다. 조작은 Orca select와 DOM input/change/click/requestSubmit·Swal API·screenshot을 포함하며 전체 물리 키보드/스크린리더/모바일/실제 SSO 검수는 아니다.

최신 Java 135건 실패/오류/스킵0·WAR, JS50건·원본 모듈 구문 검사 통과. 새 페이지1건·JS 조건7건과 기존 API UUID 필터 검증을 포함한다. WAR의 새 템플릿·review-decisions/profile-history/app 원본 모듈 byte 일치와 H2/fixture/테스트 제외를 확인했다. 결과 집계·필수 기준·기존 승인 영향·승인 공개/검색·보완 재제출/만료/발송·기존 플랫폼 연계·운영 DB/권한 검수는 남아 있으므로 In Progress를 유지한다.

## 돌보미 본인 항목 결과 조회

본인 제출 이력의 항목 결과 링크에서 `/caregiver/profile/submissions/{submissionId}/review-results`로 이동한다. typed CAREGIVER·본인 제출 소유권·최신 필수 동의를 서비스에서 확인한다. ADMIN 역할만으로는 이 경계에 접근하거나 다른 회원을 대신하지 못한다. 다른 회원/없는 제출 ID는 모두404다. GET 정책/목록/상세만 제공하며 POST/PUT/DELETE는405이고 원본 제출·결정은 변경하지 않는다.

API 기본 경로는 `/api/caregiver/profile/submissions/{submissionId}/review-results`다. GET `/policy`는 resultsAvailable/policyVersion/reasonAvailable를 제공하고 GET `/{decisionId}`는 정확한 본인 제출의 결과 메타데이터와 current 여부를 반환한다. 기본 GET은 page/size·q(기준 코드/당시 이름/결정 ID)·result·categoryCode·sort(decisionNo/decidedAt/result asc/desc)·view(CURRENT/HISTORY)를 지원한다. 형식 오류는400, 상세/제출이 없거나 타인이면404, 동의/역할 부족은403이다. no-store/JSON produces를 유지한다.

`gcare.review.owner-results-policy-version`에 승인된 본인 결과 메타데이터 공개 명세 버전을 설정해야 한다. 기본값은 없다. 미설정/잘못된 형식은 정책 조회 false/null, 목록/상세/페이지503이다. 적용 범위는 본인 제출의 기준 코드/당시 이름/대상·파일 유형/버전·결과/기간/시각이며 실제 기관 승인 여부를 구현이 검증하는 값은 아니다. 운영 명세·권한을 승인받은 뒤에만 활성화한다. 이는 검색/상세 공개 프로필이나 제3자 배지의 공개 정책과 구분한다.

관리자 내부 reason·reviewerMemberId·previousDecisionId·심사 처리 정책 버전·프로필/파일 본문/파일명·암호문은 조회하지 않거나 반환하지 않는다. 심사자 ID 검색/정렬도 허용하지 않아 숨긴 필드를 검색 결과로 추론하지 못하게 한다. 현재 reasonAvailable=false이며 사용자에게 판단 사유 그대로 공개/별도 안내문 사용 여부를 질문했다. 답변 전까지 내부 사유를 노출하지 않는다. 사유 공개/보완 안내 내용 연결은 완료하지 않았다.

CURRENT는 정확한 제출/기준 사본/파일(item_key)마다 더 높은 decision_no가 존재하지 않는 기록을 NOT EXISTS로 선택한다. 결과 필터와 무관하게 최신 여부를 검사하므로 APPROVE 뒤 SUPPLEMENT/REJECT가 있으면 현재 승인 필터에 과거 승인이 나타나지 않는다. HISTORY는 과거 판단을 그대로 제공하고 상세 current=false를 표시한다. 현재 항목 판단이나 기록된 승인 기간은 회원 승인/현재 활동 자격을 의미하지 않으며 필수 항목 집계/공개/만료 처리는 남아 있다.

존재/소유권·참조 검사와 목록/상세는 scalar query를 사용하여 개인 프로필/내부 사유 LOB를 읽거나 복호화하지 않는다. 조회 전에 제출의 모든 결정에 대해 PROFILE/증빙 대상 일치·정확한 제출 연결·동일 회원 파일을 검사한다. 잘못된 대상/미제출/타 회원 파일 참조는503으로 차단하며 일부 잘못된 행을 숨긴 채 완전한 결과처럼 표시하지 않는다.

기존 TanStack/profile-history를 재사용해 CURRENT/HISTORY·검색/필터·서버 정렬/전체 페이지·debounce/abort/sequence·striped/hover·상태/재조회·Swal 상세를 제공한다. 심사자 열은 없으며 대상 증빙은 유형/버전으로 표시한다. CURRENT의 보완/반려에만 작성본 수정 또는 증빙 확인·수정 링크를 제공한다. 현재 작성본/증빙 관리 화면에서 사용자가 확인하고 수정·제출하며 과거 제출본을 자동으로 불러와 덮어쓰거나 자동 제출하지 않는다. HISTORY에는 수정 CTA를 표시하지 않는다. 기존 권한 변경/이탈 정리·pageshow.persisted reload를 유지한다.

검증: API RED는 경로404였다. 페이지 RED는 기대503/실제404, JS 사본 RED는 최신/과거 설명 부재였다. 추가 API5·페이지1/JS2건에서 최신 선택 후 필터·과거 승인·페이지·LIKE escape·소유권/ADMIN 우회 금지·필수 동의 철회·미설정 정책·read-only·허용 검색 필드와 대상/미제출/타 회원 FK 손상을 확인했다. 내부 사유/프로필 암호문 손상에도 메타데이터 조회가 유지되고 잘못된 증빙 참조는503인 것을 확인했다. 실제 운영 DB/SSO/공개 명세 검수는 아니다.

Orca WebKit 합성 fixture에서 미설정 정책의 페이지/목록503·표 미표시, 설정 후 현재 반려1·작성본 수정 링크, 현재 승인 필터0/과거 승인1·과거 판단 상세/기간·사유/심사자 제외·HISTORY 수정 링크0을 확인했다. 전체 이력23의 첫20/다음3과 심사자 ID 검색0을 확인했다. 합성 CREDENTIAL 반려를 실제 관리자 API로 준비한 뒤 본인 결과의 유형/파일 버전·증빙 관리 링크와 내부 사유 미노출을 확인했다. fixture는 경로별 합성 역할을 사용하므로 브라우저의 실제 SSO 역할 격리 증거로 표현하지 않는다. 이력 GET403을 주입하면 결과 행이 비워지고 조회 컨트롤이 잠겼으며 fetch wrapper는 복원했다. 실제 운영 권한 변경 시험은 아니다. 최종 열 이름·문서 가로 넘침 없음·화면 이미지·확인 구간 콘솔 메시지0을 확인했다.

재현은 `--seed-profiles --enable-review-decisions --seed-review-decisions --enable-owner-review-results`다. 미설정 확인에는 마지막 옵션을 생략한다. 모두 합성 회원/문안/기준/결정/파일·무작위 H2/키·MockMvc HTTP bridge이며 `.env`/운영 DB를 사용하지 않는다. 첫 과거 기록은 승인, 최신은 반려로 준비한다. 조작은 DOM input/change/click/requestSubmit·Swal API·screenshot을 포함하고 전체 물리 키보드/스크린리더/모바일/BFCache 검수는 아니다.

최신 JDK8 clean verify Java141건 실패/오류/스킵0·WAR, 기존/추가 JS52건·모듈 구문 검사 통과. 본인 결과 사유 공개·상세 보완 안내·필수 기준/회원 승인 집계·공개 검색/배지·만료/발송·재직 직종/퇴직종류·이름/생년월·실제 운영 정책/DB/SSO 검수는 남아 있으며 ICARE-13은 In Progress를 유지한다.

## 승인 만료자 조회 — ICARE-15 A

`GET /api/admin/review-expiries`로 현재 항목 승인(`APPROVE` + `validTo` 존재)의 만료일 범위 조회를 제공한다. 최신 decision만 집계하며 덮어쓴 과거 승인은 제외한다. 이름·생년월 회원 디렉터리 검색은 회원 디렉터리가 없어 포함하지 않는다. 관리자 화면은 `/admin/review-expiries`이며 관리자 메뉴 '심사 만료자'에 연결되어 있다.

### 만료 안내·D-day (ICARE-15 B)

- **D-day**: 각 행에 `daysUntilExpiry`(Asia/Seoul 달력 기준 `validTo - 오늘`, 만료 후는 음수)를 반환하고 화면에 `D-n`/`D-day`/`D+n`으로 표시한다. `sort=daysUntilExpiry,asc|desc`는 `validTo` 정렬과 같다. `expiryStatus`도 같은 Asia/Seoul 오늘로 판정한다.
- **안내 기록**: `POST /api/admin/review-expiries/notices`(ADMIN, CSRF)가 선택한 돌보미·만료일마다 `REVIEW_EXPIRY_NOTICE` 업무 이벤트를 아웃박스로 남긴다(수신자 돌보미, 알림톡 후 SMS 대체 등 발송 경로는 ICARE-42 파이프라인). 대상이 현재(최신 decision) 승인이며 `validTo`가 일치하는지 서버가 확인하고, 아니면 `NOT_CURRENT`로 건너뛴다.
- **중복 차단 (개발 가정)**: 업무 키는 `REVIEW_EXPIRY_NOTICE:{memberId}:{validTo}`이고 유니크다. 같은 만료일에는 안내를 한 번만 기록하고 이후 요청은 `ALREADY_NOTIFIED`로 건너뛰므로 재제출·재시도가 중복을 만들지 않는다. 별도 시간 기반 쿨다운은 두지 않으며, 재승인으로 만료일이 바뀌면 새 키로 다시 안내할 수 있다. 발송 실패 재시도는 발송 이력(dispatch)의 재시도가 맡고 안내를 새로 만들지 않는다. 동시 요청이 겹치면 유니크 위반을 409 `REVIEW_EXPIRY_NOTICE_CONFLICT`로 돌려준다.
- **안내 상태**: `noticeStatus`는 이벤트·dispatch에서 계산한다. `NONE`(이벤트 없음), `NOTIFIED`(`SENT` 또는 `DEMO_SENT` dispatch 존재), `FAILED`(발송 성공 없이 `FAILED`/`GIVEN_UP` 존재), `PENDING`(그 외 발송 대기). `noticeStatus` 필터를 제공한다.
- **데모 미리보기**: 응답의 `notificationPreviews`는 새로 기록한 안내가 있고 발송기가 데모일 때 1건(내용이 같아 배치 대표)이며, 화면은 SweetAlert2 확인 뒤 `showDemoNotification`으로 보여준다.
- **검색·요청 제한**: 만료된 돌보미는 `CaregiverApprovalService`가 승인으로 보지 않아 돌보미 검색과 신규 요청 대상에서 제외된다(`MatchRequestApiTest`의 만료 돌보미 요청 거절, `ReviewExpiryApiTest`의 `expiredDaysAreNegativeAndExpiredCaregiverIsNoLongerApproved`가 검증).
- **제외·잔여**: 자동(예약) 만료 안내는 스케줄러가 없어 구현하지 않았다. 안내를 기록한 관리자 식별은 이벤트에 남지 않는다(필요 시 후속). 이름·생년월 검색은 회원 디렉터리 구현 후 연결한다.

TDD: `ReviewExpiryApiTest` RED는 경로 404, GREEN은 범위·q·supersede 제외·비ADMIN 403·미인증 401·필수 필터 누락 400을 확인했다. 로그 `/tmp/gcare-review-expiry-red.log`, `/tmp/gcare-review-expiry-green.log`.

## 항목별 심사 변경 이벤트 — ICARE-42 연계

새 결정 저장에 NotificationEvent를 같은 트랜잭션으로 연결했다. 정확한 결정 FK/업무 키/제출 회원 참조를 보존하고 재전송 중복·동시 요청·이벤트 저장 실패의 심사 롤백을 처리한다. 이전 이벤트가 없는 과거 결정을 재전송한다고 알림 이벤트를 소급 생성하지 않는다. 이는 발송 완료가 아니며 승인 템플릿/연락처/업체를 추측하거나 회원 승인으로 통지하지 않는다. 메타데이터 관리자 API·검증·후속 Dispatch/Attempt 계약은 [발송 데이터 모델](data-model.md#notificationevent-구현된-업무-변경-이벤트)을 따른다. 실제 발송은 아직 연결하지 않았다.

## 결정과 함께 남기는 업무 메모 — ICARE-58

`PUT /api/admin/profile-submissions/{submissionId}/decisions/{decisionId}` 본문에 선택 필드 `note: {body, visibility}`를 보낼 수 있다. 메모는 결정·알림 이벤트와 같은 트랜잭션에서 `subjectType=REVIEW_DECISION`, `stage=REVIEW_{result}`, `linkedEventId=decisionId`로 저장되며 메모 저장 실패 시 결정도 롤백된다. 메모 검증 실패는 400 `INVALID_REVIEW_DECISION_NOTE`이고 결정을 쓰지 않는다. 같은 결정 ID 재전송은 메모(없음 포함)까지 같아야 200이며 다르면 409 `REVIEW_DECISION_KEY_CONFLICT`다. `note`가 없는 기존 요청은 그대로 동작한다. 심사 화면 하단에 제출 건 업무 기록 타임라인이 있다. 심사 편집기에서 결정과 함께 메모를 입력하는 UI는 아직 없다. 상세: [업무 기록](work-notes.md).
