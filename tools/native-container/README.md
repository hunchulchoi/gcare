# 실제 Servlet multipart 검증 도구

`NativeServletFixture`는 루프백 임의 포트의 Tomcat에 실제 Spring MVC/Security/JPA를 연결한다. MockMvc HTTP 변환기를 거치지 않고 Tomcat의 `Part` 파서를 사용한다. 제품과 같은 `ApplicationInitializer.multipartConfig()`를 사용한다.

인증 회원·동의·정책은 합성 값이며 DB는 테스트용 무작위 H2 메모리 DB다. 운영 SSO·JNDI·DB·키·`.env`에 연결하지 않는다. 검사 엔진은 활성화하지 않으며 업로드 파일의 격리를 해제하지 않는다. 이 도구를 외부 인터페이스에 바인딩하거나 운영 배포에 포함하지 않는다.

## 실행

저장소 루트에서 JDK 8로 `./mvnw -B clean verify`를 완료한다. 별도로 준비한 Tomcat 9 디렉터리를 `GCARE_NATIVE_TOMCAT` 환경 변수로 지정한다. `java`와 `javac`는 같은 JDK 8의 실행 파일이어야 한다.

다음 명령은 기존 Maven 테스트 클래스 경로와 Tomcat jar를 사용한다. 새로운 Maven 의존성이나 프런트엔드 설치/빌드는 요구하지 않는다. XML에서는 `java.class.path` 속성만 읽으며 다른 환경 값은 출력하지 않는다.

```sh
python3 - <<'PY'
import os
import pathlib
import subprocess
import tempfile
import xml.etree.ElementTree as ET

tomcat = pathlib.Path(os.environ['GCARE_NATIVE_TOMCAT']).resolve()
report = ET.parse('target/surefire-reports/TEST-kr.gcare.web.CredentialApiTest.xml')
test_path = report.find("./properties/property[@name='java.class.path']").get('value')
with tempfile.TemporaryDirectory(prefix='gcare-native-classes-') as output:
    classpath = os.pathsep.join([
        str(tomcat / 'bin/tomcat-juli.jar'), output,
        str(tomcat / 'lib/*'), test_path,
    ])
    subprocess.run([
        'javac', '-cp', classpath, '-d', output,
        'tools/native-container/NativeServletFixture.java',
    ], check=True)
    try:
        subprocess.run([
            'java', '-cp', classpath, 'kr.gcare.support.NativeServletFixture',
        ], check=True)
    except KeyboardInterrupt:
        pass
PY
```

출력된 `NATIVE_URL`을 연다. 검증 후 해당 탭을 닫고 이 프로세스를 Ctrl+C로 종료한다. 다른 미리보기 서버나 사용자 탭은 종료하지 않는다.

## 확인 항목

- PDF 시그니처를 가진 합성 파일을 실제 파일 input에 지정하고 유형을 선택한다.
- SweetAlert2 확인 후 목록 1건, 현재 선택, 검사 미완료, 한글 파일명과 용량을 확인한다.
- 성공 후 파일 input과 선택 파일 안내가 비워지는지 확인한다.
- 같은 origin에서 CSRF 누락 403, 잘못된 시그니처 400, 합성 정책 4096bytes 초과 413, 추가 업무 파라미터 400을 확인한다. 거절 후 파일 건수는 증가하지 않아야 한다.
- 격리 파일의 content 요청은 423이어야 한다.

시그니처 검사는 유효한 PDF 구조나 악성코드 없음의 증명이 아니다. 실제 엔진·최종 격리 해제·다운로드·운영 인증/DB·전체 접근성 검수는 별도로 수행한다. `tools`와 테스트 클래스/H2는 제품 WAR에 포함하지 않는다.

## 이미지 검수

`GCARE_NATIVE_TOMCAT`에는 `lib/catalina.jar`와 `bin/tomcat-juli.jar`가 있는 Tomcat 설치 디렉터리를 지정한다. 별도의 `conf`/`webapps`만 있는 CATALINA_BASE를 지정하면 fixture 컴파일에 필요한 클래스가 없다.

위 실행 예시의 Java 호출에 이미지 옵션을 추가한다.

```python
subprocess.run([
    'java', '-cp', classpath, 'kr.gcare.support.NativeServletFixture',
    '--enable-image-credentials',
], check=True)
```

이 옵션은 합성 PDF/PNG/JPEG 허용·4096bytes·4픽셀 정책을 설정한다. 출력된 `NATIVE_BASE` 아래에 정상 2×2 PNG/JPEG 및 한도 초과 3×2 PNG를 만든다. 정책은 운영 승인이 아니며 실제 업로드 허용값으로 복사하지 않는다.

출력된 URL과 디렉터리를 다음 두 인자로 전달한다. 이 검수는 합성 파일 두 건을 추가하므로 격리된 fixture에서만 실행한다. Python 최적화(`-O`) 없이 실행한다.

```sh
python3 tools/native-container/verify-images.py 'NATIVE_URL 출력값' 'NATIVE_BASE 출력값'
```

스크립트는 같은 세션의 실제 CSRF/multipart를 사용한다. 정상 PNG/JPEG 201·한글 파일명/MIME/용량·QUARANTINED, 다운로드 423, CSRF 누락 403, 헤더뿐인 PNG/잘린 JPEG/CRC 손상 PNG/확장자·MIME 위조/추가 파라미터 400, 픽셀·용량 초과 413과 각 오류 코드를 확인한다. 실패마다 건수가 정상 두 건 외에는 증가하지 않는지 확인하고 요약 JSON만 출력한다. 개인정보·CSRF·쿠키는 출력하지 않는다.

2026-10-14 Tomcat 9.0.123/JDK 8의 실제 Part 파서에서 정상 2건·거절 8건·격리 다운로드 2건·건수 증가 2건을 확인했다. 동일 서버의 실제 Thymeleaf/CDN/원본 JS 화면에서도 정상 PNG 등록 후 목록 증가/선택 비우기, 픽셀 초과 413와 잘린 PNG 400 안내/건수 유지, Swal 취소 후 추가 POST 없음을 확인했다. 파일은 Orca upload로 input에 지정했고 폼/확인은 requestSubmit/Swal.clickConfirm·취소는 Swal.clickCancel을 사용했다. OS 파일 선택기·마우스 실제 클릭·전체 접근성/지원 브라우저 검수는 포함하지 않는다.
