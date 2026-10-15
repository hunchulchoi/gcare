# ICARE-29 돌보미 가능·불가 일정 API

## 구현과 경계

본인 가능/불가 일정 구간 저장을 구현했다. 유형은 AVAILABLE/BLOCKED, 변경 주체는 CAREGIVER다. 표준 JPA의 CalendarSlot 한 테이블에 유형을 기록하며 논리 AvailabilitySlot/BlockedSlot을 표현한다. CalendarOccupancy나 확정 매칭은 이 테이블에 저장하지 않는다. `effectiveForMatching`은 ICARE-19 돌보미 검색이 슬롯을 적용하므로 보관되지 않은 현재 슬롯 응답에서 true이고, 보관된 슬롯과 변경 이력 사본에서는 false다. 이 값은 검색 결과에만 반영됨을 뜻하며 매칭 요청 생성은 슬롯을 검사하지 않는다(확정 일정 겹침만 차단). API 저장을 활동 승인·검색 가능·확정 일정 충돌 검수 완료로 표현하지 않는다.

운영 DB는 미정이며 `.env`를 사용하지 않았다. 운영 스키마 자동 변경을 추가하지 않았으며 새 테이블 도입은 선정 DB의 승인된 마이그레이션/인덱스/잠금 검수가 필요하다.

## REST 계약

| 경로 | 메서드 | 응답 |
| --- | --- | --- |
| /api/caregiver/calendar-slots | GET | 본인 메타데이터 목록·total/page/size |
| /api/caregiver/calendar-slots/{slotId} | PUT | 처음201+Location, 수정/정확한 재전송200, ETag |
| 같은 상세 경로 | GET | 본인 상세·암호화 사유 복호화·ETag |
| 같은 상세 경로 | DELETE | If-Match 조건부 보관204 |
| /api/caregiver/calendar-slots/{slotId}/history | GET | 해당 본인 원본의 불변 사본 메타데이터·페이지 |
| /api/caregiver/calendar-slots/{slotId}/history/{snapshotId} | GET | 해당 원본에 속한 사본 상세·사유 |

slotId/snapshotId는 소문자 canonical UUID다. 생성 PUT의 expectedRevision은 -1, 수정은 저장된 revision이다. body는 kind/startAt/endAt/reason/expectedRevision만 받는다. owner/memberId·CONFIRMED 유형·관리자 source는 입력할 수 없다. AVAILABLE의 reason은 null, BLOCKED는 null 또는 비어 있지 않은 최대4000자의 UTF-8 문자열을 받으며 CR/LF/tab 외 제어 문자를 거절한다.

startAt/endAt는 UTC epoch millisecond 정수이며 기존 수요와 같은 기술 범위(연도1~9999)를 사용한다. 두 시각은 필수이며 startAt < endAt다. 반올림·시간 단위·최대 기간·과거 일정 제한·반복 규칙은 임의로 정하지 않는다. UTC 저장과 화면의 지역 시간 표시를 구분한다.

목록은 fromAt/toAt의 선택적 기간, kind(전체/AVAILABLE/BLOCKED), status(STORED 기본/ARCHIVED/ALL), sort(startAt/endAt/kind/updatedAt + asc/desc), page(0~100000), size(1~100 기본20)를 검증한다. 기간 두 끝이 있으면 fromAt < toAt를 요구한다. 목록 기간 조회는 endAt > fromAt 및 startAt < toAt로 [fromAt,toAt)의 내부와 겹친 구간만 포함한다. 종료가 fromAt와 같거나 시작이 toAt와 같은 인접 구간은 제외하며 달력 날짜 투영과 동일한 조회 조건을 사용한다. 겹침 확정/충돌 거절/활동 가능 여부 판정 규칙은 별도다. 정렬 동률은 slotId로 고정한다. 이력은 최신 sourceRevision부터 조회하며 size/page 범위를 동일하게 적용한다.

목록/사본 목록에는 사유·회원 ID·암호문을 반환하지 않는다. 사유는 선택 상세에서만 복호화하고 모든 응답은 JSON/no-store다. CSRF·typed CAREGIVER 역할·서버 원본 소유권·필수 동의를 검사한다. ADMIN은 본인 API를 우회하지 않는다. 다른 회원 또는 해당 원본이 아닌 사본은404다. 미인증401·권한/동의403·입력400·revision/저장 경쟁409·조건부 보관 불일치412·보호/저장 불가503을 사용한다. XML Accept는 쓰기 전에406으로 거절한다.

## 데이터 보존과 경쟁

CalendarSlot은 UUID PK·memberId·유형·시각·AES-GCM 사유·@Version·updatedAt·archivedAt를 저장한다. 기존 SensitiveFieldCipher와 record/owner/field AAD를 재사용한다. 사본은 별도 UUID·원본 FK·sourceRevision unique·당시 유형/시각/보관/행위/기록 시각·별도 AAD의 암호화 사유를 저장하며 updatable=false다. 원본 변경과 사본 저장은 같은 서비스 트랜잭션이고 이력 실패 시 수정/보관 모두 롤백한다.

수정/보관은 본인 원본을 PESSIMISTIC_WRITE로 잠그고 @Version을 사용한다. 같은 내용과 현재/직전 revision의 정확한 PUT 재전송은 원본/암호문/시각/이력을 바꾸지 않는다. 다른 내용의 오래된 revision은409다. 보관은 재전송에204를 반환하며 기존 원본/사본을 유지하고 같은 UUID를 재사용하지 않는다. 새 UUID의 중복 생성 경쟁은 PK 제약으로409 처리한다. 운영 DB의 실제 잠금/격리·다중 인스턴스 검증은 별도로 필요하다.

