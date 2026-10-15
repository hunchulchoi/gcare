# 증빙 업로드 선행 검증·저장 보호 — ICARE-12 / ICARE-3

## 이번 체크포인트

기존 SensitiveFieldCipher에 바이너리 encryptBytes/decryptBytes를 추가했다. 기존 문자열 API의 UTF-8 검증·32768byte 제한과 version 1 envelope/AAD/키 정책은 유지한다. 문자열과 바이너리의 packet 처리만 공유한다. 바이너리는 문자열 변환 없이 AES-256-GCM으로 처리하며 등록 버전 ID·소유자·credentialContent 문맥을 사용해야 한다.

MAX_BINARY_BYTES=20MiB는 현재 메모리 버퍼의 기술 상한이다. 기관의 허용 파일 용량이나 운영 설정 기본값을 확정한 것이 아니다. 실제 업로드에는 승인된 더 낮은 제한을 명시해야 한다. encryptBytes는 호출자 배열을 변경하지 않고 decryptBytes는 새 평문 배열을 반환한다. 호출하는 파일 처리 서비스가 평문 버퍼의 수명과 정리를 관리해야 한다. 키 미설정/잘못된 키·packet/문맥/태그 실패는 기존 안전한 예외이며 평문 대체를 하지 않는다.

## 파일명·시그니처·용량

CredentialFileValidation은 승인 설정을 매번 확인한다. 설정이 없거나 잘못됐으면 503 CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE이다.

| 설정 | 의미 |
| --- | --- |
| gcare.credential.allowed-formats | 승인 형식의 PDF/JPEG/PNG 쉼표 목록. 공백 항목·중복·다른 값은 오류 |
| gcare.credential.max-bytes | 승인된 양의 최대 파일 크기. 현재 기술 상한 20MiB 이하 |

현재 식별 가능한 형식을 지원하는 것이며 세 형식을 운영 허용한 것은 아니다. 실제 승인된 하위 목록을 설정해야 한다. 파일명은 확장자 앞 이름·최대 255자·유효 UTF-8을 요구하고 경로 구분자와 제어문자(개행/NUL 포함)를 거부한다. 원본 이름을 저장 경로로 사용할 수 있도록 승인하는 검증이 아니다. 파일 저장 키는 별도 서버 생성 식별자로 다뤄야 한다.

빈 파일은 400, 설정 용량 초과는 413이다. 바이트의 PDF/PNG/JPEG 시작 시그니처와 마지막 파일 확장자를 확인하고 불일치는 400이다. 반환 MIME은 실제 식별한 형식에서 얻는다. 선언 MIME이 비어 있거나 application/octet-stream이면 실제 형식을 사용하고, 다른 형식을 주장하면 거부한다. HTML/실행파일 등 미지원 시그니처는 거부한다.

이 검증은 형식 식별의 첫 단계다. 시작 시그니처만으로 유효한 PDF·이미지 또는 안전한 파일이 증명되지 않는다. 구조 검사·이미지 디코딩/폭탄·PDF 활성 콘텐츠·polyglot·악성파일 검사/격리·검사 결과 서명/원본 해시 연계는 아직 구현하지 않았다. 테스트의 시그니처 표본은 합성 식별 데이터이며 정상 문서의 운영 검수 증거가 아니다.

## 검증

미구현 바이너리 메서드/파일 검증 클래스에 대한 컴파일 실패를 RED로 확인하고 구현했다. 추가로 확장자 없는 파일명 pdf가 수락되는 동작을 실패 테스트로 재현하여 마지막 점 앞 이름을 요구하도록 수정했다.

암호화 테스트 7건은 기존 5건과 1MiB 무작위 바이너리·입력 배열 보존·nonce/문맥/변조·바이너리와 문자열 크기 경계·UTF-8/공통 envelope 호환을 검사한다. 파일 검증 5건은 명시적 정책·경로/개행/NUL·확장자/MIME/시그니처 위장·빈 파일·용량 경계를 검사한다. 전체 JDK8 clean verify 결과와 WAR는 Plane 체크포인트에 기록한다. 무작위 키·합성 데이터만 사용하고 .env·실제 DB·개인 증빙을 사용하지 않는다.

## 남은 작업

초기 체크포인트는 업로드 기능의 선행 구성요소였으며, 아래 후속 체크포인트에서 격리 업로드·CredentialDoc 버전·작성본 연결을 구현했다. 현재 선택/보관 삭제·제출 파일 FK는 아래에서 연결했다. 심사 파일 참조·검사 후 권한 다운로드·KRDS 화면은 남아 있다. 운영 저장 위치/제품·DB별 LOB·허용 형식/크기·검사 공급자/정책·증빙 동의·심사 관리자 업무 권한·보존/파기 기준을 확인해야 한다. 범죄 관련 증빙의 유효기간/재제출 주기를 임의 계산하지 않는다. ICARE-12와 ICARE-3을 완료 처리하지 않는다.

## JPA 격리 업로드·버전 API 체크포인트

| 경로 | 메서드 | 계약 |
| --- | --- | --- |
| /api/caregiver/credentials/{type}/versions | POST | 단일 multipart file·UUID Idempotency-Key·CSRF. 새 불변 파일 버전, 201 + Location |
| /api/caregiver/credentials | GET | 본인 버전 메타데이터 items/total/page/size. 파일 내용 제외 |
| /api/caregiver/credentials/versions/{id} | GET | 본인 메타데이터. 타인은 404 |
| /api/caregiver/credentials/versions/{id}/content | GET | 본인·동의 확인 후 현재 격리 단계는 423. 파일 내용 반환 없음 |

파일 바이너리를 multipart로 전송하며 리소스 식별자는 REST 경로에 둔다. file 하나와 프레임워크 CSRF 토큰만 허용하고 소유자·scanStatus 등 다른 입력과 다중 파일은 거부한다. 권장 CSRF 전송은 헤더다. CAREGIVER 역할과 typed principal/authority, 최신 필수 동의 및 승인된 증빙 동의를 요구한다. 모든 응답은 no-store다.

기존 파일 형식/용량 설정에 더해 gcare.credential.storage-mode=JPA_BLOB, gcare.credential.document-types(승인된 유형 코드 목록), gcare.consent.credential-item-code(승인된 증빙 동의 코드)가 필요하다. 미설정/잘못된 설정은 503이다. JPA_BLOB은 선택 가능한 구현 모드이며 운영 파일 저장이나 DB 제품을 확정하지 않는다. 실제 DB의 LOB·성능/메모리·키·보존/파기 검수가 필요하다.

gcare_credential_doc은 작성본 FK, 파일 버전 UUID·유형·유형별 순번·등록 키·암호화한 원본 파일명/내용·SHA-256 원본 해시·MIME·용량·등록 시각·QUARANTINED 상태·revision을 저장한다. 파일 내용/식별 메타데이터 컬럼은 updatable=false이고 내용 교체 대신 새 행을 추가한다. 유형별 버전과 소유자별 등록 키는 UNIQUE다. 업로드는 본인 Working 행 잠금을 공유하여 유형별 순번을 정하고 생성한다. Working payload 삭제는 파일 버전을 cascade 삭제하지 않는다.

