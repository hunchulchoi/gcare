# 본인 아이정보 REST API — ICARE-18 / SFR-10

## 구현 범위

`persistence` profile에서 Child 엔티티·Repository·서비스·JSON API를 활성화한다. 복수 아이의 본인 등록·목록·상세·전체 교체·보관 삭제, 임시저장/작성완료, 동의·암호화·revision 경계와 KRDS 화면을 연결했다. 수요-아이 연결·확정 매칭 공개는 후속 범위다.

USER 역할과 인증 토큰 권한을 `AccessPolicy`로 검사하고 소유자는 인증된 `MemberPrincipal`에서만 얻는다. 조회·변경은 child ID와 소유자 ID를 함께 검색하며 타인 아이와 삭제된 아이는 404로 처리한다. 돌보미와 ADMIN 단독 역할에는 이 본인 API를 제공하지 않는다. 관리자·확정 돌보미 공개는 별도 승인된 업무 경로에서 구현해야 한다.

## 경로·응답

| 경로 | 메서드 | 계약 |
| --- | --- | --- |
| `/api/children` | GET | 본인 활성 아이 요약 배열. 민감필드 미반환 |
| `/api/children/form-policy` | GET | 작성완료 가용 여부·필수 필드·민감정보 동의·보관 삭제 가용 여부 |
| `/api/children` | POST | JSON과 `Idempotency-Key` UUID 헤더. 성공 201 + Location + ETag |
| `/api/children/{childId}` | GET | 본인 상세. 민감정보 동의 확인 후 평문 반환, ETag |
| `/api/children/{childId}` | PUT | JSON으로 전체 현재 값을 교체. 성공 200 + ETag |
| `/api/children/{childId}` | DELETE | `If-Match: "<revision>"` 필요. 승인된 보관 삭제 모드에서 204 |

모든 응답은 `Cache-Control: no-store`이며 변경은 CSRF 헤더를 요구한다. owner/member/role을 요청 본문에 받지 않고 알 수 없는 JSON 필드는 거부한다. child ID와 등록 요청 키는 소문자 canonical UUID 문자열이다. POST/PUT 응답은 민감필드를 포함하지 않는 요약이다.

JSON 입력은 `gender`, `relation`, `birthYearMonth`, `allergy`, `medication`, `disabilityDisease`, `notes`, `writeStatus`, `expectedRevision`이다. 등록은 `expectedRevision=-1`, 수정은 조회 응답 revision을 전달한다. PUT에서 빠진 값은 null로 교체하므로 부분 수정처럼 사용하지 않는다. 완료 상태는 `DRAFT`/`COMPLETE` 기술 구현 코드이며 운영 상태 정책과 정합성을 확인해야 한다.

성별 최대 16자, 관계 64자, 각 민감 텍스트 4000자와 유효한 UTF-8 문자열을 허용한다. 생년월은 0001~9999년의 `YYYY-MM` 형식과 실제 월(01~12)을 확인한다. 성별/관계 코드 사전·연령 범위·생년월의 업무 허용 범위는 기관 기준 확정 전 임의로 정하지 않았다.

## 동의·저장 보호

목록·상세·등록·수정은 역할별 최신 필수 동의를 확인한다. 민감필드를 저장하거나 기존 민감필드를 수정/읽는 경우 추가로 설정된 민감정보 항목의 최신 문안 동의를 요구한다. 필수·민감정보 동의가 철회되거나 이전 문안이면 관련 경계에서 403을 반환한다. 미확정 철회 효과를 기존 매칭 취소나 파기로 확대하지 않는다.

일반 목록에는 성별·관계·생년월·작성 상태·revision·시각만 포함하며 민감 텍스트, 암호문, 소유자 ID는 제공하지 않는다. 상세에서도 인증된 본인과 동의 검사를 통과한 뒤에만 복호화한다. 알레르기·복약·장애/질환·유의사항은 [SensitiveFieldCipher](sensitive-storage.md)의 인증된 binary envelope로 저장하고 record ID·DB 소유자 ID·고정 field 이름으로 문맥을 묶는다. 키 누락·변조는 503이며 평문 저장/빈값 반환으로 대체하지 않는다.

## 정책 설정

| 환경 설정 | 의미 | 미설정 처리 |
| --- | --- | --- |
| `gcare.consent.sensitive-item-code` | 기관 승인 민감정보 동의 항목 코드 | 민감정보 저장/반환 503 |
| `gcare.child.required-fields` | 승인된 완료 필수항목: `gender`, `relation`, `birthYearMonth` 중 쉼표 목록. 필수항목 없음의 명시 승인 값은 `NONE` | COMPLETE 503, 일반 DRAFT 경로 유지 |
| `gcare.child.deletion-mode` | 보관 삭제를 승인한 경우 `ARCHIVE` | DELETE 503 |

