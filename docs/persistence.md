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

## 남은 작업과 검증 범위

JPA 초기 설정에 이어 동의 문안·현재 상태·변경 이력의 엔티티, Repository, 서비스 트랜잭션과 본인/관리자 JSON API를 구현했다. [동의 체크포인트](consent.md)에 매핑·계약·잔여 작업을 기록한다. 아이정보 엔티티/REST 및 URL ACL 경계는 [아이정보 접근 경계](access-control.md#아이정보-rest-접근-경계--icare-18)를 따른다. DB 마이그레이션·실제 연결은 아직 구현하지 않았으며 EntityManagerFactory 설정만으로 ICARE-46이나 동의 기능을 완료 처리하지 않는다.

테스트 전용 H2 메모리 DB에서 실제 JPA 메타데이터 시작·동의 저장·이력 롤백·Criteria 조회·낙관적 잠금을 검증했다. H2 2.2.224는 test scope이며 운영 DB나 WAR의 의존성이 아니다. 테스트 설정의 `create-drop`은 무작위 이름의 메모리 DB에만 적용하며 제품 설정은 `validate`를 유지한다. 운영 JNDI·선정 DB의 스키마·타입·제약·격리 수준·경쟁 조건 검증은 아직 남아 있다.

KRDS 본인 동의 화면과 관리자 TanStack Table을 연결했다. 후속 작업은 승인 문안·DB 스키마 배포, 실제 DB/화면 검증과 보호 업무 서비스 연결이다. 공단 승인 동의 문안·필수/선택 정책과 철회 효과는 ICARE-8/9에서 확인해야 한다.

Hibernate 5.2는 유지보수가 종료된 버전이다. 이 버전은 기존 Spring 4·JDK 8 조합의 연계 기준이며 운영 승인과 유지보수 방안은 별도로 확인해야 한다.

참고: [Spring 4 JPA 연계](https://docs.spring.io/spring-framework/docs/4.3.30.RELEASE/spring-framework-reference/html/orm.html#orm-jpa), [Hibernate 5.2 호환성·릴리스](https://hibernate.org/orm/releases/5.2/).
