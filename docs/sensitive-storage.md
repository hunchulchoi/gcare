# 민감필드 저장 보호 기반 — ICARE-3 / ICARE-18

## 구현 경계

SFR-10 아이 알레르기·복약·장애/질환·유의사항과 상세주소 등 민감필드를 평문으로 DB에 저장하지 않기 위한 `SensitiveFieldCipher`를 구현했다. JDK 8의 표준 JCE만 사용하며 암호화 전용 라이브러리를 추가하지 않는다. `PersistenceConfig`에서 빈을 제공한다.

아이 엔티티·본인 CRUD와 KRDS 화면에서 동의·소유권 검사 후 암호화 저장/복호화하도록 연결했다. [아이 API·화면 계약](children.md)에 경계를 기록했다. `/api/children/**`의 USER URL ACL 및 인가 경계는 [아이정보 접근 경계](access-control.md#아이정보-rest-접근-경계--icare-18)를 따른다. 확정 매칭 열람은 아직 구현하지 않았다. 이 구성요소는 인증·소유권·동의·확정 매칭의 열람 권한 검사를 대신하지 않는다.

## 암호화 형식

- AES-256-GCM, 매 호출에 SecureRandom으로 생성하는 12바이트 nonce, 128비트 인증 태그를 사용한다.
- JPA의 bytes/BLOB 필드에 저장할 binary envelope를 반환한다. 저장 형식은 version byte(현재 1), DataOutputStream.writeUTF의 key ID, nonce 12바이트, ciphertext+tag 순서다.
- AAD에는 도메인, 형식 버전, key ID, record ID, owner ID, field 이름을 길이 정보가 있는 Java writeUTF 형식으로 포함한다. 다른 레코드·소유자·필드로 암호문을 옮기면 인증이 실패하도록 구성한다.
- 평문은 strict UTF-8, 최대 32768바이트다. 깨진 Unicode 입력·알 수 없는 envelope 버전·잘못된 길이·키 누락·복호화 인증 실패는 고정 문장의 `SensitiveDataException`으로 거부한다. 원인 예외·키·암호문·평문을 예외 문장에 넣지 않는다.
- `null`은 필드 미입력으로 보존하고 빈 문자열은 암호화한다. 오류를 `null`이나 빈 문자열로 대신하지 않는다. 암호화 실패 후 평문을 저장하는 fallback도 제공하지 않는다.

복호화 문맥의 field 이름은 서비스가 정하는 고정 값이어야 한다. 클라이언트가 보내는 record/owner/field 값을 권한 근거로 사용하지 않는다. 원천 정보와 불변 요청 snapshot의 문맥이 달라지면 권한 검사 후 snapshot ID에 맞춰 다시 암호화해야 하며, 기존 ciphertext를 새 ID의 필드에 복사하지 않는다.

## 키 주입

배포 환경의 Spring Environment에 다음 설정을 제공한다.

| 설정 | 의미 |
| --- | --- |
| `gcare.crypto.active-key-id` | 새 암호화에 사용할 key ID. 소문자 영문·숫자 1~32자 |
| `gcare.crypto.key.<keyId>` | 해당 ID의 32바이트 무작위 키를 standard Base64로 인코딩한 비밀값 |

예를 들어 key ID가 `v1`이면 환경변수 이름은 `GCARE_CRYPTO_ACTIVE_KEY_ID`, `GCARE_CRYPTO_KEY_V1`이다. 실제 키는 비밀값 주입 수단으로 제공하고 코드·저장소·문서·Plane·로그·JVM 명령행 인자에 넣지 않는다. 예시 키나 기본 키는 생성하지 않았다. `.env`의 DB 접속정보와 암호화 키는 별개다.

새 데이터를 쓸 때 active key를 읽고 기존 데이터를 읽을 때 envelope의 key ID에 해당하는 키를 읽는다. 이전 key ID의 키를 유지하면 과거 암호문을 읽을 수 있다. active key 변경은 과거 데이터를 자동 재암호화하지 않는다. 이전 키 폐기는 해당 암호문·백업·snapshot의 이관/보존을 확인한 뒤 승인된 절차로 수행해야 한다.

키 관리·회전·복구·백업·접근 통제 방식과 보호 알고리즘의 운영 승인은 기관 환경에 맞춰 확정해야 한다. 현재의 환경 키 주입을 공단 승인 KMS 연계 완료로 표현하지 않는다. JDK의 AES-256-GCM 지원과 실제 주입은 운영 환경에서 확인한다. JVM의 String·암호 제공자 내부 복사본을 포함한 모든 메모리가 지워진다고 보장하지 않는다.

## 돌봄 수요 사본의 민감정보 저장·조회 경계 — ICARE-17

돌봄 수요 `COMPLETE` 시점에 생성되는 불변 사본의 암호화 저장 및 열람 경계다.

* **상세주소 사본 AAD 재암호화**: `CareDemandSnapshot` 저장 시 원천 `CareDemand`의 상세주소를 복호화한 후, 원천과 다른 `recordId = demandSnapshotId`, `ownerId = memberId`, `fieldName = addressDetail` AAD를 바인딩하여 새로 암호화한 별도 BLOB 컬럼(`addressCiphertext`)에 저장한다. conditionPayload JSON 문자열에는 상세주소를 포함하지 않는다. 원천의 암호문 바이트를 그대로 복사하지 않고 새 snapshot ID 문맥으로 재암호화하여 AAD 위·변조 및 문맥 교체를 방지한다.
* **자녀 민감정보 사본(Base64 보존, 재암호화 아님)**: `DemandChildSnapshot`의 `childPayload` JSON에는 자녀 일반 정보와 함께 원천 `Child` 엔티티의 민감필드(`allergyEnc`, `medicationEnc`, `disabilityDiseaseEnc`, `notesEnc`) 암호문 사본이 포함된다. 이 자녀 암호문은 재암호화하지 않으며, 원래의 `childId / owner / fieldName` AAD와 key ID를 담은 binary envelope를 Base64 문자열로 인코딩하여 그대로 보존한 사본이다.
* **본인 사본 조회 REST 및 화면의 비민감 경계**: 구현된 본인 사본 조회 API(`GET /api/care-demands/{demandId}/snapshots?page&size`, `GET .../{snapshotId}`) 및 사용자 화면(`/user/care-demands/{demandId}/snapshots`)은 주소 암호문 복호화나 자녀 민감필드 복호화를 전혀 수행하지 않는다. 응답과 화면에는 비민감 기본 조건과 자녀 3종(`gender`, `relation`, `birthYearMonth`) 일반 필드만 노출하며 상세주소와 민감정보는 완전히 배제된다. 따라서 주소 동의 설정이나 암호화 키가 런타임에 미설정되어 있어도 최신 필수 동의를 충족한 본인 회원의 비민감 사본 조회가 가능하다.
* **미확정 정책 (키 운영 및 파기)**: 사본의 법적 보존 기간, 원천 수요/자녀 삭제 후 과거 사본 암호화 키의 보존 및 폐기 수명주기, 확정 돌보미에 대한 상세주소/민감정보 복호화 제공 시점 및 권한 회수 절차는 공단 운영 정책으로 아직 확정되지 않았다. 본 구현은 애플리케이션 레벨의 암호화 저장 및 AAD 문맥 격리 계약일 뿐이며, 운영 키 라이프사이클이나 영구 파기 정책을 확정한 것이 아니다.
* **교차 링크**:
  - [수요 API 계약 — COMPLETE 불변 사본](care-demands.md#complete-불변-사본--icare-17-슬라이스-a)
  - [JPA 영속성 연계 — 엔티티 사본 및 금액 규칙 영속성 메모](persistence.md#엔티티-사본-및-금액-규칙-영속성-메모)
  - [논리 데이터 모델 — CareDemandSnapshot](data-model.md#caredemandsnapshot-제출요청-시점-불변)
  - [수요·사본 접근 통제 계약](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17)

## 증거·잔여 작업

JDK 8에서 `SensitiveFieldCipherTest` 5건을 실행하여 Unicode 왕복·서로 다른 암호문 생성, 다른 record/owner/field 문맥과 태그 변조 거부, active key 변경 후 이전 키 읽기, 잘못된 키/packet 거부, null/빈 문자열·UTF-8 크기 경계를 확인했다. 테스트 키는 실행 시 무작위 생성하며 실제 개인정보·운영 키는 사용하지 않았다.

전체 `./mvnw -B clean verify`에서 Java 38건 통과와 WAR 빌드를 확인했다. 이 결과는 공단 운영 암호 제공자·키 주입·KMS·회전/복구 절차의 검수를 대신하지 않는다.

다음 작업은 아이 화면의 브라우저 검수·수요 연결·확정 후 열람과 운영 정책 적용이다. 완료 폼 정책과 민감정보 동의 항목 코드, 보존/파기·확정 후 공개 정책은 기관 확인이 필요하다. ICARE-3/18이나 민감정보 접근 통제 이슈를 완료 처리하지 않는다.

참고: [Java 8 Cipher의 GCM·AAD·nonce 규칙](https://docs.oracle.com/javase/8/docs/api/javax/crypto/Cipher.html), [GCMParameterSpec](https://docs.oracle.com/javase/8/docs/api/javax/crypto/spec/GCMParameterSpec.html).

## 확정 돌보미 열람 — ICARE-52

최종 확정 돌보미는 `POST /api/caregiver/match-requests/{id}/sensitive-details/views`로 요청에 고정된 수요 사본의 상세주소와 자녀 사본의 알레르기·복약·장애/질환·유의사항을 복호화해 받는다. 복호화는 저장 시점의 AAD(수요 사본 ID 또는 원본 아이 ID, 소유자, 필드명)를 그대로 사용하며 응답은 `no-store`다. 복호화 값은 로그·감사 증거·오류 문장에 넣지 않고, 열람마다 값 없이 열람 시각만 `MatchEvent`에 남긴다. 저장 상태는 확정 후에도 암호문이다. 동의 철회 시 열람 차단, 취소·완료 후 접근, 보존/파기는 정책 확정 전이라 구현하지 않았다.