서로 겹친 입력 구간은 개별 사실로 보존한다. 가능/불가 우선순위·겹침 병합·확정 점유와의 충돌 거절/정정은 아직 적용하지 않았다. 후속 검색/캘린더/상호 확정 연결에서 합의된 동일 시간 구간 규칙을 사용해야 한다.

## 검증

RED: 신규 PUT이201 대신404였다. 최소 JPA/서비스/REST 구현 후 API 통합5건을 추가했다. 등록/수정/정확한 재전송·조건부 보관/재사용 거절·이전 사본 보존·본문 암호화·기간/유형/페이지·타인/ADMIN/익명/CSRF/동의 철회·잘못된 UUID/시간 역전/동일 시각/범위/소수/유형/unknown field/XML Accept를 확인했다. 이력 제약 실패가 수정/보관을 모두 롤백하고, 두 동시 수정은200/409·revision1·사본2개가 되는 것을 확인했다. 원본 사유 손상 시 목록은 메타데이터를 반환하고 상세503, 별도 원본 사본은 읽을 수 있었다.

JDK8 ./mvnw -B clean verify Java157건 실패/오류/스킵0·WAR 성공. 합성 H2/MVC/Security/JPA 검증이며 운영 DB/마이그레이션·전체 접근성·관리자 일정·매칭 검색/확정 점유는 남아 있다. 당시 캘린더 화면/브라우저는 아직 검증하지 않았으며 후속 결과는 아래 화면 체크포인트에 기록한다. ICARE-29는 In Progress다.

## 다음 작업과 미확정 정책

KRDS 캘린더/편집·범례·목록·Swal 확인·live fetch와 본인 변경 사본은 아래 화면 체크포인트에서 연결했다. 이후 ICARE-22의 합의된 매칭 상태/확정 순서와 CalendarOccupancy를 연결하고 검색/캘린더의 같은 시간 구간을 검증한다. 반복·시간 단위·확정 후 불가 등록/변경·취소 영향 정책은 사용자/공단 답변이 필요하다. 정책을 정하기 전 저장된 구간으로 확정 일정이나 승인 자격을 수정하지 않는다.

## KRDS 본인 일정 화면 체크포인트

`/caregiver/calendar`와 돌보미 메뉴를 연결했다. 페이지 진입에서 typed CAREGIVER·현재 필수 동의를 확인하고 서비스/권한/동의 불가 상태는 편집 폼을 출력하지 않는다. 성공/실패 페이지는 no-store다.

조회 월은 기기 시간대의 월 시작/끝을 epoch millisecond로 변환한다. PC 월간 보기는 일요일부터 7열·시작 요일 빈 칸과 날짜별 가능/불가/보관 건수를 표시한다. 모바일 CSS는 날짜 카드로 전환하고 같은 날짜별 구간 확인을 제공한다. 달력 표시는 입력 구간 [startAt,endAt)의 해당 지역 날짜 투영이며 업무 충돌/확정 판정 규칙을 뜻하지 않는다. 날짜 선택의 Swal은 해당 구간의 유형·시각·보관·ID를 텍스트로 표시하고 사유는 포함하지 않는다.

월간 보기는 해당 월/ID 검색/유형/보관 조건의 기간별 건수를 서버 count 조회로 받는다. 모든 일정 메타데이터를 내려받는 방식과5000건 생략 한도는 아래 대량 조회 체크포인트에서 제거했다. 기간 경계·건수·total이 목록 조건과 맞지 않으면 그림을 비우고 재조회를 안내한다. 하나의 트랜잭션 읽기 사본을 보장하는 API는 아니므로 동시 변경에 대한 운영 DB 검증은 별도로 필요하다.

일정 목록은 TanStack Core·서버 ID 앞부분 검색(q)·월/유형/보관 필터·허용 정렬·20건 페이지를 연결한다. q는 소문자 UUID 앞부분(0~36자의 숫자/a~f/하이픈)만 받으며 사유를 URL 검색 조건으로 전달하지 않는다. debounce·AbortController·응답 순서를 적용하고 조회 중/빈 결과/실패/재시도를 표시한다. 저장/보관 성공은 현재 조건을 live fetch하며 마지막 페이지가 비면 첫 페이지로 돌아간다. KRDS striped/hover·정렬 화살표/aria-sort·레이블·목록 가로 스크롤을 제공한다.

편집은 기존 수요의 strict local datetime 변환을 재사용해 초/밀리초와 기존 DST 중복 시각을 보존한다. 가능한 일정의 사유 입력은 비활성화하고 null로 저장한다. 새 UUID PUT·현재 revision 수정·If-Match 보관을 사용하며 보관 원본은 읽기 전용이다. 저장/보관/미저장 입력 교체는 Swal 확인 후 실행한다. 취소·중복·화면 이탈 뒤 늦은 확인은 쓰지 않는다. 변경 사본은 최신부터 개별 상세를 읽어 다음/이전/닫기 Swal로 탐색하고 원문은 text로 표시한다.

저장 성공 뒤 상세 재조회 실패는 완료 안내를 유지하며 편집을 잠그고 사유를 지운다. 동시 변경409/412도 잠근다. 401/403이면 폼·월간/표 메타데이터·소유 대화상자를 비운다. pagehide/htmx 정리 때 요청/이벤트/필드/본문을 정리하며 JSON 해석 완료 뒤에도 active/blocked를 다시 확인한다. 공통 복귀 처리의 pageshow.persisted는 새 서버 권한으로 재조회하도록 페이지를 다시 불러온다.

