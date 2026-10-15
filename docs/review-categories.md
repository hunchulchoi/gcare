# 심사 카테고리 초안 — ICARE-14

## 구현 범위

관리자가 심사 카테고리 초안을 생성·수정·조회·보관 삭제하는 JPA/REST API와 불변 변경 이력을 추가했다. 기준의 이름과 대상 종류는 관리자 입력으로 제공하며 승인된 기본 카테고리를 임의로 생성하지 않는다. 초기 상태는 DRAFT/active=false다. 적용 중(APPLIED/active=true) 기준은 현재 API에서 수정·삭제하지 못한다. 보관된 기준은 복원하거나 같은 코드를 재사용하지 않는다.

현재는 초안 관리/변경 이력 화면과 정책 설정에 따른 기준 적용 API·버튼·적용 사본 확인을 연결했다. 실제 심사 참조·재심사·공개 뱃지/범위는 후속 범위다. 기준 적용이 기존 승인에 미치는 영향과 필수 심사항목 정책을 확정해야 한다. ICARE-14는 In Progress다.

## REST 계약

모든 경로는 `/api/admin/review-categories` 아래다. Spring Security 경로 검사와 서비스의 typed ADMIN 검사를 적용한다. 비회원 401, 다른 역할 403이다. 목록·상세·변경 이력과 쓰기 응답은 no-store이며 쓰기는 CSRF를 요구한다. 관리자 ID는 인증 principal에서 가져오고 요청 본문으로 받지 않는다. 매핑에서 JSON produces를 명시하여 지원하지 않는 응답 형식은 406으로 거절하고 저장을 실행하지 않는다.

| 메서드/경로 | 계약 |
| --- | --- |
| GET `/` | 목록, 기본 DRAFT. 서버 검색·종류/상태 필터·정렬·페이지 |
| GET `/{code}` | 현재 정의/보관 상태와 revision, strong ETag |
| PUT `/{code}` | JSON name/targetKind/expectedRevision. 새 코드·revision=-1이면 201/Location/ETag. 수정과 동일 요청 재전송은 200/ETag |
| DELETE `/{code}` | strong If-Match revision. 초안을 보관하고 원래 정의·이력은 유지. 204 |
| GET `/{code}/history` | 해당 코드의 불변 변경 이력, 서버 검색·결정 종류/상태 필터·정렬·페이지 |

`code`는 1~64자 영문/숫자/underscore/hyphen의 기술 식별자이며 생성 후 바꾸지 않는다. name은 공백만/앞뒤 공백/제어문자/잘못된 UTF-8을 거절하며 최대 128자다. targetKind는 PROFILE/CREDENTIAL/OTHER 태그를 저장하지만 OTHER의 실제 심사 동작이나 기존 플랫폼 필드를 추측해 처리하지 않는다. active/status/actor/code 등 추가 본문 필드는 JSON unknown-property 검사로 거절한다.

목록은 items/total/page/size를 반환한다. q 최대 64자, 코드/이름 대소문자 없는 부분 검색이며 LIKE `!/%/_`를 문자로 처리한다. targetKind는 정확 일치, status는 DRAFT/APPLIED/ARCHIVED/ALL이다. sort는 code/name/targetKind/updatedAt와 asc/desc이며 기본 code,asc, 동률 code,asc다. page 0~1000000, size 1~100, 기본 0/20이다. 조건·정렬을 전체 결과에 적용한 뒤 페이지를 나누고 count/list에 동일 조건을 적용한다.

변경 이력은 q(이름/관리자 ID 부분 검색), action(CREATED/UPDATED/ARCHIVED/PUBLISHED), status와 page/size를 지원한다. sort는 revision/occurredAt/action와 asc/desc, 기본 revision,desc, 동률 eventId,asc다. category code와 같은 조건을 count/list에 적용한다. 이력에는 eventId/revision/action/name/targetKind/status/actorMemberId/occurredAt을 반환한다. 존재하지 않는 카테고리/이력 경로는 404다.

## 데이터 보존·재전송·경쟁

`gcare_review_category`는 코드 PK·@Version과 적용/보관 상태를 저장한다. `gcare_review_category_event`는 정의 FK·원본 revision·변경 후 이름/종류/상태·서버 관리자 ID·시각을 append한다. 코드+revision 이력 unique와 updatable=false 매핑을 사용한다. 이력 수정/삭제 API·cascade delete는 제공하지 않는다. 범용 AdminAuditLog 전체 구현을 대신하는 것으로 표현하지 않는다.

서비스에서 정의 변경과 이력 추가를 한 트랜잭션으로 처리한다. 기존 행은 PESSIMISTIC_WRITE로 잠그고 expectedRevision/@Version을 검사한다. 동일 내용의 현재/직전 revision 재전송은 revision·시각·이력을 증가시키지 않는다. 다른 내용의 오래된 수정은 409, 오래된 삭제 If-Match는 412다. 보관 삭제의 동일 revision 재전송도 이력을 중복 추가하지 않는다. 동시에 없는 코드를 생성하면 PK 충돌을 409로 반환하며 실패 트랜잭션의 이력은 롤백된다. 실제 지원 DB의 잠금/경쟁/격리 수준은 별도 검증한다.

