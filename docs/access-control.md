# ICARE-2 권한 계약

현재 구현은 검증된 회원의 역할별 메뉴·URL 경계와 공통 소유권 정책이다. 실제 SSO·업무 DB·첨부파일·게시글 CRUD 연계는 미완료이며 이 문서와 정책 테스트만으로 ICARE-2 전체를 완료하지 않는다.

## 인증 주체

`MemberPrincipal`은 canonical `memberId`, 표시용 `displayName`, `ADMIN / USER / CAREGIVER` 역할 집합을 보관한다. 역할 집합은 생성 시 복사하고 수정 불가능하게 보관한다. 인증 제공자는 검증된 플랫폼 회원·권한만 이 타입과 `ROLE_*` 권한으로 매핑해야 한다.

`AccessPolicy`는 인증된 토큰, 올바른 principal 타입, principal 역할과 토큰 권한의 일치를 함께 확인한다. 요청 본문·파라미터·일반 HTTP 헤더로 회원/역할을 정하지 않는다. 표시 이름을 회원 식별자로 비교하지 않는다.

## 현재 경로와 역할

| 경로 | 접근 | 설명 |
| --- | --- | --- |
| `/`, `/login`, `/assets/**` | 공개 | 홈·로그인 폼(`GET /login`)과 로그인 처리(`POST /login`, CSRF 필수)·공개 정적 자산. 민감 증빙을 assets에 저장하지 않는다. |
| `/account` | 검증된 회원 | 본인 표시 이름과 승인된 역할의 서비스 진입 |
| `/user/**`, `/api/user/**`, `/files/user/**` | USER | 이용자 경로 경계 |
| `/api/care-demands/**` | USER | 돌봄 수요 및 사본 REST. `/api/user/**` 밖이지만 `SecurityConfig` USER URL ACL과 서비스 계층 소유권 검사를 함께 적용한다. |
| `/api/children/**` | USER | 아이정보 REST. `/api/user/**` 밖이지만 `SecurityConfig` USER URL ACL과 서비스 계층 소유권 검사를 함께 적용한다. |
| `/api/match-requests/**` | USER | 매칭 요청 REST. `/api/user/**` 밖이지만 `SecurityConfig` USER URL ACL과 서비스 계층 소유권·동의 검사를 함께 적용한다. |
| `/caregiver/**`, `/api/caregiver/**`, `/files/caregiver/**` | CAREGIVER | 돌보미 경로 경계. 돌보미 매칭 승인·거절(`/api/caregiver/match-requests/**`, ICARE-23)을 포함한다. |
| `/admin/**`, `/api/admin/**`, `/files/admin/**` | ADMIN | 운영 경로 경계 |
| `/api/me/consents/**` | 회원(`isMember`) | ROLE 전용 antMatchers 없음. ConsentController. URL 통과 후 서비스 본인검사. 역할 공통 본인 동의 API 후보(버그 단정 아님). |
| `/api/session` DELETE | logout matcher (ROLE/`isMember` antMatchers 아님) | `logoutRequestMatcher`. 익명+CSRF 멱등 204 · 회원+CSRF 204 · CSRF 없음 403. |
| `/logout` POST | CSRF 검증 | JavaScript를 사용할 수 없는 경우의 표준 HTML 로그아웃 |

역할을 여러 개 가진 회원은 승인된 각 서비스에 진입할 수 있다. ADMIN은 관리자 경로에서 관리 기능을 수행하며, USER/CAREGIVER 역할이 없으면 해당 역할 홈에 진입하지 않는다. 업무 리소스 API는 [REST 계약](rest-api.md)의 통합 리소스 경로를 우선하고 각 컨트롤러/서비스에 역할·소유권 검사를 추가한다. 위 네임스페이스 정책은 통합 리소스의 소유권 검사를 대신하지 않는다.

## 소유권

`canManageOwned(authentication, requiredRole, persistedOwnerId)`의 소유자는 서버가 조회한 영속 레코드에서 가져온다. 요청자의 ownerId를 전달하여 자기 요청을 승인하는 방식은 금지한다.

