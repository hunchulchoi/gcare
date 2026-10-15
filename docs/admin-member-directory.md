# 관리자 돌보미·수요자 현황 — ICARE-16 A (조회 v0)

## 범위와 원천 한계

회원 디렉터리·SSO 회원 조회 원천이 없는 상태에서 기존 JPA 데이터의 관리자 목록만 제공한다. 전체 가입자 명부, 실명 검색, 심사 종합 승인/활동 판정, 상세 개인정보 조회를 구현한 것으로 해석하지 않는다. 화면·메뉴(`/admin/caregivers`, `/admin/care-users`)는 구현되어 있으며, 심사/매칭/활동 상세 연결은 후속 범위다.

| API | 목록 원천과 단위 | source |
| --- | --- | --- |
| `GET /api/admin/caregivers` | CaregiverProfileWorking 작성자 1명당 1행. 작성본만 있어도 포함하며 제출·승인 인력으로 한정하지 않음 | PROFILE_WORKING |
| `GET /api/admin/care-users` | CareDemand.memberId별 1행. DRAFT 및 보관된 수요만 가진 작성자도 포함 | CARE_DEMAND_OWNERS |

수요자 목록에는 수요가 없는 회원과 아이정보만 작성한 회원이 포함되지 않는다. 해당 원천 밖의 회원까지 포함하는 전체 명부는 회원 디렉터리 선행 후 연결해야 한다. 제출본/수요/자녀 건수는 등록된 행 기준이며 승인·활동·이용 실적·매칭 가능 인원수가 아니다.

## 접근·조회 계약

- persistence 프로필에서 제공한다. 기존 `/api/admin/**` ADMIN URL ACL과 서비스의 typed principal·역할 검사를 모두 적용한다. 익명 401, 비ADMIN/위조 principal 403 ACCESS_DENIED다. 관리자 조회는 기존 관리자 조회 패턴과 같이 이용자·돌보미 필수 동의를 요구하지 않는다.
- 모든 응답에 `Cache-Control: no-store`를 적용한다. GET은 원천·감사·접근 권한을 변경하지 않는다. 등록·수정·삭제 API는 없다. 저장소 장애는 503 ADMIN_DIRECTORY_STORAGE_UNAVAILABLE다.
- `q`: 기본 빈 값, 최대 64자. memberId만 대소문자 무시 부분 일치로 검색한다. `%`, `_`, `!`는 문자 그대로 검색하고 제어문자·유효하지 않은 UTF-8 문자열은 거부한다. 이름을 memberId로 대체하지 않는다.
- `name` 또는 `displayName` 파라미터가 있으면 빈 값도 400 INVALID_ADMIN_DIRECTORY_FILTER다. 이름 검색은 회원 디렉터리 선행 후 연결한다.
- `sort`: 기본 `memberId,asc`. memberId 또는 updatedAt과 asc/desc만 허용한다. updatedAt 동률은 memberId 오름차순이다. 수요자의 updatedAt은 해당 작성자의 모든 수요 중 최신 변경 시각이며 자녀 변경 시각은 포함하지 않는다.
- `page`: 기본 0, 0~1000000. `size`: 기본 20, 1~100. 검색·전체 정렬 후 서버에서 페이지를 나누며 `total`은 동일 검색 조건의 작성자 수다. 범위를 벗어난 페이지는 빈 items와 전체 total을 반환한다. 잘못된 검색·정렬·페이지는 400 INVALID_ADMIN_DIRECTORY_SEARCH다.
- 공통 응답은 `{items,total,page,size,source,memberDirectoryAvailable:false,nameSearchAvailable:false}`다. live fetch는 클라이언트가 조회 조건 변경 시 같은 GET을 재호출하는 계약이며 polling/push는 추가하지 않는다.

## item 필드

| 목록 | 반환 필드 | 집계 의미 |
| --- | --- | --- |
| 돌보미 | memberId, profileId, revision, updatedAt, submissionCount, latestSubmittedAt | 작성본 메타데이터와 해당 작성자의 불변 제출본 수·최신 제출 시각. 제출본이 없으면 0/null |
| 수요자 | memberId, demandCount, activeDemandCount, updatedAt, childCount, activeChildCount | demandCount/childCount는 보관 포함 전체 행 수. active 접두 건수는 archivedAt이 null인 행 수이며 업무상 활동 판정이 아님. 자녀가 없으면 0 |

목록 페이지의 작성자 ID로 제출본·자녀 건수를 각각 일괄 집계한다. 수요와 자녀를 다중 join하여 건수가 부풀지 않도록 분리한다. scalar projection만 사용하며 프로필 작성본/제출본 본문·상세주소·아이 일반/민감 상세·암호문·연락처·실명을 로드하거나 반환하지 않는다. 민감 키 접근·복호화 경로도 호출하지 않는다.

## 검증과 잔여

`AdminMemberDirectoryApiTest`는 격리 H2 합성 원천으로 작성자별 중복 제거, 보관 포함/미보관 건수, 제출본 0건, 이름 미지원, 식별자 검색의 wildcard escape, 정렬 후 페이지·total, 권한·위조 principal·입력 경계를 검사한다. 복호화할 수 없는 합성 byte 값을 원천 암호화 컬럼에 넣어도 메타데이터 조회가 성공하는지 확인한다.

운영 DB의 집계·collation·실행계획·인덱스, 전체 회원 원천 연결, 실명 검색, 상세 및 심사/매칭/활동 연결은 후속 범위다. 화면·메뉴는 구현되어 있으며 브라우저 검수는 미검증이다. ICARE-16 전체 수용 기준 충족이나 운영 완료를 의미하지 않는다.
