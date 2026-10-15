# 관리자 돌보미·수요자 현황 — ICARE-16 (조회)

## 범위와 원천

회원 목록 원천은 `MemberDirectory`(기본 구현: 로컬 계정 `gcare_local_account`)의 해당 역할(CAREGIVER / USER) 가입자와, 기존 프로필 작성본·돌봄 수요 작성자의 합집합이다. 프로필·수요를 만들기 전의 가입자도 표시한다. 계정이 없는 작성자는 이름·사용 여부가 null이다. 플랫폼 SSO 회원 원천이 명세되면 SSO 어댑터의 `MemberDirectory` 구현으로 교체하며, 그 연결은 추측하지 않는다.

| API | 목록 원천 | source |
| --- | --- | --- |
| `GET /api/admin/caregivers` | CAREGIVER 계정 ∪ CaregiverProfileWorking 작성자. 회원 1명당 1행 | ACCOUNTS_AND_PROFILE_WORKING |
| `GET /api/admin/care-users` | USER 계정 ∪ CareDemand.memberId. 보관된 수요만 가진 작성자 포함, 아이정보만 있는 비가입 작성자는 제외 | ACCOUNTS_AND_CARE_DEMANDS |

제출본/수요/자녀 건수는 등록된 행 기준이며 승인·활동·이용 실적이 아니다. 계정 사용 여부(`enabled`)는 로그인 가능 여부이며 승인·활동 판정이 아니다.

## 접근·조회 계약

- persistence 프로필에서 제공한다. 기존 `/api/admin/**` ADMIN URL ACL과 서비스의 typed principal·역할 검사를 모두 적용한다. 익명 401, 비ADMIN/위조 principal 403 ACCESS_DENIED다. 관리자 조회는 기존 관리자 조회 패턴과 같이 이용자·돌보미 필수 동의를 요구하지 않는다.
- 모든 응답에 `Cache-Control: no-store`를 적용한다. GET은 원천·감사·접근 권한을 변경하지 않는다. 등록·수정·삭제 API는 없다. 저장소 장애는 503 ADMIN_DIRECTORY_STORAGE_UNAVAILABLE다.
- `q`: 기본 빈 값, 최대 64자. 표시 이름 부분 일치 또는 memberId 앞부분 일치(대소문자 무시)로 검색한다. `%`, `_`, `!`는 문자 그대로(escape 처리된 파라미터 바인딩) 검색하고 제어문자·유효하지 않은 UTF-8 문자열은 거부한다. 이름 검색은 계정이 있는 회원에게만 적용된다.
- 별도 `name` 또는 `displayName` 파라미터가 있으면 빈 값도 400 INVALID_ADMIN_DIRECTORY_FILTER다. 이름 검색은 `q`로만 한다.
- `sort`: 기본 `memberId,asc`. memberId 또는 updatedAt과 asc/desc만 허용한다. updatedAt이 없는 회원(프로필·수요 없음)은 가장 오래된 것으로 취급하며 동률은 memberId 오름차순이다. 수요자의 updatedAt은 해당 작성자의 모든 수요 중 최신 변경 시각이며 자녀 변경 시각은 포함하지 않는다.
- `page`: 기본 0, 0~1000000. `size`: 기본 20, 1~100. 검색·전체 정렬 후 서버에서 페이지를 나누며 `total`은 동일 검색 조건의 회원 수(합집합 중복 제거 후)다. 범위를 벗어난 페이지는 빈 items와 전체 total을 반환한다. 잘못된 검색·정렬·페이지는 400 INVALID_ADMIN_DIRECTORY_SEARCH다.
- 공통 응답은 `{items,total,page,size,source,memberDirectoryAvailable:true,nameSearchAvailable:true}`다. live fetch는 클라이언트가 조회 조건 변경 시 같은 GET을 재호출하는 계약이며 polling/push는 추가하지 않는다.

## item 필드

| 목록 | 반환 필드 | 집계 의미 |
| --- | --- | --- |
| 돌보미 | memberId, displayName, enabled, profileId, revision, updatedAt, submissionCount, latestSubmittedAt | 작성본 메타데이터와 해당 작성자의 불변 제출본 수·최신 제출 시각. 제출본이 없으면 0/null. 작성본이 없으면 profileId·revision·updatedAt도 null |
| 수요자 | memberId, displayName, enabled, demandCount, activeDemandCount, updatedAt, childCount, activeChildCount | demandCount/childCount는 보관 포함 전체 행 수. active 접두 건수는 archivedAt이 null인 행 수이며 업무상 활동 판정이 아님. 자녀가 없으면 0 |

