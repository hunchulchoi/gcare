# 공단 CI·공통 UI 갭 — ICARE-6 A

KRDS 기준([공식 가이드](https://www.krds.go.kr/html/site/index.html), [AGENTS.md KRDS 절](../AGENTS.md)) 대비 **이 저장소에 실제로 있는 공통 스타일·외부 리소스·CI/저작권 자산 상태**를 사실대로 기록한다. 공단 CI 승인 완료·디자인 검수 완료·토큰 최신 고정 완료를 단정하지 않는다. CSS·HTML·시안 파일은 생성·수정하지 않는다.

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 갭·사실 기록 **초안** (구현·승인 완료 아님) |
| 이슈 | ICARE-6 |
| 조사 HEAD | `2207ab0` (문서 착수 시점) |
| Maven | 0회 (문서만) |

---

## 1. 기준과 저장소 사실 요약

| 기준(AGENTS/KRDS) | 저장소 사실 | 갭 |
| --- | --- | --- |
| KRDS 공식 스타일·컴포넌트·토큰 | CDN `krds-uiux@1.1.0`의 `component/output.css`를 `fragments.html` head에 로드 | 적용 버전·가이드 개정일과의 정합 검수 미기록. 로컬 벤더 복제본은 배포 경로에 없음 |
| 기관 CI는 승인 범위만 | 헤더는 텍스트 `아이돌봄 매칭 서비스`만. 공단 로고·심볼·시그니처 이미지 **없음** | **CI 승인·저작권 자산 미확보** → 미합의 |
| 적용 리소스 버전·참고 링크 기록 | 본 문서에서 CDN 버전을 기록. 별도 승인 대장 없음 | 버전 업그레이드·라이선스 고지 절차 미합의 |
| Bootstrap 5 금지 | 앱 CSS/템플릿에 Bootstrap 의존 없음(페이지 테스트가 bootstrap 문자열 거절) | 유지 |
| TanStack·SweetAlert2를 KRDS에 맞춤 | Swal에 `customClass`로 `krds-btn` 사용 사례 있음. Swal 기본 CSS는 CDN 로드 | 전 화면 Swal/테이블 테마 일관 검수 미완 |

---

## 2. 공통 스타일·레이아웃 (있는 것)

### 2.1 공통 head / fragment

경로: `src/main/webapp/WEB-INF/templates/fragments.html`

| 리소스 | 출처·버전 (코드에 고정된 값) |
| --- | --- |
| KRDS 컴포넌트 CSS | `https://cdn.jsdelivr.net/npm/krds-uiux@1.1.0/resources/css/component/output.css` |
| SweetAlert2 CSS/JS | `sweetalert2@11.26.25` |
| htmx | `htmx.org@2.0.11` |
| Alpine.js | `alpinejs@3.17.4` |
| 사이트 CSS | `@{/assets/site.css}` → `src/main/resources/static/assets/site.css` |
| 앱 모듈 | `@{/assets/app.js}` (빌드/복사 파이프라인은 기존 배포 방식) |

목록·표 화면은 페이지별로 TanStack Table Core CDN ` @tanstack/table-core@8.21.3`을 추가 로드한다.

### 2.2 `site.css` (저장소 유일 앱 CSS)

- 경로: `src/main/resources/static/assets/site.css` (git 추적, 약 76행).
- Pretendard GOV Regular/Bold subset: 동일 `krds-uiux@1.1.0` CDN 폰트 URL.
- 레이아웃·표·동의·캘린더 등은 `var(--krds-…)` 토큰을 참조하는 **앱 보조 규칙**.
- striped/hover 테이블, skip-link, focus-visible, Swal 폰트 상속 등 KRDS 토큰 기반 보조가 포함됨.
- **공단 CI 색상 오버라이드·로고 슬롯·favicon link는 이 파일에 없음.**

### 2.3 node_modules의 krds-uiux

- `node_modules/`는 `.gitignore` 대상. 로컬에 `krds-uiux@1.1.0`이 있으면 공식 패키지 favicon/icon SVG·PNG가 포함될 수 있으나 **런타임 `fragments`는 CDN CSS만 참조**하고, 앱 static에 해당 이미지를 복사·커밋하지 않았다.
- 패키지 존재만으로 공단 CI 사용 승인이나 favicon 채택을 의미하지 않는다.

---

## 3. 공단 CI·저작권 자산 (빠진 것 / 미승인)

| 자산 | 저장소 상태 | 비고 |
| --- | --- | --- |
| 공단(또는 사업) 로고·심볼·시그니처 | **없음** (추적 파일에 logo/CI 이미지 없음) | 헤더는 텍스트 사이트명만 |
| favicon / app icon | **앱 static에 없음**. `fragments`에 favicon link 없음 | KRDS 패키지 아이콘을 공단 CI로 전용하면 안 됨 |
| CI 색상·확장형 토큰 승인본 | **없음** | AGENTS: 승인된 범위에서만 기관 CI 적용 |
| 저작권·사용 허락 문서 | 저장소에 CI 라이선스/승인 공문 **없음** | 미합의 |
| 푸터 외부 링크 | 개인정보 처리방침 → `geps.or.kr` 고객센터 URL | 문안·링크 주체·CI 병기 여부는 사업/공단 **미합의**. 링크 존재가 CI 승인 완료가 아님 |

**단정 금지**: 서비스명 텍스트 표시, GEPS 개인정보 링크, KRDS CDN 사용만으로 “공단 CI 승인 완료”로 표현하지 않는다. 미승인 CI·미확보 저작권 자산은 **미합의**이며, 승인 전 로고·심볼을 임의 추가하지 않는다.

---

## 4. 디자인 토큰·버전

| 항목 | 사실 | 갭 / 미합의 |
| --- | --- | --- |
| KRDS 패키지 버전 | CDN·(로컬 시) npm 모두 **1.1.0**으로 코드에 고정 | 공식 최신과의 차·보안/가이드 개정 추적은 미운영. 승급 일정 미합의 |
| 토큰 사용 | `site.css`가 `--krds-light-color-*`, `--krds-padding-*`, `--krds-pc-font-size-*` 등 참조 | 토큰 전체표·다크모드·기관 확장 토큰 미도입 |
| 가이드 링크 | AGENTS에 krds.go.kr 링크 | 화면별 패턴(폼·표·대화상자) 준수 검수 체크리스트는 본 갭 문서 범위 밖·미완 |
| 폰트 | Pretendard GOV subset 2 weight만 CDN | 추가 weight·라이선스 고지 위치 미합의 |
| SweetAlert2 / TanStack / htmx / Alpine | 위 CDN 버전 고정 | KRDS와 충돌하는 기본 테마 덮어쓰기 전수 검수 미완 |

버전 숫자를 “공단이 승인한 디자인 시스템 버전”으로 단정하지 않는다.

---

## 5. 미합의 목록 (CI·UI)

1. 공단/사업 **CI 표준형·확장형** 적용 범위와 승인 문서.
2. 로고·favicon·OG 이미지 저작권·사용 허락·배포 경로.
3. 헤더/푸터에 기관명·로고·슬로건 병기 여부(현재 텍스트·GEPS 링크만).
4. `krds-uiux` 버전 고정·승급·오프라인 미러 필요 여부.
5. SweetAlert2·TanStack 기본 스타일을 KRDS 토큰으로 덮는 공통 테마 범위.
6. 접근성(대비·초점·키보드) 공식 검수 일정 — 본 문서는 갭 기록만.

---

## 6. 교차 문서

| 문서 | 관계 |
| --- | --- |
| [AGENTS.md KRDS](../AGENTS.md) | 디자인·CDN·Bootstrap 금지 규칙 |
| [rest-api.md](rest-api.md) | 프런트 CDN·KRDS 전제 언급 |
| [browser-verification.md](browser-verification.md) | 화면·브라우저 검수 잔여 |
| [ui-lifecycle.md](ui-lifecycle.md) | htmx/페이지 모듈 수명(있을 경우) |

---

## 7. 잔여·다음

1. 공단 CI·저작권 자산 승인 후 헤더/favicon 반영 슬라이스(승인 범위만).
2. KRDS 버전·토큰 고지·승급 절차 합의.
3. CSS/HTML/시안을 이 문서 체크포인트만으로 추가·수정하지 않는다. 승인·합의 전 임의 CI 삽입 금지.