- USER/CAREGIVER: 해당 역할과 canonical 회원 ID의 소유 일치가 필요하다.
- ADMIN: 확인된 운영 리소스를 관리자 기능에서 관리한다. 정정·다운로드 감사와 개인정보 공개 범위는 각 기능에서 적용한다.
- 소유자가 없거나 빈 값, 미인증·역할 미매핑·잘못된 principal·일반 문자열 identity는 거부한다.
- 관리자라고 매칭 전 아이 민감정보를 공개 프로필에 반환하지 않는다. 민감정보 열람은 목적·관계·동의·매칭 상태를 추가로 검사한다.

## 오류와 예외

미인증 HTML은 로그인으로 이동한다. 미인증 JSON API는 `401 / AUTHENTICATION_REQUIRED`, htmx는 `401 + HX-Redirect`를 사용한다. 인증은 되었지만 권한이 부족한 API는 `403 / ACCESS_DENIED`, 일반 화면/htmx는 개인정보 없는 403 안내를 반환한다. CSRF 검증은 DELETE/POST 등 상태 변경에 적용하며 실패를 우회하지 않는다.

## 돌봄 수요 및 사본 접근 경계 — ICARE-17

돌봄 수요 관리 및 본인 불변 사본 이력의 접근 통제와 인가 경계다.

* **화면 경로 URL ACL**:
  - `/user/care-demands` (돌봄 수요 관리 화면) 및 `/user/care-demands/{demandId}/snapshots` (본인 사본 이력 화면)는 `/user/**` 패턴에 포함되어 Spring Security 필터 체인의 USER 역할 URL ACL에 의해 보호된다. 미인증은 로그인 페이지로 이동하며, 타 역할(CAREGIVER 등) 접근 시 403을 반환한다.
* **REST API URL ACL 및 서비스 계층 인가**:
  - `/api/care-demands/**` (돌봄 수요 및 사본 REST)는 리소스 중심 URI 설계에 따라 `/api/user/**` 네임스페이스 외부에 위치한다.
  - Spring Security는 `.antMatchers("/api/care-demands/**").access("@accessPolicy.hasRole(authentication, 'USER')")`로 USER URL ACL을 적용한다. 미인증은 `401 / AUTHENTICATION_REQUIRED`, 비 USER는 필터에서 `403 / ACCESS_DENIED`다.
  - URL ACL을 통과한 뒤에도 서비스 계층에서 `USER` 역할·회원 소유권(`persistedOwnerId == principal.memberId`)·필수 동의를 다시 검사한다. 타인 소유 또는 존재하지 않는 수요/사본은 `404`로 존재 여부를 은닉한다. 필수 동의 철회는 `403 / ACCESS_DENIED`다.
* **불변 사본 조회 비민감 경계**:
  - 사본 조회 API(`GET /api/care-demands/{demandId}/snapshots?page&size`, `GET .../{snapshotId}`) 및 화면은 상세주소 암호문 복호화나 자녀 민감필드 복호화를 일체 수행하지 않는다.
  - 비민감 조건과 자녀 3종(`gender`, `relation`, `birthYearMonth`) 일반 필드만 반환하므로 주소 동의 설정/암호화 키 부재 시에도 비민감 조회가 안전하게 허용된다.
