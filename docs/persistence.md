# JPA 영속성 연계 — ICARE-46 / ICARE-1

## 현재 구현

- Spring ORM 4.3.30.RELEASE와 Hibernate ORM 5.2.18.Final을 사용한다. Hibernate 5.2의 공식 호환 기준은 Java 8·JPA 2.1이며 API 패키지는 `javax.persistence`이다.
- `PersistenceConfig`를 루트 애플리케이션 컨텍스트에 연결한다. `persistence` Spring profile에서만 컨테이너 DataSource, EntityManagerFactory, JpaTransactionManager와 Repository 예외 변환을 생성한다.
- JNDI 이름의 기본값은 `java:comp/env/jdbc/gcare`이다. 연결 풀과 DB 드라이버는 Tomcat 등 배포 컨테이너에서 관리한다. WAR는 특정 DB 드라이버나 접속 비밀값을 포함하지 않는다.
- 엔티티는 `kr.gcare.persistence`, 업무 서비스는 `kr.gcare.service`에서 탐색한다. 서비스 메서드의 `@Transactional`로 업무 트랜잭션을 관리하고 Repository의 `@PersistenceContext`로 EntityManager를 주입한다.
- Hibernate 자동 DDL은 `validate`로 고정한다. 스키마 생성·변경·삭제를 하지 않고, 매핑과 맞지 않는 스키마에서는 시작 실패로 처리한다. `show_sql`은 비활성화한다.
- JDBC 시각 변환은 UTC로 정규화한다. 이는 저장 기술 기준이며 업무 시간대·영업일·기산 정책을 확정하지 않는다.

## 배포 설정

컨테이너에서 해당 DB의 JDBC 드라이버와 연결 풀을 설치하고 `jdbc/gcare` JNDI DataSource를 구성한다. URL·사용자·비밀번호는 컨테이너의 보호된 설정이나 비밀값 주입 수단으로 관리한다.

다음은 비밀값이 없는 JVM 설정 예시다.

```text
-Dspring.profiles.active=persistence
-Dgcare.datasource.jndi-name=jdbc/gcare
```

JNDI 이름을 변경할 때 두 번째 값을 수정한다. `gcare.jpa.dialect`는 필요할 때 해당 DB의 Hibernate dialect 클래스명으로 지정한다. 생략하면 연결의 JDBC metadata에서 판별한다. 코드에 특정 DB 제품을 고정하지 않는다.

`.env`를 애플리케이션이 자동으로 읽지 않는다. 개발용 PostgreSQL 접속정보를 사용하려면 별도의 안전한 컨테이너 설정으로 주입해야 하며 운영 DB가 PostgreSQL로 확정된 것은 아니다.

DB가 없는 현재 화면 개발은 `persistence` profile을 활성화하지 않는다. 이때 영속성 빈을 만들지 않으며 메모리 DB나 임시 저장소로 대체하지 않는다. DB 기반 기능은 해당 profile에서만 활성화하도록 구현해야 한다. DB 기능을 운영할 때 profile·JNDI·승인된 스키마가 모두 필요하다.

## 엔티티 사본 및 금액 규칙 영속성 메모

후속 슬라이스로 구현된 불변 사본 및 버전 이력 엔티티의 영속성 원칙이다.

