# 스테이지 DB 연결 실행 (Tomcat 9 + ClamAV)

로컬에서 WAR를 Tomcat 9(JDK 8)에 배포하고 `.env`의 스테이지 PostgreSQL과 ClamAV 컨테이너를 붙여 실행한다. 개발·스테이지 확인용이며 운영 배포 구성이 아니다.

## 준비

- Docker(Colima 포함). Colima는 홈 디렉터리만 컨테이너에 공유하므로 이 폴더를 홈 아래(예: `~/.local/share/gcare-stage-run`)로 복사해서 실행한다.
- `./mvnw -B -DskipTests package`로 `target/gcare.war`를 만든다.
- PostgreSQL JDBC 드라이버(`org.postgresql:postgresql:42.7.4`)를 이 폴더에 `postgresql-42.7.4.jar`로 둔다(`~/.m2`에서 복사). 드라이버는 WAR에 넣지 않는다.
- 저장소 밖 비밀값 파일(예: `~/.config/gcare/stage-app.env`, 권한 600)에 다음 키를 둔다. 값은 저장소·문서·Plane에 기록하지 않는다.
  - `GCARE_CRYPTO_KEY_ID`, `GCARE_CRYPTO_KEY`(32바이트 무작위 값의 Base64) — 스테이지 데이터 암호화 키. 잃어버리면 스테이지의 암호화 데이터를 읽을 수 없다.
  - 시험 계정 비밀번호(`GCARE_ADMIN_PASSWORD` 등) — 계정 등록에 쓴 값.
- 스테이지 스키마는 Flyway로 최신 버전까지 적용되어 있어야 한다(`docs/persistence.md`).

## 실행

```sh
export GCARE_REPO=/path/to/gcare GCARE_STAGE_APP_ENV=$HOME/.config/gcare/stage-app.env
docker compose up -d
# http://127.0.0.1:18080/gcare/
```

- `context.xml`의 `${POSTGRES_*}`는 Tomcat `EnvironmentPropertySource`로 컨테이너 환경변수에서 채운다(`setenv.sh`).
- `setenv.sh`의 `gcare.*` 값은 스테이지 확인용 개발 가정이다. 정책 확정 시 함께 바꾼다. 로컬 HTTP라서 `gcare.session.cookie-secure=false`를 쓴다.
- ClamAV(`clamav/clamav-debian:1.4`, arm64 지원)는 처음 시작할 때 바이러스 정의를 받느라 수 분 걸린다. 그동안 파일 검사는 실패하고 파일은 격리 상태로 남는다.
- Tomcat은 ClamAV 컨테이너의 네트워크를 공유해 `127.0.0.1:3310`으로 검사기에 접속한다(앱의 `LOOPBACK_TCP` 규칙).

## 시험 데이터

- 계정은 `docs/access-control.md`의 로컬 계정 등록 절차로 넣는다. 2026-10-15에는 `stage-admin`(ADMIN), `stage-user`(USER), `stage-caregiver`(CAREGIVER)를 넣었다.
- 동의 문안은 공단 승인 문안이 없어 "스테이지 시험용"으로 표시한 문안 6개(terms, address, sensitive, voucher-account, caregiver-terms, credential)를 버전 1로 넣었다. 시연을 위해 그럴듯한 예시 문안을 버전 2로 추가했고(`tools/demo-seed/consent-documents.sql`), 기존 선택을 `tools/demo-seed/consents.py`로 버전 2에 다시 적용했다. 두 버전 모두 승인 문안으로 교체해야 한다.

## 2026-10-15 점검 결과 (HTTP 점검, 브라우저 미검증)

- 기동: Hibernate `validate`로 스테이지 스키마 검증 통과, `/gcare/login` 200.
- 로그인·로그아웃: 세 역할 모두 로그인 후 `/account`로 이동, POST 로그아웃 302.
- 사이트맵 화면: 관리자 21개, 이용자 13개, 돌보미 10개 화면이 열린다. 지원 대상자가 아닌 이용자의 바우처 화면 2개는 안내 문구와 함께 403이며, 관리자가 지원 대상자로 등록한 뒤 200이다. 모든 화면에 CSP 헤더가 있다.
- 동의 저장: 이용자 4개, 돌보미 2개 항목 동의 PUT 200.
- 바우처: 관리자 분류·금액 규칙·지원 대상자 등록 201, 이용자 계좌 등록(계좌번호·예금주 마스킹) 200, 통장 사본 PNG 업로드 201(QUARANTINED) → ClamAV 검사 200(CLEAN) → 원본·썸네일·표시본 200.
- 발견·수정: 이미지 응답 Content-Type에 `;charset=UTF-8`이 붙었다. 원인은 `CharacterEncodingFilter`가 응답 인코딩까지 강제한 것으로, 요청 인코딩만 강제하도록 고쳤다. Tomcat에서 이미지·PDF는 charset 없이, HTML·JSON·CSV는 UTF-8 선언을 유지함을 확인했다.
- 미검증(HTTP 점검 시점): 실제 브라우저 렌더링·스크립트 동작. 아래 Chromium 점검으로 일부 보완했다.

## 2026-10-15 Chromium(Playwright 헤드리스) 점검

Chrome 확장을 쓸 수 없어 Playwright 1.48.2의 Chromium으로 확인했다(scratchpad에만 설치, 저장소·배포물 영향 없음).

- 범위: 세 역할 × PC(1280px)·모바일(390px)로 사이트맵 화면 44개씩 총 88회 방문. 콘솔 오류·경고, 페이지 오류, 실패한 요청, 가로 넘침을 수집하고 PC 화면을 캡처했다.
- 발견·수정 1(ICARE-53): CSP `img-src 'self'`가 KRDS CSS의 CDN 아이콘(셀렉트 화살표·체크박스)을 모든 화면에서 차단했다. `img-src`에 고정 CDN을 추가했다(c241835). 재점검에서 해당 오류 0건.
- 발견·수정 2(ICARE-19): 돌보미 찾기의 체크박스 2개가 KRDS 구조가 아니어서 상자가 보이지 않았고, "조회 조건" 제목이 필터 격자 한 칸에 들어가 있었다. KRDS `krds-form-check` 구조와 전체 행 제목으로 고치고 회귀 테스트를 추가했다. 브라우저에서 라벨 클릭으로 체크되는 것을 확인했다.
- 남은 콘솔 항목: 공개 범위 미저장 상태의 `/admin/profile-visibility` 현재본 조회 404(화면은 "저장된 작성본이 없습니다"로 정상 처리), 화면 이동 중 취소된 요청 1건.
- 가로 넘침: 390px에서 0건.
- 미검증: Edge·Firefox·Safari·Whale 실제 브라우저, 키보드·스크린리더, 데이터가 많은 상태의 표 동작, SweetAlert2 대화상자 흐름 전체.
