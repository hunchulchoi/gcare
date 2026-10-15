# ICARE-61 돌보미 데모 데이터

이 스크립트의 소유 범위는 `caregivers.*`와 이 문서다. 앱 코드·스키마·다른 담당자의 파일은 변경하지 않는다. 커밋과 push는 조정 담당자가 수행한다.

## 실행 환경

대상은 `http://127.0.0.1:18080/gcare`의 로컬 Tomcat이며 공개 데모와 같은 스테이지 DB다. 실행·설정은 `tools/stage-run/README.md`, 로컬 계정 등록 규칙은 `docs/access-control.md`를 따른다.

Python 3.9 이상과 `requests`, `bcrypt`, `psycopg[binary]`, `Pillow`가 필요하다. 브라우저 검증에는 Playwright와 Chromium이 필요하다. 저장소의 프런트엔드·배포 의존성에는 추가하지 않는다. 합성 이미지 생성은 macOS의 `/System/Library/Fonts/AppleSDGothicNeo.ttc`를 사용한다.

```sh
python3 -m venv /tmp/gcare-cg-venv
/tmp/gcare-cg-venv/bin/pip install requests bcrypt 'psycopg[binary]' pillow playwright
/tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.test.py
/tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.py seed
/tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.py verify
/tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.browser.py
```

Playwright에 맞는 Chromium이 없으면 `/tmp/gcare-cg-venv/bin/playwright install chromium`을 실행하거나, 설치된 호환 Chromium 경로를 `PLAYWRIGHT_CHROMIUM_EXECUTABLE`에 지정한다. 이번 검증은 다음 명령을 사용했다.

```sh
PLAYWRIGHT_CHROMIUM_EXECUTABLE="$HOME/Library/Caches/ms-playwright/chromium_headless_shell-1243/chrome-headless-shell-mac-arm64/chrome-headless-shell" \
  /tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.browser.py
```

`probe`는 기존 공개·업로드·제출 정책을 조회한다. `assets`는 합성 파일만 생성한다. `seed --start 1 --end 5`처럼 중단 지점부터 이어갈 수 있으나 계정 20개 등록과 마지막 전체 검증은 항상 수행한다. 최종 검증은 전체 20명이 있어야 통과한다. URL 변경이 꼭 필요할 때만 `GCARE_DEMO_BASE_URL`을 사용한다.

## 비밀값과 저장 위치

- DB 연결은 저장소 `.env`에서 읽는다. SQL은 `gcare_local_account`, `gcare_local_account_role` 등록·기존 계정 검증에만 사용한다. 모든 값은 psycopg 파라미터로 바인딩한다.
- 비밀번호는 무작위 생성 후 BCrypt `$2a$10$`로 해시한다. 평문 비밀번호는 `~/.config/gcare/demo-caregivers.env`에만 저장하며 파일 권한은 `600`이다. 계정 생성 전에 저장·fsync한다. 기존 계정의 ID·표시 이름·역할·비밀번호가 다르면 덮어쓰지 않고 중단한다.
- 기존 시험 계정 비밀번호는 `~/.config/gcare/stage-app.env`에서 읽는다. 관리자·검증 이용자는 `stage-admin`, `stage-user`다. 비밀값이나 세션 쿠키를 출력하지 않는다.
- 이미지·PDF·실행 기준일·검증 보고서·브라우저 화면은 `~/.local/share/gcare-demo-assets/caregivers/`에 둔다. 비밀번호 파일은 이 폴더에 복사하지 않는다.

## 생성 및 재실행 규칙

계정은 `demo-cg-01`~`demo-cg-20`, canonical member ID도 로그인 ID와 같다. 표시 이름은 `가상돌봄 NN(데모)`다. 실제 인물·연락처·주소·계좌는 입력하지 않는다.

계정 이외의 동의, 프로필, 증빙 업로드·검사·선택·제출, 심사, 일정은 로그인 세션과 CSRF를 갖춘 앱 REST API로 처리한다. 현재 `caregiver-terms`, `credential` 문안 버전에 동의한다. 기존 프로필·현재 제출·파일명/유형·심사 대상·일정 UUID를 조회하여 이미 있는 항목을 건너뛴다. 업로드·검사·제출에는 결정적 UUID Idempotency-Key, 심사·일정에는 결정적 리소스 UUID를 사용한다. 기존 프로필이나 심사 결과가 다르면 덮어쓰지 않고 중단한다.

일정 기준일은 최초 실행 시 `seed-state.json`에 고정한다. 재실행이 다음 날이어도 일정을 추가하지 않는다. 새로운 기간의 데이터가 필요하면 기존 데이터를 보존하는 별도 갱신 계획을 조정 담당자와 정한다. 이 스크립트는 기존 심사 유효기간을 자동 연장하지 않는다.

기존 공개 범위 `stage-v1`(자격·유형·지역·시급·자기소개)을 유지한다. 성별·생년월·가능 연령대는 프로필에 저장되지만 현재 공개 범위 밖이다. 기존 적용 심사 기준 `e2e-profile`, `e2e-credential`을 재사용한다. 기관 정책이나 공식 코드 사전을 새로 확정하지 않는다. 지역·유형·연령대와 자격은 데모 검색용 가상 값이다.

