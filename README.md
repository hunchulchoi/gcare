# 아이돌봄 매칭 서비스

기존 종합복지플랫폼 연계를 위한 Spring MVC WAR 프로젝트다. 개발 범위와 진행 상태는 [PRD](https://plane.devfor.link/zodiac/projects/9f792987-5f4e-4e1c-88de-3c86fe4c0fe5/pages/fb963b3f-423e-4e7f-aa78-4b4628b15d69/)와 `ICARE-*` 이슈에서 관리한다.

## 개발 실행 환경

- 개발 검증 기준: JDK 8, Maven 3.9.9(Wrapper), Tomcat 9(`javax.servlet`). Node.js는 선택적인 JS 테스트에만 사용한다.
- Spring Framework 4.3.30.RELEASE, Spring Security 4.2.20.RELEASE, Thymeleaf Spring 4 연계 모듈 3.0.15.RELEASE.
- 업무 영속성은 JPA(`javax.persistence`)와 Hibernate ORM 5.2.18.Final을 사용한다. DB 제품은 미확정이며 드라이버·dialect는 배포 환경에서 설정한다.
- KRDS HTML Kit 1.1.0, htmx 2.0.11, Alpine.js 3.17.4, SweetAlert2 11.26.25, TanStack Table Core 8.21.3.
- 운영 JDK·컨테이너·SSO·DB 조합은 발주기관 환경 확인 후 확정한다. 개발 검증 버전을 운영 승인 버전으로 간주하지 않는다.

## 빌드·검증

JDK 8을 `JAVA_HOME`으로 지정한다.

```sh
./mvnw clean verify
```

Maven은 Java 테스트와 WAR 패키징만 수행한다. npm 설치·번들·트랜스파일·프런트엔드 빌드는 없다. KRDS·htmx·Alpine.js·SweetAlert2는 버전 고정 CDN으로 로드하며, 직접 작성한 JS/CSS는 원본 그대로 제공한다. 따라서 이용자 브라우저에서 `cdn.jsdelivr.net`에 접속할 수 있어야 한다. 관리자 동의 표는 TanStack Table Core 8.21.3의 브라우저 UMD production 배포본을 CDN으로 로드하고 원본 ES module에서 제어한다. Node용 배포본의 `process.env` 의존성을 브라우저에 가져오지 않는다.

`target/gcare.war`를 Tomcat 9의 `webapps`에 배포하면 `/gcare/`에서 접속한다. 컨텍스트 경로는 Thymeleaf 링크와 인증 응답에 반영된다. 배포에는 Node.js가 필요하지 않다.

선택적인 UI 이벤트 검증은 다음 명령으로 실행한다(의존성 설치 없음).

```sh
node --test tools/*.test.mjs
```

## 첫 체크포인트 — ICARE-1

- 공통 Thymeleaf fragment와 KRDS 스타일의 홈·로그인 안내·내 정보 페이지.
- 미인증 페이지 접근은 로그인으로 이동하고 JSON API는 401을 반환한다. htmx 요청은 401과 `HX-Redirect`를 반환한다.
- Spring Security의 CSRF, 세션 기반 보안 컨텍스트 및 POST 로그아웃을 적용한다. 사용자 이름은 HTML 이스케이프하여 렌더링한다.
- 실제 SSO 명세가 없어 인증 원천을 `MemberAuthenticator`로 추상화하고 임시 로컬 ID/비밀번호 로그인(`/login`, BCrypt, `persistence` profile 필요)을 제공한다. 하드코딩 계정·기본 비밀번호·헤더 신뢰 인증은 없다. 계정 등록 절차와 잔여 위험은 [로컬 로그인과 인증 추상화](docs/access-control.md#로컬-로그인과-인증-추상화--icare-1)를 참고한다. SSO 명세가 확보되면 SSO 어댑터로 대체한다.
- 역할별 권한·동의 기능과 관리자 동의 TanStack Table을 후속 체크포인트에서 추가했다. 실제 DB/SSO 연결·다른 업무 CRUD·알림 발송은 아직 구현하지 않았다.

## 권한 체크포인트 — ICARE-2

검증된 SSO 회원 ID·표시 이름·역할을 `MemberPrincipal`에 매핑하고, 인증 토큰의 권한과 함께 확인한다. 일반 문자열 principal이나 요청의 역할 파라미터/헤더는 역할 인증으로 인정하지 않는다.

`/admin`, `/user`, `/caregiver` 및 각 API/파일 경로는 해당 역할로 제한된다. 내 정보에서 승인된 역할의 서비스 메뉴로 이동할 수 있다. 아직 구현하지 않은 세부 업무는 준비 중으로 표시한다. 게시글/아이/증빙 등 실제 데이터 접근 검수는 해당 CRUD 구현 시 수행하며, 공통 정책 테스트만으로 완료 처리하지 않는다.

소유권 정책은 `AccessPolicy.canManageOwned`에 영속 데이터에서 읽은 소유자 ID를 전달한다. 요청자가 보낸 owner ID나 표시 이름을 소유권 근거로 사용하지 않는다. 관리자 조회·정정은 관리자 경로와 감사 기록을 사용한다.

## 민감필드 저장 보호 — ICARE-3 / ICARE-18

아이 민감정보·상세주소 저장에 사용할 JDK 8 AES-256-GCM 구성요소를 추가했다. 키는 배포 환경에서 주입하고 레코드·소유자·필드 문맥을 암호문 인증에 포함한다. 합성 데이터·무작위 테스트 키로 암복호화와 거부 경계를 확인하고 아이 CRUD 저장에 연결했다. 운영 DB·키 검수는 아직 수행하지 않았다. 키 주입·형식·잔여 범위는 [민감필드 저장 보호](docs/sensitive-storage.md)에 기록한다.

## 현재 검증 체크포인트

JDK 8 `./mvnw -B clean verify`에서 Java 194건과 WAR 빌드가 통과했다. JPA/API/Thymeleaf 통합 검증은 테스트 전용 H2 메모리 DB를 사용하며 H2/테스트 클래스는 WAR에 포함하지 않는다. `node --test tools/*.test.mjs`에서 UI 입력·사본·권한/수명주기·시간/월간 투영·저장 후 조회 실패·지원 분류·관리자 정정/감사 경계를 포함한 JS 98건이 통과했다. 브라우저 체크포인트는 각 기능 문서에 기록하며 운영 DB/JNDI·SSO·정책·키 연계와 전체 접근성은 별도 검수 대상이다.

## 본인 아이정보 API — ICARE-18

복수 아이 JPA CRUD, 동의·소유권·암호화·중복 등록·revision과 `/user/children` KRDS 관리 화면을 연결했다. `/api/children`의 목록/등록과 `/{childId}`의 상세/전체 수정/조건부 보관 삭제를 제공한다. 정책 미설정 시 민감정보·작성완료·삭제를 차단하며 수요 연결·확정 후 공개는 아직 구현하지 않았다. 필드·헤더·정책·검증은 [아이 API·화면 계약](docs/children.md)을 참고한다.

## 연계 확인 사항

### 영속성 방향

엔티티와 Repository는 표준 JPA 매핑·JPQL/Criteria를 우선하고 트랜잭션은 서비스에서 관리한다. DB 접속정보와 DB 전용 설정은 배포 환경에 둔다. `.env`의 PostgreSQL 정보는 운영 DB 확정을 뜻하지 않는다.

JPA는 DB별 드라이버·스키마·인덱스·잠금 검증을 대신하지 않는다. DB 제품 확정 후 실제 DB에서 동시성 제약과 마이그레이션을 검증한다. 운영 스키마의 자동 생성·변경·삭제는 금지한다.

JPA 의존성·EntityManagerFactory·트랜잭션 설정을 연결했다. `persistence` profile에서 컨테이너 JNDI DataSource를 사용하고 스키마는 `validate`만 수행한다. 동의 문안·현재 상태·이력 엔티티와 JSON API, KRDS 본인 동의 화면(`/account/consents`)을 구현했으며 실제 DB 연결·마이그레이션은 아직 미구현이다. 활성화 방법과 잔여 작업은 [영속성 연계 문서](docs/persistence.md)와 [동의 API 계약](docs/consent.md)을 참고한다. Spring 4 연계 기준은 [공식 JPA 가이드](https://docs.spring.io/spring-framework/docs/4.3.30.RELEASE/spring-framework-reference/html/orm.html#orm-jpa)를 따른다.

### SSO

ICARE-1 완료에는 기존 소스·회원 식별 규칙, SSO 프로토콜/검증 키·성공/실패/로그아웃 흐름, 세션 만료 정책과 운영 환경이 필요하다. 이미 인증된 플랫폼 세션의 Spring Security 컨텍스트 또는 검증된 인증 제공자와 연결하며, 요청 파라미터·일반 HTTP 헤더로 회원/역할을 신뢰하지 않는다. 현재는 임시 로컬 로그인이 같은 `MemberAuthenticator` 경계를 사용하며, SSO 어댑터가 같은 `MemberPrincipal`을 만들도록 연결하면 업무 서비스는 변경하지 않는다.

KRDS 기준은 [공식 개발자 가이드](https://www.krds.go.kr/html/site/outline/outline_03.html), Spring 4 연계는 [Thymeleaf 공식 가이드](https://www.thymeleaf.org/doc/tutorials/3.0/thymeleafspring.html)를 참고한다. Bootstrap은 사용하지 않는다.

## 돌봄 수요 API — ICARE-17

본인 수요 CRUD·주소 암호화·일정·복수 아이 연결을 구현했다. KRDS 수요 관리 화면을 연결했다. 검색 진입·제출 snapshot·기존 매칭 변경 정책은 남아 있다. [수요 API 계약](docs/care-demands.md)에 정책과 검증 범위를 기록한다.


## 돌보미 작성본 — ICARE-11

본인 사전정보의 전체 항목·암호화·revision·임시저장·정책에 따른 작성본 삭제를 JPA/REST로 연결했다. 제출 불변 revision·본인 제출 이력·정책 사본을 연결했다. KRDS 작성·제출·최근 사본 화면을 연결했다. 전체 제출 이력 TanStack Table과 서버 검색·필터·정렬을 연결했다. 심사·승인 공개본·증빙은 남아 있다. 계약과 경계는 [돌보미 작성본](docs/caregiver-profile.md)을 참고한다.


## 증빙 선행 검증 — ICARE-12

바이너리 AES-GCM과 명시적 허용 설정 기반 파일명·시그니처·용량 검증을 추가했다. JPA 격리 업로드·불변 파일 버전·본인 메타데이터를 연결했다. 유형별 현재 선택·보관 삭제·프로필 제출 파일 FK를 연결했다. ClamAV INSTREAM 클라이언트와 원본 해시를 확인하는 내부 검사 probe를 연결했다. 검사 요청/결과 JPA 이력·재검증·악성 결과 차단을 연결했다. 실제 엔진·구조 검사·격리 해제·복구/분산 작업·관리자 심사·권한 다운로드·운영 저장 연계는 남아 있다. [증빙 계약과 검증 범위](docs/credentials.md)를 참고한다.


/caregiver/credentials의 KRDS 파일 선택·업로드/현재 선택/보관 삭제/검사 요청과 TanStack 목록을 연결했다. metadata 서버 검색·필터·정렬·live fetch를 제공한다. 실제 브라우저 파일 업로드·컨테이너·검사 완료/다운로드와 전체 접근성 검수는 남아 있다.


증빙별 전체 검사 이력 화면과 서버 검색/결과·기준 버전 필터/정렬/페이지를 연결했다. 합성 22건으로 20건 이후 페이지와 조건 적용을 확인했다. 실제 검사/업로드·운영·전체 접근성 검수는 별도다.

## 관리자 제출 사전정보 조회 — ICARE-13

관리자 제출 사본 목록/상세 REST와 KRDS TanStack Table을 연결했다. 회원 ID·제출 기준·UTC 기간 필터, 서버 검색/정렬/페이지, 불변 사본과 연결 증빙 메타데이터를 제공한다. 정확한 기준/제출/증빙 FK·암호화 사유·심사자·유효기간을 보존하는 항목별 승인·보완·반려/불변 결정 이력 REST를 추가했다. 정책 미설정/증빙 격리 승인은 차단하고 직전 결정/재전송·동시성을 검사한다. KRDS 항목별 처리 폼·TanStack 결정 이력·Swal 확인과 정책/직전 결정 재확인·충돌/조회 실패/권한 변경 처리를 연결했다. 본인 제출의 최신/과거 항목 결과 메타데이터·보완/반려 수정 경로를 추가하고 본인/동의/공개 정책·내부 사유/심사자 제외를 검사한다. 사유 안내·회원 승인 집계/공개·발송은 후속 범위다. [관리자 심사 체크포인트](docs/admin-review.md)를 참고한다.

## 심사 카테고리 초안 API — ICARE-14

관리자 초안 CRUD·서버 검색/필터/정렬/페이지와 불변 변경 이력을 JPA/REST로 연결했다. KRDS 관리자 폼·TanStack 목록/전체 변경 이력과 Swal 확인·live fetch를 연결했다. 정책 설정에 따른 기준 적용 API/버튼과 당시 정의/정책/관리자의 독립 불변 사본 확인 페이지를 추가했다. 적용 사본이 있는 기준 변경은 거절하고 초안 보관·재전송·revision·이력 실패 롤백을 처리한다. 항목별 결정의 정확한 불변 사본 FK를 연결했다. 기존 승인 영향·프로필 공개 범위는 남아 있다. [카테고리 API·화면 계약](docs/review-categories.md)를 참고한다.

## 업무 발송 이벤트 — ICARE-42

항목별 심사 결정과 NotificationEvent를 한 JPA 트랜잭션으로 저장하고 같은 요청/동시 요청 중복·이벤트 실패 롤백·과거 심사 소급 생성 방지를 처리한다. 관리자 메타데이터 GET·종류/회원 필터·서버 검색/정렬/페이지와 KRDS TanStack 조회/Swal 상세·원본 심사 링크를 제공한다. 이벤트는 발송 성공 기록이 아니며 Dispatch/Attempt/작업자·승인 템플릿/연락처/업체·실제 발송은 남아 있다. [발송 모델·검증 범위](docs/data-model.md#notificationevent-구현된-업무-변경-이벤트)를 참고한다.

## 발송 템플릿 작성본 — ICARE-42

관리자 코드/버전별 작성본 REST·본문 암호화·revision·불변 변경 사본·조건부 보관을 연결했다. 작성본은 업체 승인/발송 템플릿이 아니며 원문/변수 표기를 해석하지 않는다. KRDS 작성 폼·TanStack 목록/변경 이력·Swal 저장/보관 확인과 live fetch를 연결했다. 저장 후 재조회 실패·동시 수정·권한 상실·화면 이탈 시 재작업 차단과 본문 제거를 확인했다. 승인/발행·연락처/업체/Dispatch/Attempt·실제 발송/운영 검수는 남아 있다. [작성본 계약](docs/data-model.md#notificationtemplatedraft--notificationtemplatesnapshot-작성본-구현)을 참고한다.

## 돌보미 가능·불가 일정 API — ICARE-29

본인 일정 구간 JPA/REST 등록·수정·조건부 보관과 불변 변경 사본을 연결했다. 역할/소유권·필수 동의·시간 역전·revision·재전송·암호화 사유·이력 실패 롤백을 처리한다. 기간/유형/보관 필터·정렬·페이지와 선택 상세를 제공한다. KRDS 월간 보기·편집 폼·TanStack 목록·Swal 확인/변경 사본과 live fetch를 연결했다. 인력 검색·확정 점유/충돌 정책은 남아 있으며 저장 일정을 매칭 가능 판정으로 사용하지 않는다. [일정 API 계약](docs/calendar-slots.md)을 참고한다.

## 관리자 일정 메타데이터 API — ICARE-30

관리자는 저장된 모든 돌보미 일정의 기간·유형·보관 상태·회원/일정 ID 조건을 조회할 수 있다. 표준 JPA scalar 조회로 사유 원문·암호문을 읽거나 반환하지 않는다. typed ADMIN 검사와 서버 검색·정렬·페이지, 읽기 전용 GET을 연결했다. KRDS 관리자 월간/회원 필터·TanStack 목록/메타데이터 상세를 연결했다. 불가 CRUD/감사·확정 점유·가용성 검색 반영은 남아 있다. [관리자 일정 조회 계약](docs/calendar-slots.md#icare-30-관리자-일정-메타데이터-api)을 참고한다.

## 바우처 지원 분류 정의 — ICARE-37

관리자 분류 코드/이름 JPA·REST 등록/수정·조건부 보관과 불변 변경 이력을 연결했다. 표준 검색/정렬/보관 필터/페이지·revision·재전송·경쟁/롤백을 처리한다. 분류 정의는 대상자 승인이나 금액/청구 적용을 변경하지 않는다. KRDS 관리자 등록/수정·Swal 확인/취소·TanStack 서버 검색/상태/정렬/페이지/live fetch와 불변 변경 이력 화면을 연결했다. 금액 버전/계산 단위/한도/적용일·대상자/청구 연계는 남아 있다. [화면 체크포인트](docs/voucher-categories.md)를 참고한다. [분류 정의 계약](docs/data-model.md#voucher-category-분류-정의-api-체크포인트)을 참고한다.

## 관리자 불가 일정 정정 API — ICARE-30

기존 BLOCKED 구간의 시간 수정·조건부 보관 삭제와 AdminAuditLog를 연결했다. 원본 돌보미 사유를 유지하고 관리자 변경 사유를 별도로 암호화하며 일정/불변 사본/감사를 한 트랜잭션으로 저장한다. 본인·관리자 목록/사본에 최근 변경 주체를 표시한다. 관리자 KRDS 시간 정정/보관 폼과 TanStack 검색/필터/정렬/페이지·Swal 감사 상세 화면을 연결했다. 신규 등록의 회원 연계·확정 점유/검색 영향 연계와 운영 검수는 남아 있다. [API·감사 체크포인트](docs/calendar-slots.md#관리자-불가-구간-시간-정정보관-api와-감사--icare-30)를 참고한다.

## htmx 교체 후 화면 초기화 — ICARE-4

첫 로드와 htmx:load에서 페이지 컨트롤러를 등록하고 제거/부분 교체/pagehide에서 이전 인스턴스를 정리한다. 같은 루트의 중복 load는 재등록하지 않으며 관련 없는 영역 교체는 입력/초점을 유지한다. 공유 목록/편집 폼의 재등록과 늦은 이전 JSON 경계를 검증했다. [화면 수명주기·검증 범위](docs/ui-lifecycle.md)를 참고한다.

## 동의 화면 교체·이탈 보호 — ICARE-8/9

확인창·현재 상태/선택값을 정리하고 늦은 JSON/401의 이전 화면 갱신·이동을 차단했다. 내부 카드 교체 후에는 지워진 상태를 서버에서 다시 조회한 뒤 입력을 활성화한다. 잘못된 응답/접근 오류는 상태를 비우고 잠그며 오류 안내에 초점을 돌린다. [동의 화면 검증](docs/consent.md#동의-화면-교체이탈-및-늦은-응답-보호)을 참고한다.

## 역할별 서비스 전체 메뉴 — ICARE-5

`/sitemap`은 인증된 회원에게 부여된 역할의 전체 메뉴를 표시한다. 공통 머리글·하단에서 진입하고 역할별 서비스 메인과 같은 NavigationCatalog/Thymeleaf fragment를 사용한다. 이용자의 아이·수요 관리와 동의 관리, 돌보미의 증빙 관리 진입을 연결했다. 미구현 업무는 준비 중으로 표시하고 링크를 만들지 않는다. 현재 위치·역할별 접기/펼치기를 제공한다. 역할/세션/컨텍스트 경로 테스트와 이용자 브라우저 검수 범위·남은 작업은 [브라우저 검수 기록](docs/browser-verification.md#역할별-사이트맵-체크포인트--icare-5)을 참고한다.

## 프로필 공개 범위 설정 작성본 — ICARE-14

관리자 전용 `/api/admin/profile-visibility`에 공개 필드 설정 작성본·불변 변경 이력 REST를 연결했다. 허용 필드/정책 버전은 명시적 환경 설정이 필요하며 기본 공개 목록은 없다. JPA revision·재전송·동시 수정·이력 실패 롤백을 검사한다. `/admin/profile-visibility`의 KRDS 필드 선택/저장과 TanStack 변경 이력을 연결했다. 승인 공개본·검색/상세/배지 적용은 아직 연결하지 않았다. 계약과 설정/검증 범위는 [심사 기준 문서](docs/review-categories.md#프로필-공개-범위-작성본-api--icare-14)를 참고한다.

## 배포 보안 설정 — ICARE-53

TLS는 프록시/컨테이너에서 종료한다. 프록시는 `X-Forwarded-Proto`를 전달하고 Tomcat은 이를 신뢰하도록(`RemoteIpValve`) 설정해야 HSTS가 나간다. 세션 쿠키는 기본 Secure·HttpOnly이며 로컬 HTTP 개발에서만 `-Dgcare.session.cookie-secure=false`를 쓴다. 세션 비활동 만료는 30분(개발 가정)이다. SameSite는 Tomcat `CookieProcessor` 설정으로 별도 적용한다. CSP·SRI와 절충은 [docs/access-control.md](docs/access-control.md#icare-53-전송세션cspsri-헤더)를 따른다.

## 데모 배포 (gcare-demo.devfor.link)

- `compose.deploy.yaml`과 `deploy/Dockerfile`로 Portainer Git 스택을 만든다. 이미지는 Maven(JDK 8)으로 빌드한 WAR를 Tomcat 9(JDK 8)에 `ROOT`로 올린다.
- DB 접속 정보와 데이터 암호화 키는 Portainer 스택 환경변수로만 넣는다(`compose.deploy.yaml` 머리말 참고). 저장소와 이미지에는 비밀값이 없다.
- TLS는 Cloudflare 터널과 Traefik에서 끝난다. Tomcat은 `RemoteIpValve`로 `X-Forwarded-Proto`를 받아 HSTS·Secure 쿠키를 적용한다.
- 태그를 Forgejo에 푸시하면 Forgejo 웹훅(생성 이벤트)이 Portainer 스택 웹훅을 호출해 다시 빌드·배포한다. Portainer 스택은 `refs/heads/main`을 빌드하므로 `git push origin main` 다음에 태그를 푸시한다. 예: `git tag -a demo-2026.10.15.2 -m "..." && git push origin main demo-2026.10.15.2`.
- 2026-10-15 구성: Portainer 스택 `gcare-demo`(id 56, 자동 업데이트 웹훅·강제 재빌드), Forgejo 웹훅(id 38, create 이벤트), Cloudflare 터널 공용 설정에 `gcare-demo.devfor.link` → Traefik(443) 규칙과 CNAME 추가(변경 전 설정은 호스트에 `config.yml.bak-gcare-demo-<시각>`으로 백업). DB는 같은 서버 base-infra의 `postgres`(스테이지 DB)에 내부 네트워크로 연결한다.
- 공개 데모에는 시험 계정과 시험 데이터만 있다. 시험 계정 비밀번호와 암호화 키는 저장소 밖에 보관한다.
- 역할별 데모 로그인 버튼: 스택 환경변수 `GCARE_DEMO_LOGIN_ACCOUNTS`(예: `ADMIN=stage-admin,USER=demo-user-01,CAREGIVER=demo-cg-01`)를 넣으면 로그인 화면에 역할별 버튼이 생기고 `POST /demo-login`(CSRF 필요)으로 해당 계정에 비밀번호 없이 로그인한다. 설정하지 않거나 비우면 버튼이 없고 `/demo-login`은 404다. 활성 상태이며 해당 역할을 가진 로컬 계정만 로그인된다. 운영 배포에서는 설정하지 않는다.
- 로컬 확인: `docker build -f deploy/Dockerfile -t gcare-demo:local .` 후 `tools/stage-run` 구성으로 실행한다.
