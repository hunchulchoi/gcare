# 이용자 데모 데이터

ICARE-61. `demo-user-01`부터 `demo-user-30`까지 이용자 계정, 동의, 아이, 돌봄 수요, 바우처 지원 대상, 입금계좌, 통장 사본을 만든다.

로컬 계정 행만 `docs/access-control.md`의 절차로 넣는다. BCrypt 해시는 앱의 `LocalPasswordHashTool`이 만들고, INSERT는 JDBC 파라미터 바인딩을 쓴다. 동의·아이·수요·바우처·계좌·파일은 `http://127.0.0.1:18080/gcare`의 세션과 CSRF로 넣는다. 앱 코드는 바꾸지 않는다.

## 실행

```sh
python3 tools/demo-seed/users.test.py
python3 tools/demo-seed/users.py
```

스테이지 Tomcat이 떠 있어야 한다. 관리자 비밀번호는 `~/.config/gcare/stage-app.env`의 `GCARE_ADMIN_PASSWORD`를 읽는다. DB 접속은 저장소 `.env`의 `POSTGRES_*`를 읽는다. 분류 `stage-general`이 이미 있어야 한다.

이미 있는 계정, 동의, 아이, 수요, 분류, 금액 규칙, 지원 대상, 계좌, 통장 사본은 다시 만들지 않는다. 아이와 수요는 고정 Idempotency-Key로 같은 본문을 다시 보내도 서버가 기존 행을 돌려준다. 일정 기준일은 2026-10-15로 고정한다. 지원 대상 유효기간만 첫 등록 시점의 서울 날짜로 계산한다.

## 저장 위치

- 비밀번호: `~/.config/gcare/demo-users.env` (권한 600). 키는 `demo-user-01` 형식이다.
- 통장 사본: `~/.local/share/gcare-demo-assets/users/`. 저장소에는 생성 스크립트만 둔다.

통장 이미지는 Java2D로 그린 합성본이다. 은행명은 데모은행이고, 모든 이미지에 `데모 견본 · 실제 효력 없음`을 크게 넣는다. 가로, 세로, 기울어진 촬영 느낌과 PNG, JPEG, PDF를 섞는다. 예금주 입력값은 괄호를 허용하지 않으므로 저장값은 `가상이용일 데모` 형태이고, 이미지 문구에는 `(데모)`를 붙인다.

이름, 주소, 계좌번호, 민감정보는 가상이다. 표시 이름은 `가상이용 NN (데모)`이다.