합집합은 작성자 스칼라 행과 디렉터리 검색 결과를 서버 메모리에서 병합·정렬·페이징한다(개발 가정: 관리자 전용 소규모 목록, 대규모 회원 수와 DB 측 합집합 페이징은 SSO 원천 확정 후 재검토). 이후 현재 페이지의 ID로 제출본·자녀 건수를 각각 일괄 집계한다. 수요와 자녀를 다중 join하여 건수가 부풀지 않도록 분리한다. scalar projection만 사용하며 프로필 작성본/제출본 본문·상세주소·아이 일반/민감 상세·암호문·연락처·실명을 로드하거나 반환하지 않는다. 민감 키 접근·복호화 경로도 호출하지 않는다.

## 상세 API (읽기 전용)

`GET /api/admin/caregivers/{memberId}`, `GET /api/admin/care-users/{memberId}`. ADMIN, `Cache-Control: no-store`, 익명 401, 비ADMIN 403 ACCESS_DENIED, 형식 오류 400 INVALID_ADMIN_DIRECTORY_MEMBER, 해당 역할 가입자도 작성자도 아니면 404 MEMBER_NOT_FOUND, 저장소 장애 503이다. 연락처·주소·아이 정보·프로필/제출본 본문·후기 내용은 반환하지 않으며 건수와 상태만 제공한다.

- 공통: `memberId, displayName, enabled, registered, matchRequests{total,byStatus}, satisfactionReviews{count,completedCount}, links[{rel,path}]`. 돌보미는 `matchRequests`가 돌보미로 지정된 요청, 수요자는 요청한 이용자 기준이다. `satisfactionReviews`는 돌보미는 받은 후기, 수요자는 작성한 후기다.
- 돌보미: `profile{exists,profileId,revision,updatedAt}`, `submissions{count,latestSubmittedAt}`, `review{currentApprovalCount,openEndedCount,expiredCount,nextExpiry}`, `publicProfile{published,latestVersion,publishedAt}`, `activityReports{count}`. 현재 승인은 제출·항목별 최신 결정이 APPROVE인 항목이며, 만료는 서울 기준 오늘 날짜와 `validTo`를 비교한다(기한 없는 승인은 `openEndedCount`). `published`는 승인 공개본 버전이 있다는 뜻이며 검색 노출 여부 판정이 아니다.
- 수요자: `demands{count,activeCount}`, `children{count,activeCount}`, `voucher{registered,status,categoryCode,validFrom,validTo,eligibleToday}`. `eligibleToday`는 지원 대상자 등록의 유효기간만 보며 후기 완료·중복 청구 검사는 청구 시점에 서버가 수행한다.
- `links`: 기존 관리자 화면 경로(`/admin/profile-submissions`, `/admin/review-expiries`, `/admin/match-requests`, `/admin/activity-reviews`, `/admin/notification-dispatches`, `/admin/voucher-eligible-users`, `/admin/voucher-claims`). 해당 화면이 URL 조회 조건을 받지 않으므로 회원 필터가 적용된 링크는 아니며, 화면 상세 패널은 회원 식별자를 표시해 해당 화면에서 다시 검색하도록 안내한다.

화면은 각 행의 "상세 보기" 버튼이 같은 GET을 호출해 목록 아래 패널에 텍스트로 표시하고, 닫으면 버튼으로 초점을 되돌린다.

## 검증과 잔여

`AdminMemberDirectoryApiTest`는 격리 H2 합성 원천으로 계정·작성자 합집합, 이름·식별자 앞부분 검색, 상세 요약·404·권한과 작성자별 중복 제거, 보관 포함/미보관 건수, 제출본 0건, 이름 미지원, 식별자 검색의 wildcard escape, 정렬 후 페이지·total, 권한·위조 principal·입력 경계를 검사한다. 복호화할 수 없는 합성 byte 값을 원천 암호화 컬럼에 넣어도 메타데이터 조회가 성공하는지 확인한다.

남은 범위: 운영 DB의 집계·collation·실행계획·인덱스, SSO 회원 원천 연결(`MemberDirectory` 교체), 상세 링크의 회원 필터 적용(대상 화면의 URL 조건 지원 필요), 다른 관리자 API(매칭 요청·실적 후기·바우처 청구·발송 이력)의 `displayName` 병기(각 모듈 소유 파일 변경이 필요해 이 체크포인트에서 제외). 브라우저 검수는 미검증이다. ICARE-16 전체 수용 기준 충족이나 운영 완료를 의미하지 않는다.
