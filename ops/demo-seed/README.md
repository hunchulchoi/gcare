# 데모 화면 정리 스크립트 (ICARE-13·29·61)

공개 데모에서 내부 용어가 보이거나 관리자 목록이 비어 있는 문제를 고치는 데이터 스크립트다. 개발자가 실행하지 않고 조정 담당자가 검토 후 실행한다. 모두 데모 행만 대상으로 하며 여러 번 실행해도 결과가 같다.

| 파일 | 내용 |
| --- | --- |
| `01-demo-display-names.sql` | 계정 `stage-admin`의 표시 이름을 "운영 관리자 (데모)"로, 지원 분류 `stage-general`의 이름을 "일반 돌봄 지원 (데모)"로 바꾼다. 이름이 "스테이지"로 시작하는 `stage-user`·`stage-caregiver` 표시 이름도 바꾼다. 로그인 아이디와 분류 코드는 그대로다. |
| `02-recode-stage-general.sql` | 선택. 청구·지원 대상 표의 "지원 분류" 열은 코드를 보여 주므로, 코드 `stage-general`까지 `demo-general`로 옮긴다. 과거 청구·금액 규칙 행의 코드도 바뀌므로 데모 DB에서만, 필요할 때만 실행한다. 실행 후 `tools/demo-seed/users.py`는 `stage-general`을 찾아 실패한다. |
| `admin-drafts.py` | 관리자 화면의 알림 템플릿 6건(승인·보완 요청·반려 × 알림톡·SMS)과 심사 카테고리 6건(사전정보 2·증빙 3·기타 1)을 앱 API로 넣는다. 이미 있는 코드는 건드리지 않는다. 문안·이름에 "(데모)"·"시연용"을 표시한다. |
| `admin-drafts.test.py` | 서버 검증 규칙(코드 형식·채널·길이)과 재실행 시 쓰기 없음을 오프라인으로 확인한다. |

알림 템플릿 본문은 앱이 암호화해 저장하므로 SQL이 아니라 앱 API로 넣는다.

## 실행 순서 (조정 담당자)

```sh
python3 ops/demo-seed/admin-drafts.test.py
# 1) 표시 이름: 스테이지 DB에 접속한 psql 등으로 실행 (접속 정보는 저장소 .env의 POSTGRES_*, 문서·로그에 남기지 않는다)
psql -v ON_ERROR_STOP=1 -f ops/demo-seed/01-demo-display-names.sql
# 2) 선택: 분류 코드 이동
psql -v ON_ERROR_STOP=1 -f ops/demo-seed/02-recode-stage-general.sql
# 3) 템플릿·카테고리: 스테이지 Tomcat이 떠 있어야 한다. 관리자 비밀번호는 ~/.config/gcare/stage-app.env의 GCARE_ADMIN_PASSWORD
python3 ops/demo-seed/admin-drafts.py
```

환경 변수 `GCARE_DEMO_BASE_URL`(기본 `http://127.0.0.1:18080/gcare`), `GCARE_DEMO_ADMIN_LOGIN`(기본 `stage-admin`)으로 대상을 바꿀 수 있다. 계정 표시 이름은 로그인 때 읽으므로 이미 로그인한 세션은 다시 로그인해야 바뀐 이름이 보인다.

## 검증 범위

SQL은 H2(PostgreSQL 모드)에서 V1 스키마에 두 번 연속 적용해 구문과 재실행을 확인했다. 실제 PostgreSQL과 스테이지 DB에는 실행하지 않았다. `admin-drafts.py`는 가짜 응답으로만 시험했고 실서버에는 실행하지 않았다.
