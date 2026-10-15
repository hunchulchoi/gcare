# 브라우저 검증 — 아이정보·관리자 동의 표

증빙의 후속 실제 Tomcat multipart 검증은 [증빙 체크포인트](credentials.md#실제-tomcat-multipart-업로드-체크포인트)에 기록한다. 아래 초기 HTTP bridge 검증과 실행 환경을 구분한다.

## 공통 화면 이탈·캐시 복원 처리 — ICARE-4

각 업무 모듈은 pagehide에서 민감 입력/표와 이벤트·컨트롤러를 정리하지만 기존 app.js는 DOMContentLoaded에서만 초기화했다. 캐시 문서 복귀에는 새 DOMContentLoaded가 없으므로 정리된 화면이 동작하지 않을 수 있다. pageshow.persisted가 true이면 현재 URL을 reload하여 서버 인증·권한·CSRF·동의와 최신 업무 데이터를 다시 받는다. 일반 pageshow에서는 추가 reload하지 않는다. [pageshow 정의](https://developer.mozilla.org/en-US/docs/Web/API/Window/pageshow_event)와 [Chrome의 no-store BFCache 동작](https://developer.chrome.com/docs/web-platform/bfcache-ccns)을 참고했다. no-store만으로 모든 브라우저의 캐시 복원 부재를 가정하지 않는다.

공통 htmx/SweetAlert2 feedback의 unregister 반환값도 pagehide에 once로 연결했다. 이탈 후 비동기 확인 결과가 도착해도 기존 isActive 검사에 따라 issueRequest를 실행하지 않는다. 캐시 복귀 후에는 새 문서에서 공통/업무 이벤트를 다시 연결한다. 이탈 때 정리된 미저장 입력을 브라우저 캐시에서 되살리지 않으며 서버에 저장된 현재 작성본을 조회한다.

RED: pageshow.persisted=true 테스트의 reload 기대 1/실제 0, pagehide 후 htmx:confirm listener 제거 기대 false/실제 true를 확인했다. GREEN: 새 2개 앱 수명주기 검증과 기존 pending confirmation 취소 테스트를 포함한 JS 36건 통과. 최신 JDK8 전체 Java 110건 실패/오류/스킵 0·WAR 빌드 성공, app.js 구문 검사 통과.

Orca WebKit에서 관리자 목록→관리자 메뉴→실제 뒤로가기는 pagehide.persisted=false였고 back_forward 새 문서/23건·첫 페이지 20건을 정상 조회했다. 이 구간은 실제 BFCache 적중 증거가 아니다.

별도로 실제 브라우저에 PageTransitionEvent를 주입했다. 관리자 목록 pagehide.persisted=true 후 표 0행, pageshow.persisted=true 후 새 문서 marker 소멸/navigation=reload/23건·20행과 페이지/API 200을 확인했다. 돌보미 작성본에서도 이탈 이벤트 후 자기소개 입력이 비워지고 복원 이벤트 후 서버의 합성 작성본을 다시 조회했다. 실제 SweetAlert2 확인에는 검증 중 show/hide 애니메이션만 비활성화했으며 pagehide 후 확인 promise가 완료돼도 합성 issueRequest spy 호출은 0이었다. 이 spy는 실제 업무 POST를 보내지 않았다. 재로드 후 이전 확인 상태도 새 문서에 남지 않았다.

이 결과는 이벤트 분기·실제 재로드/재조회·이탈 취소 연결 검증이다. 실제 BFCache 적중, 모바일 freeze/resume, Edge/Chrome/Whale/Firefox/Safari의 합의된 전체 버전, 운영 SSO/DB·스크린 리더/키보드/접근성은 아직 검수하지 않았다. 별도 소유 fixture의 합성 인증·H2만 사용했으며 사용자 미리보기/운영 DB를 변경하지 않았다.

## 환경과 범위

Orca 내장 WebKit 브라우저에서 실제 Thymeleaf 화면·원본 ES module·고정 CDN과 Spring MVC/JPA를 연결하여 조작했다. 테스트 전용 `BrowserFixtureServer`는 127.0.0.1의 임의 포트에서 실행하며 무작위 이름 H2 메모리 DB와 합성 문안/회원·무작위 암호화 키만 사용한다. `.env`·운영 DB·실제 회원·운영 키는 사용하지 않는다.

HTTP 요청은 실제 MockMvc 보안 필터·컨트롤러·서비스로 전달한다. 테스트 회원 인증은 fixture에서 주입하므로 운영 SSO 인증 검수를 의미하지 않는다. CSRF는 같은 MockHttpSession에서 실제 토큰/헤더로 처리하며 브라우저의 토큰 없는 POST가 403으로 거절되는 것을 확인했다. fixture는 URL에 따라 합성 USER/ADMIN을 선택하는 테스트 도구이며 제품 로그인 경로로 제공하지 않는다.

초기 fixture의 MockServletContext가 JS를 `application/octet-stream`으로 제공하여 브라우저 ES module이 실행되지 않았다. fixture의 JS/CSS MIME을 Servlet 컨테이너와 같은 `application/javascript`/`text/css`로 보완한 뒤 확인했다. 제품 코드의 MIME 오류를 발견/수정한 것으로 표현하지 않는다.

## 아이정보 확인 결과

| 조작 | 증거 |
| --- | --- |
| 저장 확인 취소 | HTTP 요청 0건, 처리 잠금 해제 |
| 임시저장 확인 | CSRF 포함 POST 201, 아이 1건 표시 |
| 저장 후 live fetch | 정책·목록·상세 GET 200, 입력한 합성 민감 텍스트 복원 |
| 작성완료 | CSRF 포함 PUT 200, 작성완료 안내·상태 갱신 |
| 보관 삭제 | CSRF/If-Match DELETE 204, 목록 0건·민감 입력값 제거 |
| CSRF 없는 POST | 403 |

입력은 Orca fill과 DOM의 실제 month 값/입력 이벤트로 설정했다. 일부 폼 버튼 활성화는 브라우저 DOM `.click()`으로 수행하고 SweetAlert2 확인/취소는 snapshot의 버튼 ref로 클릭했다. 브라우저 엔진에서 이벤트·스크립트·HTTP·DB를 실행한 증거이며 모든 조작을 물리 마우스/키보드로 검수한 결과는 아니다. snapshot과 screenshot으로 modal 종료 프레임을 갱신한 경우도 있다.

## 관리자 동의 표 확인 결과

- TanStack Table Core CDN을 로드하고 실제 동의 2건을 렌더링했다.
- `terms` 검색에서 1건, 미동의 상태 필터에서 0건, 동의·이력 전환에서 다시 해당 이력을 확인했다.
- 항목 코드 정렬 후 헤더 `aria-sort=ascending`을 확인했다.
- 실제 계산 스타일은 짝수 행 `rgb(244,245,246)`, hover 행 `rgb(238,242,247)`였다.
- 표 바깥의 문서 전체 가로 넘침은 없었고 이 검사 구간의 브라우저 콘솔 오류도 없었다.

총건수/페이지의 DB 기준 동작은 JPA 통합 테스트에서 확인한 바 있으나 이번 브라우저 데이터는 2건이므로 다중 페이지 이동을 실행한 증거는 아니다. 조회 응답의 out-of-order/취소 경쟁도 별도 검수 대상이다.

## 재현

JDK 8을 JAVA_HOME으로 설정하고 저장소 루트에서 실행한다. 테스트 소스·H2는 WAR에 포함하지 않는다.

```sh
./mvnw test-compile org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.mainClass=kr.gcare.support.BrowserFixtureServer -Dexec.classpathScope=test
```

출력된 `FIXTURE_URL`을 열고 테스트 문안/정책이 적용된 아이 화면을 조작한다. 같은 origin의 `/gcare/admin/consents`에서 관리자 표를 확인한다. 테스트 기록은 메모리 DB에만 존재하며 서버 종료 시 폐기된다. 테스트 서버의 인증·문안을 운영 환경에 복사하지 않는다.

## 잔여

운영 DB/JNDI·SSO·실제 문안/정책/키, 모바일·키보드·스크린 리더·대비·부하·실제 이탈/BFCache 복귀·실패/취소 경쟁·다중 페이지·등록 경쟁은 미완료다. 창 이름을 이용한 이탈 이벤트 관찰값을 후속 문서에서 읽지 못했으므로 이번 검증에서 실제 이탈 정리를 통과했다고 기록하지 않는다. 원천 데이터 보존/파기·확정 돌보미 공개·수요 연결도 별도 이슈 범위다.

이번 결과만으로 ICARE-18·ICARE-8/9·보안/디자인 이슈를 Done으로 처리하지 않는다.

## 후속 수요·공통 폼 검증

record-form.js 공통화 후 합성 아이 작성완료가 계속 동작함을 확인했다. 수요 화면에서 기기 시간대 일정·본인 아이·주소를 입력하여 작성완료하고, 재조회 후 아이/주소/시각 복원과 수요 보관 삭제·목록 0건·주소 입력 정리를 확인했다. 모달 확인에는 일부 Swal.clickConfirm을 사용했다. 운영 인증은 여전히 fixture 주입이며 실제 SSO 검수는 아니다.


## 돌보미 작성·제출 화면

합성 CAREGIVER와 정책을 fixture에 추가했다. /caregiver/profile에서 본인 작성본 임시저장·복수 자격 복원·심사 제출·미저장 변경 제출 차단·작성본 삭제/필드와 자격 지움·제출 사본 보존을 확인했다. DOM click/input 이벤트와 Swal.clickConfirm을 일부 사용했다. 삭제 후 제출 버튼은 잠기고 최근 사본에는 기존 합성 자기소개만 유지되었다. 콘솔 메시지는 없었다. 사본 대화상자 줄바꿈 오류를 수정 후 재로드하여 white-space=pre-wrap·11개 필드 표시를 확인하고 이미지를 검토했다. 전체 이력 표·증빙·운영 SSO/DB·모바일·전체 키보드·BFCache/경쟁은 남아 있다.


## 전체 제출 이력 표

합성 REST로 제출 3건을 만든 뒤 Orca WebKit에서 TanStack Table 3건/기본 내림차순·오름차순·원본 작성본 버전 필터·정책 불일치 빈 결과·striped를 확인했다. 숫자 검색이 UUID에도 매칭되던 문제를 서버/회귀 테스트로 재현·수정하고 변경된 fixture에서 q=2 한 건/제출 사본 2의 원래 내용·pre-wrap을 확인했다. 합성 pagehide 후 행 정리와 검사 구간 콘솔 메시지 없음도 확인했다. 일부 조작은 DOM click/requestSubmit, fixture 준비는 REST를 사용했다. Orca 연결 실패 때 기존 세션/탭을 재조회했고, 서버 재시작은 검색 코드 변경을 적용하기 위해 수행했다. 모바일·다중 페이지·늦은 응답/실패·실제 BFCache는 남아 있다.


## 증빙 관리 화면

서비스 API로 합성 증빙 3건을 fixture에 준비하고 Orca에서 표/striped·검사 미설정 버튼 잠금·유형/버전 검색·현재 선택 표시 갱신·보관 삭제 후 ACTIVE 0건/ARCHIVED 1건과 버튼 잠금을 확인했다. requestSubmit/DOM click/Swal.clickConfirm을 일부 사용했다. 검사 구간 콘솔 메시지는 없었다. KRDS 파일 업로드 마크업/숨김 input/한국어 선택 버튼은 이미지 검토했다. 소유한 fixture 재실행은 마크업 변경 적용을 위한 것이며 최종 탭/서버는 종료했다. 파일 선택/실제 multipart 업로드·검사 요청 완료·운영/전체 접근성/BFCache·최종 selectionAvailable 경계는 남아 있다.


## 전체 검사 이력

합성 검사 이력 22건으로 Orca WebKit에서 20건/다음 2건, 정책 필터 1건과 페이지 초기화, 결과 필터 0건, 검색 q=v2 1건, 정렬 ascending aria-sort와 화면 이미지를 확인했다. DOM click/requestSubmit/change를 일부 사용했고 검사 구간 콘솔 메시지는 없었다. 소유 탭/fixture 종료. 실제 검사 엔진/TLS·업로드·전체 접근성/BFCache/늦은 응답/운영 검수는 남아 있다.

## ICARE-7 캘린더 화면 폭 점검

본인/관리자 캘린더의 320·390·768·820·1024·1280px 렌더링을 Orca WebKit에서 확인했다. 테스트 서버가 생성한 실제 Thymeleaf HTML을 같은 origin의 iframe srcdoc에 넣어 내부 viewport 크기를 바꿨고 raw JS/CSS·고정 CDN·동일 합성 H2/MVC API를 사용했다. 운영 X-Frame-Options를 변경하거나 운영 페이지를 프레임에 허용한 것이 아니다. 테스트용 렌더링이며 실제 모바일 기기/OS·전체 브라우저·SSO·프록시 헤더 검수를 대신하지 않는다.

RED: 관리자 화면의 날짜 버튼은 768px/820px에서31개, 1024px에서23개의 scrollHeight가 clientHeight를 넘어 글자가 잘렸다. KRDS medium 버튼의 높이 선택자가 단순 calendar-day 규칙보다 우선했고 min-height96px만으로 줄바꿈된 내용을 담지 못했다.

수정: calendar-grid 안의 krds-btn/calendar-day에 범위를 제한해 height:auto를 적용했다. KRDS padding-3 토큰으로 가로 여백을 정하고 날짜·가능·불가·보관을 별도 줄로 표시한다. 월은 화면의 조회 월에 두고 aria-label에는 기존 월/날짜/요일과 전체 건수를 보존했다. 다른 KRDS 버튼의 크기는 변경하지 않았다.

GREEN: 최신 배포 자산을 다시 로드한 본인/관리자 두 화면의6개 폭 모두 날짜 버튼 잘림0·문서 가로 넘침 없음이었다. 390px 관리자 표는 표시343px/전체800px로 표 영역에서 가로 스크롤했고 본인 표는 scrollLeft457에서 관리 버튼이 보였다. 본인 날짜 입력은 320px에서239px, 390px에서309px로 fieldset을 넘지 않았다.

390px 본인 화면에서 시작/종료·불가 유형·합성 사유를 입력하고 Swal 확인 후 등록을 수행했다. popup331.875px가 viewport390px 안에 들어갔고 변경 버전0·저장 안내·본인 월간23→24건 갱신을 확인했다. 새 관리자 조회는 기존24→25건으로 해당 합성 등록을 포함했다. 768px 최종 스크린샷에서 짧은 날짜와4줄 건수가 읽히고 aria-label은 10월1일(목) 및 전체 건수를 유지했다. 마지막 확인 당시 콘솔 메시지는0이었다.

JDK8 ./mvnw -B clean verify Java160건 실패/오류/스킵0·WAR 성공, node --test tools/*.test.mjs JS66건 실패0. WAR raw calendar-slots.js/site.css 바이트 일치·H2/fixture 제외를 확인했다. .env/운영 DB/실제 알림은 사용하지 않았다. 테스트는 합성 인증·키·메모리 DB이며 기존 사용자 미리보기는 보존했다.

전체 사이트의 반응형 흐름, 실제 모바일 native date/month picker·터치·스크린 리더/키보드·전체 브라우저/OS·운영 데이터 양/기관 CI 검수는 남아 있다. ICARE-7은 In Progress를 유지한다.

## 역할별 사이트맵 체크포인트 — ICARE-5

원문 페이지의 SFR-04 메뉴·역할 구분과 Plane ICARE-5의 수용 기준을 확인했다. `/sitemap`을 인증 회원의 서비스 전체 메뉴로 추가했다. 공통 머리글/하단에서 진입하고 홈→현재 페이지 위치를 표시한다. 역할별 details/summary는 기본 펼침 상태이며 접기/펼치기를 제공한다. 화면별 업무 메뉴를 수정할 때 NavigationCatalog의 역할 목록/링크와 공통 serviceMenus fragment를 함께 사용한다. 이는 코드의 공통 관리이며 관리자 메뉴 편집 기능을 구현했다는 뜻은 아니다.

| 역할 | 현재 연결된 화면 (URL) | 준비 중 메뉴 |
| --- | --- | --- |
| 이용자 | 동의 관리 (`/account/consents`), 아이정보 관리 (`/user/children`, [USER URL ACL·서비스 소유권 경계](access-control.md#아이정보-rest-접근-경계--icare-18)), 돌봄 수요 관리 (`/user/care-demands`, [페이지 역할·소유권 경계](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17), 항목별 사본 이력 `/user/care-demands/{demandId}/snapshots`), 신청 내역 (`/user/match-requests`, [매칭 요청 계약](match-requests.md)·[URL ACL](access-control.md#매칭-요청-rest-url-acl--icare-21), API+화면 구현·브라우저 미검수), 돌보미 찾기 (`/user/caregivers`), 관심 돌보미 (`/user/favorite-caregivers`), 만족도·후기 (`/user/satisfaction-reviews`), 바우처 청구 (`/user/voucher-claims`), 입금계좌 관리 (`/user/voucher-account`) | - |
| 돌보미 | 동의 관리 (`/account/consents`), 프로필·심사 (`/caregiver/profile`), 증빙 관리 (`/caregiver/credentials`), 일정 캘린더 (`/caregiver/calendar`), 받은 신청 (`/caregiver/match-requests`, [매칭 요청 계약](match-requests.md#돌보미-승인거절--icare-23-a)·[URL ACL](access-control.md#돌보미-매칭-승인거절-url-acl--icare-23), API+화면 구현·브라우저 미검수), 활동 실적 (`/caregiver/activity-reports`) | - |
| 관리자 | 동의 이력 (`/admin/consents`), 돌보미 심사 (`/admin/profile-submissions`), 심사 기준·공개 범위 (`/admin/review-categories`), 돌보미 일정 (`/admin/calendar`), 프로필 공개 범위 (`/admin/profile-visibility`), 돌보미 현황 (`/admin/caregivers`), 심사 만료자 (`/admin/review-expiries`), 수요자 현황 (`/admin/care-users`), 매칭 내역 (`/admin/match-requests`, 조회 전용), 바우처 지원 분류·금액규칙 (`/admin/voucher-categories` → 분류 변경 이력 → `/admin/voucher-categories/{code}/amount-rules`), 지원 대상자 명단 (`/admin/voucher-eligible-users`), 활동 실적·만족도·후기 (`/admin/activity-reviews`, 조회 전용), 운영 통계·엑셀 (`/admin/statistics`, 조회 전용), 발송 업무 이벤트 (`/admin/notification-events`), 발송 템플릿 작성본 (`/admin/notification-templates`), 알림 발송 이력 (`/admin/notification-dispatches`, 데모 발송) | 바우처 청구 현황 (매칭 정정 기능은 미구현) |

연결 여부는 화면 경로가 구현됐다는 뜻이며 SSO/DB/정책 미연계 상태에서 해당 업무가 운영 가능하다는 보장은 아니다. 각 화면의 503/403/미완료 안내는 유지한다. 미구현 메뉴는 링크 없이 준비 중 텍스트로 표시한다. 이용자 메인의 “돌봄·아이정보” 그룹은 `NavigationCatalog.linksFor(USER)`에 등록된 `아이정보 관리`(`/user/children`) 및 `돌봄 수요 관리`(`/user/care-demands`), `신청 내역`(`/user/match-requests`)의 실경로를 `menuLinks`를 통해 동적으로 참조하도록 연결했다. 돌보미 메뉴 역시 `NavigationCatalog.linksFor(CAREGIVER)`에 `받은 신청`(`/caregiver/match-requests`)을 연결하여 승인·거절 수신함 화면으로 진입할 수 있다. 동의/증빙 진입을 추가했고 기존 역할별 경로·서버 역할 검사를 유지한다. 역할별 서비스 메인과 사이트맵은 같은 fragment 및 링크 목록을 사용한다.

TDD RED/GREEN: `NavigationCatalogTest`를 통해 `linksFor(USER)`의 `아이정보 관리`·`돌봄 수요 관리`·`신청 내역` 경로와 `linksFor(CAREGIVER)`의 `받은 신청` 경로 연결을 확인했다. `linksFor`는 구현 완료된 페이지만 등록되며 미구현 메뉴(`활동 실적` 등)는 '준비 중'으로 안전하게 격리된다. `MatchRequestPageTest` 및 `CaregiverMatchRequestPageTest`(받은 신청 목록·승인/거절 폼·익명 401·비CAREGIVER 403·서비스 부재 503), `WebBoundaryTest`, `RoleBoundaryTest`가 모두 통과했다. 화면 컨트롤러와 Thymeleaf 템플릿은 구현되었으나 실제 브라우저 조작·접근성 검수는 미완료(브라우저 미검수) 상태다.

Orca 내장 브라우저에서 합성 USER·무작위 H2/키·MockMvc HTTP bridge의 실제 Thymeleaf/CDN/원본 CSS를 확인했다. 사용자 사이트맵은 이용자 섹션 한 개, 다른 역할 링크 없음, 동의/아이/수요 경로 `/gcare` 유지다. 같은 origin에서 해당 세 링크를 fetch하여 모두 HTTP 200과 정확한 h1(동의 관리/아이정보 관리/돌봄 수요 관리)을 확인했다. 이는 네이티브 마우스 클릭에 의한 이동 검수가 아니다. summary 초점과 DOM click으로 닫힘/다시 펼침을 확인했다. Orca Enter/Space 호출은 성공 반환했지만 open 상태가 바뀌지 않아 실제 키보드 조작 통과로 기록하지 않는다. 스크린 리더도 미검증이다.

실제 문서의 같은 origin srcdoc iframe에서 390/820/1280폭 레이아웃을 확인했다. 최종 client/scroll 폭은 375/375, 820/820, 1280/1280이고 메뉴 영역은 343/788/1200px, 열은 1/3/4개로 표시됐다. body 스크롤바 때문에 390폭의 client는 375px다. 초기 역할 영역이 240px로 축소되는 것을 확인해 width 100%를 적용하고 재검증했다. 이 관찰은 기기/브라우저 전체 지원이나 전체 접근성 증거가 아니다. console 수집 0건. 테스트용 탭/서버만 정리하고 원래 18084 미리보기와 사용자 탭은 보존한다.

원문 메뉴에 연결된 모든 업무 구현·기존 종합플랫폼 신청내역 연계·메뉴 편집·승인된 이용안내/CI·운영 지표/요약·실제 로그인/DB/정책과 전체 타이틀/현재 위치 정합성·키보드/모바일/지원 브라우저/접근성 인수는 남아 있다. 기능을 메뉴에 나열한 것으로 해당 이슈를 완료 처리하지 않는다. ICARE-5는 In Progress 유지, 브랜치 main, 커밋 미생성이다. .env/운영 DB/외부 발송/배포는 사용하지 않았다.

### 관리자 사이트맵 테스트 정합성 — ICARE-5 후속

`WebBoundaryTest.adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions`는 관리자 사이트맵에 `매칭 내역·정정` 문구를 기대했고 `NavigationCatalogTest`는 해당 문구가 없어야 한다고 검사해 서로 충돌했다. 이력 검색(`log -S "매칭 내역·정정"`) 결과 f55dc8a(ICARE-15)가 메뉴명을 `매칭 내역`으로 바꾸고 `/admin/match-requests`(c0ceb14 API, 4ab9535 화면)를 연결하면서 NavigationCatalogTest만 갱신했다. 해당 화면은 "신청을 정정하거나 취소하지 않습니다"라고 명시한 조회 전용이고 관리자 정정 API도 없으므로 카탈로그가 구현 상태와 맞다. WebBoundaryTest를 `href="/admin/match-requests"`·`매칭 내역` 포함, `매칭 내역·정정` 미포함으로 고쳤다. 정정 기능이 구현되면 메뉴명을 다시 정한다.

같은 체크포인트에서 3299b52의 미연결 `/admin/voucher-eligible-users`를 관리자 메뉴 `지원 대상자 명단`(화면 h1과 동일)으로 `NavigationCatalog`에 등록했다. 서버의 ADMIN 역할 검사는 기존 컨트롤러/URL ACL을 그대로 사용한다. RED: 두 테스트가 eligible 링크 부재로 실패(WebBoundaryTest 30건 중 1, NavigationCatalogTest 6건 중 1). GREEN: `./mvnw -B -Dtest='NavigationCatalogTest,WebBoundaryTest,AdminVoucherEligibleUserPageTest' test` 39건 실패0. 실제 브라우저 메뉴 이동은 미검증이다.

## 돌봄 수요 본인 사본 이력 UI — ICARE-17 슬라이스 B

본인 돌봄 수요의 작성완료(COMPLETE) 시점에 동결된 불변 사본 목록 및 상세 정보를 확인하는 사용자 화면을 연결했다.

| 경로 | 역할 | 방식 | 설명 |
| --- | --- | --- | --- |
| `/sitemap` | USER | 사이트맵 | 이용자 서비스 섹션의 `돌봄 수요 관리`(`/user/care-demands`) 진입 링크 제공 |
| `/user` | USER | 워크스페이스 | `돌봄·아이정보` 그룹 내 `돌봄 수요 관리`(`/user/care-demands`) 진입 링크 제공 |
| `/user/care-demands` | USER | 목록 내 링크 | 등록된 돌봄 수요 목록에서 각 항목별 `사본 이력`(`/user/care-demands/{demandId}/snapshots`) 진입 링크 제공 |
| `/user/care-demands/{demandId}/snapshots` | USER | HTML 페이지 | 수요 요약 및 불변 사본 목록(/api/care-demands/{demandId}/snapshots) SSR 및 상단 복귀 경로 제공 |

### 사이트맵 및 탐색 정합성
* **일관된 진입 경로**: 이용자 서비스 메인(`/user`) 및 사이트맵(`/sitemap`)의 `돌봄·아이정보` 그룹에서 `돌봄 수요 관리`(`/user/care-demands`)로 직접 연결된다.
* **수요별 사본 이력 진입**: 돌봄 수요 관리 화면의 등록 수요 목록 각 항목에 `사본 이력` 링크를 배치하여 개별 수요의 불변 사본 화면(`/user/care-demands/{demandId}/snapshots`)으로 바로 진입할 수 있다.
* **미구현 메뉴 격리 유지**: 활동 실적 등 미구현 메뉴는 링크 없이 '준비 중' 텍스트를 엄격히 유지한다.

### 비민감 원칙 및 화면 계약
* **민감필드 완전 배제**: 상세주소, 주소 암호문, 아이 상세 민감정보는 화면 어디에도 표시하지 않는다.
* **대상 아이 정보 제한**: 사본 상세 조회 시 당시 연결된 대상 아이 정보는 `성별(gender)`, `관계(relation)`, `생년월(birthYearMonth)` 비민감 기본 필드 3종만 표시한다.
* **불변 사본 안내**: 사본은 수정·삭제가 불가능한 과거 시점의 기록임을 사용자에게 명시한다.
* **REST API 연계**: `GET /api/care-demands/{demandId}/snapshots?page&size` 및 `GET /api/care-demands/{demandId}/snapshots/{snapshotId}` 계약을 변경 없이 호출한다.
* **권한 및 인가 경계**: 화면(`/user/**`)의 USER URL ACL 보호 및 서비스 계층 소유권 인가 계약은 [권한 계약](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17)을 따른다.

### 프런트엔드 스택 및 상태 처리
* **KRDS 준수**: KRDS 표준 버튼(`krds-btn`), 테이블(`data-table`), 본문 영역(`inner page-content`) 클래스를 적용했다. Bootstrap은 사용하지 않았다.
* **점진적 향상(Progressive Enhancement)**: 초기 사본 목록은 Thymeleaf 서버 렌더링으로 JS 비활성화 환경에서도 기본 열람이 가능하다. ICARE-51에서 Alpine.js 인라인 구현을 TanStack core 기반 ES module로 교체했다([개정 내용](care-demands.md#프런트엔드-스택--icare-51-개정)).
* **안내 및 예외 처리**: 서비스 미가동(503), 권한 부재(403), 존재하지 않는 수요(404), 빈 사본 목록 상태를 각각 분기 처리하며 오류 시 SweetAlert2로 안내한다.

### 검증
* `CareDemandPageTest` 4건 통과:
  1. `snapshotsPageRequiresUserRole`: 타 역할(CAREGIVER 등) 접근 시 403 및 안내 메시지 확인
  2. `snapshotsPageWithoutServiceReturnsUnavailable`: 서비스 미주입 시 503 반환 확인
  3. `snapshotsPageRendersSnapshotListAndExcludesSensitiveFields`: 정상 조회 200, 뷰 이름 `care-demand-snapshots`, 민감필드 배제 확인
  4. `snapshotsPageReturnsNotFoundWhenDemandDoesNotExist`: 미존재 수요 404 및 메시지 확인
* 명령: `./mvnw -B test -Dtest=CareDemandPageTest,NavigationCatalogTest,WebBoundaryTest` (28건 성공, 실패 0).
* 잔여: 실제 운영 SSO/JNDI 연계 환경에서의 브라우저 E2E 검수(합성 fixture 주입 외 실제 운영 SSO 인증은 미검증 유지), 모바일/스크린 리더 접근성 인수.


## ICARE-37 관리자 금액규칙 화면

- `/admin/voucher-categories/{code}/amount-rules`: ADMIN 전용 KRDS 화면. 기존 분류 변경 이력 페이지에서 진입한다. 미존재/잘못된 분류는 404/400, 서비스 부재는 503이며 작동 가능한 폼을 렌더링하지 않는다.
- 기존 `/api/admin/voucher-categories/{code}/amount-rules`의 GET/POST 및 `/{amountRuleId}` GET/DELETE만 호출한다. 새 버전 추가, 상태(STORED/ARCHIVED/ALL) 필터, 페이지, 저장/보관 후 live fetch, TanStack Table Core와 공통 striped/hover 스타일을 사용한다. API의 버전 내림차순을 유지하고 검색/사용자 선택 정렬은 API 미지원으로 제공하지 않는다.
- 원본 JS를 템플릿의 native ES module에 두고 기존 `page-modules.js`로 htmx/pagehide 수명주기를 관리한다. CDN 버전과 기존 스택을 유지하며 frontend 파일·금액규칙 API 구현은 수정하지 않았다. Swal2 확인 취소는 쓰기를 실행하지 않는다. 보관 버전은 상세만 제공하고 청구/지급 미적용을 명시한다.
- UI의 기술 금액 범위는 양의 safe integer(최대 9,007,199,254,740,991)다. API의 Long 전체 범위를 지원한다고 표현하지 않는다. POST 결과가 불명확하면 자동 재시도 없이 등록을 잠근다. 권한 상실 시 입력/표/대화상자를 정리하고 저장을 잠근다.
- RED: JDK 8 `./mvnw -B -Dtest=VoucherCategoryPageTest test`, 5건 중 새 경로 부재로 3건 실패(`/tmp/gcare-amount-page-red.log`). GREEN: 동일 명령 5건 실패/오류 0(`/tmp/gcare-amount-page-green-confirmed.log`). 실제 Thymeleaf 렌더링·API 경로/분류명 이스케이프·ADMIN/미인증·400/404/503 경계를 검사했다. 템플릿 모듈을 표준입력으로 전달한 `node --input-type=module --check`도 통과했다.
- 합성 H2/관리자/분류 fixture와 실제 CDN으로 확인: 등록 확인 취소 시 POST 0건, 확인 시 201 및 버전1/금액12,000/입력 초기화, 보관 DELETE 204 후 STORED 목록 0건, ARCHIVED 필터 1건/보관 버튼 없음/읽기 전용 상세. 추가 21건은 테스트용 API 호출로 생성했고 화면의 20/1건 페이지 이동·버전22 선두를 확인했다. 초기 등록은 Orca fill/click, 일부 보관·페이지/필터·수명주기 조작은 DOM API로 수행했다.
- htmx 정리 이벤트에서 상세/확인 대화상자 닫힘, 입력/표 제거, 저장 잠금·aria-busy=false 및 추가 POST 없음(등록1+테스트 데이터21=총22건)을 확인했다. 모의 GET 403에서 표0/저장 잠금/권한 안내/대화상자 없음/aria-busy=false, 검사 구간 브라우저 콘솔 오류0건이었다. fixture HTTP 기록: `/tmp/gcare-amount-page-browser.log`.
- 미검증: 운영 SSO/DB, 실제 역할 변경·동시 운영, 모든 키보드/스크린리더·모바일/전체 브라우저, 지연 응답 순서·통신 단절 결과 불명확 시나리오. 모의403과 합성 데이터 검증을 운영 검수로 간주하지 않는다. 금액 단위/산정/청구/지급 적용은 이번 화면 범위가 아니다.
- 최종 JDK 8 `./mvnw -B verify`: 전체 Java 219건 실패/오류/skip 0, WAR 패키징 성공(2026-10-14 14:07:57 KST). 로그: `/tmp/gcare-amount-page-verify.log`. Maven 실행 전 실제 Maven 프로세스 부재를 확인했으며 병렬 실행하지 않았다.
- 통합 체크포인트: JDK 8 `./mvnw -B verify` 전체 222건/실패0/오류0/skip0, WAR 성공, 2026-10-14 14:13:39 KST. 로그: `/tmp/gcare-icare37-nav-verify.log`.
- 메뉴 발견성 RED/GREEN(11건/실패2 → 11건/실패0): `/tmp/gcare-amount-navigation-red.log`, `/tmp/gcare-amount-navigation-green.log`.
- 금액 화면 PageTest RED/GREEN 및 합성 브라우저: `/tmp/gcare-amount-page-red.log`, `/tmp/gcare-amount-page-green-confirmed.log`, `/tmp/gcare-amount-page-browser.log`.
- 금액규칙 API 선행 RED/GREEN: `/tmp/gcare-jpa/voucher-amount-rule-red.log`, `/tmp/gcare-jpa/voucher-amount-rule-green.log`.
- 금액규칙 API 경계 선행 RED/GREEN: `/tmp/gcare-jpa/voucher-amount-rule-boundary-red.log`, `/tmp/gcare-jpa/voucher-amount-rule-boundary-green.log`.

## ICARE-53 CSP·SRI 브라우저 검증 상태

CSP(ICARE-55 이후 `script-src`는 `'unsafe-eval'`만 허용, 스타일은 `'unsafe-inline'` 허용)와 CDN SRI 해시를 추가했으나 실제 브라우저(BrowserFixtureServer) 실행은 하지 않았다. 위험: SRI 해시 오류나 CDN 응답 변경 시 KRDS CSS, htmx, Alpine.js, SweetAlert2, TanStack 로드가 막힌다. 정책과 해시는 헤더·정적 테스트로만 확인했다. 배포 전 PC 브라우저에서 개발자 도구 콘솔의 CSP/integrity 오류가 없는지, 대표 화면(로그인, 표 화면, 확인 대화상자)이 동작하는지 확인해야 한다. 상세는 [access-control.md](access-control.md#icare-53-전송세션cspsri-헤더)를 따른다.

## ICARE-43 알림 발송 이력 화면 검증 상태

`/admin/notification-dispatches`(TanStack 표, 서버 필터·정렬·페이지, 통계 카드, 상세 타임라인, 내용 보기, 기한 도래 처리 버튼)를 구현했다. 자동 검증은 Spring MockMvc(권한, 마크업, 메뉴/사이트맵 링크)와 node 단위 테스트(조회 조건, 라벨, 텍스트 노드 전용 대화상자 내용)다. **실제 브라우저 실행은 하지 않았다(미검증)**: TanStack 표 렌더링, 정렬 aria-sort 갱신, 디바운스, 오래된 응답 무시, SweetAlert2 확인·결과·미리보기 표시와 초점 복귀, 중복 클릭 방지, 모바일 넘침, 키보드 조작, 스크린 리더. 데모 배지와 "데모 버전입니다 — 실제로 발송되지 않습니다" 문구가 화면 상단·대화상자 제목에 보이는지도 브라우저에서 확인해야 한다.

## 신청 내역·받은 신청 목록 필터와 확정 버튼 — ICARE-56

`/user/match-requests`, `/caregiver/match-requests`의 필터·검색·정렬·확정 버튼은 Node 단위 테스트(DOM·table-core 대역)와 MockMvc 템플릿 계약으로만 확인했다. 실제 브라우저(Orca/native-container), 실제 TanStack 번들, htmx 루트 교체 후 재등록, 키보드 초점 이동, 태블릿·모바일 넘침은 **미검증**이다. 브라우저 검수 시 확인할 항목: 검색 debounce 후 단일 재조회, 상태·기간 변경의 즉시 재조회, 헤더 `aria-sort` 갱신, 확정 SweetAlert2 취소 시 무요청과 초점 복귀, 409 코드별 안내, 성공 후 표 재조회.

## 돌보미 찾기 화면 — ICARE-19

경로 `/user/caregivers`(USER 전용, 메뉴 "돌보미 찾기"). 자동 검증: `CaregiverSearchPageTest`(KRDS·컨텍스트 경로 URL·SRI·차단 대화상자 부재), `WebBoundaryTest`(영속성 없는 503), `NavigationCatalogTest`, `tools/caregiver-search.test.mjs`(쿼리 구성·오류 문구·필드 표시).

| 항목 | 상태 |
|---|---|
| 조건 변경 시 즉시 재조회, 텍스트 입력은 300ms debounce 후 재조회 | 코드 구현, 브라우저 미검증 |
| 이전 요청 취소와 응답 순서 검증(오래된 응답이 최신 결과를 덮지 않음) | 코드 구현, 브라우저 미검증 |
| 로딩·빈 결과·오류·다시 조회 상태, 헤더 `aria-sort`, 정렬 근거 문구 | 코드 구현, 브라우저 미검증 |
| 정렬 가능한 열은 희망 시급·일정 가능(기간 필요)·프로필 발행이며 공개 범위에 없는 항목의 조건·정렬은 비활성 | 코드 구현, 브라우저 미검증 |
| 돌봄 수요 사본 선택 시 잔여 요청 슬롯 표시, 매칭 요청 시 SweetAlert2 확인 후에만 `POST /api/match-requests` 전송, 409 코드 5종 한글 안내 | 코드 구현, 브라우저 미검증 |
| 확인 취소·닫기 시 요청 없음, 처리 중 중복 요청 차단, 결과 안내 영역으로 초점 이동 | 코드 구현, 브라우저 미검증 |
| 모바일 폭에서 표 가로 스크롤(`data-table-scroll`) | 브라우저 미검증 |

실제 브라우저(Edge·Chrome·Whale·Firefox·Safari) 확인은 수행하지 않았다. 위 항목은 실제 브라우저 확인 전까지 검수 완료로 보지 않는다.


## 인라인 모듈 외부화와 CSP script-src unsafe-inline 제거 — ICARE-55

활동 실적, 관리자 회원 명부, 관리자 매칭 신청, 지원 대상자 명단, 심사 만료자, 바우처 금액 규칙, 만족도·후기 7개 화면의 인라인 모듈을 외부 ES module로 옮기고 `script-src`에서 `'unsafe-inline'`을 제거했다. 이 작업에서 실제 브라우저 검수는 하지 않았다. 확인한 것은 Java MockMvc 헤더·페이지 테스트와 가짜 DOM 노드 테스트뿐이다.

브라우저에서 확인해야 할 항목은 다음과 같다.

- 7개 화면과 대표 기존 화면(로그인, 돌봄 수요, 신청 내역)을 열어 개발자 도구 콘솔에 CSP 위반(`Refused to execute inline script`)과 SRI 오류가 없는지 확인한다.
- 각 화면의 첫 목록 조회, 필터·검색(debounce)·정렬·페이지 이동, 빈 결과·오류·재시도 표시가 이전과 같은지 확인한다. 표 확장 스크립트(TanStack)가 app.js module보다 먼저 준비되어 목록이 뜨는지도 본다.
- 활동 실적 등록, 후기 등록, 지원 대상자 등록·수정·삭제·업로드, 금액 규칙 등록의 SweetAlert2 확인창에서 취소하면 요청이 나가지 않고 확인하면 한 번만 나가는지, 처리 후 초점이 돌아오는지 확인한다.
- htmx로 화면 영역을 교체하거나 뒤로 가기(BFcache)로 돌아왔을 때 목록이 한 번만 조회되고 이벤트가 중복되지 않는지 확인한다.
- 세션 만료(401)에서 로그인 화면으로 이동하고 권한 오류(403) 안내가 나오는지 확인한다.
- Edge, Chrome, Whale, Firefox, Safari에서 같은 항목을 확인하고 PC·태블릿·모바일 폭에서 표 넘침과 키보드 조작을 확인한다.
- 남은 CSP 허용은 `script-src 'unsafe-eval'`(Alpine 표준 빌드)과 `style-src 'unsafe-inline'`(htmx indicator style)이다. 스타일 위반 경고가 새로 생기는지 함께 본다.

## 관리자 바우처 청구 화면 — ICARE-40

- 구현: `/admin/voucher-claims`(TanStack Table Core 서버 필터·정렬·페이지, 상세 패널, 계좌사본 내려받기, 현재 조회 조건의 CSV 내려받기). 단위 테스트(`tools/admin-voucher-claims.test.mjs`)와 MockMvc 통합 테스트만 수행했다.
- 미검증(실제 브라우저에서 확인할 것): 필터 변경·검색 debounce 후 표와 합계 갱신, 연속 조회에서 오래된 응답 무시, 정렬 헤더 `aria-sort`, 상세 열기·닫기 시 초점 이동과 복귀, 계좌사본 내려받기, CSV를 Excel로 열었을 때 한글·수식 방지(`'` 접두), 413 안내 문구, 모바일 폭 가로 스크롤, 키보드만으로 조작, 스크린리더 안내, Edge·Chrome·Whale·Firefox·Safari.

## 관심 돌보미 화면 — ICARE-20

경로 `/user/favorite-caregivers`(USER 전용, 메뉴 "관심 돌보미")와 돌보미 찾기(`/user/caregivers`)의 관심 토글. 자동 검증: `FavoriteCaregiverApiTest`(등록·해제 멱등, 승인 대상 검증, 소유권, 100명 제한, 검색 연동), `FavoriteCaregiverPageTest`(KRDS·컨텍스트 경로 URL·SRI·차단 대화상자 부재), `WebBoundaryTest`, `NavigationCatalogTest`, `PostgresDdlContractTest`, `tools/favorite-caregivers.test.mjs`.

| 항목 | 상태 |
|---|---|
| 검색어 debounce 후 재조회, 상태 필터·정렬·페이지 변경 즉시 재조회, 이전 요청 취소 | 코드 구현, 브라우저 미검증 |
| 관심 해제는 SweetAlert2 확인 후에만 `DELETE` 전송, 취소 시 무요청, 성공 후 표 재조회와 결과 안내로 초점 이동 | 코드 구현, 브라우저 미검증 |
| 승인이 끝난 돌보미는 "현재 이용 불가"로 표시하고 상세 없이 해제만 제공 | 코드 구현, 브라우저 미검증 |
| 돌보미 찾기 표·상세의 관심 버튼 `aria-pressed` 갱신과 토글 후 초점 유지 | 코드 구현, 브라우저 미검증 |
| 모바일 폭에서 표 가로 스크롤 | 브라우저 미검증 |

실제 브라우저 확인은 수행하지 않았다.

## 관리자 운영 통계 화면 — ICARE-44/45

경로 `/admin/statistics`(ADMIN 전용, 메뉴 "운영 통계·엑셀"). 자동 검증: `AdminStatisticsApiTest`(1수요·3요청, 분모 0, 취소 청구 제외, 2시간 구간 경계, 기간 경계, CSV, 권한), `AdminStatisticsPageTest`, `NavigationCatalogTest`, `tools/admin-statistics.test.mjs`, `tools/inline-script-pages.test.mjs`.

| 항목 | 상태 |
|---|---|
| 조건(기간·지역·유형) 변경 시 요약 카드·분포 표·CSV가 같은 조건으로 재조회, 이전 요청 취소 | 코드 구현, 브라우저 미검증 |
| 분모 0 비율을 "-"로 표시 | 자동 테스트(모듈) 확인, 브라우저 미검증 |
| CSV 내려받기(UTF-8 BOM, Excel에서 한글·수식 문자 확인) | 서버 응답 자동 검증, Excel 열기 미검증 |
| KRDS 카드·표 스타일, 모바일 폭 표 가로 스크롤, 키보드 조작 | 브라우저 미검증 |

실제 브라우저 확인은 수행하지 않았다.

## E2E 결함 수정 — ICARE-60

실제 Chromium 종단 실행에서 발견한 결함의 수정 기록이다. 수정 후 Chromium 재확인은 조정 담당자가 병합·재배포 후 수행하며 이 문서의 항목은 자동 테스트까지 확인했다.

| 결함 | 원인과 수정 | 자동 검증 |
|---|---|---|
| D1 표가 비어 `e.renderValue is not a function` | 모듈이 TanStack 열 정의의 기본 `cell`에 원시 값을 넘겼다. 열 표시 형식을 `meta.format`으로 옮기고 `table-cell.js`의 `cellText()`로만 그린다 | `tools/fixtures/table-core-8.21.3.umd.js`(CDN과 같은 SRI 해시의 실제 라이브러리, 테스트 전용)를 `match-requests.test.mjs`가 사용. RED에서 같은 오류로 실패 확인. `table-cell.test.mjs`는 `columnDef.cell` 사용을 금지 |
| D2 JS 생성 체크박스가 보이지 않음 | 맨 입력은 KRDS CSS가 숨긴다. `krds-check.js`의 `krdsCheck()`로 `div.krds-form-check > input + label`을 만든다(레이블 "선택", 접근 가능한 이름에 행 식별) | `krds-check.test.mjs`가 모듈이 만든 체크박스·라디오의 래퍼를 검사 |
| D3 공개 범위 문구 모순 | 저장은 `republishAll()`로 공개본을 다시 생성한다. SweetAlert2 확인·결과 문구를 이에 맞춤 | `profile-visibility.test.mjs` |
| 판단 사유가 결정 이력에 안 보임 | 처음에는 표에 "판단 사유" 열을 추가했으나, 이력 목록 API는 계약상 암호화된 사유를 반환하지 않아(ReviewDecisionApiTest) 열이 항상 "-"였다(재점검에서 발견). 열을 빼고 상세 버튼을 "사유·사본 확인"으로 바꿔 사유는 결정 사본 대화상자에서만 보이게 했다. 업무 기록 타임라인의 대상(`PROFILE_SUBMISSION`)은 올바르며, 결정 요청의 `note`는 API 전용 필드다 | `review-decisions.test.mjs` |
| 목록 동작 이름 | 등록 후 "실적 보기/수정", "후기 보기/수정" (목록 항목의 `reportRegistered`/`reviewRegistered`) | `MatchRequestApiTest`, `ActivityReportApiTest`, `SatisfactionReviewApiTest`, `page-module-contracts.test.mjs` |
| 관심 버튼 접근 가능한 이름 | `aria-label`을 "관심 등록: {id}" 형태로 보이는 글자로 시작 (WCAG 2.5.3) | `caregiver-search.test.mjs` |
| 업무 기록 첨부 입력 | `/caregiver/credentials`와 같은 KRDS 파일 선택 패턴 | `work-notes.test.mjs` |

기대된 404(현재 작성본 없음, 아직 등록하지 않은 실적·후기)의 콘솔 소음은 API 계약(404 코드)을 그대로 두고 바꾸지 않았다. 클라이언트와 테스트가 404를 "없음"으로 해석하므로 200 빈 응답으로 바꾸면 계약 변경이 크다.