## 데이터 구성

| 항목 | 구성 |
| --- | --- |
| 계정·프로필·제출본 | 각 20개, 돌보미 역할만 등록 |
| 동의 | 총 40개(각 계정 2개) |
| 성별 | 여성 14명·남성 6명 |
| 생년월 | 1957~1970년, 월별 분산 |
| 자격 | 보육교사·간호조무사·아이돌보미·안전교육·놀이교육 5종, 각 4명 |
| 유형 | ONE_TO_ONE, AFTER_SCHOOL, INFANT, SICK_CHILD, EMERGENCY; 계정별 2종 |
| 지역 | SEOUL-GN, SEOUL-SC, SEOUL-MP, GYEONGGI-SN, GYEONGGI-GY, INCHEON-NAM, SEOUL-SP, GYEONGGI-YI; 계정별 2개 |
| 시급 | 12,000~25,000원, 100원 단위 분산 |
| 증빙 | 총 39개, 계정별 1~3개(자격 20·경력 13·범죄경력 시연 견본 6) |
| 파일 형식 | PNG 17·JPEG 16·PDF 6; 이미지 가로·세로 900~1500px |
| 심사 | 01~15 승인·16~17 보완·18 반려·19~20 미심사 |
| 승인 기한 | 모두 심사일 포함, 01~04는 30일 이내 만료, 나머지 180일 이상 |
| 항목별 결정 | 54개, 미심사자는 0개 |
| 일정 | 승인자마다 앞으로 4주 안의 가능 일정 2~6개, 총 가능 60·불가 5개 |

합성 파일은 카드형 수료증·경력 문서 느낌의 자체 레이아웃이다. 모든 파일에 큰 `데모 견본 · 실제 효력 없음` 워터마크가 있고, 실존 사진·로고·직인·서명·실제 서식은 사용하지 않는다. PDF는 별도 텍스트/실제 서식이 아닌 합성 이미지 기반 견본이다.

## 검증 기록

2026-10-15, ICARE-61 돌보미 담당 체크포인트. 브랜치 `main`, 커밋 없음(사용자 지시로 조정 담당자에게 인계).

- RED: `/tmp/gcare-cg-venv/bin/python tools/demo-seed/caregivers.test.py` → `profile`, `outcome` 미구현으로 2건 오류.
- GREEN: 같은 명령 → 2건 통과. 가상 데이터 경계, 지역·유형·성별·시급 다양성, 심사 분포와 결정적 키를 검증했다.
- 실제 API: 모든 증빙 39개를 업로드→ClamAV 검사 CLEAN→현재 선택→제출했다. 검사 이력은 각 1건이다. 원본 SHA-256 동일성, 이미지 33개의 thumbnail/display 응답과 이미지 디코딩을 확인했다. PDF에는 이미지 파생본을 요청하지 않는다.
- 전체 읽기 검증은 동의·프로필·제출·증빙·검사·결정·일정 건수 및 승인 15명의 검색 노출을 확인한다. 결과는 저장소 밖 `verification.json`에 기록한다.
- 승인 검색 분포: 지역은 SEOUL-GN/GYEONGGI-YI 각 3명, 나머지 6개 지역 각 4명. 5개 유형은 각 6명이다. 계정별 복수 선택으로 지역·유형의 합계는 사람 수보다 크다.

전체 앱 회귀·운영 정책 검수·다른 브라우저 검수는 이 데이터 작업의 범위 밖이다. 실행 중 앱 결함을 발견하면 앱 코드를 고치지 않고 아래에 재현과 함께 기록한다.
- 재실행: `caregivers.py seed`를 다시 실행해 계정 신규 0·건너뜀 20, 프로필 20·제출 20·증빙 39·검사 39·결정 54·일정 65가 유지됨을 확인했다.
- Chromium: `/user/caregivers`의 PC 1280px·모바일 390px에서 승인 15행과 지역·유형 필터가 API 결과와 일치했다. 두 화면의 문서 가로 넘침이 없었다. `demo-cg-01`~`03` 증빙 목록의 PNG/JPEG 썸네일과 인증된 display 응답의 브라우저 디코딩을 확인하고 화면을 저장했다. display는 앱의 첨부 응답이므로 검증 중에만 Blob 이미지로 화면에 삽입했다. 앱에 표시본 미리보기 UI를 추가하지 않았다. PDF에는 기존 정책에 따라 썸네일이 없다.
- 브라우저 pageerror 0건. 이번 담당 흐름에서 보고할 앱 결함·막힌 조건은 발견하지 않았다. 최초 브라우저 실행의 실행 파일 버전 불일치와 검색 결과 단위 대기 오류는 검증 환경/스크립트에서 수정했으며 앱 결함이 아니다.

인계: 조정 담당자가 다른 담당자의 이용자·매칭 데이터와 통합 검수하고 커밋·Plane 공유 상태를 직렬화한다. ICARE-61 전체 Done 여부는 돌보미 담당 결과만으로 변경하지 않는다.
