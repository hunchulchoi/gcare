# 메인 화면 돌봄 배경 이미지 — ICARE-5

2026-10-15 사용자 요청: 메인 배경에 행복하고 한국적인 이미지를 적용하되 과한 AI 이미지 느낌을 피한다. 이번 요청의 수정 범위는 홈 템플릿·홈 전용 CSS·이미지·해당 웹 경계 테스트다. 기존 데모 데이터 생성 작업의 `src/` 수정 금지와 파일 소유 범위는 그 작업에 유지하고, 이번 화면 변경은 새 사용자 요청으로 수행했다.

## 자산과 표시

- 최종 파일: `src/main/resources/static/assets/images/home-care-moment.jpg`, 1672×941px, JPEG 약 291KiB.
- 생성: 내장 ImageGen 도구. 한국의 현대적인 집에서 가상의 한국인 돌보미와 아이가 블록 놀이를 하는 생활사진 분위기다. 실제 인물 사진·기관 로고·직인·문서 서식을 사용하지 않았다.
- 생성 PNG 원본은 도구 기본 저장 위치에 보존하고 `sips`로 JPEG 형식·품질만 변환했다. 프로젝트에서는 저장소 내부 JPEG만 참조한다.
- PC/태블릿은 사진을 배경에 두고 밝은 오버레이 위에 기존 제목·설명·로그인 링크를 표시한다. 모바일은 문구 아래에 사진을 표시하고 오른쪽 인물을 중심으로 잘라 얼굴과 글자가 겹치지 않게 한다.
- 이미지는 장식 목적이므로 `alt=""`로 처리한다. `width`/`height`와 우선 로딩을 지정한다. 기관 CI나 기본 색상·글꼴·버튼을 새로 정의하지 않는다.
- KRDS 리소스는 기존 `krds-uiux@1.1.0`을 유지한다. 참고: [KRDS 디자인 스타일·기관 적용 기준](https://www.krds.go.kr/html/site/style/style_01.html). 본 화면 변경만으로 기관 CI 승인이나 전체 접근성 검수를 완료하지 않는다.

## 검증

- RED: `JAVA_HOME=/Library/Java/JavaVirtualMachines/zulu-8.jdk/Contents/Home ./mvnw -B -q -Dtest=WebBoundaryTest#homePhotoIsPublicDecorativeAndKeepsLoginLink test` → 이미지 참조가 없는 기존 홈 HTML로 1건 실패(`/tmp/gcare-home-photo-red.log`).
- GREEN: 같은 JDK로 `./mvnw -B -q -Dtest=WebBoundaryTest test` → 33건, 실패·오류·스킵 0. 새 테스트는 홈의 장식 이미지·로그인 링크, 익명 이미지 접근, JPEG 응답을 검증한다(`/tmp/gcare-home-photo-green.log`).
- JPEG 디코딩을 Java ImageIO로 검증한 초기 테스트는 macOS의 AWT 초기화로 JVM이 종료됐다. 파일 응답 테스트는 JPEG 시그니처를 검사하도록 단순화하고 실제 디코딩·크기는 브라우저에서 검증한다. 앱 결함이나 앱 런타임 의존성을 추가하지 않았다.
- 화면은 기존 `BrowserFixtureServer`의 별도 합성 H2 환경에서 실제 Spring/Thymeleaf와 고정 CDN으로 확인한다. 스테이지 DB나 기존 Tomcat 세션은 변경하지 않는다.
- Chromium 1440·820·390·320px에서 이미지 디코딩/실제 크기, 가로 넘침 없음, 제목·로그인 링크, 키보드 초점을 확인했다. 모바일에서 사진이 문구 아래에 놓임을 검증하고, 태블릿 인물 크롭을 오른쪽 기준으로 조정한 뒤 재확인했다. 화면은 `/tmp/gcare-home-{폭}.png`, 결과는 `/tmp/gcare-home-browser-result.json`에 기록했다. 명령은 `/tmp/gcare-cg-venv/bin/python /tmp/gcare-home-preview-check.py`다. 이 스크립트와 임시 서버는 검증용이며 앱 배포 의존성이 아니다.
- 화면 구현 검증 시점에는 공개 데모/스테이지 Tomcat을 재배포하거나 재시작하지 않았다. 이후 사용자 요청에 따른 `demo-2026.10.15.3` 태그 push는 README의 Forgejo 생성 이벤트→Portainer 재빌드·배포 절차를 시작한다. `main`을 먼저 push하고 태그를 push하며, 배포 완료는 공개 응답으로 별도 확인한다. 다른 지원 브라우저·공식 접근성 검수는 미검증이다.
- 화면 구현 검증 시점에는 `main` 작업 트리에만 반영했다. 이후 사용자의 커밋·태그·push 요청에 따라 홈 배경 관련 5개 파일만 커밋하고 `demo-2026.10.15.3` 태그로 원격에 반영한다. 데모 데이터 스크립트와 다른 담당자 파일은 포함하지 않는다. 이번 변경만으로 ICARE-5 전체를 Done 처리하지 않는다.

## 최종 생성 프롬프트

```text
Use case: photorealistic-natural. Asset type: wide homepage hero background photograph for a Korean public childcare matching service, landscape 16:9, at least 1920px wide if possible. Primary request: a warm happy ordinary Korean childcare moment that feels like a candid professional documentary photograph, not glossy AI stock. Scene: a modest contemporary Korean apartment living room, pale warm walls, oak-toned low furniture, a large window with sheer curtains, a little greenery outside, an everyday floor play mat. On the RIGHT HALF of the image a fictional Korean woman caregiver around 60, short naturally graying hair, a simple soft cotton blue shirt, and one fictional Korean child around 5 in a plain muted yellow cotton top are sitting comfortably on the floor absorbed in playing with a few wooden blocks. Their faces shown in natural three-quarter view, softly smiling to each other, nobody looking into the camera; believable individual faces and normal proportions, natural skin texture, no beauty retouching. Hands relaxed and anatomically plausible, simple action. Composition: camera at seated adult eye level, medium-wide candid framing with people fully within the right 55%; LEFT 45% is calm bright softly lit pale wall / lightly defocused room, minimal detail and uncluttered negative space for dark Korean headline and button which will be added in HTML. Lighting/mood: real diffused late-morning window daylight, gentle subtle shadows, understated happiness, quiet trust and a lived-in feeling, restrained natural colors. Photographic treatment: 35mm lens, f/4, modest depth of field, honest fine grain, no dreamy bloom, no orange/teal grade. Korean identity comes from ordinary people and realistic modern domestic context, not costume or tourist symbols. No text, no lettering, no logos, no watermarks, no real people, no institution branding, no hanbok, no flags, no exaggerated laughter, no plastic smooth skin, no CGI, no illustration.
```

## 서비스 안내 랜딩 (2026-10-16)

사용자 요청("첫화면에 서비스 안내 랜딩이 있어야 할것 같아")에 따라 홈 히어로 아래에 다음 구역을 추가했다. 문구는 AGENTS.md와 PRD에 확정된 규칙(승인·활동 돌보미만 검색, 확정 전 최대 3명 요청, 상세주소·아이 민감정보는 최종 확정 돌보미에게만 공개)만 사실로 적는다. 확정 순서, 바우처 지급, 취소 정책처럼 아직 정해지지 않은 정책은 적지 않는다.

- 서비스 소개 카드 3개, 이용자(보호자) 이용 절차·돌보미 활동 절차 5단계 인포그래픽(`#service-guide`, 히어로의 "이용 안내 보기"로 이동), 안심 이용 카드 3개, 데모 계정 안내와 로그인 버튼.
- KRDS 토큰만 사용했다. 1440·820·390px에서 가로 넘침이 없음을 Chromium으로 확인했다.
- 테스트: `WebBoundaryTest#homeIsAPublicServiceLandingWithGuidesForBothRoles` (RED: `#service-guide` 링크 없음으로 실패 → GREEN).

### 이용 안내 인포그래픽 (2026-10-16)

- 사용자 요청("이용안내는 인포그래픽으로 넣어줘")에 따라 두 역할의 절차를 아이콘 원·단계 번호·점선 화살표로 이은 흐름도로 바꿨다. 두 흐름 사이에 "매칭 요청 ⇄ 요청 승인·확정" 연결 표시를 둔다.
- 아이콘은 직접 작성한 인라인 SVG(장식, `aria-hidden`)이고 단계 제목·설명은 텍스트 목록(`ol`)으로 유지해 화면 낭독기에서 읽힌다. 외부 아이콘 라이브러리를 추가하지 않았다.
- 이용자는 KRDS primary 계열, 돌보미는 success 계열 토큰으로 구분한다. 1024px 미만에서는 세로 타임라인으로 바뀐다.
- 테스트: `WebBoundaryTest#serviceGuideIsAnInfographicFlowWithDecorativeIconsAndTextSteps` (RED: 흐름도 구조 없음 → GREEN). Chromium 1440·820·390px 가로 넘침 0.

### 스크롤 모션 (2026-10-16)

- 사용자 요청("스크롤 모션 그래픽을 넣어줘")에 따라 `src/main/frontend/scroll-motion.js`(native ES module, `page-modules.js`로 `[data-scroll-motion]`에 등록)를 추가했다. IntersectionObserver로 `[data-reveal]` 구역이 화면에 들어올 때 한 번만 나타나게 한다.
- 동작: 히어로 사진 서서히 확대·등장, 구역 제목·카드 순차 등장, 인포그래픽 단계 아이콘이 차례로 나타나고 점선 화살표가 이어진다(1024px 미만은 세로로 이어짐). 라이브러리를 추가하지 않았다.
- 숨김 시작 상태는 모듈이 `.motion-on`을 붙인 뒤에만 적용되므로 JS 미실행·IntersectionObserver 미지원 브라우저에서는 내용이 그대로 보인다. `prefers-reduced-motion: reduce`이면 모듈이 동작하지 않고 CSS도 모션을 끈다.
- 테스트: `tools/scroll-motion.test.mjs` 3건(RED: 모듈 없음 → GREEN). Chromium에서 스크롤 후 13개 구역 모두 표시, 감소 모션 설정 시 `.motion-on` 미적용·불투명도 1, 페이지 오류 0을 확인했다.