같은 키·유형·파일명·원본 해시의 재시도는 기존 행을 반환한다. 같은 키로 다른 내용/파일명을 보내면 409다. 재시도에도 현재 동의·허용 정책을 검사한다. 파일 크기 선언만 믿지 않고 [공통 BoundedMultipart](file-transfer.md#22-boundedmultipart-krgcaresupportboundedmultipart)를 사용하여 InputStream 실제 읽기 길이도 제한한다. 반환 평문 버퍼와 읽기용 임시 버퍼는 처리 후 지운다. JVM/서블릿/ByteArrayOutputStream의 모든 복사본의 메모리 파기까지 보장하지 않는다.

목록/상세는 메타데이터 projection으로 파일 내용 LOB를 읽지 않는다. 파일명도 권한·동의 확인 후 복호화한다. 목록은 유형 오름차순/버전 내림차순이고 페이지 크기 1~100, 기본 20이다. 본인 작성본이 없거나 지워진 상태에서는 새 업로드를 409로 거부한다. 기존 버전 메타데이터와 격리 상태는 유지된다.

Servlet multipart 등록의 파일 상한은 기술 버퍼 상한 20MiB, 요청은 21MiB, 메모리 threshold는 20MiB다. 승인된 실제 파일 용량은 서비스 설정으로 더 낮게 제한한다. Spring StandardServletMultipartResolver를 lazy로 사용한다. 실제 Tomcat의 multipart 임시 파일·컨테이너 크기 오류·프록시 제한·CSRF 헤더 처리/비정상 요청은 아직 검수하지 않았다. MockMultipart 검증을 실제 운영 업로드 검수로 간주하지 않는다.

새 파일은 항상 QUARANTINED이며 검사 결과 입력을 사용자에게 받지 않는다. 현재 다운로드 API는 모두 차단한다. 이 초기 단계에서 구조/악성 검사·신뢰 결과·격리 해제·심사 관리자 다운로드·제출 파일 FK·증빙 필수 기준·현재 선택/삭제·KRDS 폼은 남아 있었다. 현재 선택/삭제와 제출 FK는 아래 보강을 적용했고 나머지는 여전히 미구현이다.

RED: API 미구현 404로 CredentialApiTest 4건 실패. multipart 엄격 입력 검사에 정상 CSRF 토큰도 걸리는 400을 확인하여 프레임워크 토큰만 예외로 수락했다. 기본 4건 통과 후 실제 스트림 크기/scanStatus 주입 거부와 작성본 삭제 후 버전 보존/동의 철회 경계를 추가했다. 총 업로드 API 6건은 실제 Spring MVC/Security/JPA·무작위 키·합성 문안/파일·H2 메모리 DB를 사용한다. 유효 PDF/악성 검사·브라우저/운영 SSO/DB·경쟁은 미검증이다.


## 현재 선택·보관 삭제·제출 참조

GET/PUT /api/caregiver/credentials/{type}/selection을 제공한다. PUT JSON은 credentialId(nullable)·expectedRevision을 받고, GET은 documentType/credentialId/revision/workingRevision을 반환한다. 유형당 하나의 현재 선택을 복합 PK와 Working/File FK로 표현한다. 새 업로드는 새 버전을 현재 선택으로 지정한다. 같은 등록 키 재시도는 과거 파일을 다시 선택하지 않는다. 현재 선택만 해제하면 파일 원본은 유지된다.

선택 수정은 본인 Working 잠금을 공유한다. 본인·동일 유형·미보관 파일만 선택할 수 있고 현재/직전 revision의 같은 값 재시도는 추가 버전을 만들지 않는다. 다른 값의 오래된 revision은 409다. 선택이 실제 바뀌면 Working.evidenceRevision과 @Version을 갱신한다. 업로드·선택·프로필 제출·삭제가 같은 Working 잠금 순서를 사용한다. 실제 운영 DB 동시성은 아직 검증하지 않았다.

DELETE /api/caregiver/credentials/versions/{id}는 강한 If-Match와 명시적 gcare.credential.deletion-mode=ARCHIVE를 요구한다. 미설정은 503, revision 불일치는 412다. 삭제는 archivedAt을 기록하고 현재 선택이면 해제하며 파일명/암호문/해시·버전·과거 제출 참조는 남긴다. 목록/상세에 archived/selected를 제공한다. 물리 파기·보존 기간·과거 심사 열람 정책은 확정하지 않았다.

선택된 격리/보관/소유자·유형 불일치 파일은 프로필 신규 제출에 사용할 수 없다. 증빙 사용 동의는 일반 필수 동의와 별도로 검사한다. CLEAN은 이 체크포인트 당시 운영에서 설정하는 경로가 없었다. 현재는 [ICARE-50 검사 통과 전환](#검사-통과-clean-전환미완료-검사-복구--icare-50)이 검사 결과 기록 시 설정한다. 테스트의 DB 직접 CLEAN 설정은 FK 경로를 확인하는 합성 fixture이며 실제 검사/안전 승인 증거가 아니다.

프로필 제출은 선택된 파일 버전 FK를 gcare_profile_submission_credential에 보존한다. 내용은 복사하지 않고 파일 버전을 참조하며 파일 교체/보관 삭제로 이전 제출 조건을 바꾸지 않는다. cascade 삭제와 제출 후 참조 변경 메서드는 없다. Working payload 삭제는 선택 포인터를 지우고 기존 파일/제출 FK를 보존한다.

RED: 선택 조회 404와 파일 DELETE 405로 증빙 API 8건 중 2건 실패를 확인했다. 격리 파일 제출과 선택 동의 철회 후 제출도 각각 423/403 기대·201 실제로 재현하고 차단했다. 증빙 API 총 11건에서 선택/Working revision·동일 PUT 재시도·조건부 보관 삭제·격리/철회 제출 차단·교체/삭제 후 제출 FK 보존을 확인한다. 최신 전체 Java 94건과 JS 27건/WAR가 통과했다. 운영/브라우저/경쟁·검사 결과 생산자·심사 관리자·증빙 필수 정책·KRDS 화면은 남아 있다.

## ClamAV 연계·검사 probe 체크포인트

ClamavScanner는 공식 INSTREAM 프로토콜로 파일 내용을 전달한다. zINSTREAM/NUL 명령, 4byte big-endian 길이/최대 16KiB 조각, 길이 0 종료, NUL 응답을 사용한다. 원본 파일명·저장 경로는 검사 서버에 보내지 않는다. 정확한 stream: OK만 MALWARE_NOT_FOUND, 명확한 FOUND 응답은 MALWARE_FOUND다. ERROR·미지 응답·제어문자/비ASCII·1024byte 초과·종료 없는 응답·연결/읽기 실패는 503으로 처리한다. 원본 서버 메시지는 예외·로그에 기록하지 않는다.

| 설정 | 의미 |
| --- | --- |
| gcare.credential.scanner.provider | 명시적 CLAMAV. 미설정 시 작동하지 않음 |
| gcare.credential.scanner.host | 승인된 literal IPv4/IPv6. DNS 이름은 현재 미지원 |
| gcare.credential.scanner.port | 1~65535 |
| gcare.credential.scanner.transport | TLS 또는 127.0.0.1/::1만 허용하는 LOOPBACK_TCP |
| gcare.credential.scanner.timeout-ms | 명시적 50~60000ms 연결/응답/전송 deadline |

기본 endpoint·포트·허용 평문 네트워크를 만들지 않았다. 원격은 TLS 1.2와 JVM 신뢰 저장소·HTTPS endpoint identification(IP SAN 검증)을 사용한다. trust-all/검증 해제/평문 fallback은 없다. clamd 자체 TCP는 암호화/인증을 제공하지 않으므로 원격에서는 승인된 TLS gateway와 인증서/CA 구성이 필요하다. 현재 DNS peer-name 별도 지정과 mTLS 설정은 구현하지 않았다. actual TLS gateway/인증서/CA·엔진/서명 갱신·clamd StreamMaxLength/보안 옵션/격리 정책은 운영 검수 대상이다.

Socket timeout과 독립 daemon deadline의 socket close로 전송/응답을 제한하고 경과 시간이 지난 성공도 거부한다. bean 종료 시 deadline executor를 정리한다. Socket 클라이언트는 20MiB 기술 상한을 유지하며 별도 파일 정책의 승인된 더 낮은 용량 검증이 선행해야 한다.

CredentialInspectionProbe.inspectOwn은 본인·최신 증빙 동의를 먼저 확인하고 immutable file bytes를 복호화한다. 저장 용량·SHA-256 원본 해시·현재 파일명/형식/용량 정책을 검사한 뒤 scanner에 전달한다. 암호문/해시 불일치는 전송 전 503 CREDENTIAL_INTEGRITY_FAILURE다. 반환값은 credentialId/sourceRevision/contentChecksum/AV outcome만 가지고 평문 bytes/이름/서버 원문을 반환하지 않는다. 평문 buffer는 finally에서 지운다. 검사 동안 DB 트랜잭션/Working 잠금을 잡지 않는다.

초기 probe는 내부 서비스였고 HTTP/스케줄에 연결하지 않았다. 아래 체크포인트에서 HTTP 검사 요청·결과 기록을 연결했다. 현재도 최종 CLEAN/격리 해제는 구현하지 않았다. AV 탐지 없음은 유효 PDF/이미지 구조·활성 콘텐츠/이미지 폭탄·최신 서명/정책·최종 안전 승인 증거가 아니다. 결과 기록·신뢰 엔진/정책 정보·구조 검사·현재 revision/해시/권한 재검사·격리 해제·다운로드는 후속 단계다. 나중에 결과를 기록할 때 원본 revision/해시와 현재 상태를 다시 비교해야 한다.

RED는 미구현 클라이언트의 컴파일 실패를 확인했다. 실제 localhost ServerSocket을 사용하는 4건에서 조각 framing/원본 보존·탐지 결과·ERROR/미완료 응답·설정 부재/원격 평문 거부·deadline을 검증했다. 증빙 API fixture의 2건은 암호화 저장 파일/해시 검증·정확한 원본 전송과 AV 탐지 없음 후에도 QUARANTINED 유지 경계를 검증했다. 가짜 프로토콜 서버의 응답이며 실제 엔진/EICAR/악성 샘플·원격 TLS/신뢰 검수는 아니다. 전체 JDK8 Java 100건/WAR 통과, 운영 DB/.env·개인 증빙은 사용하지 않았다.

참고: [ClamAV 공식 ClamD 프로토콜](https://docs.clamav.net/manual/Usage/ClamdProtocol.html).

## 검사 요청·결과 JPA 이력 체크포인트

POST /api/caregiver/credentials/versions/{id}/inspections는 UUID Idempotency-Key·JSON expectedRevision·CSRF를 요구한다. GET 같은 경로는 본인 검사 이력 items/total/page/size를 제공한다. 실제 검사 정책을 식별하는 gcare.credential.scanner.policy-version(1~64 영문/숫자/_/-)을 명시해야 한다. 엔진·서명·인증서 승인이나 구조 검사 완료를 의미하는 값은 아니다.

검사는 요청 시작을 별도 트랜잭션으로 저장하고, 외부 검사 후 별도 트랜잭션에서 결과를 기록한다. 네트워크 구간에 DB 트랜잭션/Working 잠금을 유지하지 않는다. encrypted LOB는 CredentialInspectionReader의 짧은 읽기 트랜잭션 안에서 byte[]로 복사하여 JDBC LOB의 수명을 유지한다. 결과 기록은 Working 잠금 뒤 현재 동의·파일 revision/해시/보관·정책 버전과 probe의 원본 식별을 다시 확인한다.

gcare_credential_inspection은 파일 FK·요청 UUID·소유자/등록키 UNIQUE·원본 revision/SHA256·정책 버전·시작/완료 시각·outcome/failureCode를 가진다. 시작 식별/사본 컬럼은 updatable=false이며 완료 메서드는 최초 한 번만 기록한다. 완성된 같은 키/파일/revision 재시도는 기존 결과를 반환하며 다시 파일을 전송하지 않는다. 다른 파일/revision에 키를 재사용하거나 진행 중 같은 키는 409다.

AV_PASSED는 악성 탐지 없음만 기록하고 QUARANTINED를 유지한다. MALWARE_FOUND는 파일을 REJECTED로 변경하며 현재 선택 파일이면 Working 버전도 갱신한다. OUTDATED/POLICY_CHANGED/AUTHORIZATION_CHANGED/INTEGRITY_FAILED/SCANNER_UNAVAILABLE은 격리를 해제하지 않는다. 현재 정보가 바뀐 결과는 파일 상태에 적용하지 않는다. 원본 서버 메시지/파일명/bytes/해시는 이력 JSON에 제공하지 않는다.

검사 실패도 이력 JSON의 outcome/failureCode로 반환한다. 검사 결과의 업무 실패는 HTTP 200의 완료 이력이며 요청/권한/정책/조건 오류는 해당 HTTP 오류다. 한 JVM에서 동시에 한 개의 검사를 실행하도록 용량을 제한하며 다른 요청은 429다. 이는 현재 자원 보호 구현이며 다중 인스턴스에서 전역 동시성/중복 전송을 보장하지 않는다.

동의 철회 확인 시 읽기 서비스의 예외가 결과 기록 트랜잭션을 rollback-only로 만드는 오류를 실패 테스트로 확인했다. 비예외 권한 판정과 ownConsents의 읽기 ConsentFailure rollback 예외를 사용하여 거부 상태를 유지하며 AUTHORIZATION_CHANGED 이력을 저장한다. 변경/이력 쓰기 서비스의 권한 거부·트랜잭션 롤백은 기존 검증을 유지한다.

프로세스 중단/DB 장애로 PENDING이 남을 수 있다. 현재 같은 키는 409이며 재시도는 새 키로 가능하다. 자동 복구/lease/reaper·스케줄/분산 작업자는 아직 구현하지 않았다. 악성 탐지 후 단순 재검사 AV_PASSED로 REJECTED를 해제하지 않는다. 구조 검사·정책/검사 증거·최종 CLEAN·다운로드는 여전히 남아 있다.

RED: 검사 HTTP 경로 미구현 404를 확인했다. 추가 검증에서 동의 철회 결과 기록의 rollback-only 오류를 재현·수정했다. 합성 Socket 서버와 실제 MVC/Security/JPA/H2로 AV 결과 이력/격리 유지, MALWARE_FOUND 차단·버전 갱신, 파일 삭제 후 OUTDATED, 철회 후 AUTHORIZATION_CHANGED와 이력 보존, 실패 동일 키 재시도를 검증했다. 전체 Java 103건/WAR 통과. 실제 엔진/TLS·구조 검사·운영 DB/격리/경쟁·브라우저/증빙 UI·복구·관리자 검수는 남아 있다.

## KRDS 증빙 관리 화면

/caregiver/credentials와 사전정보 화면의 증빙 관리 링크를 연결했다. 서비스 부재/동의·권한 실패에서는 503/403 안내를 제공한다. GET /api/caregiver/credentials/form-policy는 본인 작성본·명시적 저장/유형/형식/용량·현재 선택·삭제·검사 설정의 가용 상태만 제공한다. 설정·작성본이 없으면 관련 버튼을 잠그고 기본값/가짜 파일을 제공하지 않는다.

단일 파일의 유형 선택·파일 선택/선택 지움·업로드, 현재 증빙 선택, 보관 삭제, 검사 요청을 JSON/multipart API에 연결했다. 파일 영역은 KRDS krds-file-upload/file-upload, 접근 가능한 숨김 input과 파일 선택 버튼·선택 이름/용량 안내를 적용한다. 네이티브 영문 선택 UI를 사용자 화면에 직접 노출하지 않는다. 사용자 파일명은 textContent/Swal text로 표시하고 URL에 넣지 않는다. [KRDS 파일 업로드 가이드](https://www.krds.go.kr/html/site/component/component_09_04.html)를 참고한다.

TanStack Table Core 고정 CDN·원본 ES module로 서버 검색·유형/검사/보관 상태 필터·정렬·페이지·live fetch를 구현했다. 기존 KRDS 토큰의 striped/hover/aria-sort/스크롤 영역을 사용한다. 검색은 증빙 ID·유형 코드, 숫자는 파일 버전 정확 일치이며 파일명 검색은 하지 않는다. 쿼리 조건을 count/list에 동일 적용하고 전체 결과 기준으로 페이지를 나눈다. 정렬 허용은 documentType/documentVersion/createdAt/byteSize/scanStatus이며 동률은 credentialId 오름차순이다. q 최대 64자, 기본 API archive=ALL, 화면 기본 ACTIVE다.

파일 크기/유형의 즉시 안내, CSRF 헤더·Idempotency-Key·JSON revision/If-Match, SweetAlert2 확인과 처리 후 정책/목록 재조회를 적용한다. 조각 응답의 취소/sequence 검사, 로딩/빈 결과/오류/재조회, 중복 요청 차단, 처리 결과 불명확/충돌 후 재조회 잠금을 제공한다. 권한 실패/화면 정리에서는 선택 파일·파일명 안내·표를 지우고 요청을 취소한다. 실제 BFCache/늦은 응답/전체 키보드 검수는 남아 있다.

검사 이력은 총 건수를 표시한 최근 최대 20건의 텍스트 미리보기다. 전체 검사 이력의 별도 페이지/검색·필터·페이지는 아래 후속 체크포인트에서 연결했다. AV_PASSED는 전체 검사 완료/격리 해제로 표시하지 않는다. 실제 최종 CLEAN/다운로드 해제는 여전히 없다.

RED는 화면 미구현 404였다. 연결 후 전체 Java 104건·JS 31건·WAR 빌드와 구문 검사가 통과했다. JS 추가 4건은 선택/빈/용량/허용 유형·AV 결과 안내를 검사한다. 서버 테스트는 page/CDN·정책·검색/필터/정렬을 실제 MVC/Security/JPA/H2로 확인했다. WAR에 최신 원본 JS/템플릿이 포함되고 H2/fixture는 제외됨을 확인했다.

브라우저 fixture의 합성 서비스 업로드로 3개 버전을 준비하고 Orca WebKit에서 표 3건·striped·검사 미설정 버튼 잠금, 유형/버전 검색 1건, 현재 선택 PUT 후 표시 갱신, 보관 삭제 후 ACTIVE 0건·ARCHIVED 1건/선택·삭제 잠금을 확인했다. 일부 조작은 DOM requestSubmit/click/Swal.clickConfirm이었다. 콘솔 메시지는 없었다. 파일 선택 영역을 가이드에 맞춰 수정한 뒤 마크업 변경 검수를 위해 소유 fixture를 재실행하고 컴포넌트/숨김 input·한국어 버튼을 이미지 검토했다. 임시 탭/서버는 정리했다.

실제 브라우저의 로컬 파일 선택·FormData 업로드·검사 요청/완료, 실제 Tomcat multipart·운영 SSO/DB·전체 접근성/모바일/키보드·전체 검사 이력·복구·구조 검사/격리 해제는 미검증/미완료다. Mock fixture에 준비한 파일을 실제 컨테이너 업로드 검수로 표현하지 않는다. 최종 selectionAvailable 가용 flag 정비는 Java/JS 회귀를 확인했으며 별도 브라우저 경계 검수는 남아 있다.

## 전체 검사 이력 화면·서버 조회

/caregiver/credentials/versions/{id}/inspections를 추가하고 증빙 표의 전체 검사 이력 링크로 진입한다. 기존 최대 20건 팝업은 최근 미리보기로 유지하며, 새 페이지는 전체 이력을 서버 페이지 단위로 조회한다. 파일명과 실제 documentVersion은 권한·동의 확인 후 헤더에 표시하고 내부 sourceRevision을 사용자 파일 버전으로 혼동하여 표시하지 않는다. 서비스/키 부재는 503, 타인 파일은 404로 안내하며 파일명을 노출하지 않는다.

GET 이력 API는 q(검사 ID/정책 버전의 대소문자 없는 부분 검색, 최대 64자), outcome, policyVersion(정확히 일치), sort, page/size를 제공한다. sort 허용은 startedAt/finishedAt/sourceRevision/policyVersion/outcome이며 기본 startedAt,desc, 동률은 inspectionId,asc다. 지원 DB별 nullable finishedAt 정렬은 별도 검수한다. q의 LIKE !/%/_를 escape하고 파일명·원본 bytes·해시를 검색하거나 URL에 전달하지 않는다. 소유자/파일과 모든 조건을 count/list에 동일 적용하고 전체 결과 조건·정렬 후 페이지를 나눈다.

고정 CDN TanStack Table Core/원본 ES module/KRDS 표·striped/hover/aria-sort/스크롤을 재사용한다. debounce/live fetch·요청 취소/sequence 확인·로딩/빈 결과/오류/재조회·페이지 전환을 제공한다. 결과 레이블은 AV_PASSED를 최종 안전/심사 승인으로 표시하지 않는다. 화면 정리에서 표·이벤트·진행 요청을 정리한다. 실제 BFCache·늦은 응답·전체 접근성/모바일 검수는 남아 있다.

RED는 서버 필터 미반영 total 22/기대 1이었다. 합성 이력 22건에서 size=20 두 번째 페이지 2건, 필터 적용 후 1건, 정렬 whitelist·LIKE wildcard escape·알 수 없는 결과 거부·타인 API/페이지 404·파일명 비노출을 검증했다. 최신 전체 JDK8 Java 105건/WAR·기존 JS 회귀 31건·변경 JS 구문 검사 통과. WAR 최신 원본 모듈/템플릿 포함, H2/fixture 제외 확인.

Orca WebKit에서 합성 이력 22건의 첫 페이지 20건·다음 2건, 정책 필터 후 첫 페이지/1건, 결과 필터 빈 결과, q=v2 검색 1건·시작 시각 ascending aria-sort를 확인했다. DOM click/requestSubmit/change 이벤트를 일부 사용했고 검사 구간 콘솔 메시지는 없었다. 화면 이미지를 검토하고 소유한 검증 탭/서버를 종료했다. 실제 검사 엔진/TLS·업로드·구조 검사/격리 해제/다운로드·운영 SSO/DB·전체 접근성/복구/경쟁은 아직 남아 있다.

## 실제 Tomcat multipart 업로드 체크포인트

후속 검증은 MockMvc HTTP bridge 대신 Tomcat 9.0.123의 실제 Servlet `Part` 파서와 Spring MVC/Security/JPA를 사용했다. 합성 CAREGIVER·문안·정책·무작위 H2/키를 사용하고 루프백 임의 포트에만 바인딩했다. `.env`·운영 DB·SSO·키는 사용하지 않았다. 재현 도구는 [native-container](../tools/native-container/README.md)에 있으며 제품 WAR에 포함하지 않는다. 제품 multipart 설정을 공유하는 factory로 추출했고 용량과 메모리 threshold 값은 유지했다.

Orca WebKit의 실제 파일 input에 자동화 upload 명령으로 `합성-증빙.pdf` 39bytes를 지정했다. 파일 선택 안내를 확인하고 DOM 버튼 click·SweetAlert2 확인 버튼 ref click 후 새 버전 성공 안내, 목록 1건, 현재 선택·검사 미완료, 한글 파일명과 39bytes를 확인했다. 성공 후 input의 FileList가 0개이고 선택 안내가 초기화됐다. OS 파일 선택 대화상자를 물리 조작한 검수로 표현하지 않는다.

실제 브라우저 FormData 요청에서 CSRF 누락 403, 잘못된 시그니처 400, 합성 허용 용량 4096bytes 초과 413, 추가 scanStatus 파라미터 400이었다. 거절 전후 목록은 1건으로 유지됐다. 격리 파일 content GET은 423이고 선택 포인터는 유지됐다. fixture의 Tomcat base 디렉터리 검사 시 파일 0개로 합성 원문 흔적은 없었지만 전체 시스템의 임시 파일 부재를 보장하는 증거는 아니다.

합성 파일은 PDF 시그니처 표본이며 유효한 문서 구조나 AV 검사 통과의 증거가 아니다. 실제 엔진/TLS·구조 검사·최종 CLEAN/다운로드·운영 SSO/JNDI/DB·모바일/키보드/전체 접근성·경쟁/복구는 여전히 남아 있다. 이 체크포인트만으로 ICARE-12를 Done으로 처리하지 않는다.

## PNG·JPEG 실제 디코딩과 픽셀 한도 — ICARE-12 / ICARE-3

이미지 시그니처만 있는 파일을 거절하도록 Java 8 ImageIO의 첫 이미지 디코딩을 연결했다. PNG/JPEG가 허용 형식에 포함되면 `gcare.credential.image-max-pixels`를 명시해야 한다. 설정 범위는 1~16,777,216픽셀이며 기본값은 없다. 상한은 기술적 자원 제한이고 운영 업로드 허용 정책을 확정하지 않는다. PDF만 허용하는 구성에서는 이미지 설정이 필요하지 않는다. 정책 API는 `maxImagePixels`를 반환하고 업로드 화면에 한도를 안내한다.

디코더에서 너비·높이를 먼저 확인하여 래스터 할당 전에 픽셀 곱을 검사한다. 한도 초과는 413 `CREDENTIAL_IMAGE_TOO_LARGE`, 디코딩 실패/경고/크기 불일치는 400 `INVALID_CREDENTIAL_IMAGE`다. 명시적 메모리 입력 스트림으로 ImageIO의 기본 디스크 캐시를 사용하지 않는다. 반환된 래스터는 검증 후 초기화·해제하며 디코더 내부 버퍼나 실패 중 할당된 모든 데이터를 지웠다는 보장은 하지 않는다.

PNG는 ImageIO만으로 CRC 오류가 거절되지 않는 것을 재현했다. 디코딩 전에 원본 바이트의 청크 길이/경계·ASCII 유형·예약 비트·CRC32·첫 IHDR(13바이트, 중복 금지)·PLTE 크기/중복/위치·연속 IDAT·IEND(빈 청크, 최종 위치)를 검사한다. 알 수 없는 critical 청크와 IEND 뒤의 바이트를 거절한다. 참조: [W3C PNG 청크 구조와 CRC](https://www.w3.org/TR/png/#5Chunk-layout), [critical 청크](https://www.w3.org/TR/png/#11Critical-chunks). 모든 부가 청크의 의미·APNG 전체 프레임·JPEG 전체 구조를 검사하는 구현은 아니다.

업로드 검증 실패는 새 파일을 저장하지 않는다. 기존 파일 검사 시 현재 설정으로 재검증에 실패하면 스캐너에 연결하지 않고 `FILE_VALIDATION_FAILED` 이력과 안전한 failureCode를 기록한다. 파일은 QUARANTINED를 유지한다. 검사 이력 검색/필터와 화면 안내에도 새 결과를 연결했다. AV_PASSED는 여전히 CLEAN이나 다운로드 허용을 뜻하지 않는다.

RED: 시그니처만 있는 PNG/JPEG와 손상된 PNG CRC가 거절되지 않는 실패를 확인했다. GREEN: 생성한 정상 PNG/JPEG, 잘린 파일, 픽셀 경계/큰 선언 크기, PNG 청크 경계/중복/CRC/끝 바이트, 암호화 격리 업로드, 실패 시 저장 건수 불변, 재검사 전 스캐너 연결 없음과 검사 이력을 검증했다. JDK 8 `./mvnw -B clean verify` Java 180건 실패/오류/스킵 0과 WAR 성공(2026-10-14 11:08:55 KST), `node --test tools/*.test.mjs` JS 86건 실패 0. 테스트 전용 H2·합성 이미지/회원/문안·무작위 키를 사용했다.

브라우저 fixture의 `--enable-image-credentials`는 합성 정책(PDF/PNG/JPEG, 4픽셀)만 활성화한다. 실제 Thymeleaf/CDN/원본 모듈에서 픽셀 한도 안내와 파일 선택 상태를 확인했다. canvas로 생성한 합성 PNG를 File/DataTransfer로 입력했으며 OS 파일 선택기 검증은 아니다. 첫 확인 대화상자 대기와 관찰 요청이 `runtime_unavailable`로 종료되었다. 해당 요청 종료 후 소유 탭만 reload하여 복구했다. requestSubmit/Swal.clickConfirm으로 폼 제출과 확인을 실행하고 실제 400 응답의 “유형·파일 형식·입력값을 확인해 주세요.” 안내 및 기존 3개 행 유지를 확인했다. MockMvc HTTP bridge는 네이티브 multipart 파서를 사용하지 않으므로 이 결과를 정상 이미지 업로드나 이미지 검증 거절의 증거로 간주하지 않는다. OS 파일 선택·실제 클릭·네이티브 multipart의 이번 이미지 업로드/413 검수는 남아 있다. 이미지 HTTP 업로드/재검사 결과는 위 MVC/Security/JPA 통합 테스트의 증거다.

PDF는 기존 시그니처 검증만 수행한다. 전체 문서/메타데이터/모든 프레임·복합 형식 검사, 디코더 자원 격리·CPU 제한·보안 업데이트, 실제 AV 엔진, 최종 CLEAN/다운로드·운영 업로드 정책·SSO/JNDI/선정 DB·메모리/동시 업로드 부하·지원 브라우저 검수는 남아 있다. `.env`나 운영 DB를 사용하지 않았다. 운영 DB 미정·표준 JPA/환경별 드라이버와 dialect·자동 DDL 금지를 유지한다. ICARE-12/3은 In Progress다.

## 실제 Servlet 이미지 업로드 후속 검수 — ICARE-12 / ICARE-3

이 체크포인트는 이전 MockMvc HTTP bridge의 multipart 한계를 실제 Tomcat으로 보완한다. 제품 코드는 변경하지 않고 격리된 NativeServletFixture에 `--enable-image-credentials`를 추가했다. 합성 정책은 PDF/PNG/JPEG, 4096bytes, 4픽셀이고 파일/회원/동의는 합성 값, DB/키는 무작위 H2/테스트 키다. 재현 절차와 표준 라이브러리 검수 스크립트는 [실제 Servlet multipart 도구](../tools/native-container/README.md)에 있다.

Tomcat 9.0.123·JDK 8의 실제 Part 파서·Spring MVC/Security/JPA에서 정상 PNG/JPEG 각 1건의 201, 한글 파일명/MIME/용량/QUARANTINED 및 다운로드 423을 확인했다. CSRF 누락 403, 9바이트 PNG·잘린 JPEG·PNG CRC 손상·확장자/MIME 위조·추가 ownerId의 400, 3×2 픽셀 이미지와 4096bytes 초과의 413을 확인했다. 파일 오류는 INVALID_CREDENTIAL_IMAGE/CREDENTIAL_IMAGE_TOO_LARGE/CREDENTIAL_FILE_TOO_LARGE/INVALID_CREDENTIAL_FORMAT/INVALID_CREDENTIAL_MULTIPART와 대조했다. 거절 8건마다 파일 수는 정상 두 건 외에는 늘지 않았다. 스크립트 재실행에서도 시작 건수 대비 정상 2건만 증가했다.

같은 컨테이너를 Orca 내장 브라우저에서 열어 실제 Thymeleaf/CDN/원본 모듈을 확인했다. 정상 PNG 등록 후 2→3행과 성공/검사 미완료 안내, file input 0개 및 “선택된 파일이 없습니다.” 상태를 확인했다. 3×2 PNG는 413 한도 안내·Swal 오류, 9바이트 PNG는 400 입력 안내·실제 POST 상태를 확인하고 모두 3행을 유지했다. 업로드 확인을 취소했을 때 관찰한 POST는 기존 400 한 건에서 증가하지 않았다. 브라우저 console 수집값은 0건이었다. 파일은 Orca upload로 실제 input에 지정하고 requestSubmit/Swal.clickConfirm/Swal.clickCancel으로 처리했으므로 OS 파일 선택기·마우스 클릭 검증으로 표현하지 않는다. 전체 모바일/접근성·지원 브라우저는 잔여다.

처음 도구 컴파일은 CATALINA_BASE를 클래스 경로로 지정하여 Catalina 클래스 누락으로 실패했다. 프로세스 시작 전의 컴파일 실패였으며 설치 디렉터리의 기존 Tomcat jar로 수정 후 실행했다. 제품 변경이 없는 검수/합성 fixture 설정이므로 업무 TDD 신규 대상은 아니며 실제 HTTP/assert 검수로 증거를 추가했다. 기존 Java 180건/JS 86건/WAR 결과를 유지하며 테스트 건수를 새로 부풀리지 않는다. 운영 DB/JNDI/SSO·실제 AV·PDF/모든 프레임/메타데이터 전체 구조·CLEAN/다운로드/저장·보존/파기 정책과 자원 격리/부하 검수는 남아 있다. ICARE-12/3은 In Progress를 유지한다.

## 검사 통과 CLEAN 전환·미완료 검사 복구 — ICARE-50

감사에서 운영 코드에 증빙 파일을 `CLEAN`으로 바꾸는 경로가 없다는 점이 확인됐다. 테스트의 JDBC 직접 갱신만 CLEAN을 만들었으므로 운영에서는 증빙이 포함된 제출이 423으로 막히고 심사 승인(ICARE-13)도 진행할 수 없었다. 이번 체크포인트는 기존 본인 검사 요청 경로(`POST /api/caregiver/credentials/versions/{id}/inspections`)에 전환과 복구 규칙을 추가했다.

### 파일 상태와 검사 시도 상태

| 대상 | 상태 | 의미 |
| --- | --- | --- |
| 파일(`scan_status`) | `QUARANTINED` | 업로드 직후 기본값. 검사 미완료 또는 검사 실패 |
| 파일 | `CLEAN` | 현재 파일 정책 검증과 ClamAV `stream: OK`를 모두 통과 |
| 파일 | `REJECTED` | ClamAV가 악성 서명을 탐지 |
| 검사 시도(`outcome`) | `PENDING` | 시작 기록 후 결과 미기록. 진행 중이거나 프로세스가 중단됨 |
| 검사 시도 | `AV_PASSED` 외 | 최초 한 번만 기록되는 완료 결과 |

- 결과 기록 트랜잭션은 Working 잠금 뒤 동의·파일 revision/해시/보관·정책 버전·probe 원본 식별을 다시 확인한다. 모두 일치하고 결과가 `MALWARE_NOT_FOUND`이면 `AV_PASSED`를 기록하고 파일을 `QUARANTINED`→`CLEAN`으로 바꾼다. 현재 선택 파일이면 Working 버전도 갱신하여 제출 가능 상태 변경을 알린다.
- `FILE_VALIDATION_FAILED`·`INTEGRITY_FAILED`·`SCANNER_UNAVAILABLE`·`OUTDATED`·`POLICY_CHANGED`·`AUTHORIZATION_CHANGED`는 파일을 `QUARANTINED`로 유지하고 이력에 outcome/failureCode를 남긴다. `MALWARE_FOUND`는 기존 규칙대로 `REJECTED`다. 단순 재검사로 `REJECTED`를 해제하지 않는다.
- `CLEAN`·`REJECTED` 파일에 새 키로 검사를 요청하면 409 `CREDENTIAL_INSPECTION_CLOSED`다. 같은 키 재시도는 기존 완료 결과를 그대로 반환한다. 반복 요청이 새 결과를 만들지 않는다.
- 스캐너 미설정·연결 실패는 기존처럼 `SCANNER_UNAVAILABLE` 완료 이력이고 파일은 `QUARANTINED`다. 복구는 본인이 새 Idempotency-Key로 다시 검사를 요청하는 것이다.

### 미완료(PENDING) 검사의 단일 실행과 복구

- 검사 시작은 Working 행 잠금 안에서 같은 파일의 미완료 시도를 잠금 조회한다. 미완료 시도가 있으면 409 `CREDENTIAL_INSPECTION_PENDING`이고 새 시도를 만들지 않는다. 같은 파일의 동시 시작 4건에서 시도 1건만 생성됨을 확인했다. 기존 JVM 내 동시 검사 1건 제한(429)은 유지한다.
- `gcare.credential.scanner.pending-lease-ms`(120000~86400000ms)를 설정하면 시작 시각이 이 시간보다 오래된 미완료 시도를 중단된 시도로 보고 `SCANNER_UNAVAILABLE` + failureCode `CREDENTIAL_INSPECTION_ABANDONED`로 한 번만 완료 처리한 뒤 새 시도를 만든다. 같은 키로 중단된 시도를 재요청하면 복구된 완료 결과를 반환한다. 최소값은 스캐너 timeout 상한 60000ms의 두 배로 정한 기술 하한이며 운영 값이 아니다.
- 설정이 없으면 미완료 시도를 중단으로 추정하지 않고 계속 409로 막는다(fail closed). 형식·범위가 잘못된 값은 503 `CREDENTIAL_SCANNER_POLICY_UNAVAILABLE`이다.
- 중단 처리된 시도의 원래 프로세스가 늦게 결과를 보내도 결과 기록은 최초 완료 결과를 반환하고 파일 상태를 바꾸지 않는다. 시작 시각은 DB에 저장된 값이며 인스턴스 간 시계 차이는 lease 값에 여유를 두어 흡수해야 한다.

### 개발 가정(합의 필요)

- 검사 실행 주체는 기존 구현과 같이 **돌보미 본인의 동기 검사 요청**이다. 업로드 시 자동 검사, 비동기 작업자/스케줄 재검사, 관리자 재검사 요청은 문서·코드에서 결정 근거를 찾지 못해 구현하지 않았다.
- 파일 정책 검증과 AV 탐지 없음만으로 CLEAN을 부여한다. PDF는 시작 시그니처만 확인하며 문서 구조·활성 콘텐츠 검사는 하지 않는다. 이미지도 첫 프레임 디코딩만 한다. 이 수준을 격리 해제 기준으로 인정할지는 공단 보안 정책 합의가 필요하다.
- 검사 서버 주소·TLS gateway·인증서는 외부 운영 정보다. 기존 설정이 없으면 스캐너는 작동하지 않고 CLEAN 전환도 일어나지 않는다. 임의 호스트나 기본값을 만들지 않았다.

### 화면

목록 상태 `CLEAN`은 기존 표기 “검사 완료”를 사용한다. 검사 요청 버튼은 미보관 `QUARANTINED` 파일에만 활성화한다. 결과 안내와 이력 필터의 `AV_PASSED` 표기를 검사 완료 전환 의미로 바꿨다.

### TDD 기록

- RED: `./mvnw -B -q -Dtest=CredentialApiTest test` 24건 중 4건 실패. AV 통과 후 `QUARANTINED` 유지(기대 CLEAN), CLEAN 파일 재검사 허용, 미완료 시도 중 새 시도 허용(`CREDENTIAL_INSPECTION_PENDING` 미발생), 동시 시작 4건 모두 생성(기대 1). JS `node --test tools/credentials.test.mjs`에서 AV_PASSED 안내가 “사용할 수 없습니다”를 포함하는 실패 확인.
- 처음 GREEN 시도에서 중단 시도 복구 테스트가 실패했다. 테스트가 JDBC로 기록한 시각과 Hibernate `jdbc.time_zone=UTC` 저장 시각의 기준이 달랐다. 테스트가 저장된 값을 읽어 10분 전으로 이동하도록 수정했다. 제품 코드 원인은 아니었다.
- GREEN: `CredentialApiTest` 24건, `CredentialFileValidationTest` 11건, `ClamavScannerTest` 4건 통과. `npm run -s test:ui` 102건 통과. JDK 8 `./mvnw -B verify` 348건 중 다른 작업자 소유의 기존 실패 `WebBoundaryTest.adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions` 1건 외 통과.
- 검사 서버는 루프백 합성 Socket 서버이며 실제 ClamAV 엔진·EICAR·원격 TLS gateway·운영 DB의 잠금 동작은 미검증이다. H2 메모리 DB의 비관적 잠금으로 동시 시작을 확인했다.

### 남은 작업

- 관리자(심사)·본인 CLEAN 파일 열람/다운로드 API와 화면(다음 체크포인트).
- PDF 구조·활성 콘텐츠 검사, 이미지 전체 프레임/메타데이터 검사.
- 업로드 직후 자동 검사 또는 비동기 작업자, 본인이 다시 오지 않는 미완료 파일의 일괄 재검사 주체 합의.
- 실제 ClamAV/TLS gateway·서명 갱신·운영 DB 잠금/다중 인스턴스 검수.

## CLEAN 증빙 파일 다운로드 — ICARE-50

| 경로 | 호출자 | 조건 |
| --- | --- | --- |
| `GET /api/caregiver/credentials/versions/{credentialId}/content` | 본인 CAREGIVER | 최신 필수 동의·증빙 동의, 본인 파일. 다른 회원 파일은 404 |
| `GET /api/admin/profile-submissions/{submissionId}/credentials/{credentialId}/content` | ADMIN | 해당 제출에 연결되고 제출 회원과 파일 소유자가 같은 파일만. 연결되지 않은 파일·없는 제출은 404, UUID 형식 오류는 400 |

- 두 경로 모두 미보관 `CLEAN` 파일만 반환한다. `QUARANTINED`는 423 `CREDENTIAL_QUARANTINED`, `REJECTED`는 423 `CREDENTIAL_REJECTED`, 보관 파일은 423 `CREDENTIAL_ARCHIVED`다. 오류 응답에 파일명·내용을 넣지 않는다.
- URL 역할 ACL은 기존 `SecurityConfig`의 `/api/caregiver/**`(CAREGIVER), `/api/admin/**`(ADMIN)를 사용하고 서비스에서도 역할·소유권·제출 연결을 다시 검사한다. `SecurityConfig`는 변경하지 않았다.
- 복호화 후 저장 용량·SHA-256을 다시 확인하고 불일치는 503 `CREDENTIAL_INTEGRITY_FAILURE`다. 응답은 공통 `FileTransferResponses.attachment`로 `Cache-Control: no-store`·저장된 MIME·RFC 5987 파일명을 설정한다. 응답 후 평문 배열을 지운다. 서블릿 버퍼 등 다른 복사본의 파기는 보장하지 않는다.
- 메서드 `produces`는 `application/json`(오류)과 PDF/PNG/JPEG다. JSON을 먼저 두어 `Accept: */*`의 오류 응답이 JSON으로 작성되게 했다. `Accept`에 파일 형식만 지정한 요청의 오류 응답 형식은 검증하지 않았다.

### 개발 가정(합의 필요)

- 관리자 열람 범위는 “제출에 연결된 파일을 ADMIN 역할이 심사 목적으로 열람”으로 정했다. 심사 담당자 세분 권한, 열람 사유·감사 로그(AdminAuditLog) 기록, 보관된 과거 제출 파일의 열람, 다운로드 대신 화면 미리보기 여부는 정책 미정이라 구현하지 않았다. 보관 파일은 관리자에게도 423이다.
- 본인 열람은 기존 증빙 API와 같은 동의 조건을 사용한다.

### TDD 기록

- RED: `CredentialApiTest` 26건 중 2건 실패. 본인 CLEAN 파일 다운로드 기대 200/실제 423, 관리자 경로 기대 200/실제 404.
- 첫 GREEN 시도에서 오류 응답이 `HttpMediaTypeNotAcceptableException`으로 처리되지 않았다. `produces` 첫 형식이 PDF여서 오류 JSON 변환기를 찾지 못한 원인이며 JSON을 첫 형식으로 바꿨다.
- GREEN: `CredentialApiTest` 26건 통과. 회귀: JDK8 `./mvnw -B verify` 350건 중 기존 `WebBoundaryTest.adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions` 1건 외 통과. 그 1건을 제외한 실행에서 349건 통과·WAR 빌드 성공. `npm run -s test:ui` 102건 통과.
- 남은 작업: 본인 증빙 화면·관리자 심사 화면의 다운로드 버튼, 관리자 열람 감사 기록, 실제 Tomcat 응답 헤더/대용량 파일 메모리 검수.

## 이미지 표시용 리사이즈본·섬네일 — ICARE-59

공통 서비스 `ImageDerivativeService`(순수 계산, 저장·권한 없음)가 이미 검증된 PNG/JPEG 바이트에서 표시용(DISPLAY)과 섬네일(THUMBNAIL)을 만든다. 업무 메모 첨부(ICARE-58)는 같은 서비스와 `gcare_image_derivative` 테이블(`owner_kind`로 구분)을 재사용한다.

### 규칙

- 원본은 암호화된 채 그대로 두며 크기·SHA-256 재확인 규칙도 같다. 파생본은 별도 행에 같은 `SensitiveFieldCipher`(AES-GCM)로 암호화해 저장한다. 연결 문맥(AAD) 필드는 변형별로 다르다.
- 긴 변 기준 축소만 하고 확대하지 않는다. 이미 작으면 크기를 유지하고 재인코딩만 한다(메타데이터 제거). 축소는 반복 절반 축소 후 bicubic 단계로 품질 저하를 줄인다.
- 출력 형식: 투명도가 있는 PNG는 PNG, 그 외는 JPEG(품질 기본 0.85). 재인코딩은 메타데이터를 복사하지 않아 EXIF·GPS가 제거된다.
- JPEG EXIF 방향(1~8)은 JDK 코드만으로 APP1에서 읽어 픽셀에 적용한다. 방향 값이 없거나 형식이 깨졌으면 회전하지 않는다. PNG의 방향 정보는 처리하지 않는다.
- 디코딩 폭탄 방지: 파생 생성 직전에도 픽셀 수 상한(최대 16,777,216, 업로드 때 검증한 값과 같은 하드 상한)을 크기 확인 후 디코딩한다.
- 설정(선택, 기본값 있음): `gcare.image.display-max-edge`(64~8192, 기본 2048), `gcare.image.thumbnail-max-edge`(16~1024, 기본 320), `gcare.image.jpeg-quality`(0.5~1.0, 기본 0.85). 범위 밖 값은 `IMAGE_DERIVATIVE_POLICY_INVALID`로 생성을 막는다(원본은 그대로 내려받을 수 있다).

### 생성 시점과 멱등성

- `CredentialInspectionWorkflow`가 `AV_PASSED`(CLEAN 전환)가 커밋된 직후 `CredentialImageDerivatives.ensure`를 호출한다. 별도 트랜잭션(REQUIRES_NEW)이며 실패해도 바이러스 검사 결과를 되돌리지 않는다. 생성 시점이 놓친 경우(예: 프로세스 중단)나 CMYK 등으로 실패한 경우를 위해 변형 요청 시 한 번 더 시도한다.
- `(owner_kind, owner_ref, variant)` 고유 제약이 동시 요청의 중복 행을 막는다. 경쟁에서 진 요청은 저장 결과를 다시 확인해 성공으로 취급한다. 두 변형이 모두 있으면 DB 쓰기를 하지 않는다. `CredentialApiTest`가 6개 스레드 동시 생성에서 변형당 1행을 검증한다.
- 악성(REJECTED)·미검사(QUARANTINED)·보관 파일은 파생본을 만들지 않는다.

### 조회 API

`GET /api/caregiver/credentials/versions/{credentialId}/content?variant=thumbnail|display`, `GET /api/admin/profile-submissions/{submissionId}/credentials/{credentialId}/content?variant=thumbnail|display`. `variant`를 생략하면 원본이다.

- 권한 검사·423 상태(QUARANTINED·REJECTED·ARCHIVED)·404·403은 원본과 같다. `variant` 값 오류는 400 `INVALID_CREDENTIAL_VARIANT`.
- PDF는 파생본이 없어 404 `CREDENTIAL_DERIVATIVE_NOT_APPLICABLE`. 디코딩 실패(CMYK JPEG, 지원하지 않는 색 구조, 깨진 파일)·설정 오류는 404 `CREDENTIAL_DERIVATIVE_UNAVAILABLE`이며 원본은 계속 내려받을 수 있다(실패하면 요청마다 다시 디코딩을 시도한다).
- 파생본 복호화 후 크기·SHA-256 불일치는 503 `CREDENTIAL_INTEGRITY_FAILURE`. 응답은 `Cache-Control: no-store`, 파일명은 `thumbnail.jpg`처럼 원본 파일명을 쓰지 않는다.

### 화면

본인 증빙 표의 파일명 칸에 CLEAN·미보관 PNG/JPEG 행의 섬네일(`<img>`, 대체 텍스트 `파일명 섬네일`, `loading="lazy"`, 요청 경로는 data-api-url의 컨텍스트 경로 사용)을 표시한다. 로드 실패 시 이미지를 제거한다. 관리자 제출 심사 화면은 증빙 파일 목록 UI가 아직 없어 적용하지 않았다(남은 작업).

### 개발 가정(합의 필요)

- 표시 2048px·섬네일 320px·JPEG 0.85, 불투명 PNG→JPEG 변환, 투명 PNG 유지는 개발 기본값이다. 증빙 열람에 파생본을 써도 되는지(원본 열람 요건과의 관계)와 관리자 열람 감사 기록은 미정이다.
- 파생본 보존·파기는 원본과 같은 정책을 따른다고 가정했으나 파기 연동 코드는 없다(원본 삭제 기능 자체가 보관 처리뿐이다).

### 한계·미검증

- EXIF 방향은 JPEG만 처리한다. ICC 프로필 변환은 하지 않으며 JDK 변환에 맡긴다. CMYK/YCCK JPEG, 16비트·특수 구조 이미지는 `CREDENTIAL_DERIVATIVE_UNAVAILABLE`로 닫힌다.
- 대용량(최대 16MP) 이미지의 메모리 사용·생성 시간, 실제 Tomcat·운영 DB(BLOB 매핑)·브라우저 표시는 검증하지 않았다. 헤드리스 서버에서 java.awt를 쓰므로 운영 JVM에 `-Djava.awt.headless=true`가 필요한지 확인해야 한다.
- 남은 작업: 업무 메모 첨부(ICARE-58) 연결, 관리자 심사 화면 섬네일, 원본 보관 만료 시 파생본 파기.