* **교차 링크**:
  - 상세주소 AAD 재암호화 및 비민감 경계: [민감필드 저장 보호](sensitive-storage.md#돌봄-수요-사본의-민감정보-저장조회-경계--icare-17)
  - 수요 사본 REST 및 화면 계약: [수요 API 상세 계약](care-demands.md#본인-사본-이력-rest--icare-17-슬라이스-b)

## 아이정보 REST 접근 경계 — ICARE-18

* **REST API URL ACL**: Spring Security는 `.antMatchers("/api/children/**").access("@accessPolicy.hasRole(authentication, 'USER')")`를 적용한다. 미인증은 `401 / AUTHENTICATION_REQUIRED`, 비USER(CAREGIVER/ADMIN 포함)는 persistence 활성 여부와 관계없이 필터에서 `403 / ACCESS_DENIED`다. 권한 없는 요청은 컨트롤러 경로 탐색까지 통과하지 않는다.
* **서비스 계층 소유권 검사**: URL ACL을 통과한 뒤에도 `ChildService`는 USER 역할과 canonical 회원 ID를 다시 확인하고 영속 아이의 소유자를 함께 조회한다. 타인 또는 존재하지 않는 아이는 `404 / CHILD_NOT_FOUND`다. 요청의 role/owner 값으로 소유권 검사를 대체하지 않으며 기존 CSRF·업무별 동의·민감정보 보호도 유지한다.
* **검증 및 상세 계약**: [아이정보 계약](children.md)의 URL ACL 체크포인트를 따른다. 선행 RED 44건/실패3 → GREEN 44건/실패0/오류0: `/tmp/gcare-children-acl-red.log`, `/tmp/gcare-children-acl-green.log`. 이는 URL 필터·서비스 경계 검증이며 운영 SSO/DB 검수는 별도다.

## 매칭 요청 REST URL ACL — ICARE-21

* **REST API URL ACL**: Spring Security는 `.antMatchers("/api/match-requests/**").access("@accessPolicy.hasRole(authentication, 'USER')")`를 적용한다. 미인증은 `401 / AUTHENTICATION_REQUIRED`, 비USER(CAREGIVER/ADMIN 포함)는 persistence·서비스 활성 여부와 관계없이 필터에서 `403 / ACCESS_DENIED`다.
* **서비스 계층**: URL ACL 통과 후에도 본인 USER·필수 동의·소유권 검사를 유지한다. 상세 계약은 [매칭 요청 계약](match-requests.md)을 따른다.
* **검증**: `WebBoundaryTest`/`RoleBoundaryTest` MockMvc. JDK8 로그 `/tmp/gcare-match-acl-red.log`, `/tmp/gcare-match-acl-green.log`. URL 필터 경계 검증이며 운영 SSO/DB 검수는 별도다.

## 돌보미 매칭 승인·거절 URL ACL — ICARE-23

* **REST API URL ACL**: 돌보미 승인·거절 경로 `/api/caregiver/match-requests/**`는 기존 `/api/caregiver/**` CAREGIVER URL ACL(`.access("@accessPolicy.hasRole(authentication, 'CAREGIVER')")`) 경계를 따른다. 미인증은 `401 / AUTHENTICATION_REQUIRED`, 비CAREGIVER(USER/ADMIN 및 위조 역할 포함)는 persistence 활성 여부와 무관하게 필터에서 `403 / ACCESS_DENIED`다.
* **서비스 계층 본인 검증**: URL ACL 통과 후에도 `MatchRequestService`는 본인 `caregiverId` 일치 및 필수 동의를 다시 검증한다. 타인 요청이나 없는 요청은 `404 / MATCH_REQUEST_NOT_FOUND`다.
* **검증 및 계약**: `WebBoundaryTest.caregiverDecisionPathsEnforceRoleWithoutPersistence` MockMvc(익명 401, USER/ADMIN/위조 403, CAREGIVER 404 확인). 상세 계약은 [매칭 요청 계약](match-requests.md#돌보미-승인거절--icare-23-a)을 따른다.

## 로컬 로그인과 인증 추상화 — ICARE-1

플랫폼 SSO 명세가 아직 없으므로 인증 원천을 `MemberAuthenticator` 인터페이스 뒤로 분리하고, 임시 원천으로 로컬 ID/비밀번호 인증을 구현했다. SSO 명세가 확보되면 SSO 어댑터가 같은 `MemberPrincipal`(canonical `memberId`·표시 이름·역할)을 만들도록 연결하며 업무 서비스·`AccessPolicy`·URL ACL은 바꾸지 않는다. SSO 엔드포인트·프로토콜은 추측하여 만들지 않았다.

| 구성요소 | 역할 |
| --- | --- |
| `kr.gcare.security.MemberAuthenticator` | 자격증명 → `MemberPrincipal`. 알 수 없는 ID·틀린 비밀번호는 `BadCredentialsException`, 검증된 비활성/무역할 계정은 `DisabledException`. |
| `kr.gcare.security.MemberAuthenticationProvider` | Spring Security `AuthenticationProvider` 어댑터. `authenticated(MemberPrincipal)`이 principal 역할과 `ROLE_*` 권한을 함께 담은 세션 토큰을 만들고 자격증명을 보관하지 않는다. 인증 원천 빈이 없으면 `AuthenticationServiceException`으로 실패한다(fail closed). SSO 어댑터도 이 매핑을 재사용한다. |
| `kr.gcare.service.LocalMemberAuthenticator` | `gcare_local_account` 기반 로컬 구현(`persistence` profile). BCrypt 비교를 먼저 수행한 뒤 비활성 여부를 확인하므로 비활성 여부가 틀린 비밀번호로는 드러나지 않는다. 없는 ID도 무작위 더미 해시와 비교해 응답 시간 차이를 줄인다. |
| `kr.gcare.security.LocalPasswordHashTool` | 계정 등록용 BCrypt 해시 생성 도구. 콘솔에서 비밀번호를 에코 없이 두 번 입력받고 해시만 출력한다. |
| `kr.gcare.security.MemberDirectory` / `kr.gcare.service.LocalMemberDirectory` | 관리자 화면용 읽기 전용 회원 조회(`find`, 배치 `findAll`, 역할별 이름 포함·식별자 앞부분 `search`). 표시 이름·역할·사용 여부만 제공하고 연락처는 다루지 않는다. 기본 구현은 `gcare_local_account` 기반이며, 플랫폼 SSO 회원 원천이 명세되면 SSO 어댑터가 별도 구현을 제공한다. 원천 엔드포인트는 추측하지 않는다. |

### 로컬 계정 등록 절차

코드·설정·테스트에 실제 계정이나 기본 비밀번호를 두지 않는다. 계정 관리 화면은 범위 합의 전이므로 만들지 않았고, 운영자가 승인된 DB 작업 절차로 다음과 같이 등록한다.

1. 해시 생성(대화형 터미널 필요, 비밀번호는 셸 기록·인자·출력에 남지 않음):

   ```sh
   ./mvnw -B -q compile dependency:build-classpath -Dmdep.includeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt
   java -cp "target/classes:$(cat target/runtime-classpath.txt)" kr.gcare.security.LocalPasswordHashTool
   ```

2. 출력된 `$2a$10$...` 해시를 다음 템플릿의 `:password_hash`에 바인딩한다. `:login_id`·`:member_id`·`:display_name`은 실제 값으로 바인딩하되 문서·이슈·로그에 기록하지 않는다. 시각은 UTC로 넣는다.

   ```sql
   insert into gcare_local_account (login_id, member_id, display_name, password_hash, enabled, created_at, updated_at)
   values (:login_id, :member_id, :display_name, :password_hash, true, :now_utc, :now_utc);
   insert into gcare_local_account_role (login_id, member_role) values (:login_id, 'USER');
   ```

   역할이 여러 개이면 `gcare_local_account_role` 행을 역할마다 추가한다(`ADMIN`·`USER`·`CAREGIVER`).
3. 비활성화는 `enabled=false`, 비밀번호 변경은 새 해시로 `password_hash`와 `updated_at`을 갱신한다. 이미 로그인한 세션은 만료·로그아웃 전까지 유지된다.

`LocalAuthenticatorTest`는 위 SQL 템플릿과 같은 컬럼으로 합성 계정을 넣어 검증한다.

### 로그인·로그아웃 흐름

- `GET /login`: KRDS 입력 폼(아이디·비밀번호 레이블, `autocomplete="username"`/`"current-password"`, 아이디 자동 초점, Thymeleaf가 넣는 CSRF hidden 필드). 인증 원천 빈이 없으면(`persistence` profile 미활성) 503과 "로그인을 사용할 수 없습니다" 안내만 표시하고 폼을 렌더링하지 않는다. 페이지에 SSO 연계 시 대체된다는 안내를 둔다.
- `POST /login`(`loginId`, `password`, `_csrf`): Spring Security form login. CSRF가 없으면 403.
  - 성공: 세션 ID를 교체(`changeSessionId`, 세션 고정 방지)하고, 로그인 전에 요청한 전체 페이지 GET이 있으면 그 URL로, 없으면 `/account`(역할별 서비스 진입)로 302 이동한다. `/api/**`와 `HX-Request` 요청은 저장·재실행하지 않는다.
  - 실패: 없는 ID·틀린 비밀번호·비활성/무역할 계정·빈 입력 모두 `/login?error`로 302 이동하고 같은 문구("아이디 또는 비밀번호가 올바르지 않습니다.")를 `role="alert"`로 표시한다. 입력 필드는 `aria-invalid`·`aria-describedby`로 오류 안내와 연결한다. 실패 원인·입력한 아이디를 화면에 되돌려 보내지 않는다.
- 로그아웃: 기존 `POST /logout`(CSRF, `/`로 302)과 `DELETE /api/session`(CSRF, 204)이 세션을 무효화하고 `JSESSIONID`를 삭제한다.
- 미인증 요청의 기존 응답은 유지한다: 페이지 302 → `/login`, JSON API 401 `AUTHENTICATION_REQUIRED`, htmx 401 + `HX-Redirect: /login`(컨텍스트 경로 포함).

### TDD 기록

| 체크포인트 | RED | GREEN |
| --- | --- | --- |
| 1. 인증 추상화·로컬 계정 | `./mvnw -B -q -Dtest=LocalAuthenticatorTest test` → 신규 타입 부재로 컴파일 실패 | 7/7 통과 |
| 2. 로그인·로그아웃 웹 흐름 | `-Dtest=LoginFlowTest` → 8건 중 7건 실패(`POST /login` 405, `GET /login` 503) | `LoginFlowTest` 8/8, `WebBoundaryTest.loginWithoutAuthenticatorFailsClosedWithoutForm` 통과 |

회귀: `./mvnw -B verify` 360건 중 1건 실패(이번 변경과 무관한 기존 `WebBoundaryTest.adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions`, 별도 담당), `npm run -s test:ui` 102/102.

### 잔여 위험·미검증

- 로그인 시도 횟수 제한·계정 잠금·지연이 없다. 무차별 대입 방어는 정책 합의 후 계정 잠금 또는 WAF/프록시 제한으로 보완해야 한다.
- 비밀번호 강도·만료·변경 화면, 계정 관리 화면이 없다(빈 값만 거부). 등록은 위 수동 SQL 절차에 의존한다.
- 세션 만료 시간은 서블릿 컨테이너 기본값을 따른다. 운영 세션 정책은 미확정이다.
- 실제 브라우저(PC·모바일)·스크린리더 검수, 해시 도구의 대화형 입력 실행은 미검증이다. MockMvc로만 검증했다.
- 운영 DB DDL·마이그레이션(ICARE-54)과 Hibernate 5.2(유지보수 종료) 조합의 운영 승인은 남아 있다.
- SSO 어댑터 연결: 명세(프로토콜·검증 키·회원 ID 매핑·로그아웃 연동) 확보 후 `MemberAuthenticator` 구현 또는 `MemberAuthenticationProvider.authenticated(...)`를 사용하는 별도 필터로 연결하고, 로컬 로그인 비활성화 여부를 결정한다.

## 남은 검수

실제 SSO ID/권한 매핑, 운영 세션 만료/변조, 게시글·아이·계좌·증빙의 다른 회원 ID 접근, 관리자 정정/열람 감사, 동의/매칭 조건, 관리자가 편집하는 메뉴 구성은 해당 구현 및 운영 연계 후 검수한다. 현재 준비 중 메뉴는 완료된 기능으로 표시하지 않는다. `GET /api/me/consents` MockMvc: 익명 401·USER/CAREGIVER 200·ADMIN-only 서비스 403은 `ConsentPersistenceTest`/`WebBoundaryTest`로 확인했다. `DELETE /api/session` MockMvc: 회원+CSRF 204·익명+CSRF 204(멱등 logout)·CSRF 없음 403은 `WebBoundaryTest`. exact-path: `/api/children`·`/api/care-demands` CAREGIVER 403은 RoleBoundary/WebBoundary 기존커버, trailing slash는 `WebBoundaryTest` 보강분.

## ICARE-3 Referrer 정책 체크포인트

모든 Spring Security 응답에 `Referrer-Policy: no-referrer`를 추가했다. 비공개 화면의 URL·리소스 식별자·조회 조건이 기본 외부 자산 요청이나 외부 이동의 Referer로 전달되지 않도록 공통 필터에서 적용한다. 각 컨트롤러에서 반복 설정하지 않으며 기존 nosniff·frame DENY·캐시/CSRF/인증 경계를 유지한다. 기존 외부 링크의 `rel="noopener noreferrer"`도 유지한다. 헤더 추가는 [Spring Security 4.2 공식 custom headers 가이드](https://docs.spring.io/spring-security/site/docs/4.2.x/reference/html/headers.html#headers-custom)의 StaticHeadersWriter를 사용한다.

TDD RED: WebBoundaryTest에서 공개 홈 응답의 Referrer-Policy가 null이었다. 공통 헤더 한 줄 추가 후 공개 홈/정적 JS·인증된 본인 화면·로그인 redirect·API401·역할403·CSRF403·서비스503의 동일 헤더와 기존 nosniff/frame DENY를 확인했다. JDK8 `./mvnw -B clean verify` Java152건 실패/오류/스킵0·WAR 성공. 해당 테스트는 보안 필터의 응답 경계를 검증하며 실제 운영 프록시/SSO 정책을 증명하지 않는다.

합성 H2/MockMvc fixture의 관리자 화면을 Orca 브라우저에서 열고 별도 포트의 로컬 probe에 기본 fetch·이미지 요청을 보냈다. probe의 두 실제 요청 모두 Referer가 없었고 페이지 응답 헤더 및 CDN TanStack Core 로드를 확인했다. 테스트 주소/본문은 합성 값이며 `.env`/운영 DB·실제 외부 업체에는 접근하지 않았다. 기본 요청 정책의 확인이며 요청별 referrerPolicy를 별도로 덮어쓰는 코드나 전체 지원 브라우저 검수를 대신하지 않는다.

운영 HTTPS/SSL 종료·프록시 응답 헤더·실제 SSO/외부 연계·전체 지원 브라우저·공단 보안 점검과 잔여 파일 검사/다운로드 정책은 남아 있다. ICARE-3는 In Progress를 유지한다.

## 늦은 JSON 응답과 화면 정리

일정·템플릿·심사 결정·아이/수요 공통 폼·돌보미 프로필의 요청 helper는 JSON 본문을 해석한 뒤에도 화면 active와 해당 편집기의 blocked 상태를 다시 확인한다. 해석 중 화면이 정리됐으면 AbortError로 중단해 이미 비운 필드를 다시 채우지 않는다. 일정은 합성 pagehide/지연 JSON의 브라우저 RED/GREEN, 템플릿은 Node 지연 JSON 테스트의 RED/GREEN으로 재현했다. 다른 helper는 동일한 상태 검사를 적용하고 전체 회귀를 확인했으며 각 화면의 지연 응답/실제 BFCache 브라우저 검수는 별도로 필요하다. 최신 Java158·JS65·WAR 성공. 상세 증거는 [일정 화면 체크포인트](calendar-slots.md#krds-본인-일정-화면-체크포인트)에 기록한다.

## ICARE-53 전송·세션·CSP·SRI 헤더

애플리케이션 책임(코드)과 프록시/컨테이너 책임(배포 설정)을 구분한다. 아래 값은 개발 가정이며 공단 보안 점검과 운영 환경 확정 후 조정한다.

### 애플리케이션이 적용하는 항목

- HSTS: `Strict-Transport-Security: max-age=31536000`(includeSubDomains·preload 없음). Spring Security가 요청이 보안 연결(`request.isSecure()`)로 판단될 때만 보낸다. 서브도메인 영향 범위가 미확정이라 includeSubDomains/preload는 합의 후 켠다.
- HTTPS 강제 리다이렉트는 앱에서 하지 않는다. TLS는 프록시/컨테이너에서 종료하므로 리다이렉트 루프 위험이 있고, HTTP→HTTPS 전환은 프록시에서 처리한다.
- 세션 쿠키: `HttpOnly`, `Secure`(`ApplicationInitializer.hardenSessionCookie`). 로컬 HTTP 개발에서만 `-Dgcare.session.cookie-secure=false`로 Secure를 끈다. 운영에서는 끄지 않는다.
- 세션 만료: 비활동 30분(`SESSION_TIMEOUT_SECONDS`, 개발 가정, 합의 필요). Servlet 3.1에는 코드 API가 없어 `HttpSessionListener`로 새 세션마다 설정한다.
- CSP: `default-src 'self'; script-src 'self' 'unsafe-eval' https://cdn.jsdelivr.net; style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net; font-src 'self' https://cdn.jsdelivr.net; img-src 'self' data: blob: https://cdn.jsdelivr.net; connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`.
- 기존 `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`를 유지하며 `SecurityHeadersTest`가 확인한다.
- SRI: 모든 jsdelivr `<script>`/`<link>`에 `integrity="sha384-…"`와 `crossorigin="anonymous"`를 둔다. 버전을 올릴 때는 정확한 URL을 내려받아 `curl -sL <url> | openssl dgst -sha384 -binary | openssl base64 -A`로 해시를 다시 계산한다. `tools/cdn-sri.test.mjs`가 누락·비고정 버전을 막는다. `site.css`의 CDN 폰트(`@font-face`)는 CSS로 로드되어 SRI를 지정할 수 없다.

### CSP 결정과 절충 (임시 허용)

- `script-src`에서 `'unsafe-inline'`을 제거했다(ICARE-55). 모든 페이지 스크립트는 `/assets/*.js` 외부 ES module이며 템플릿에 코드가 있는 인라인 `<script>`는 없다. `tools/inline-script-pages.test.mjs`가 템플릿의 인라인 스크립트와 인라인 이벤트 핸들러 속성을 막고 `SecurityHeadersTest`가 헤더를 확인한다. 새 화면은 데이터 속성과 외부 모듈을 쓴다. 실제 브라우저에서 CSP 위반이 없는지는 [browser-verification.md](browser-verification.md)의 미검증 항목이다.
- `script-src 'unsafe-eval'`: Alpine.js 표준 빌드(`alpinejs@3.17.4/dist/cdn.min.js`)가 `x-data` 표현식을 `Function`으로 평가한다. Alpine CSP 빌드는 표현식 제약 때문에 화면 재작성이 필요해 범위 밖이다.
- `style-src 'unsafe-inline'`: htmx가 주입하는 indicator `<style>`과 템플릿 2곳의 `style` 속성 때문이다.
- 이 상태에서도 외부 출처 제한(jsdelivr 외 차단), `object-src 'none'`, `base-uri`/`form-action`/`frame-ancestors` 제한, 인라인 이벤트 핸들러 속성 없음(감사 결과 0건)의 이점은 유지된다. 스크립트 인라인 실행은 막지만 `'unsafe-eval'`(Alpine)과 스타일 `'unsafe-inline'`이 남아 XSS 완화 효과는 부분적이다.

### 프록시/컨테이너가 해야 할 일 (앱 코드로 대체 불가)

- TLS 종료와 HTTP→HTTPS 리다이렉트. 프록시가 `X-Forwarded-Proto: https`를 전달하고 Tomcat이 이를 신뢰해야 한다(Tomcat 9 `RemoteIpValve` 또는 `Connector scheme="https" secure="true"`). 그렇지 않으면 `request.isSecure()`가 false여서 HSTS가 나가지 않는다.
- SameSite: Servlet 3.1에는 설정 API가 없다. Tomcat 9 `context.xml`의 `<CookieProcessor sameSiteCookies="lax"/>` 또는 프록시의 `Set-Cookie` 재작성으로 `SameSite=Lax`를 적용한다. 이번 변경에는 컨테이너 설정을 포함하지 않았다.
- 세션 쿠키 Secure는 TLS 종료 방식과 무관하게 항상 설정되므로 프록시 구간이 HTTP여도 브라우저에는 HTTPS로만 전달된다.

### TDD 기록

- RED: `SecurityHeadersTest` 컴파일 실패(`hardenSessionCookie` 등 미존재), `tools/cdn-sri.test.mjs`의 integrity 누락 단언 실패.
- GREEN: `SecurityHeadersTest` 6건 통과, UI 테스트 110건(기존 107 + 3) 통과.
- 미검증: 실제 브라우저에서 CSP가 Alpine/htmx/TanStack 화면을 막지 않는지, 실제 TLS 종료 환경의 HSTS·Secure 쿠키·SameSite 확인.