### RED/GREEN와 실제 확인 범위

페이지 RED는404, ID 검색 RED는1건 대신3건이었다. JS RED는 신규 모듈 미구현이었다. 늦은 JSON 해석을 지연한 뒤 합성 pagehide를 보낸 브라우저 RED에서는 불가 사유가 다시 채워졌고, 본문 해석 뒤 상태 검사 추가 후 사유는 비어 있고 제목은 새 일정으로 유지됐다. 같은 패턴의 템플릿 편집기는 Node 테스트에서도 늦은 합성 본문이 재삽입되는 RED를 재현하고 통과시켰다. 심사 결정·아이/수요 공통 폼·돌보미 프로필 요청 helper에도 같은 해석 후 상태 검사를 적용했다.

최신 JDK8 ./mvnw -B clean verify Java158건 실패/오류/스킵0·WAR 성공, node --test tools/*.test.mjs JS65건 실패0. WAR 원본 JS/CSS/템플릿 바이트 일치와 H2/fixture 제외를 확인했다.

합성 H2/MockMvc fixture·Orca 브라우저에서 초기23건의 목록20/3 페이지와 첫 날짜 가능12/불가11 전체 월 집계, 등록/수정/보관 확인·취소, 원본 literal 사유/변경 사본 보존, 보관 읽기 전용, 사본 취소 초점 복귀를 확인했다. 유형 필터12건·빈11월30일·UUID 앞부분 debounce 검색1건·정렬 descending/화살표, PC7열/요일7개/10월 시작 빈 칸4개·날짜31개·문서 가로 넘침 없음·스크린샷·마지막 콘솔 메시지0을 확인했다.

다른 화면의 수정 상황을 합성 HTTP 갱신으로 만든 뒤 보관 시도는412·원본 STORED/revision1 유지·사유 제거/편집 잠금이었다. 목록403 응답 주입은 폼/메타데이터/대화상자를 지우고 원본을 유지했다. 저장 후 상세404 응답 주입은 저장 revision0·완료 안내·사유 제거/잠금을 유지했다. 확인 중 합성 pagehide 뒤 늦은 확인은 PUT0건·사유/행 제거·저장 잠금이었다. 브라우저 연결이 한 차례 응답 전에 끊겨 동일 서버/탭 존재와 요청 핸들의 종료를 확인한 후 소유한 탭만 다시 불러와 검증을 이어갔다.

응답 주입·합성 pagehide/지연 JSON 검사이며 실제 세션 역할 변경·실제 BFCache·전체 지원 브라우저/모바일·전체 접근성 검수는 남아 있다. 기관의 반복/시간 단위/확정 이후 충돌 정책·인력 검색/CalendarOccupancy·관리자 일정·운영 DB/JNDI/마이그레이션도 남아 있다. .env/운영 DB·실제 알림은 사용하지 않았다. ICARE-29는 In Progress를 유지한다.

## ICARE-30 관리자 일정 메타데이터 API

`GET /api/admin/calendar-slots`와 `GET /api/admin/calendar-slots/{slotId}`를 연결했다. controller 경계와 서비스 모두 typed ADMIN을 검사한다. 조회 대상은 CalendarSlot에 저장된 전체 회원의 가능/불가 구간이며 일정이 없는 회원의 명단이나 현재 SSO 자격을 조회하는 API는 아니다. 운영 회원 디렉터리/표시 이름·확정 CalendarOccupancy는 별도 연계가 필요하다.

목록 조건은 기존 q(일정 UUID 앞부분)·fromAt/toAt·kind·status·page/size/sort와 동일하다. 관리자는 정확한 memberId 필터와 memberId 정렬을 추가로 사용한다. 빈 memberId는 전체 회원, 값이 있으면 canonical 문자열의 일치 조회다. 최대255자·앞뒤 공백/제어 문자/비정상 UTF-8을 거절한다. 퍼센트 등은 wildcard로 해석하지 않고 JPA 바인딩 값으로 비교한다. sort는 기존 startAt/endAt/kind/updatedAt 및 관리자 memberId의 asc/desc만 받는다. 조회 기간은 본인과 같은 [fromAt,toAt) 교차 조건이며 업무 충돌 판정과 구분한다.

목록/상세 응답은 slotId/memberId/kind/startAt/endAt/revision/updatedAt/status/source/effectiveForMatching이다. source는 현재 구현의 CAREGIVER, effectiveForMatching은 보관되지 않은 슬롯에서 true다. 조회는 엔티티 전체 로딩 대신 명시한8개 scalar 컬럼만 선택하고 암호화 사유 LOB를 선택·복호화·반환하지 않는다. source 상태가 보관돼도 필터/상세에서 기록을 확인할 수 있다. 모든 정상/실패 JSON 응답은 no-store다.

관리자 경로의 PUT/DELETE/POST는 제공하지 않는다. 본인 경로의 소유권 조건은 유지했고 Repository의 본인 list/count는 null owner를 거절한다. 전체 회원 조회는 관리자 서비스 검사 후 별도 scalar 메서드에서만 수행한다. 사유 상세 공개·관리자 불가 변경·처리자/사유 감사·영향 매칭 연결을 이 조회로 대신하지 않는다.

TDD RED는 관리자 목록200 대신404였다. GREEN은 다른 돌보미2명의 일정·정확한 회원/UUID 검색·회원 정렬/size1 페이지·익명401/돌보미403·서비스 직접 호출403·잘못된 UUID/유형/정렬400·퍼센트의 정확한 값 비교·손상된 사유 원본의 안전한 상세·관리자 PUT405·이력2개 유지였다. 전체 JDK8 ./mvnw -B clean verify Java159건 실패/오류/스킵0·WAR 성공. node --test tools/*.test.mjs JS65건 실패0. WAR 관리자 컨트롤러 포함·H2/test fixture 제외를 확인했다.

이는 합성 H2/MVC/Security/JPA 검증이며 관리자 화면/브라우저·실제 운영 DB/프록시/SSO·회원 디렉터리·동의/운영 정책 검수는 남아 있다. .env/운영 DB는 사용하지 않았고 새 운영 DDL이나 스키마 자동 변경을 추가하지 않았다. 후속 관리자 캘린더/메타데이터 상세와 회원 필터 UI는 아래 체크포인트에서 연결했다. 관리자 불가 CRUD·범용 AdminAuditLog·확정 점유/검색 영향과 기관 정책은 별도로 연결해야 하며 ICARE-30는 In Progress다.

## ICARE-30 관리자 캘린더 화면

`/admin/calendar`와 관리자 메뉴의 돌보미 일정을 연결했다. 페이지 진입에서 typed ADMIN·서비스 가용성을 확인하고 no-store를 적용한다. 관리자 화면에는 편집 폼·저장·보관 버튼을 출력하지 않으며 JS도 detail/day 외 편집 동작을 거절한다. 서버 관리자 API 역시 GET만 제공한다.

본인/관리자 월간 보기·조회 조건·표·페이지는 calendar-fragments.html로 공유한다. calendar-slots.js는 관리자의 memberId 조건/열/정렬과 읽기 전용 메타데이터 상세를 추가하고, 기존 월/ID 앞부분/유형/보관·debounce/abort/응답 순서·전체 월 투영·기간 건수 집계·live fetch·striped/hover·aria-sort/화살표를 재사용한다. 본인 화면에는 관리자 회원 필터를 출력하지 않는다.

관리자는 정확한 회원 ID 입력 후 월간/목록을 조회하고 날짜/구간 상세를 Swal 텍스트로 확인한다. 날짜 상세에는 회원 ID·유형·보관·시각·일정 ID를, 개별 상세에는 같은 메타데이터와 revision을 표시한다. 사유 필드가 상세 응답에 추가되더라도 formatter는 표시하지 않으며 서버 scalar 조회도 사유를 읽지 않는다. 이름/회원 디렉터리·확정 일정 연계를 임의로 대체하지 않는다.

권한 상실은 월간·표·대화상자뿐 아니라 q/회원 검색 식별자도 비우고 조건을 잠근다. 동일 검색 식별자 정리는 pagehide/htmx 정리에도 적용한다. 상세 JSON 해석 뒤 active/blocked 검사를 유지한다. 사용자 입력 교체·편집은 관리자 경로에 추가하지 않았다.

TDD RED: 관리자 페이지200 대신404, JS 관리자 상세 formatter 미구현. 권한403 주입 뒤 회원 검색 식별자가 남는 브라우저 RED도 확인했고 검색 식별자 정리 후 GREEN에서 월간/행/대화상자/검색어/회원 ID가 비어 있고 조건이 잠겼다. 최신 JDK8 ./mvnw -B clean verify Java160건 실패/오류/스킵0·WAR, node --test tools/*.test.mjs JS66건 실패0. WAR 본인/관리자/공통 fragment·raw module 바이트 일치·H2/fixture 제외를 확인했다.

합성 H2/MockMvc·Orca 브라우저에서 서로 다른 두 돌보미의24건과20/4 페이지·31개 날짜/7개 요일·전체 월 투영, 정확한 두번째 회원 debounce 필터1건·회원 정렬ascending·날짜/개별 상세의 회원 ID·사유 없음·닫기 후 상세 버튼 초점 복귀를 확인했다. 관리자 DOM에 보관 버튼을 주입해도 쓰기 fetch0건이었다. 상세 열린 상태의 목록403 주입은 메타데이터/대화상자/검색 식별자를 제거했다. 본인 경로는 여전히23건·편집 폼 활성·회원 필터 없음이었다. 마지막 PC 스크린샷·문서 가로 넘침 없음·콘솔 메시지0을 확인했다.

브라우저 연결이 응답 전에 닫힌 요청은 종료 상태와 동일 서버/탭을 확인한 후 소유 탭을 다시 불러와 검증을 이어갔다. 실패한 관찰 자체를 기능 통과로 간주하지 않았다. 권한 오류는 해당 탭의 응답 주입이며 실제 역할 전환·SSO·BFCache·전체 지원 브라우저/모바일/접근성·운영 DB 검수는 별도로 필요하다. 불가 CRUD/범용 감사·확정 CalendarOccupancy·영향 매칭/검색 가용성·기관 정책은 남아 있다. .env/운영 DB/실제 알림은 사용하지 않았다. ICARE-30는 In Progress 유지.

### 좁은 화면의 날짜 텍스트 수정

KRDS medium 높이 규칙 때문에 태블릿 날짜 텍스트가 잘리는 문제를 수정했다. 범위를 제한한 height:auto·padding-3와4줄 날짜/건수를 적용하며 전체 월/날짜/요일은 aria-label에 유지한다. 본인/관리자의6개 폭과390px 입력/등록·표 스크롤 검증은 [반응형 점검](browser-verification.md#icare-7-캘린더-화면-폭-점검)에 기록한다. iframe viewport 검사이며 실제 모바일/전체 브라우저 검수는 남아 있다.

## 월간/목록 경계 일치 수정

기존 API 조회는 >=/<=의 포괄 경계였지만 당시 프런트엔드 날짜 필터는 >/<의 [startAt,endAt) 투영이었다. 조회 월 시작에 종료한 지난달 일정과 다음 달 시작에 시작한 일정이 목록/total에는 포함되고 날짜 그림에는 나타나지 않아 월간 건수가 어긋날 수 있었다. 본인/관리자의 list/count가 공유하는 Repository 조건을 >/<로 수정했다. 일정·revision·사본을 변경하지 않았으며 무경계 조회는 기존과 동일하게 전체를 반환한다. 입력/수정·확정 충돌/정책을 변경한 것이 아니다.

API 기간 조회 동작의 교정이다. fromAt만 있을 때 endAt > fromAt, toAt만 있을 때 startAt < toAt를 적용한다. 구간 내부로1ms라도 겹치거나 전체 구간을 감싸는 일정은 포함하고 두 끝에 닿기만 하는 일정은 제외한다. 기존 포괄 경계를 기대한 외부 소비자가 있으면 이 조회 교정을 확인해야 한다. 저장된 원본과 이력은 유지하며 변경된 것은 조회 선택 조건이다.

TDD RED: 접촉 경계2건·내부/교차/포함 구간4건을 저장했을 때 조회4건 대신6건. GREEN: 본인/관리자 목록과total은4건과 같은 ID 집합, fromAt/toAt 한쪽 조회는5건, 원본6건/이력6건 유지. JDK8 ./mvnw -B clean verify Java161건 실패/오류/스킵0·WAR 성공, node --test tools/*.test.mjs JS66건 실패0. 새 운영 DDL/스키마/원본 변환은 추가하지 않았다.

월 시작에 끝난1초 구간과 다음 달 시작부터1초 구간을 합성 fixture에 추가했다. 실제 Orca 본인 화면은 전체25건 중 월간/목록23건, 관리자 화면은 전체26건 중 월간/목록24건을 표시했다. 첫날은 가능12/불가11로 이달 바깥 경계 입력을 포함하지 않았고 콘솔 메시지0이었다. .env/운영 DB는 사용하지 않았다. 운영 DB·전체 브라우저·확정 점유/검색 연계·기관 정책 검수는 남아 있으며 ICARE-29/30는 In Progress다.

## 대량 월간 조회와 기간별 건수 API

GET /api/caregiver/calendar-slots/counts 및 /api/admin/calendar-slots/counts를 추가했다. boundaries는 UTC epoch millisecond의 증가하는2~32개 경계 값이다. 인접 값 사이의 [fromAt,toAt)를 최대31개 기간으로 집계하며 q/kind/status 조건은 기존 목록과 같고 관리자만 memberId를 받는다. 소수·시간 범위 위반·같은/역전 경계·32개 초과를400으로 거절한다. 본인은 typed CAREGIVER/현재 필수 동의, 관리자는 typed ADMIN을 검사한다.

응답은 전체 구간의 유일 일정 수 total과 periods의 fromAt/toAt/available/blocked/archived 건수다. 여러 날짜를 가로지르는 일정은 각 기간에 포함되지만 전체 total에는 한 번만 센다. ALL 상태에서 archived는 유형별 건수 안의 보관 부분집합이며3개 숫자를 더해 전체로 해석하지 않는다. 사유·회원/일정 ID·암호문은 집계 응답에 포함하지 않는다.

기존 표준 JPA count 조건을 재사용하며 기간별 유형2개·보관 상태에 따라 최대94개의 scalar count 조회(31기간×3+전체1)를 수행한다. DTO/엔티티 전체·사유 LOB를 읽지 않으며 DB 전용 날짜/시간대 함수는 추가하지 않았다. 클라이언트가 기기 시간대의 실제 날짜 경계를 전송하므로 DST의23/25시간 날짜를24시간으로 반올림하지 않는다. 운영 DB의 인덱스/쿼리 수/격리·동시 변경/성능 검수는 별도로 필요하다.

월간 화면은 목록20건과 건수 API만 조회해31개 날짜를 그린다. 전체 월의 페이지를 모두 다운로드하거나5000건에서 월간 그림을 생략하지 않는다. 날짜 상세는 같은 기간/검색/회원/유형/보관 조건의20건 페이지를 Swal 다음/이전/닫기로 조회하며 마지막 페이지가 줄면 유효한 페이지로 돌아간다. 응답 기간·안전한 정수·부분집합/total 불일치는 그림을 비우고 재조회를 안내한다. 권한/화면 정리·요청 취소/순서·no-store·저장 후 live fetch를 유지한다.

TDD RED: counts 경로200 대신 UUID 상세 경로로 처리돼400. GREEN: 두 기간의 spanning/available/blocked/보관/ALL 및 유형 필터·관리자 정확한 회원0건·typed role403/필수 동의 철회403·같은 경계/33개/소수400·손상된 사유 LOB에도 건수 조회·응답 사유/slotId 없음. 프런트 단위 검증은 기간 경계/개수·안전한 부분집합과 total 일치를 검사한다. 기존 사용하지 않는 클라이언트 날짜 필터는 제거하고 조회 권위를 서버 조건으로 통일했다.

최신 JDK8 ./mvnw -B clean verify Java162건 실패/오류/스킵0·WAR, node --test tools/*.test.mjs JS66건 실패0. WAR counts 컨트롤러/서비스·raw module 포함/바이트 일치·H2/fixture 제외를 확인했다. 새 운영 DDL/원본 변경은 추가하지 않았다.

합성 fixture에 기존24건과 추가5001건의 source/불변 history를 JDBC batch로 생성했다. 추가 데이터는 AVAILABLE/사유 null인 읽기 용량 검증용이며 일반 서비스 등록/암호화 처리5001건을 검증했다고 표현하지 않는다. Orca 관리자5025건·본인5024건에서31개 날짜와 목록20건이 표시됐다. 첫날 가능5013/불가11·날짜 상세1→2/252 페이지 각각20건, 두번째 회원 필터1건·BLOCKED 필터12건·첫날 가능0/불가11을 확인했다. counts403 주입은 월간/행을 제거하고 조건을 잠갔다. 최종 콘솔 메시지0. .env/운영 DB·실제 알림은 사용하지 않았다.

운영 성능·전체 브라우저/모바일/접근성·SSO/회원 디렉터리·기관 정책·인력 검색/확정 점유·관리자 불가 CRUD/감사는 남아 있다. ICARE-29/30는 In Progress 유지.


## 관리자 불가 구간 시간 정정·보관 API와 감사 — ICARE-30

기존 저장 BLOCKED 구간의 시간 수정·보관 삭제 API를 추가했다. 기존 조회 전용 관리자 계약을 확장하며 본인용 kind/reason 쓰기 본문은 관리자 API에서 여전히 400으로 거절한다. 이 API 체크포인트 당시 관리자 화면은 조회 전용이었다. 후속 관리자 편집·감사 화면은 아래 체크포인트에서 연결했다. 신규 등록·AVAILABLE 변경·유형 변경·돌보미 원본 사유 변경·회원 ID 재지정·확정 매칭 변경을 이 API로 수행하지 않는다.

| 경로 | 메서드 | 입력·결과 |
| --- | --- | --- |
| `/api/admin/calendar-slots/{slotId}` | PUT JSON | startAt/endAt/expectedRevision/changeReason. 존재하는 미보관 BLOCKED만 수정. 200, ETag, 사유 없는 관리자 메타데이터 |
| 같은 경로 | DELETE JSON | 따옴표 숫자 If-Match 헤더와 changeReason 본문. 조건부 보관 204 |
| `/{slotId}/audit` | GET | q(감사 ID·관리자 ID), action(전체/UPDATED/ARCHIVED), sort(revision/occurredAt의 asc/desc), page/size. 당시 전후 구간·상태·버전·관리자 ID·사본 참조·시각. 암호화 사유 LOB를 읽지 않는 scalar 목록 |
| `/{slotId}/audit/{auditId}` | GET | 슬롯/감사 UUID에 함께 바인딩한 상세. ADMIN만 정정 사유를 복호화 |

경로 식별자는 기존 소문자 UUID다. UTC epoch millisecond 범위와 start<end는 기존 계약을 따른다. changeReason은 필수·앞뒤 공백 없이 최대4000 Java 문자·정상 UTF-8·줄바꿈/탭 외 제어 문자 금지다. 관리자 actor는 typed MemberPrincipal에서 가져오고 255자/정상 UTF-8/제어 문자 경계를 검사한다. 본문 actor/회원/유형/돌보미 사유 등 미지원 필드는 거절한다.

ADMIN 역할은 서비스에서도 검사하며 본인 API의 CAREGIVER/소유권/필수 동의 검사를 바꾸지 않는다. 기존 서버 CSRF·JSON Accept·no-store를 유지한다. 없는 일정404, AVAILABLE 변경409, 보관 후 수정409, 낡은 수정409, 보관 If-Match 불일치412, 입력400, 인증/역할401/403, 보호 키/저장소 준비 오류503이다.

같은 관리자·동일 changeReason·동일 변경 종류·현재 또는 직전 revision·동일 현재 구간인 수정 재전송은 200으로 원본/사본/감사를 늘리지 않는다. 보관 재전송도 같은 관리자/사유/종류에 한해 현재/직전 revision으로204를 반환한다. 다른 사유를 포함한 오래된 요청을 성공 재전송으로 간주하지 않는다. 새로운 동일 시간 정정은 현재 revision을 명시하고 별도 정정 사유/감사를 남길 수 있다.

원본 reason_enc는 정정 시 재암호화하거나 덮어쓰지 않는다. 변경 사본은 기존 별도 AAD로 당시 돌보미 사유를 보존한다. 관리자 변경 사유는 AdminAuditLog의 별도 암호화 envelope와 auditId/회원ID/calendarAdminChangeReason AAD에 저장한다. 감사 목록·일반 관리자 일정 상세·본인 조회/사본은 관리자 변경 사유를 반환하지 않는다.

### JPA·감사 원자성

CalendarSlot/CalendarSlotSnapshot에 nullable change_source를 추가하고 신규 기록은 CAREGIVER/ADMIN을 저장한다. 현재 슬롯은 마지막 실제 변경 주체, 사본은 당시 주체를 반환한다. 이 구현의 과거 CAREGIVER 전용 NULL 기록은 CAREGIVER로 읽는다. 승인된 운영 마이그레이션에서 해당 두 컬럼과 새 감사 테이블/FK/unique/index·과거 데이터 출처를 확인해야 한다. 운영 자동 DDL은 validate이며 기존 운영 스키마를 바꾸지 않았다.

AdminAuditLog의 불가 구간 정정 부분은 gcare_admin_audit에 UUID·관리자ID·entityType=BLOCKED_SLOT/entityId·종류·전후 revision/이전 구간/상태·후속 불변 CalendarSlotSnapshot FK·암호화 정정 사유·시각을 저장한다. entityId+afterRevision은 unique이며 감사 필드는 updatable=false다. 범용 매칭/지급 등 모든 관리자 감사 구현이 완료된 것은 아니다.

서비스 트랜잭션에서 PESSIMISTIC_WRITE+@Version을 사용하고 슬롯 변경·CalendarSlotSnapshot·AdminAuditLog를 함께 저장한다. 사본/감사 실패는 시간·보관·변경 주체·revision까지 롤백한다. 수정 시 updatedAt은 직전 시각보다 증가하여 동일 시간 정정도 revision 변경을 보장한다. 기존 기록과 사본을 물리 삭제하지 않는다. 인력 검색(ICARE-19)은 연결되었고 CalendarOccupancy와 매칭 요청 생성 검증은 아직 연결되지 않았다.

### 검증

RED: 관리자 수정200 대신405. GREEN 후 관련 CalendarSlotApiTest14건 실패/오류/스킵0. JS 변경 주체 테스트는 calendarSourceLabel 미구현으로 실패 후 통과했다. 최종 JDK8 ./mvnw -B clean verify Java171건 실패/오류/스킵0·WAR 성공(2026-10-14 09:17:41 KST); node --test tools/*.test.mjs JS68건 실패0.

합성 H2/MVC/Security/JPA로 수정/동일 재전송·다른 사유 낡은 요청409·원본 암호문 byte 동일·정정 사유 암호화·이전/이후 버전/시각·보관412/204·반복 무중복·archived409·타 슬롯 감사404를 확인했다. 감사 목록 ID 검색/리터럴%/변경 종류/페이지/정렬, CAREGIVER/USER403·CSRF403·XML406·불명 회원/AVAILABLE/알 수 없는 본문/잘못된 시간/사유/음수 revision·직접 서비스 역할 거부를 확인했다. 감사 제약 실패와 사본 제약 실패 모두 롤백했다. 돌보미/관리자 동시 수정은200/409·원본revision1·사본2건이고 감사 건수와 변경 주체가 승자와 일치했다.

최신 컴파일 코드의 Orca 합성 fixture(경로별 합성 인증, 실제 SSO 아님)에서 fetch로 PUT200/ETag1/sourceADMIN·원본 사유 미노출, 감사1건·당시 관리자/전후 버전0/1·정정 사유를 확인했다. 관리자 목록 재조회 후 변경 주체 관리자·revision1을 표시했다. DELETE204 후 감사2건·본인 조회 ARCHIVED/revision2/sourceADMIN·돌보미 원본 사유 유지. 본인 실제 화면은 등록22건·보관 필터1건, 해당 행과 Swal 사본에 관리자 변경 주체를 표시하고 관리자 보관 사유를 노출하지 않았다. 콘솔 메시지0. 이 검증은 관리자 편집 UI 조작 증거가 아니다.

운영 DB/다중 인스턴스/잠금/마이그레이션·회원 디렉터리/신규 관리자 등록·관리자 수정/삭제·감사 UI·확정 점유/검색 영향·기관 정책·전체 브라우저/모바일/접근성 검수는 남아 있다. ICARE-29/30은 In Progress를 유지한다. .env/운영 DB/실제 알림은 사용하지 않았으며 커밋/push/배포하지 않았다.


## 관리자 시간 정정·보관·감사 화면 — ICARE-30

`/admin/calendar`에서 저장 BLOCKED 행의 시간 수정 버튼으로 해당 구간을 선택한다. 선택 전, AVAILABLE 및 보관 구간에서는 수정/보관을 활성화하지 않는다. 선택된 회원/일정 ID와 기기 시간대를 표시하고 datetime-local(0.001초 step)과 별도 필수 changeReason을 입력한다. 저장/보관 확인에 회원/일정·시간·사유를 안전한 텍스트로 표시한다. 선택 해제/다른 행 선택은 미저장 입력 폐기를 확인한다. 신규 UUID나 유형/돌보미 원본 사유를 이 폼에서 생성·수정하지 않는다.

기존 본인 일정 모듈의 날짜 입력·dirty/중복 방지·Swal 확인/취소·초점 복귀·권한 오류/화면 정리·live fetch를 재사용했다. 관리자 PUT/DELETE JSON과 expectedRevision/If-Match를 연결한다. 성공하면 폼/표/월간 건수를 갱신하며 정정 사유 입력을 비운다. 저장 후 재조회에 실패하면 처리 완료 안내와 입력 잠금을 제공한다. 본인 폼의 kind/reason 입력 계약은 유지한다.

각 행의 관리자 정정 이력 링크는 `/admin/calendar/{slotId}/audit`로 이동한다. 페이지는 ADMIN/no-store와 기존 슬롯 확인을 거쳐 표시하며 없는 슬롯404·잘못된 UUID400·권한403·영속성 미설정503에서는 목록 영역을 제공하지 않는다. 가능한 일정으로 변경된 구간에도 기존 불가 정정 이력을 확인할 수 있다.

감사 화면은 고정 CDN TanStack Core·원본 ES module로 서버 검색(q:감사/관리자 ID), 변경 종류, revision/occurredAt 정렬, page/size와350ms debounce live fetch를 제공한다. 표는 공통 KRDS striped/hover·aria-sort·스크롤 영역과 이전/다음 페이지를 사용한다. 상세는 슬롯/감사ID에 바인딩한 응답의 전후 시간/상태/revision·처리자·불변 사본ID·사유를 검증한 후 Swal 텍스트로 표시한다. 시간은 millisecond와 해당 날짜의 기기 UTC offset을 함께 표시하여 짧은 정정과 DST 차이를 숨기지 않는다.

감사 목록은 사유를 미리 읽지 않는다. 목록/상세401/403은 회원/일정 표시·검색 입력·표·대화상자 내용을 제거하고 조작을 잠근다. pagehide/htmx 정리 시 같은 제거와 요청/이벤트 정리를 수행한다. 상세/목록 JSON 해석 후 활성/차단 상태, 목록 응답 순서를 검사해 늦은 데이터가 화면을 복구하지 못하게 한다.

### 검증

RED: 관리자 폼 표식 미제공·감사 페이지200 대신404, 정정 검증 함수/감사 모듈 미구현. GREEN 관련 CalendarSlotApiTest15건·해당 JS10건. 감사 시간의 millisecond/UTC offset 누락도 기존 문자열 테스트 실패로 확인 후 공통 날짜 formatter를 재사용해 수정했다. 최종 JDK8 `./mvnw -B clean verify` Java172건 실패/오류/스킵0·WAR 성공(2026-10-14 09:40:56 KST), `node --test tools/*.test.mjs` JS72건 실패0. 신규 페이지는 ADMIN/본인403·기존 슬롯/404·UUID400·no-store·API 경로를 확인했다. 관리자 폼에는 돌보미 원본 사유/유형 입력을 제공하지 않으며 조회 필터의 유형 선택은 유지한다.

Orca의 실제 Thymeleaf/원본 JS/CDN/MockMvc/Security/JPA를 합성 H2·경로별 인증 fixture로 연결했다. 기존24구간과 서비스로 만든21정정 이력으로 검수했다.

- 불가 행 선택 후 편집 활성화·기존 시작시각 .021 유지, 원본 reason/kind 입력 부재. 저장 확인 취소 시 revision21/감사21 그대로·정정 입력 유지.
- 시작+1000ms 저장 후 revision22/감사22/sourceADMIN·정정 입력 비움·live fetch. 보관 확인 후 관리자 등록23/보관1·선택 해제·보관 행 수정 버튼0/저장 잠금, 감사23건.
- 링크 진입에서 감사23건 첫20행/둘째3행. revision 오름차순 전환은 페이지1/first revision1/aria-sort=ascending. 리터럴% 검색은 debounce 후0건, ARCHIVED 필터1건. Swal 상세에서 전후 버전/상태/처리자/사유·.021/UTC+09:00 표시, literal 태그가 HTML 요소로 생성되지 않음을 확인했다.
- 감사 상세 표시 중 목록403 주입은 회원/일정 표시·상세 텍스트·입력·행을 제거하고 잠금. 상세 JSON 지연 후 htmx 정리/해제에서도 표0·회원 표시 빈 값·대화상자 없음·잠금 유지.
- 편집 저장 확인 중 목록403 주입은 선택 회원/일정·사유·표·확인창 내용을 제거하고 잠금.
- 다른 불가 구간 저장 성공 후 상세 GET503 주입: 실제 revision1 저장, 처리 완료/재조회 실패 안내·입력 잠금·사유 제거.
- 실제 관리자 편집/감사 HTML의 same-origin srcdoc iframe에서390/820/1280px 확인. 각각 문서폭375/805/1265로 전체 문서 가로 넘침이 없고,390px 폼343px·감사 표800px은343px 스크롤 영역으로 제공한다. 두 화면 스크린샷을 확인했다. srcdoc은 반응형 레이아웃 증거이며 실제 모바일 OS/외부 iframe 허용/운영 X-Frame-Options 검수의 증거가 아니다.

감사 상세 관찰 때 잘못된 wait 문자열로 Orca runtime_unavailable이 발생했다. 진행 명령을 종료 상태까지 재조회하고 서버/탭이 살아 있음을 확인한 뒤 검수 탭만 새로 불러와 selector wait로 상세 검수를 완료했다. 데이터/서버를 재시작하지 않았다. 마지막 정상 상태 콘솔 메시지는0이었다.

조작은 DOM click/input/change/submit와 Swal 확인/취소, native wait/snapshot/eval로 수행했다. 물리 키보드 전체·지원 브라우저 전체·실제 모바일/SSO·운영 DB/잠금/마이그레이션·신규 관리자 불가 등록/회원 디렉터리·확정 점유/검색 영향·기관 정책·전체 접근성 검수는 남아 있다. ICARE-30은 In Progress이며 .env/운영 DB/실제 알림/커밋/push/배포는 사용하지 않았다.


최종 UI 정리에서403 후 정렬 버튼이 활성화돼 보이는 상태를 확인했다(요청은 기존 차단됨). 본인/관리자 일정과 감사 화면의 정렬 버튼도 차단 상태에서 disabled로 표시하도록 controls를 보강했다. 브라우저 RED sortDisabled=false/searchDisabled=true, GREEN 감사 sortDisabled=true/searchDisabled=true 및 관리자 일정 sortDisabled=true/saveDisabled=true를 확인했다. 이후 최종 Java172/JS72·WAR는2026-10-14 09:40:56 KST 성공했다.
