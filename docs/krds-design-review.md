# KRDS 공통 화면 디자인 정비 — ICARE-6 / ICARE-5 / ICARE-7

## 범위와 기준

2026-10-15 사용자 요청에 따라 Supanova Redesign Engine의 Scan → Diagnose → Fix 순서로 기존 화면을 점진적으로 정비한다. 업무/API 계약·상태·권한·동의·암호화·테이블 live fetch는 변경하지 않는다. 수정 범위는 공통 CSS, 공통 fragment, 메인·로그인·내 정보·역할별 메뉴 템플릿, 필요한 검증과 이 문서다.

기준 리소스는 기존 고정 CDN `krds-uiux@1.1.0`과 Pretendard GOV 400/700이다. [KRDS 디자인 스타일](https://www.krds.go.kr/html/site/style/style_01.html), [레이아웃](https://www.krds.go.kr/html/site/style/style_05.html), [타이포그래피](https://www.krds.go.kr/html/site/style/style_03.html)를 확인했다. 공식 토큰의 본문 17px, 보조 본문 15px, PC 제목 32px·섹션 제목 24px, 모바일 제목 24px·섹션 제목 22px을 사용한다. 메인 배너에는 display-medium(PC 44px/모바일 32px)을 사용한다. 스크린 마진은 PC·태블릿 24px 이상, 모바일 16px 이상으로 유지한다.

Supanova의 독립 HTML·영문 디스플레이 서체·500/600 폰트 추가·Solar 아이콘·임의 강조색·텍스처·스크롤 모션 제안보다 저장소의 KRDS·Thymeleaf·접근성 규칙을 우선한다. 단일 HTML로 전환하거나 새 CDN/라이브러리를 추가하지 않는다. CI·favicon·실제 기관 로고는 미승인이므로 새로 만들지 않는다. 가상의 후기·수치·실존 인물도 추가하지 않는다.

## 진단

| 영역 | 현재 약점 | 정비 방향 |
| --- | --- | --- |
| 타이포그래피 | 섹션 제목이 본문과 비슷하고, 한글 본문의 단어 단위 줄바꿈이 일관되지 않음 | KRDS 역할별 글자 크기·400/700 두께·최소 1.5 줄간격, 한글 keep-all 적용 |
| 메인 | 사진은 있으나 제목 크기가 업무 화면과 같고 단일 로그인 버튼만 강조됨 | 기존 사진 유지, display 토큰과 읽기 폭 조정, 기존 전체 메뉴로 가는 보조 링크, 태블릿·모바일 사진/문구 분리 |
| 공통 레이아웃 | 짧은 화면의 푸터 아래 큰 빈 공간, 메뉴 nav가 내용 폭보다 좁아질 수 있음 | 화면 높이 기반 본문, 안정적인 콘텐츠 폭과 flex 자식 min-width 처리 |
| 메뉴 | 동일한 얇은 박스에 링크·준비 상태의 위계가 약함 | 기존 메뉴 배열·링크 유지, 카드 내부 간격·제목·준비 상태·hover/focus 구분 |
| 로그인 | 입력창·안내가 전체 콘텐츠 폭으로 길게 늘어짐 | 중앙 정렬된 제한 폭과 동일한 폼 간격, 보안·오류·데모 역할 진입 유지 |
| 조회 조건 | 조회 폼과 결과 표가 같은 바탕에 이어져 구분이 약함 | 토큰 기반의 옅은 조건 영역·테두리·안쪽 여백·버튼 정렬 |
| 입력 폼 | 긴 입력과 작은 그룹이 같은 세로 흐름, 반복 항목·생년월 그룹의 레이아웃이 빠짐 | 기존 필드·레이블 유지, 그룹과 반복 입력 간격·textarea 높이·반응형 정렬 |
| 표·숫자 | 넓은 표는 스크롤되나 제목·정렬·페이지 정보의 위계가 약함 | 접근 가능한 스크롤 영역 유지, caption·헤더·striped/hover·숫자 자릿수 정렬 |
| 상태·대화상자 | 안내·조회 결과·상세 필드가 평문처럼 이어짐 | 기존 안내 영역의 배경·테두리와 상세 필드 정렬 개선, live region·Swal의 버튼·초점 유지 |
| 색상·서체 | 기존 KRDS 기본 색상과 Pretendard GOV는 적절함 | 임의 테마·팔레트·폰트 교체 없이 유지 |
| 인터랙션 | 기존 KRDS 버튼 상태와 JS 로딩·취소 처리는 이미 존재 | 업무 동작 유지, 의미 없는 모션이나 요청을 새로 추가하지 않음 |

## 완료 조건과 검증

공통 스타일을 사용하는 전체 화면에 같은 규칙을 적용하고, 실제 Spring/Thymeleaf 미리보기의 홈·로그인·내 정보·사이트맵·세 역할 메뉴·동의·아이·수요·검색·프로필·증빙·달력·통계·심사 목록을 1440/820/390/320px에서 확인한다. 브라우저 검증은 `tools/design-layout.browser.py`로 수행한다. 조건 영역 구분, 로그인 입력 폭, 메뉴 폭, 섹션 제목 계층, textarea 높이, 문서 가로 넘침, 키보드 접근 가능한 표·본문 바로가기, pageerror를 확인한다.

이 작업은 KRDS 적용을 개선하는 체크포인트이며 공단 CI 승인, 전체 지원 브라우저, 스크린리더, 실제 데이터의 모든 오류 흐름에 대한 공식 검수를 대신하지 않는다. 공유 이슈 전체를 이 체크포인트만으로 Done 처리하지 않는다.

## 구현·검증 기록

- 변경 파일: `src/main/resources/static/assets/site.css`, `home.html`, `login.html`, `account.html`, `caregiver-search.html`, `tools/design-layout.browser.py`, 이 문서. Spring/Java 업무 구현과 API·데이터는 변경하지 않았다. 병행 작업의 코드 표시·생년월 입력 변경과 기존 프로필 그룹 스타일은 보존했다.
- RED: `tools/design-layout.browser.py --url http://127.0.0.1:63477 --output /tmp/gcare-design-red --widths 1440` → 대표 16개 화면에서 14개 실패. 로그인 입력 폭 1200px, 역할 메뉴 폭, 조회 조건 구분과 푸터 위치를 재현했다. 실행기는 `/tmp/gcare-cg-venv/bin/python`이다.
- 추가 RED: 긴 화면에서 본문이 줄어들며 푸터와 겹치는 회귀를 시각적으로 발견하고 `footer stays below all main content` 검증을 추가했다. 9개 화면에서 실패한 뒤 `main`의 flex 축소를 막아 해결했다. 태블릿에서 KRDS 콘텐츠 패딩이 달라 로그인 입력 폭이 576px이 되는 문제는 PC·태블릿 24px/모바일 16px 토큰 마진을 명시해 해결했다.
- GREEN: `PLAYWRIGHT_CHROMIUM_EXECUTABLE="$HOME/Library/Caches/ms-playwright/chromium_headless_shell-1243/chrome-headless-shell-mac-arm64/chrome-headless-shell" /tmp/gcare-cg-venv/bin/python tools/design-layout.browser.py --url http://127.0.0.1:63477 --output /tmp/gcare-design-final` → 대표 16개 화면 × 1440/820/390/320px, 64회 방문. 실패 0. 템플릿은 실제 Spring/Thymeleaf, 데이터는 별도 합성 H2다. 본문 바로가기·기존 버튼 상태, 모션 감소 설정도 유지했다. 본문 바로가기는 KRDS 링크 전환을 덮어써 초점 표시가 즉시 바뀌게 했다.
- 실제 데이터 읽기 검수: `/tmp/gcare-cg-venv/bin/python /tmp/gcare-design-live-check.py` → 로컬 Tomcat에서 세 역할의 7개 화면 × PC/모바일, 14회 방문. 로그인 세션으로 기존 데이터를 조회하고 브라우저에서만 최신 CSS를 주입했다. 검색 16행·증빙 3행·일정 3행·심사 제출 20행·바우처 청구 4행과 통계 분포 22행을 확인했다. 문서 가로 넘침·푸터 겹침·pageerror·API 오류 0, 모바일 표의 키보드 가로 스크롤 통과. 업무 데이터 쓰기나 앱 재배포는 하지 않았다. 사진·이름·프로필·증빙은 기존 가상 데이터다.
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/zulu-8.jdk/Contents/Home ./mvnw -B -q -Dtest=WebBoundaryTest,LoginFlowTest test` → Java 41건 실패/오류/스킵 0. `node --test tools/*.test.mjs` → 292건 실패 0. 중간 실행에서 병행 수정 중인 코드 한글 표시 테스트 2건이 실패했으며 해당 담당자 변경이 반영된 뒤 전체 통과를 확인했다. 다른 담당자의 JS·테스트를 수정하지 않았다.
- WAR: 실행 중인 Tomcat에 마운트된 `target/gcare.war`를 바꾸지 않도록 `pom.xml`·`src/`만 `/tmp/gcare-design-package-7xzx8a2y`에 복사해 `./mvnw -f /tmp/gcare-design-package-7xzx8a2y/pom.xml -B -q -DskipTests package`로 별도 빌드했다. WAR에 이미지·홈/로그인 템플릿·공통 CSS 포함을 확인했다. 로그는 `/tmp/gcare-design-package.log`다.
- `git diff --check`와 검증 스크립트 구문 검사 통과. 화면·브라우저 결과는 `/tmp/gcare-design-final/`, 실제 데이터 화면은 `/tmp/gcare-design-live/`에 보관한다. 임시 검증 포트와 파일은 환경별로 달라질 수 있다.

화면 구현 검증 후 사용자의 커밋·배포 요청에 따라 위 7개 파일을 `main`에 커밋하고 `demo-2026.10.15.6` 태그로 배포한다. `main`을 먼저 push한 뒤 태그를 push하여 기존 Forgejo→Portainer 배포 절차를 사용한다. 공개 응답과 CSS 일치는 별도로 확인해 Plane에 기록한다. 공단 CI 승인·전체 지원 브라우저·스크린리더·모든 업무 오류 대화상자 검수는 남아 있다. ICARE-6은 In Progress를 유지한다.

## 상단 주 메뉴 (2026-10-16)

- 사용자 요청("상단 메뉴 넣어")에 따라 KRDS 주 메뉴(`nav.krds-main-menu > ul.gnb-menu`, `gnb-main-trigger`, `gnb-toggle-wrap`, `gnb-sub-trigger is-link`) 마크업을 공통 헤더(`fragments.html`)에 넣었다. KRDS `ui-script.js`는 쓰지 않고 `src/main/frontend/main-menu.js`가 열림(`is-open`)·`aria-expanded`·바깥 클릭·Esc 닫기와 초점 복귀를 맡는다.
- 메뉴 묶음은 `NavigationCatalog.headerMenusFor`가 역할별로 만든다(`HeaderMenuAdvice`가 모든 화면에 제공). 이용자: 돌봄 신청·이용 후 관리·내 정보, 돌보미: 활동 준비·돌봄 활동·내 정보, 관리자: 돌보미 관리·매칭·이용·바우처·알림·통계. 비로그인은 서비스 소개·이용 안내·로그인 링크다. 메뉴 표시는 편의 기능이며 권한 검사는 서버가 계속 수행한다.
- 1024px 미만은 KRDS 모바일 전체메뉴 대신 기존 "서비스 전체 메뉴" 화면으로 이동한다(모바일 주 메뉴 미적용).
- 검증: `NavigationCatalogTest#headerMenusGroupEveryLinkedMenuOnceForEachRole`, `WebBoundaryTest#headerShowsTheKrdsMainMenuForTheSignedInRoleAndPublicLinksOtherwise`, `tools/main-menu.test.mjs`(RED → GREEN). Chromium에서 세 역할의 묶음·열기·Esc·이동을 확인했다.

## 로그인 후 첫 화면 (2026-10-16)

- 사용자 지적("이용자 로그인 했을때 페이지가 이게 맞나")에 따라 로그인 성공(일반·데모) 후 `/start`로 보내고, 역할이 하나면 그 역할의 서비스 첫 화면(`/user`, `/caregiver`, `/admin`), 여러 역할이면 내 정보(`/account`)로 이동한다. 로그인 전에 보호 화면을 요청했다면 기존처럼 그 화면으로 돌아간다.
- 서비스 첫 화면(`workspace.html`)을 대시보드로 바꿨다: 인사말, 역할별 이용 순서(관리자는 주요 업무) 단계 카드, 상단 메뉴와 같은 묶음의 메뉴 카드와 한 줄 설명. 메뉴 묶음·순서·설명은 `NavigationCatalog`(`groupsFor`, `stepsFor`)에 둔다.
- 검증: `WebBoundaryTest#startSendsEachRoleToItsServiceHomeAndMultiRoleMembersToAccount`, `#userServiceHomeIsADashboardWithGreetingStepsAndDescribedMenuGroups`, `LoginFlowTest`·`DemoLoginTest` 리다이렉트 기대값 변경(RED → GREEN). Chromium 1440·390px에서 세 역할 데모 로그인 후 첫 화면·가로 넘침 0 확인.

## 서비스 첫 화면 현황 카드 (2026-10-16)

- 서비스 첫 화면의 인사말과 이용 순서 사이에 "현황" 카드를 둔다. 카드 전체가 해당 업무 화면(`NavigationCatalog.linksFor` 경로) 링크이며, 처리할 일이 있으면 강조(`is-attention`), 0건이면 차분한 스타일(`is-empty`)로 "처리할 일이 없습니다" 류의 안내를 보여 준다. 숫자는 `tabular-nums`, 키보드 초점 윤곽을 둔다.
- 계산은 `DashboardService`(읽기 전용, COUNT JPQL)가 한다. 소유자는 로그인한 `MemberPrincipal.getMemberId()`만 쓰고 요청 값은 받지 않는다. persistence 프로필이 없으면 섹션을 숨기고, 지표 하나가 실패하면 그 카드만 빠진다(회원 정보 없이 경고 로그).
- 시각은 `gcareClock`(Asia/Seoul)의 현재 시각이며, "돌봄 종료"는 `MatchRequest.careEndAt <= 지금`이다.

| 역할 | 카드 | 계산 기준 (엔티티 · 조건) | 연결 |
|---|---|---|---|
| 이용자 | 등록한 자녀 | `Child` 본인, 보관(`archivedAt`) 없음, `writeStatus=COMPLETE` | 아이정보 관리 |
| 이용자 | 진행 중인 돌봄 수요 | `CareDemand` 본인, 보관 없음, `COMPLETE`, 종료 시각 없음 또는 지금 이후 | 돌봄 수요 관리 |
| 이용자 | 돌보미 답변 대기 | `MatchRequest` 본인, `status=REQUESTED` | 신청 내역 |
| 이용자 | 확정된 돌봄 일정 | `MatchRequest` 본인, `CONFIRMED`, 종료 전 | 신청 내역 |
| 이용자 | 만족도·후기 작성 필요 | `MatchRequest` 본인, `CONFIRMED`, 종료됨, `SatisfactionReview` 없음 | 만족도·후기 |
| 이용자 | 처리 중인 바우처 청구 | `VoucherClaim` 본인, `status` in (`SUBMITTED`, `APPROVED`) | 바우처 청구 |
| 돌보미 | 프로필 심사 상태 | 최신 `CaregiverProfileRevision` 기준: 작업본·제출본 없음 "작성 전", 작업본만 "작성 중", 제출본에 결정 없음 "심사 중", 항목별 최신 `ReviewDecision` 중 `REJECT` 있음 "반려", 아니면 `SUPPLEMENT` 있음 "보완 요청", 모두 `APPROVE` "승인" | 프로필·심사 |
| 돌보미 | 제출한 증빙 | `CredentialDoc` 본인, 보관 없음 | 증빙 관리 |
| 돌보미 | 오늘 이후 가능 일정 | `CalendarSlot` 본인, `kind=AVAILABLE`, 보관 없음, 종료 시각이 오늘 0시 이후 | 일정 캘린더 |
| 돌보미 | 내 답변 대기 요청 | `MatchRequest.caregiverId` 본인, `REQUESTED` | 받은 신청 |
| 돌보미 | 활동 실적 등록 필요 | `MatchRequest.caregiverId` 본인, `CONFIRMED`, 종료됨, `ActivityReport` 없음 | 활동 실적 |
| 관리자 | 심사 대기 제출본 | 돌보미별 최신(`submissionNo` 최대) `CaregiverProfileRevision` 중 `ReviewDecision`이 하나도 없는 것 | 돌보미 심사 |
| 관리자 | 만료 예정 승인 | 심사 만료자 화면 기본 기간(오늘~90일 뒤)과 같은 `ReviewExpirySearch`의 행 수(현재 `APPROVE` 항목 단위) | 심사 만료자 |
| 관리자 | 진행 중인 매칭 요청 | `MatchRequest` `status` in (`REQUESTED`, `APPROVED`) | 매칭 내역 |
| 관리자 | 실적·후기 불일치 | 종료된 `CONFIRMED` 중 실적 `INACTIVE`+후기 `USED` 또는 실적 `ACTIVE`+후기 `UNUSED` (활동 실적·후기 화면의 불일치 필터와 같은 기준) | 활동 실적·만족도·후기 |
| 관리자 | 바우처 청구 처리 대기 | `VoucherClaim` `SUBMITTED`(심사 대기) + `APPROVED`(지급 대기), 힌트에 구분 표시 | 바우처 청구 현황 |
| 관리자 | 알림 발송 실패 | `NotificationDispatch` `status` in (`FAILED`, `GIVEN_UP`) | 알림 발송 이력 |

- 넣지 않은 지표: 돌보미 "증빙 심사 중"(증빙 단위 심사 상태가 없고 심사는 프로필 제출본·항목 결정으로만 기록됨, 프로필 심사 상태 카드가 대신함), 관리자 "관리자 확인 대기 중인 실적·후기"(관리자 확인 상태 코드가 없어 불일치 건수만 보여 줌). 일부 항목만 결정된 제출본은 결정된 항목만으로 상태를 표시하고(관리자 "심사 대기"에는 포함되지 않음), 모든 필수 항목이 결정되었는지는 미합의 정책이라 판정하지 않는다. 활동·후기 완료 판정에 `NO_SHOW` 등 미합의 상태 정책이 정해지면 "작성 필요" 계산을 다시 확인한다.
- 검증: `DashboardServiceTest`(역할별 건수와 회원 간 격리), `DashboardPageTest`(`/user`·`/caregiver`·`/admin` 카드·링크), `WebBoundaryTest`(persistence 없는 환경에서 섹션 숨김).