### 1. 돌봄 수요 불변 사본 (CareDemandSnapshot · DemandChildSnapshot)
* **저장 트리거 및 트랜잭션**: 돌봄 수요 등록·수정으로 `writeStatus = COMPLETE` 저장 시 같은 서비스 트랜잭션에서 원천 @Version 갱신과 함께 `CareDemandSnapshot` 및 연결된 모든 `DemandChildSnapshot`을 삽입(append)한다. `DRAFT` 상태에서는 생성하지 않으며 무변경 재시도는 사본을 추가하지 않는다.
* **유일성 및 제약**: `UK(demand_id, snapshot_no)` 복합 유니크 제약을 적용하며, `snapshot_no`는 수요별로 1부터 순차 증가한다.
* **삭제 Cascade 배제**: 원천 수요(`CareDemand`) 및 원천 자녀(`Child`)와의 외래키에 `ON DELETE CASCADE`를 설정하지 않는다. 원천 수요나 자녀가 수정·삭제·교체되어도 과거 사본 레코드는 영구 보존된다. 자녀 사본은 원천 자녀 삭제와 무관하게 이력 키로 남기기 위해 `childId`에 원천 Child 외래키 제약을 두지 않는다.
* **민감정보 암호화 및 AAD**: conditionPayload JSON에는 상세주소를 포함하지 않으며, `snapshotId / owner / addressDetail`을 AAD(추가 인증 데이터)로 사용하여 별도 BLOB 컬럼(`addressCiphertext`)에 재암호화 저장한다.
* **DDL 검증 전제**: 제품 설정인 Hibernate `ddl-auto=validate` 전제 하에 스키마 자동 변경 없이 정합성을 유지한다. 모든 사본 컬럼은 `updatable=false`이며 수정/삭제 메서드를 제공하지 않는다.
* 상세 계약: [수요 API 계약](care-demands.md#complete-불변-사본--icare-17-슬라이스-a), [데이터 모델](data-model.md#caredemandsnapshot-제출요청-시점-불변), [수요·사본 접근 경계](access-control.md#돌봄-수요-및-사본-접근-경계--icare-17).

### 2. 바우처 금액 규칙 (VoucherAmountRule)
* **단방향 버전 증가(Append-Only)**: 바우처 지원 분류별 금액 규칙은 수정(UPDATE)하지 않고 신규 버전(`amountVersion`, 1부터 순차 증가)을 등록(POST)하는 append-only 방식을 따른다.
* **소프트 보관(ARCHIVED)**: 규칙 삭제(DELETE) 요청 시 물리 레코드를 삭제하지 않고 `status = ARCHIVED`로 상태 전이하여 과거 이력 및 금액(`amount`)을 영구 보존한다.
* **청구 적용 상태**: 현재 구현된 모든 금액 규칙은 `effectiveForClaims = false`로 고정되며, 실제 바우처 청구 계산이나 지급 산식에는 연계되지 않는다.
* 상세 계약: [바우처 지원 분류](voucher-categories.md#금액-규칙-api), [REST API 명세](rest-api.md#바우처-금액-규칙--icare-37).

### 3. 영속성 검증 한계 및 운영 전제
* **운영 스키마 미적용**: 위 엔티티와 제약 조건은 테스트 전용 H2 메모리 DB 환경(`create-drop`)에서 단위/통합 테스트로만 검증되었다.
* **운영 DB 검증 잔여**: 실제 운영 DB(제품 미확정)를 위한 물리 DDL 생성, 마이그레이션 스크립트 배포, 인덱스·외래키 제약 실측, 동시성 격리 수준 및 락(Lock) 경쟁 검증은 여전히 미완료 상태다. 제품 런타임은 `validate`를 유지하므로 승인된 DDL 적용 전까지 운영 반영으로 간주하지 않는다.

### 4. 로컬 로그인 계정 (LocalAccount) — ICARE-1

SSO 명세 확보 전까지 사용하는 ID/비밀번호 계정이다. 인증 경계와 로그인 흐름은 [접근 제어 문서](access-control.md#로컬-로그인과-인증-추상화--icare-1)를 따른다.

| 테이블 | 컬럼 | 비고 |
| --- | --- | --- |
| `gcare_local_account` | `login_id` varchar(64) PK | 대소문자를 구분하여 정확히 일치할 때만 인증한다. |
| | `member_id` varchar(255) not null, unique(`uk_local_account_member`) | 업무 데이터의 소유자 ID로 쓰이는 canonical 회원 ID. 수정하지 않는다. |
| | `display_name` varchar(128) not null | 화면 표시용. 식별·권한 판단에 사용하지 않는다. |
| | `password_hash` varchar(72) not null | Spring Security `BCryptPasswordEncoder`(기본 강도 10)의 `$2a$` 해시. 평문 비밀번호를 저장하지 않는다. |
| | `enabled` boolean not null | `false`이면 비밀번호가 맞아도 거절한다. |
| | `created_at`, `updated_at` timestamp not null | 계정 등록·변경 시각(UTC 정규화). |
| `gcare_local_account_role` | `login_id` FK → `gcare_local_account`, `member_role` varchar(16) not null | `ADMIN`·`USER`·`CAREGIVER` 문자열. 역할이 없는 계정은 비활성 계정과 같이 거절한다. |

- 표준 JPA 매핑(`@ElementCollection` + `@Enumerated(STRING)`)만 사용하며 DB 전용 타입·함수·ID 생성 방식이 없다. 인증 조회는 PK `find`이다.
- 로그인은 읽기 전용 트랜잭션이며 계정 행을 갱신하지 않는다. 실패 횟수·잠금·마지막 로그인 시각은 저장하지 않는다(정책 미확정).
- 애플리케이션 코드·설정·테스트에 실제 계정이나 기본 비밀번호를 두지 않는다. 계정 등록 절차는 [계정 등록](access-control.md#로컬-계정-등록-절차)을 따른다.
- 테스트 전용 H2에서만 검증했다. 운영 DB의 물리 DDL·boolean/timestamp 타입 매핑·FK·마이그레이션(ICARE-54)은 미적용이다.

## 개발·스테이지 PostgreSQL과 마이그레이션 — ICARE-54

### 결정과 범위

- 2026-10-15 사용자 결정: 개발·스테이지는 `.env`의 스테이지 PostgreSQL(`POSTGRES_HOST`·`POSTGRES_PORT`·`POSTGRES_USER`·`POSTGRES_PASSWORD`·`POSTGRES_DB`)을 사용한다. 읽기 전용 점검 결과 PostgreSQL 18.6, 서버 TimeZone `Asia/Seoul`, UTF8, 사용자 테이블 없음이었다.
- 이는 개발·스테이지 한정이다. 운영 DB 제품은 여전히 합의 전이며 운영 DB 선정 근거가 아니다. 운영 DB가 다르면 같은 방식으로 해당 DB용 기준 스크립트를 새로 만든다.
- 마이그레이션 스크립트는 `db/migration/postgresql/`에 두며 `src/main/resources` 밖이므로 WAR에 포함되지 않는다. WAR에는 JDBC 드라이버와 접속 비밀값이 없다.
- 애플리케이션은 계속 `hibernate.hbm2ddl.auto=validate`이며 스키마를 만들거나 바꾸지 않는다.

### 마이그레이션 도구

Flyway Maven 플러그인 9.22.3을 `db-migrate` 프로필로만 사용한다. 기본 빌드와 WAR에 영향이 없고, PostgreSQL 드라이버(42.7.4)는 플러그인 의존성이다. Flyway 10 이상은 JDK 17이 필요해 JDK 8 Maven 환경에서 쓸 수 없다. 9.22.3은 PostgreSQL 18.6에서 동작하며 "검증된 최신 버전은 15" 경고만 출력한다(정보성). 경고가 사라지거나 문제가 되면 SQL 파일을 `psql -f`로 적용하는 방식으로 대체할 수 있다. 접속정보는 호출 시점의 환경 변수에서만 읽고 pom·설정 파일에 기록하지 않는다.

```text
set -a; . ./.env; set +a
export FLYWAY_URL="jdbc:postgresql://${POSTGRES_HOST}:${POSTGRES_PORT}/${POSTGRES_DB}"
export FLYWAY_USER="${POSTGRES_USER}" FLYWAY_PASSWORD="${POSTGRES_PASSWORD}"
./mvnw -B -Pdb-migrate flyway:info      # 읽기 전용 상태 확인
./mvnw -B -Pdb-migrate flyway:migrate   # 대기 중인 버전 적용
./mvnw -B -Pdb-migrate flyway:validate  # 적용된 체크섬 검증
```

- `clean`은 비활성(`cleanDisabled=true`)이다. 적용 이력은 `flyway_schema_history` 테이블에 남는다.
- 이미 적용한 `V*` 파일은 수정하지 않는다. 변경은 `V2__...sql`처럼 새 버전으로 추가한다.

### 기준 스크립트 `V1__baseline.sql`

- JPA 엔티티 메타데이터에서 `kr.gcare.persistence.dialect.GcarePostgreSQLDialect`로 생성한 DDL이며 테이블 52개(엔티티 테이블과 `@ElementCollection` 테이블 포함)이다.
- 테스트 `PostgresDdlContractTest`가 같은 메타데이터에서 DDL을 다시 생성해 커밋된 파일과 일치하는지, `oid` 컬럼이 없는지, 필수 유니크 제약 이름(확정 일정, 바우처 이용내역 잠금·지급·알림 발송/시도, 업무 메모, 이미지 파생본, 프로필 작업본)이 있는지 확인한다. DB 접속은 필요 없다.
- 2026-10-15 V1을 스테이지에 적용했다(flyway:migrate 성공, Hibernate validate 통과, 데이터 0행). V1은 이제 고정한다. `PostgresDdlContractTest.appliedBaselineIsFrozen`이 V1의 SHA-256을 확인한다.
- 계약 테스트는 V1부터 마지막 버전까지 누적 적용한 스키마(테이블·컬럼·제약·인덱스)를 엔티티 메타데이터에서 생성한 DDL과 비교한다(`cumulativeMigrationsMatchEntityMetadata`). 엔티티를 바꾸면 이 테스트가 실패하므로 같은 변경에 `V<n>__설명.sql`을 추가한다. 버전은 1부터 빈 번호 없이 이어져야 한다.
- 새 마이그레이션은 생성기 출력(`PostgresDdlGenerator`)과 같은 형식으로 쓴다. 해석 가능한 문장은 `create table`, `alter table ... add/drop column`, `alter column ... type/set not null/drop not null`, `add/drop constraint`, `create [unique] index`, `drop index`다. 기존 데이터가 있는 테이블에 not null 컬럼을 추가하면 기본값이나 데이터 이관 문장을 함께 둔다(이관 문장은 계약 비교 대상이 아니므로 별도 검토).
- 병렬 작업에서는 각 작업자가 `V2__...`로 작성하고, 조정 담당이 병합할 때 번호를 순서대로 다시 매긴 뒤 스테이지에 적용한다.

```text
./mvnw -B -q test-compile dependency:build-classpath -Dmdep.outputFile=target/test.cp -Dmdep.includeScope=test
java -cp "target/test-classes:target/classes:$(cat target/test.cp)" kr.gcare.support.PostgresDdlGenerator > db/migration/postgresql/V1__baseline.sql
```

(생성기가 로그를 stderr로만 출력하므로 리다이렉트 결과는 SQL만 담는다.)

### 매핑 결정

- `@Lob byte[]`·`@Lob String`(암호문·JSON 본문, 28개 컬럼)은 Hibernate 5.2 기본 PostgreSQL 매핑에서 `oid`(large object)가 된다. 행 삭제 시 large object가 남고 트랜잭션 밖 접근이 어렵다. 엔티티는 이식 가능한 JPA `@Lob`을 유지하고, PostgreSQL에서만 `GcarePostgreSQLDialect`로 `bytea`·`text`에 저장한다. 이 클래스는 `gcare.jpa.dialect`에 지정할 때만 쓰이며, 다른 DB는 해당 DB의 Hibernate 기본 dialect를 지정하면 엔티티 변경이 필요 없다.
- 기각한 대안: `@Lob` 제거 후 길이 지정. 테스트 H2가 `binary(n)`을 n바이트로 채워(padding) 암호문 복호화가 실패하고 메모리가 부족해졌으며, 다른 DB는 비LOB 이진 컬럼 길이에 제한이 있다.
- 시각은 `java.util.Date`+`@Temporal(TIMESTAMP)`이며 컬럼은 `timestamp`(시간대 없음)이다. `hibernate.jdbc.time_zone=UTC`이므로 컬럼에는 UTC 벽시계 시각이 저장되고, JPA로 읽으면 같은 시점으로 돌아온다. JVM·서버 시간대(서버 `Asia/Seoul`)와 무관하다. `timestamp with time zone`은 JPA 2.1의 `Date` 매핑에 DB 전용 `columnDefinition`이 필요해 쓰지 않았다. 앞서 H2 테스트에서 `NEXT_ATTEMPT_AT`이 9시간 어긋나 보인 것은 JDBC로 직접 읽은 UTC 벽시계 값을 KST로 비교한 결과이며 JPA 경로의 오류가 아니다. 직접 SQL·보고서·엑셀은 저장값을 UTC로 해석하고 화면 변환은 애플리케이션 계층에서 한다. `PostgresStageValidationIT`가 이 규칙을 JVM 시간대 `Asia/Seoul`에서 확인한다. 업무 시간대·영업일 기산 정책은 확정되지 않았다.
- `boolean`은 `boolean`, `long`은 `int8`, `LocalDate`는 `date`, 문자열은 엔티티의 길이를 따른 `varchar(n)`이다. 유니크 제약·인덱스는 엔티티에 선언된 이름을 그대로 쓴다(프로필 작업본 `profile_id` 유니크는 이름을 붙여 `uk_profile_working_profile`로 지정했다). 외래키 이름은 Hibernate가 결정적으로 만든 해시 이름이다.
- 추가 인덱스는 만들지 않았다. 엔티티에 이미 선언된 조회용 인덱스 외에 실측으로 정당화된 조회가 아직 없다. 실제 데이터와 실행 계획을 확인한 뒤 새 버전으로 추가한다.

### 선택 실행 검증 `PostgresStageValidationIT`

기본 `./mvnw verify`에는 포함되지 않는다(클래스 이름이 surefire 기본 패턴과 다르고 `gcare.it.postgres=true`가 없으면 건너뛴다). 스테이지에 V1이 적용된 뒤 실행한다.

```text
set -a; . ./.env; set +a
./mvnw -B -Dtest=PostgresStageValidationIT -Dgcare.it.postgres=true test
```

운영과 같은 `PersistenceConfig`(`validate`)로 EntityManagerFactory를 시작하고, 모든 엔티티를 JPQL로 조회하며, 이진·시각 왕복을 한 트랜잭션에서 확인한 뒤 항상 롤백한다. 데이터를 남기지 않으며 스키마를 바꾸지 않는다. 테스트 범위의 PostgreSQL 드라이버(`test` scope)는 WAR에 포함되지 않는다.

### Tomcat JNDI 템플릿

`context.xml`(또는 Tomcat이 허용하는 보호된 설정)에 다음을 두고 값은 비밀값 주입 수단으로 채운다. 드라이버 jar는 Tomcat `lib`에 설치한다.

```xml
<Resource name="jdbc/gcare" auth="Container" type="javax.sql.DataSource"
          driverClassName="org.postgresql.Driver"
          url="jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}"
          username="${DB_USER}" password="${DB_PASSWORD}"
          maxTotal="20" maxIdle="5" maxWaitMillis="10000" validationQuery="select 1"/>
```

JVM 설정: `-Dspring.profiles.active=persistence -Dgcare.jpa.dialect=kr.gcare.persistence.dialect.GcarePostgreSQLDialect`. 위 문서의 `jdbc/gcare` 이름 규칙과 같다.

### 미검증

- 스테이지 DB에는 적용하지 않았다(읽기 전용 접속으로 Flyway 상태 확인만 했다). 로컬 일회용 PostgreSQL 18.6 컨테이너에서 V1 적용과 선택 검증을 통과했다.
- 잠금·동시성(일정 겹침·중복 청구 차단), N+1, 실제 데이터량 성능은 검증하지 않았다.
- Tomcat JNDI 템플릿은 실제 컨테이너에서 확인하지 않았다.

## 남은 작업과 검증 범위

JPA 초기 설정에 이어 동의 문안·현재 상태·변경 이력의 엔티티, Repository, 서비스 트랜잭션과 본인/관리자 JSON API를 구현했다. [동의 체크포인트](consent.md)에 매핑·계약·잔여 작업을 기록한다. 아이정보 엔티티/REST 및 URL ACL 경계는 [아이정보 접근 경계](access-control.md#아이정보-rest-접근-경계--icare-18)를 따른다. DB 마이그레이션·실제 연결은 아직 구현하지 않았으며 EntityManagerFactory 설정만으로 ICARE-46이나 동의 기능을 완료 처리하지 않는다.

테스트 전용 H2 메모리 DB에서 실제 JPA 메타데이터 시작·동의 저장·이력 롤백·Criteria 조회·낙관적 잠금을 검증했다. H2 2.2.224는 test scope이며 운영 DB나 WAR의 의존성이 아니다. 테스트 설정의 `create-drop`은 무작위 이름의 메모리 DB에만 적용하며 제품 설정은 `validate`를 유지한다. 운영 JNDI·선정 DB의 스키마·타입·제약·격리 수준·경쟁 조건 검증은 아직 남아 있다.

KRDS 본인 동의 화면과 관리자 TanStack Table을 연결했다. 후속 작업은 승인 문안·DB 스키마 배포, 실제 DB/화면 검증과 보호 업무 서비스 연결이다. 공단 승인 동의 문안·필수/선택 정책과 철회 효과는 ICARE-8/9에서 확인해야 한다.

Hibernate 5.2는 유지보수가 종료된 버전이다. 이 버전은 기존 Spring 4·JDK 8 조합의 연계 기준이며 운영 승인과 유지보수 방안은 별도로 확인해야 한다.

참고: [Spring 4 JPA 연계](https://docs.spring.io/spring-framework/docs/4.3.30.RELEASE/spring-framework-reference/html/orm.html#orm-jpa), [Hibernate 5.2 호환성·릴리스](https://hibernate.org/orm/releases/5.2/).