제품 기본값은 제공하지 않는다. 테스트의 `sensitive` 문안 코드·완료 항목·ARCHIVE는 합성 테스트 정책이며 기관 승인이나 운영 기본값을 의미하지 않는다. 실제 키 주입은 별도 [저장 보호 설정](sensitive-storage.md)을 사용한다.

ARCHIVE는 활성 목록에서 제거하고 현재 원천 행을 보존한다. 물리 삭제·파기·보존 기간·기존 수요/매칭 영향은 미구현이며 승인이 필요하다. 반복 삭제는 같은 소유자의 이미 보관된 행에서 현재/직전 revision이면 204로 유지한다. 동의 철회 이후의 보관 삭제는 소유권과 명시된 삭제 정책으로 제어하고 신규 민감정보를 반환하지 않는다.

수요 연결 구현 후 활성 CareDemand가 참조한 아이 삭제는 409 CHILD_IN_USE로 제한한다. UI는 이 경우 정보 변경 충돌과 구분해 사용 중 안내를 제공한다. 아이 수정/보관 삭제와 수요의 아이 선택은 PESSIMISTIC_WRITE 행 잠금을 공유한다. 수요에서 해제하거나 수요를 보관한 뒤 참조가 없는 상태를 확인해야 하며 실제 DB의 연결/삭제 경쟁 검수는 아직 남아 있다.

## 중복·동시 변경

등록 요청 키는 `(member_id, create_request_key)` UNIQUE로 보호한다. 동일 키·같은 현재 값의 반복 등록은 같은 child ID를 반환하며 다른 값 또는 보관된 행의 재사용은 409다. 이미 수정된 레코드에 과거 등록 payload를 재전송한 경우에도 새 아이를 만들거나 현재 값을 덮어쓰지 않는다. 최초 동시 등록 경쟁은 제약 충돌 409로 처리하고 후속 재조회/동일 키 요청으로 복구하도록 설계했다. 해당 경쟁의 실행 검수는 아직 남아 있다.

PUT은 JPA `@Version`과 expectedRevision을 확인한다. 현재/직전 revision의 동일 값 재전송은 값을 재암호화하거나 revision을 증가시키지 않는다. 그 외 오래된 변경은 409다. DELETE의 If-Match 불일치는 412이며 약한 ETag·와일드카드·잘못된 숫자는 거부한다. 일반 입력 오류 400, 권한/동의 403, 없는 본인 리소스 404, 충돌 409, 키/저장소/정책 준비 실패 503을 안전한 코드로 제공한다.

## JPA 매핑

`gcare_child`는 UUID 문자열 PK, 외부 SSO 소유자 ID, 등록 요청 키, 일반 필드, 4개의 bytes/BLOB 민감필드, 작성 상태, revision과 생성/수정/보관 시각을 저장한다. 회원 FK·실제 DB BLOB 타입·인덱스·보존/파기는 운영 환경 확인 후 마이그레이션에 반영해야 한다. 제품 자동 DDL은 `validate`를 유지한다.

## 검증

### KRDS 아이정보 화면

`/user/children`과 이용자 메뉴의 아이정보 관리 링크를 연결했다. 서버가 본인의 아이 요약과 정책 가용 상태를 렌더링한다. 권한/필수 동의가 없으면 403과 동의 관리 경로를, 영속성 서비스가 없거나 조회가 준비되지 않았으면 503과 다시 불러오기를 제공한다. 해당 상태에서는 동작 가능한 폼을 렌더링하지 않는다.

등록된 아이를 선택하고 기본정보·4개 민감필드를 입력하는 KRDS 폼을 제공한다. 동의 전 민감정보 입력, 미확정 작성완료 기준/삭제 정책에 해당하는 조작은 비활성화한다. 정책 응답에 키·비밀값을 포함하지 않으며 화면 표시와 관계없이 서버가 동의·필수항목·소유권을 재검사한다. 민감정보 동의 가용 표시는 운영 키 검증 완료를 의미하지 않는다.

원본 ES module `children.js`에서 JSON POST/PUT/DELETE와 CSRF·등록 요청 키·revision·If-Match를 연결한다. 저장·보관 삭제·미저장 입력 전환은 SweetAlert2 확인 후 실행한다. 확인/요청 중 중복 조작을 막고 저장·삭제 후 목록/상태를 live fetch한다. 새 등록의 같은 화면 재시도는 요청 키를 유지한다. 화면을 새로 여는 경우까지 등록 의도를 동일하게 추적하는 것은 아니다.

작성완료 필수항목은 브라우저에서 확인한 뒤 조작을 잠그며, 임시저장은 필수항목을 비워 둘 수 있다. 오류/충돌/결과 불명확 시 입력을 자동으로 덮어쓰지 않고 현재 정보 다시 불러오기를 안내한다. 401은 로그인 경로로 이동한다. 저장 성공 후 조회 실패는 저장 실패로 표시하지 않는다. 네트워크/서버 오류로 저장 결과가 모호하면 추가 저장을 잠그고 현재 목록 확인을 안내한다.

