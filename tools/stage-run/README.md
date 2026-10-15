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
- 동의 문안은 공단 승인 문안이 없어 "스테이지 시험용"으로 표시한 문안 6개(terms, address, sensitive, voucher-account, caregiver-terms, credential)를 넣었다. 승인 문안으로 교체해야 한다.

## 2026-10-15 점검 결과 (HTTP 점검, 브라우저 미검증)

- 기동: Hibernate `validate`로 스테이지 스키마 검증 통과, `/gcare/login` 200.
- 로그인·로그아웃: 세 역할 모두 로그인 후 `/account`로 이동, POST 로그아웃 302.
- 사이트맵 화면: 관리자 21개, 이용자 13개, 돌보미 10개 화면이 열린다. 지원 대상자가 아닌 이용자의 바우처 화면 2개는 안내 문구와 함께 403이며, 관리자가 지원 대상자로 등록한 뒤 200이다. 모든 화면에 CSP 헤더가 있다.
- 동의 저장: 이용자 4개, 돌보미 2개 항목 동의 PUT 200.
- 바우처: 관리자 분류·금액 규칙·지원 대상자 등록 201, 이용자 계좌 등록(계좌번호·예금주 마스킹) 200, 통장 사본 PNG 업로드 201(QUARANTINED) → ClamAV 검사 200(CLEAN) → 원본·썸네일·표시본 200.
- 발견: 이미지 응답 Content-Type에 `;charset=UTF-8`이 붙는다(바이너리 응답에 부적절, 표시에는 지장 없음).
- 미검증: 실제 브라우저 렌더링·스크립트 동작·콘솔 CSP/SRI 오류·키보드·모바일. 브라우저 자동화 도구 없이 진행했다.