보관 삭제는 기본 목록에서 제외하는 기술적 초안 폐기이며 실제 사용 중 기준 삭제 정책의 확정을 뜻하지 않는다. 적용 사본이 있는 기준은 초안 API로 변경하지 못한다. 실제 ReviewDecision/공개본의 기준 참조와 기존 승인 영향은 후속 심사 단계에 연결해야 한다.

## REST 경로 suffix 오류 수정

검증에서 `/bad.code`가 `/bad`로 매칭되어 정의를 생성하고 `/alias.xml`이 JSON Accept 대신 XML 표현을 요청하여 406을 반환하는 Spring 4 기본 동작을 재현했다. WebConfig에서 suffix pattern matching과 path-extension content negotiation을 비활성화했다. 식별자를 잘라 다른 리소스로 매칭하거나 `.json/.xml`을 자동 표현 별칭으로 처리하지 않는다. 공식 [Spring 4 suffix/path matching·content negotiation](https://docs.spring.io/spring-framework/docs/4.3.30.RELEASE/spring-framework-reference/html/mvc.html#mvc-ann-requestmapping-suffix-pattern-match)을 참고했다.

형식과 JSON 응답은 요청 메서드·본문 Content-Type·Accept에 따라 처리한다. 이 설정만으로 전체 업로드/RFD/취약점 조치가 완료된 것은 아니다. 실제 다운로드의 안전한 Content-Disposition·권한·격리 해제는 별도 범위다.

## 검증·다음 작업

RED는 카테고리 API 미구현 404였다. CRUD/재전송/이력·필터/페이지/LIKE escape·CSRF/typed 서비스 ADMIN·추가 active 본문 거절·적용 중 수정/삭제 거부·이력 실패 시 수정/보관 롤백을 합성 H2와 실제 MVC/Security/JPA로 확인했다. 이후 경로 검사 RED는 기대 400 대신 `/bad.code` 201, `/alias.xml` 406이었다. 공통 MVC 설정 후에는 suffix 전체를 검증하여 400 JSON으로 거절하고 생성 건수 0, 루트 `.json` 별칭 404와 기존 제출 UUID에 `.json`을 붙인 경로 400을 확인했다.

추가 RED에서는 정상 식별자의 요청이 Accept=application/xml이면 저장 후 응답 변환에서 406을 반환해, 기대 저장 건수 0/실제 1이었다. 컨트롤러의 JSON produces 매핑 조건으로 응답 형식 검사 위치를 저장 전에 옮겼다. 지원하지 않는 형식의 요청에서 정의·이력 생성 0건을 확인했다. 기존 돌보미 작성본에서도 같은 오류를 RED로 재현한 후 모든 현재 JSON REST 컨트롤러에 produces 계약을 적용했다. 동의 철회/이력·아이/수요/작성본 저장·증빙 업로드가 XML Accept 요청에서 실행되지 않는지 각각 검증했다. 실제 바이너리 다운로드를 추가할 때는 해당 메서드에 파일 응답 형식을 별도로 지정해야 한다.

최신 전체 JDK8 `./mvnw -B clean verify`: Java 122건, 실패/오류/스킵 0, WAR 성공. 카테고리 API 7건과 기존 API 응답 형식 회귀 5건을 추가했다. 기존 JS 36건도 통과했다. WAR에 카테고리/불변 이력 엔티티와 컨트롤러가 포함되고 H2/테스트 fixture는 제외됨을 확인했다. 이번 체크포인트는 서버 API 검증이며 카테고리 관리자 화면/브라우저 검수는 아직 수행하지 않았다.

후속은 기준 발행/실제 심사 참조·기존 승인 영향, ProfileVisibilityRule와 검색/상세/승인 뱃지 공개 범위의 일관성이다. 운영 DB/JNDI·승인 스키마/마이그레이션·실제 SSO·DB 경쟁 검수는 남아 있으며 운영 스키마를 자동 생성/변경하지 않는다.

## 관리자 초안 폼·목록·변경 이력 화면

관리자 메뉴의 심사 기준·공개 범위에서 `/admin/review-categories`로 진입한다. 코드/이름/대상 초안 폼, 서버 q·대상·상태 필터와 정렬/페이지의 TanStack 목록을 제공한다. 확인·수정은 최신 상세/revision을 조회하고 생성 후 코드는 readonly다. 보관·적용 중 기준은 조회만 가능하며 저장/삭제 버튼을 잠근다. 새 초안 작성은 읽기 전용 상태에서도 가능하다. 미저장 입력 교체와 저장/보관 삭제는 SweetAlert2 확인 결과 후 처리한다. 취소 시 요청하지 않고 입력/초점을 유지한다.

JSON PUT의 CSRF/expectedRevision과 DELETE의 CSRF/If-Match를 사용하고 성공 후 현재 조건으로 목록을 live fetch한다. 처리 중 중복 요청, 충돌·권한 변경·결과 불명확 후 임의 재시도를 막으며 전체 화면 다시 불러오기 링크를 제공한다. 권한 실패·화면 이탈/조각 정리에서는 입력·표·요청·이벤트·소유 대화상자를 정리한다. 캐시 복원은 공통 app.js의 새 문서 reload에 따른다. 실제 BFCache·늦은 응답·전체 접근성/모바일 검수는 남아 있다.

`/admin/review-categories/{code}/history`는 전체 불변 변경 이력을 별도 페이지로 표시한다. 이름/관리자 ID 검색, 변경 종류/스냅샷 상태 필터, 버전/종류/시각 정렬과 서버 페이지를 제공한다. history에서는 수정/삭제 폼이 없다. 이름과 사용자 입력은 Thymeleaf text·DOM textContent·Swal text로 표시한다. 목록과 이력은 한 원본 ES module과 공통 Thymeleaf filters/table fragment를 사용한다. 고정 Table Core CDN·KRDS 표·striped/hover·aria-sort·스크롤·빈 결과/로딩/오류/재조회·abort/sequence를 적용하며 npm 설치나 프런트엔드 빌드는 없다.

화면 RED는 404였다. PageController·원본 모듈·템플릿을 연결한 뒤 관리자 메뉴/CDN/노출·없는 이력 404/다른 역할 403을 확인했다. 브라우저에서 HTML pattern의 unescaped hyphen이 v 모드에서 무효이며 `bad.code`의 native patternMismatch가 false인 것을 재현했다. 같은 규칙을 쓰는 6개 폼/필터의 hyphen을 escape한 뒤 u/v 컴파일·정상 코드/점/공백 거절과 실제 native mismatch=true를 확인했다. 참고: [HTML pattern 규칙](https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Attributes/pattern). JS와 서버의 별도 입력 검증도 유지한다. 표 내부 ID는 business code에 접두사를 붙여 JS 예약 이름과 분리하고 unknown label은 문자열 fallback으로 표시한다.

Orca WebKit 합성 H2/MVC/Security fixture에서 확인한 결과:

- 초기 초안 총 21건·첫 페이지 20건과 다음 페이지 이동, 상태 ALL 총 23건을 확인했다. 짝수 행 배경은 rgb(244,245,246)이었다.
- 저장 확인 취소 후 입력 유지·버튼 잠금 해제/초점 복귀·GET ui-test 404, 쓰기 로그 0건을 확인했다.
- 확인 후 PUT 201·revision 0·코드 readonly·초안 목록 live fetch, 수정 PUT 200·revision 1·이력 2건, 보관 DELETE 204·초안 검색 0건·입력 초기화, 보관 필터 1건·삭제 잠금을 확인했다.
- 적용 중 합성 행의 상세를 불러오면 필드/저장/삭제가 잠겼다. 미저장 입력 교체 취소 후 이름과 새 초안 버튼 초점이 유지됐다.
- 합성 전체 이력 22건의 첫 20건·다음 2건, CREATED 필터 1건/첫 페이지 복귀, 관리자 ID debounce 검색 22건, revision ascending aria-sort, ARCHIVED 빈 결과 0건을 확인했다.
- 실제 생성·수정·보관 이력 3건을 별도 페이지에서 확인했다. `<literal>`은 text이며 DOM 노드로 생성되지 않았고 문서 가로 넘침은 없었다. 화면 이미지와 콘솔 메시지 0건을 확인했다.
- 허용 코드 `__proto__`의 생성·검색·표에서 상세 불러오기/이름 초점도 확인했다. API/화면의 business code는 그대로 유지된다.

입력은 Orca fill/select와 일부 DOM requestSubmit/click/input/change, 확인·취소는 ref click/Swal clickConfirm/clickCancel을 사용했다. 모달 종료 프레임 확인에 screenshot을 사용했다. 물리 키보드/마우스 전체·운영 SSO·실제 DB 검수의 증거는 아니다. `--seed-review-categories` fixture의 적용 중 행은 테스트 전용 JDBC로 준비하며 제품 기준 발행 기능으로 표현하지 않는다.

최신 JDK8 전체 Java 123건 실패/오류/스킵 0·WAR, JS 41건/모듈 구문 검사 통과. 새 페이지 테스트 1건·카테고리 JS 4건·HTML pattern 회귀 1건을 추가했다. 최신 원본 모듈의 WAR byte 일치·새 템플릿/수정 패턴 포함과 H2/fixture 제외를 확인했다. 재현은 BrowserFixtureServer에 `--seed-review-categories`를 전달하고 출력 origin의 `/gcare/admin/review-categories`를 연다. 운영 데이터/`.env`는 사용하지 않았으며 소유한 서버/탭을 종료하고 기존 미리보기를 유지했다.

## 기준 적용 API·불변 정의 사본

기준 적용 전 `gcare.review.criteria-publication-policy-version`을 승인된 운영 명세의 버전으로 설정한다. 기본값은 없으며 미설정/잘못된 형식은 적용 503이다. 이 값은 명세 참조 표식이고 구현이 공단의 실제 승인 여부를 검증한 증거는 아니다. 기존 승인자 재심사·필수 항목·공개 범위 정책을 임의로 확정하거나 자동 변경하지 않는다.

| 경로/메서드 | 계약 |
| --- | --- |
| GET `/{code}/publication-policy` | 본인 ADMIN 권한을 확인하고 해당 정의의 policyVersion/publicationAvailable 조회 |
| PUT `/{code}/publication` | JSON expectedRevision/policyVersion. 최초 적용 201, 같은 원본 revision/정책 재전송 200. Location은 독립 불변 사본 URL |
| GET `/{code}/publication` | 가장 최근 적용 정의 사본 |
| GET `/{code}/publications/{publicationId}` | 해당 코드의 정확한 불변 사본. ID/코드 불일치는 404, UUID 형식 오류 400 |

경로는 모두 `/api/admin/review-categories` 아래다. typed ADMIN·CSRF·JSON produces/unknown-property·no-store 규칙을 유지한다. 관리자 ID/적용 시각은 서버가 지정한다. 요청의 policyVersion은 현재 환경 버전과 일치해야 하고 오래된 revision/정책은 409다. 보관·이미 적용된 정의를 새 요청으로 재적용하지 않는다. 적용된 사본이 이미 있으면 같은 요청은 원래 사본을 반환하며 환경 정책 버전이 바뀌어도 과거 재전송으로 상태/이력을 다시 쓰지 않는다.

`ReviewCategoryPublication`은 독립 UUID PK, 정의 FK, 원본 sourceRevision, 적용 후 appliedRevision, 당시 이름/대상/정책 버전/관리자/시각을 저장한다. 코드+원본 revision unique와 updatable=false 필드를 사용하며 수정/삭제 API가 없다. 이 구조는 향후 심사가 특정 사본 ID를 참조할 수 있도록 현재 정의와 분리한다. 현재 적용된 정의의 후속 변경/재적용 정책이나 기존 승인자 처리 API를 구현한 것은 아니다.

적용은 정의의 PESSIMISTIC_WRITE 잠금 후 revision을 확인하고 active/APPLIED·불변 사본·PUBLISHED 이력을 한 트랜잭션에서 저장한다. 이력 실패 시 flag/revision/사본을 함께 롤백한다. 과거 사본은 현재 정의 필드를 바꿔 조회하지 않는다. 단순 active flag 조작으로 기존 사본을 덮어쓰거나 다시 초안 편집하지 못하도록 사본 존재도 검사한다. 이력 화면의 기준 적용 레이블/필터와 아래 체크포인트의 적용 버튼을 연결했다.

RED는 적용 경로 미구현 404였다. 합성 H2/MVC/Security/JPA로 정책 미설정/변경·revision·보관·CSRF·actor 본문 위조 거절, 201/Location·원본 정의/버전/관리자 보존, 재전송 200·이력 중복 없음, 불변 ID/잘못된 코드 조회, 현재 정의 외부 변경에도 사본 보존, 이력 실패 롤백을 검증했다. 동시에 같은 요청 2개에서 201/200, 사본 1건·PUBLISHED 1건·전체 이력 2건을 확인했다. 운영 DB의 실제 잠금/격리 수준·다중 인스턴스 경쟁 검수는 별도로 남아 있다.

최신 JDK8 전체 Java 127건 실패/오류/스킵 0·WAR, 기존 JS 41건/모듈 구문 검사 통과. 추가 적용 API 4건을 포함한다. 운영 스키마 자동 변경은 하지 않으며 신규 사본 테이블의 승인된 마이그레이션/선정 DB·실제 SSO·적용 UI/브라우저·실제 ReviewDecision FK·공개본/알림/기존 승인 영향은 남아 있다.

## 공개 범위 적용과 승인 공개본 — ICARE-14

개발 가정 v0 (정책 승인 전 임시 구현이며 확정 사실이 아니다):
- 공개 필드 집합은 기존 `ProfileVisibilityRule.visibleFields`(사전정보 11개 필드 중 설정 환경의 허용 목록)다. 연락처·이름·주소·증빙은 어떤 경우에도 공개본에 포함되지 않는다.
- 발행 시점: 한 제출본의 최신 항목별 결정이 모두 APPROVE이고 오늘 기준 유효하면(`CaregiverApprovalService`, ICARE-49와 같은 규칙) 결정 저장과 같은 트랜잭션에서 발행한다. 공개 규칙이 없으면 발행하지 않는다.
- 공개 규칙 저장 시 현재 승인된 돌보미의 공개본을 새 버전으로 재발행한다(같은 규칙 revision이면 건너뜀). 기존 공개본 행은 수정하지 않고 이력으로 남긴다.
- 작성본 수정·새 제출은 공개본을 바꾸지 않는다. 공개본은 승인된 제출본의 불변 사본만 원천으로 한다.
- 보완/반려/만료/최근 제출본의 미승인 결정으로 승인이 깨지면 행을 삭제·수정하지 않고 조회 시 승인 여부로 제공을 막는다(USER 404, ADMIN은 `active=false`로 확인). 같은 규칙 revision에서 재승인되면 같은 행이 다시 제공된다.
- 기준 변경 시 기존 승인자 재심사, 필수 심사 항목 확정, 공개 필드 최종 목록, 승인 뱃지 표기는 정책대기다. 비공개 심사항목이 뱃지에 노출되지 않는지는 뱃지 구현 때 확인한다.
- 공개본 payload는 저장 보호(`SensitiveFieldCipher`)로 암호화한다. 운영 키·보존/파기 정책은 미확정이다.

## 기준 적용 버튼·사본 확인 페이지

저장된 초안·준비된 정책·미저장 변경 없음일 때 기준 적용 버튼을 활성화한다. 상세/저장 성공 후 publication-policy를 조회하고 적용 직전 다시 확인한다. 확인창에는 저장된 이름/코드·현재 정책 버전·적용 후 편집 불가를 보여 준다. 확인 뒤 CSRF/expectedRevision/policyVersion PUT을 보내고 현재 정의/정책/사본을 재조회한다. 적용 후 편집/재적용을 잠그고 사본 확인 링크를 제공한다. 저장은 완료했지만 후속 조회가 실패한 경우에는 완료 사실과 재조회 필요를 별도로 안내하고 중복 재시도를 잠근다.

`/admin/review-categories/{code}/publications/{id}`에서 typed ADMIN을 확인하고 정확한 불변 사본을 읽기 전용 dl로 표시한다. 사본 ID/코드/이름/대상·원본/적용 버전·정책/관리자/시각을 표시하며 시각에는 서버 offset을 포함한다. 수정/삭제 폼은 없고 잘못된 코드/ID는 404다. 기존 실제 적용 기록 없이 active만 있는 레거시/합성 행은 사본을 만들어 보여 주지 않는다.

화면 RED는 버튼/사본 페이지 부재였다. 버튼 조건 JS RED는 준비된 저장 초안의 기대 true/실제 false였다. 적용 가능한 상태와 미설정/미저장/기존 적용/잘못된 정책 값의 버튼 조건 2건을 추가하고 기존 page/사본 상태 검증을 확장했다. 최신 Java 127건·JS 43건/WAR 및 모듈 구문 검사 통과. 새 사본 템플릿과 최신 원본 모듈의 WAR byte 일치를 확인했다.

Orca WebKit의 별도 합성 H2/MVC/Security fixture 결과:

- 정책 미설정의 저장 초안에서 버튼 disabled·준비 중 안내·사본 링크 숨김을 확인했다.
- `--enable-review-publication`은 테스트 전용 정책을 설정한다. 초안을 읽으면 버튼이 활성화되고 이름 수정 중에는 다시 잠겼다. 저장 후 적용 확인창에 정책/정의가 표시됐다.
- 적용 취소 후 publication GET 404·버튼 활성 상태를 확인했다. 이후 취소 초점 복귀가 SweetAlert2의 기본 restore와 충돌하는 것을 발견하여 이 화면의 returnFocus를 끄고 직접 복원했다. 수정 후 취소 버튼 상태·dialog 종료·원래 적용 버튼 초점 복귀를 확인했다.
- 실제 적용 PUT 201 후 DRAFT 목록 21→20, 현재 정의 APPLIED·폼/재적용 잠금·불변 사본 링크를 확인했다. PUBLISHED 이력은 1건이다.
- 사본 페이지에서 저장한 `<literal>` 문자열의 text 표시·DOM 노드 0·수정 폼 0·문서 가로 넘침 없음, 원본 22/적용 23·정책/관리자/offset 시각과 화면 이미지를 확인했다.
- 합성 외부 수정 후 오래된 UI revision의 적용은 409, 사본 GET 404·입력/저장/적용/새 초안 버튼 잠금·오류 안내 초점을 확인했다.
- 적용 성공 후 이어지는 정의 GET 하나만 브라우저 fetch wrapper로 503을 주입했다. 완료 안내·전체 버튼 잠금 후 실제 사본 GET 200/PUBLISHED 1건을 확인했다. 실제 서버 실패/네트워크 장애 시험으로 표현하지 않는다. wrapper는 복원했다.

오류가 발생한 자동화 연결은 기존 탭/서버가 살아 있음을 확인한 후 snapshot으로 회복했으며 관찰 오류만으로 서버/Orca를 재시작하지 않았다. 조작은 DOM click/input/requestSubmit·Swal 확인/취소와 screenshot 프레임 확인을 포함한다. 합성 인증·정책·H2와 MockMvc HTTP bridge이며 운영 SSO/DB·실제 기관 승인·전체 물리 키보드/스크린리더/모바일·BFCache/늦은 응답/다중 운영 인스턴스 검수는 아니다. 확인 구간 콘솔 메시지는 없었다. 실제 심사·기존 승인 영향/공개·알림·운영 명세는 여전히 남아 있다.

## 프로필 공개 범위 작성본 API — ICARE-14

현재 사전정보 11개 필드와 ProfileVisibilityRule 논리 설계를 확인하여 관리자 설정 작성본과 불변 변경 이력을 추가했다. 실제 검색 요약/상세 공개는 승인 공개본과 필수 심사/만료/기준 변경 정책이 연결되어야 한다. 이번 API는 필드 이름 설정만 저장하며 프로필 값·회원/연락처를 복사하거나 공개하지 않는다. `effectiveForSearch`와 `effectiveForDetail`은 false다. 기존 심사 기준 정의/적용/결정과 별도 리소스다.

| 경로 (`/api/admin/profile-visibility`) | 계약 |
| --- | --- |
| GET `/form-policy` | saveAvailable, 허용 필드 목록, 정책 버전, 실제 공개 적용 false. 미설정/잘못된 정책은 saveAvailable false |
| GET `/current` | 현재 작성본/revision/필드/정책/수정 시각 및 ETag. 미생성 404 |
| PUT `/current` | JSON visibleFields/expectedRevision/policyVersion, CSRF. 최초 -1과 201/Location, 수정·동일 재전송 200, 충돌 409 |
| GET `/history` | q(관리자 ID/정책 버전 검색), policyVersion 정확 필터, page/size, revision/occurredAt/policyVersion asc/desc 정렬 |

작성본 삭제/발행·공개 적용 API는 없다. 필드를 모두 숨기려는 설정은 빈 visibleFields 배열로 기록하여 과거 이력을 유지한다. 작성본을 숨김 설정으로 저장한 것만으로 이미 공개된 정보가 회수됐다고 표현하지 않는다. UI는 후속 작업이며 API를 프런트엔드 완료로 간주하지 않는다.

저장에는 `gcare.profile.visibility-policy-version`(1~64 영문/숫자/밑줄/하이픈)과 `gcare.profile.visibility-allowed-fields`(승인 명세의 허용 필드 이름 CSV)가 필요하다. 기본값은 없다. 환경의 허용 목록은 현재 11개 실제 필드(gender, birthYearMonth, qualifications, experiences, availableAgeBands, careTypes, regionCodes, activityTime, desiredHourlyRate, emergencyCareAvailable, selfIntroduction) 안에서 중복 없이 명시한다. 목록의 항목은 trim하여 검사하고 빈 항목/알 수 없는 이름/중복은 저장 503이다. 이 목록은 기술적 필드 사전이며 모든 항목의 공개를 승인한 목록이 아니다. 설정 버전 문자열도 실제 공단 승인 여부를 검증하는 수단은 아니다.

입력 visibleFields는 허용 목록의 중복 없는 부분집합이며 null/알 수 없는 항목/미허용 항목/중복은 400이다. 필드 순서는 기술 사전 순서로 정규화하여 순서를 바꾼 재전송을 동일하게 처리한다. 환경 정책과 body 버전이 다르면 409다. 현재/직전 revision의 동일 필드·정책 재전송은 revision/수정 시각/이력을 늘리지 않는다. 매 저장 시 현재 환경 정책과 허용 필드를 다시 검사한다. 정책 미설정 상태에서 과거 작성본과 이력은 관리자에게 읽기 전용으로 남는다. 필수 심사 카테고리·공개 동의·자유문구 개인정보·승인자 재심사/기존 공개본 반영 시점은 이 API가 결정하지 않는다.

JPA 테이블은 `gcare_profile_visibility_rule`(고정 current 키, @Version, 필드 목록, 정책 버전, 수정 시각)과 `gcare_profile_visibility_event`(UUID, 원본 FK, source_revision, 필드/정책 사본, 변경 관리자 ID, 시각)이다. 이벤트는 원본+source_revision unique이고 모든 값이 updatable=false다. 목록은 필드 이름만을 검증한 제한 CSV를 표준 String 컬럼(512)에 저장하며 빈 집합은 [] 표식으로 보존한다. DB 전용 JSON 타입·함수/DDL을 추가하지 않는다. 본문 필드를 저장하는 구조가 아니다. 수정은 서비스 트랜잭션·PESSIMISTIC_WRITE/@Version을 사용하고 작성본/이력 저장을 함께 커밋하거나 롤백한다. 운영 DB 미정이므로 실제 DB의 타입/잠금/격리·인덱스와 승인된 마이그레이션은 남아 있다. 운영 DDL은 validate만 수행한다.

TDD: 첫 테스트 컴파일의 Environment 타입 오류를 수정한 뒤, 미구현 PUT/정책 경로가 404인 RED 4건을 확인했다. GREEN과 후속 경계 6건은 생성/정규화/재전송/동시성·과거 사본·빈 필드 목록·명시 정책/변경·typed 서비스 ADMIN·USER/CAREGIVER/문자열 principal·CSRF·미허용/unknown/active/null 입력·JSON Accept/경로 별칭·조회 조건/LIKE escape/페이지/정렬·감사 실패 원본 롤백을 검사한다. 동시 수정은 200/409, 원본 revision 1/이력 2건이었다. JDK 8 `./mvnw -B clean verify` Java 192건 실패/오류/스킵 0 및 WAR 성공(2026-10-14 11:40:24 KST), JS 86건 실패 0. 합성 정책/회원과 H2만 사용했고 운영 DB/.env를 사용하지 않았다. H2 테스트 컨텍스트 정리에서 기존 FK 테이블 drop 경고가 있으며 이를 운영 DB 정리나 마이그레이션 검수의 증거로 사용하지 않는다.

브라우저 fixture `--enable-profile-visibility`의 합성 정책 3필드/버전으로 실제 관리자 페이지 세션/CSRF와 REST를 fetch했다. CSRF 누락 403, 생성 201, 순서를 바꾼 재전송 revision 0, 수정 revision 1, 오래된 변경 409, 이력 2건 및 과거 qualifications/selfIntroduction·현재 careTypes 사본을 확인했다. 검색/상세 적용은 false다. 처음 관찰 스크립트는 CSRF 실패 응답의 기본 Cache-Control(no-cache/no-store 조합)을 정확히 no-store와만 비교하여 실패했다. 서버 로그와 이력 0을 확인하고 no-store 포함 검사로 수정 후 검수를 완료했다. 제품 캐시 설정 오류로 기록하지 않는다. 설정 UI 조작·실제 SSO/운영 권한·공개 프로필/검색·전체 브라우저 검수 증거는 아니다.

다음은 관리자 필드 선택/변경 이력 UI와 승인된 공개 정책·ProfilePublic/검색/상세/배지·필수 심사/만료/기존 승인 영향의 일관된 적용이다. 과거 심사 사본은 유지한다. ICARE-14는 In Progress, 브랜치 main, 커밋 미생성이다.

## 공개 범위 작성본 관리자 화면 체크포인트

`/admin/profile-visibility`의 KRDS 필드 선택/저장·현재 작성본 요약과 TanStack Core 변경 이력을 연결했다. 관리자 서비스 전체 메뉴 및 심사 기준 화면에서 진입한다. 영속성 미연계 페이지는 503 안내만 표시하며 입력 root를 제공하지 않는다. 정책 미설정은 기존 작성본/이력 조회만 허용하고 저장·항목 선택을 잠근다. 허용 목록에서만 checkbox를 만들며 기존 작성본이 새 목록 밖의 항목을 포함하면 저장 시 현재 선택으로 바뀌는 것을 안내한다. 실제 검색/상세 공개 적용은 미연계 상태라고 표시한다.

저장 전 정책/현재 작성본을 다시 조회하고 버전·필드·revision 변경 시 저장 대신 재조회 안내와 입력 잠금을 적용한다. Swal 확인/취소 후에만 JSON PUT을 실행한다. 성공 응답의 필드/버전/revision과 후속 현재 조회를 검사하고 이력을 live fetch한다. 저장이 확인된 선택은 미저장 선택으로 다시 취급하지 않는다. 저장 후 조회 실패 또는 결과 불명은 재작업을 잠그고 재조회를 요구한다. dirty 상태에서 현재 작성본을 다시 불러올 때는 선택 폐기 확인을 제공한다. 확인창의 내용은 안전한 text로 표시한다.

변경 이력은 서버 관리자 ID/기준 버전 검색(debounce 350ms), 기준 버전 정확 필터(입력 즉시), revision/기준/시각 정렬, 20/50/100건 페이지와 재조회/저장 후 갱신을 제공한다. 요청 취소/sequence로 오래된 결과를 무시하며 로딩/빈 결과/오류/재시도, striped/hover, aria-sort, 가로 스크롤 영역을 제공한다. 당시 범위는 이력의 검증된 사본을 Swal로 표시한다. 페이지 재등록은 공통 page-modules에 연결하고 header를 replace하여 중복을 막는다.

401/403과 pagehide/htmx 정리에서 선택·저장 요약·필터·표·소유 대화상자를 제거하고 재작업을 막는다. HTTP/JSON await 이후 active/blocked를 검사하여 이탈 뒤 도착한 응답이 되살리거나 로그인 이동을 일으키지 못하게 한다. 폼과 표의 aria-busy도 종료한다. 소유 대화상자를 정리할 때 hideClass.popup을 빈 값으로 update한 뒤 내용을 지우고 close하여 CSS 애니메이션 완료에 의존하지 않는다. 다른 동작에서 사용하는 확인/알림 API 계약은 그대로 Swal이다. 참조: 고정 [SweetAlert2 11.26.25 닫기 구현](https://github.com/sweetalert2/sweetalert2/blob/v11.26.25/src/instanceMethods/close.js)과 [update 가능한 hideClass](https://github.com/sweetalert2/sweetalert2/blob/v11.26.25/src/utils/params.js).

### TDD·검증

- RED: 화면 정상/영속성 미연계 기대에서 404 두 건, 새 JS 모듈 없음. 후속 브라우저 기준 필터 input은 요청 0건으로 기존 결과가 유지되어 즉시 재조회 기준에 실패했다. filter input 처리 수정 후 실제 200/0건으로 확인했다.
- JS 사본 UUID 검사 변경 중 정상 UUID를 거절한 회귀를 테스트로 발견·수정했다. DOM mock의 th→button 조회 누락도 수정했으며 제품 결함으로 기록하지 않는다.
- 소유 확인창 정리 후 본문은 비었으나 CSS animation/currentTime과 timeline이 0인 채 swal2-hide가 남아 isVisible=true인 관찰을 재현했다. hideClass update 기대 RED 후 정리 로직을 수정했다. 실제 root 교체 즉시 isVisible=false, PUT 0, 기존 선택/요약 비움과 새 root 재초기화를 확인했다.
- 이력 403을 당시 범위 대화상자 중에 주입할 때 폼/표 aria-busy=true가 남는 것을 재현했고 Node RED와 상태 정리 후 실제 브라우저 false/false를 확인했다. 선택 0·요약 빈 값·표 행 0·저장 잠금·확인창 안 보임·오류 안내 초점을 확인했다. 주입 응답이며 운영 권한 전환 검수가 아니다.
- 전체 JDK 8 clean verify Java 194건 실패/오류/스킵 0·WAR 성공(11:54:00 KST), 최종 ./mvnw -B verify 같은 194건/WAR 성공(2026-10-14 12:27:09 KST). node --test tools/*.test.mjs JS 98건 실패 0. 신규 JS 12건은 정책/사본/선택/이력 형태, 성공 저장 뒤 조회 실패/재작업 잠금, 확인 중 이탈, 늦은 JSON/401, 필터 즉시 fetch/403 비움, 정책 미설정 읽기 전용, 오래된 이력 JSON, 소유창 즉시 정리와 aria-busy를 검사한다. Java 신규 페이지 2건은 ADMIN/타역할·503/root 제외·CDN/표/메뉴 연결을 검사한다. WAR에 원본 모듈/템플릿/페이지 컨트롤러 포함, H2/fixture/test 제외를 확인한다.

### 브라우저 범위

합성 ADMIN·H2/키·정책의 `--enable-profile-visibility --seed-profile-visibility` fixture에서 실제 Thymeleaf/CDN/원본 모듈을 조작했다. 서비스로 생성한 24개 변경 사본/revision 23에서 확인 취소는 PUT 0·revision 유지, 저장 확인은 PUT 200·revision 24/이력 25건·성공 안내였다. 20/5개 행의 페이지 분할, revision 오름차순/aria-sort/첫 행 0, 정확 기준 필터/0건, 리터럴 % 검색/빈 안내와 미저장 선택 3개 유지, 당시 버전 0 사본을 확인했다. 홀/짝 배경 rgba(0,0,0,0)/rgb(244,245,246)과 자식 focus 때 rgb(238,242,247)를 확인했다. 마우스 hover 동작의 증거는 아니며 공통 hover 규칙은 유지한다.

오래된 0건 JSON을 gate로 지연하고 새 조건의 25건/20행을 먼저 표시한 뒤 지연을 해제해도 새 결과/미저장 3개 선택이 유지됐다. 처음 숨김 마커 selector 관찰은 두 CLI 호출이 runtime_unavailable로 종료됐다. 두 handle의 종료 후 같은 탭에서 마커와 응답 gate/새 결과를 확인하고 해제했다. 서버를 재시작하지 않았다. 새 gate의 ready=true/released=false/finished=false를 확인한 다음 새 결과→해제→finished=true/새 결과 유지로 재검증했다. 제품 기능 실패나 완료하지 않은 관찰을 통과로 기록하지 않는다.

실제 htmx.swap으로 확인 중 root를 교체하면 추가 PUT 0, 예전 선택/요약 0/빈 값, 새 선택 2개·header 1개와 저장 가능 상태가 됐다. 최초 모달의 애니메이션 대기 문제는 위 수정 후 즉시 보이지 않음을 재확인했다. DOM click/requestSubmit/Swal.clickConfirm·clickCancel을 사용했으므로 OS 마우스/실제 키보드 검수로 표현하지 않는다. 같은 origin의 서버 HTML srcdoc iframe 390/820/1280폭에서 client/scroll은 375/375, 805/805, 1265/1265이고 표/영역은 800/343, 800/773, 1200/1200px이었다. 표 넘침은 지정 영역 안에 머물렀다. 기기 전체 검수 증거는 아니다. 마지막 console 수집 0건이었다.

남은 작업: 승인된 공개 필드/필수 심사/기준 변경의 기존 승인 영향, ProfilePublic/불변 적용 버전·검색/상세/배지의 동일 기준 적용, 실제 SSO/선정 DB/마이그레이션/잠금/부하, 키보드/스크린 리더·모바일/지원 브라우저 인수. 정책 질문은 응답 대기다. ICARE-14는 In Progress이며 .env/운영 DB/외부 발송/배포·커밋은 사용하지 않았다.