미저장 입력·민감정보는 localStorage/sessionStorage·로그에 남기지 않는다. API/DOM 갱신은 텍스트·입력 값으로만 수행한다. 민감정보 동의가 사라진 재조회/403에서는 표시된 민감 텍스트를 지운다. 페이지 이탈/htmx 정리 시 요청·리스너·입력·목록을 정리하고 폼을 잠가 오래된 페이지에서 일반 GET 폼 제출로 값이 URL에 들어가지 않도록 구성했다. 실제 브라우저의 이탈/복귀 검수는 아직 남아 있다.

JavaScript가 없으면 등록 요약은 읽을 수 있고 저장 조작은 비활성화한다. 레이블·fieldset/legend·라이브 안내·초점 복귀·반응형 폼을 제공한다. 버튼·입력·간격·색상은 기존 KRDS 1.1.0 스타일을 사용하며 프론트 빌드를 추가하지 않았다.

테스트 선작성 후 API 미구현 404로 ChildApiTest 6건 모두 실패하는 RED를 확인했다. REST 경로·서비스를 연결한 뒤 6건 통과했고 정책·중복 경계를 추가하여 8건을 확인했다. 첫 테스트 컴파일에서 Spring 4 테스트 API 차이를 수정한 기록은 RED 동작 증거와 구분한다.

H2 메모리 DB·합성 동의/회원·무작위 테스트 키로 암호문 저장과 상세 왕복, 목록 민감필드 미반환, 등록/수정 반복, 타인 GET/PUT/DELETE·돌보미 차단, revision과 완료 정책, 동의 철회, CSRF/owner 주입/생년월 오류, 삭제 정책과 조건부 보관 삭제를 검증했다. 전체 JDK 8 `./mvnw -B clean verify`에서 Java 46건 실패/오류 0과 WAR 빌드 성공을 확인했다.

화면 선행 테스트에서 미구현 경로 404로 2건 실패(19건 중 실패 2)를 확인한 뒤 페이지/정책 API 연결 후 19건을 통과했다. `node --check src/main/frontend/children.js`로 JS 구문을 확인했다. 후속 전체 검증은 Java 48건 실패/오류 0, WAR 빌드 성공이다. 이 결과에는 Thymeleaf 폼 렌더링과 서비스 부재/동의 제한 화면이 포함되며 JS 클릭·확인·live fetch의 실제 브라우저 실행은 포함되지 않는다.

운영 DB/JNDI·SSO·실제 문안/키·기관 정책·최초 등록 경쟁·수요 연결·확정 후 열람·보존/파기·브라우저 검수는 잔여다. ICARE-18을 Done으로 처리하지 않는다.

후속 브라우저 검증에서 합성 데이터로 취소(요청 0), POST 201·PUT 200·DELETE 204와 live fetch/민감 입력 복원·삭제 정리를 실행했다. 범위와 재현 도구, 미완료 항목은 [브라우저 검증](browser-verification.md)에 기록한다. 운영·모바일·키보드·이탈 복귀·실패 경쟁 검수를 대신하지 않는다.

ICARE-18 URL ACL 체크포인트: `/api/children/**`에 typed USER 검사를 추가하여 persistence 유무와 관계없이 비USER(CAREGIVER/ADMIN) 및 역할 위조 요청을 JSON 403 `ACCESS_DENIED`로 거부한다. 익명은 JSON 401이며 쓰기 요청의 기존 CSRF 검사도 유지한다. typed USER는 URL 보안을 통과하고 기존 서비스의 동의·소유권 경계를 적용한다. 상세 URL ACL 및 서비스 권한 경계는 [권한 계약](access-control.md#아이정보-rest-접근-경계--icare-18)을 따른다.
검증: JDK 8 `./mvnw -B -Dtest=WebBoundaryTest,RoleBoundaryTest,ChildApiTest test` RED 44건/실패3(403 기대·404 응답) → GREEN 44건/실패0/오류0/skip0(Role10·Web23·Child11). 로그: `/tmp/gcare-children-acl-red.log`, `/tmp/gcare-children-acl-green.log`(2026-10-14 14:22:45 KST). 목록/form-policy/상세·POST/PUT/DELETE·context path·위조 역할·복수 역할·CSRF를 검사했다.
운영 SSO/DB·브라우저 검수 및 전체 verify는 이번 슬라이스에서 수행하지 않았다. ChildController/Service/Page/template와 CareDemand/Voucher 구현은 변경하지 않았다.
페이지 경계 기존: `ChildApiTest.childPageAndFormPolicyReflectPermissionsAndApprovedSettings`는 `/user/children`의 typed USER 200 및 CAREGIVER 403을 이미 검사한다. 선행 `/tmp/gcare-children-acl-green.log`의 ChildApiTest 11건 통과를 재사용하며 이번 슬라이스는 새 테스트·Maven 실행 없이 문서만 보강했다.
