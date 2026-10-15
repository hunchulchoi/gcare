# 운영통계 화면·엑셀 정책 초안 — ICARE-45 A

[운영 통계 지표 초안(ICARE-44)](operational-statistics.md)의 지표 정의를 **관리자 화면·엑셀 출력 계약**으로 연결하는 문서 전용 체크포인트다. 공단 최종 합의·운영 검수·집계 구현·통계 API 완료를 의미하지 않는다.

| 항목 | 값 |
| --- | --- |
| 문서 종류 | 화면·엑셀 계약 **초안** (구현·검수 완료 아님) |
| 이슈 | ICARE-45 |
| 원문 | SFR-17 |
| 지표 원천 | [operational-statistics.md](operational-statistics.md) — **본 문서는 해당 파일을 수정하지 않음** |
| 인가 후보 | typed ADMIN만. 이용자·돌보미 통계 화면 없음 |

> **구현 경계**: 집계 배치·통계 REST·엑셀 생성 코드·NavigationCatalog 메뉴를 이 문서만으로 강제 구현하지 않는다. 지표 산식·분모는 ICARE-44 초안을 따르며, 여기서 산식을 바꾸거나 합의 완료로 단정하지 않는다. 가짜 대시보드 API를 추가하지 않는다.

---

## 0. 구현된 화면·CSV (임시 결정, ICARE-45)

[정책 협의 §9](policy-consultation.md)의 임시 결정을 구현했다. 지표 산식·분모는 [operational-statistics.md 0절](operational-statistics.md#0-구현된-지표-정의-임시-결정-icare-44)이 정의하며, 아래 후보 절(1~9)은 구현하지 않은 항목(취소·미이용 사유 분포, 시트 분리, 합계 행 등)을 포함한 초안이다. 구현과 다른 부분은 이 절이 우선한다.

| 항목 | 구현 |
| --- | --- |
| 경로·인가 | `GET /admin/statistics`, ADMIN만(비ADMIN 403, 미인증 로그인 이동), `Cache-Control: no-store`, 서비스 부재·저장소 장애는 503 안내 |
| 조건 | 신청일 시작·종료(Asia/Seoul, 둘 다 포함), 지역 코드, 돌봄 유형. 날짜·select 변경은 즉시, 텍스트는 300ms debounce 후 재조회하며 이전 요청은 취소한다. 시작일이 종료일보다 늦으면 요청하지 않고 안내한다 |
| 요약 카드 | `GET /api/admin/statistics/summary`의 지표를 KRDS 카드(`stat-cards`)로 표시. 분모가 0인 비율·평균은 "-" |
| 분포 표 | `GET /api/admin/statistics/distribution?dimension=region\|careType\|timeBucket`를 TanStack Table 코어로 표시(수요 수·요청 수 분리). 지역·유형의 빈 값은 "(미지정)", 시간대는 항상 12구간. 로딩·오류·빈 결과를 안내하고 화면 이동 없이 갱신 |
| CSV 버튼 | 현재 조건으로 `GET /api/admin/statistics/export.csv`를 호출해 내려받는다. 처리 중 중복 클릭을 막고 완료·실패를 안내한다 |
| 화면 = CSV | 화면 API와 CSV가 같은 `OperationalStatisticsService`의 같은 필터·지표·분포 행을 쓴다. 숫자는 반올림 규칙까지 같다(비율 소수 4자리, 평균 소수 2자리; 화면 표시만 비율을 % 소수 1자리로 보인다) |

CSV 파일: 한 파일, 열 `section,key,value,demandCount,requestCount`, UTF-8 BOM, 선행 `= + - @`는 `'`를 붙여 수식 주입을 막는다. 구역은 `filter`(조건), `summary`(지표별 한 행, 분모 0 비율은 빈 셀), `region`·`careType`·`timeBucket`(분포, 키별 수요 수·요청 수) 순서다. 파일명은 `operational-statistics-yyyyMMdd.csv`(추출일, Asia/Seoul)이며 개인 정보·상세주소·계좌는 열에 없다. 추출 시각 스냅샷, 시트 분리, 합계 행은 구현하지 않았다(수요 수는 항목 합이 아니라 중복 제거 값이어서 합계 행이 전체 수요 수와 다를 수 있다).

---

## 1. 목적과 범위

| 포함 | 제외 |
| --- | --- |
| 관리자 통계 **화면**에 올릴 지표·필터·합계 표시 계약 후보 | 지표 산식 재정의 ([ICARE-44](operational-statistics.md) 소유) |
| **엑셀** 시트·열·합계·개인정보 출력 제한 | 집계 구현·통계 API·실시간 push |
| 지역·유형·시간대 수요, 취소/미이용 사유 뷰 연결 | 일반 회원에게 통계·엑셀 공개 |
| 화면합계 = 엑셀합계 정합 원칙 | SSO/운영 DB/브라우저 검수 완료 단정 |

---

## 2. 화면·엑셀이 참조하는 지표 맵

표시 후보만 연결한다. 산식·원천·미합의는 링크된 ICARE-44 절을 본다.

| 화면/엑셀 영역 | 연결 지표 (ICARE-44) | 비고 |
| --- | --- | --- |
| 수요 요약 | [§2.1 유효 수요·복수 자녀](operational-statistics.md#21-돌봄-수요care-demand-지표) | 수요 vs 요청 분리 원칙 유지 |
| **지역별 수요** | [지역별 수요 분포](operational-statistics.md#21-돌봄-수요care-demand-지표) | `regionCode`만. 상세주소 금지 |
| **돌봄 유형별 수요** | [돌봄 유형별 수요 분포](operational-statistics.md#21-돌봄-수요care-demand-지표) | 코드셋 정합 미합의는 44에 따름 |
| **시간대별 수요** | §2.1에 단독 행 없음 → **화면 차원 후보** | 희망 `careStartAt`/`careEndAt`(스냅샷) 시간대 버킷. 버킷 경계(예: 06–09, 09–12…)·KST 기준 **미합의**. 44 산식 확정 전 구현 금지 |
| 요청·승인·확정 | [§2.2](operational-statistics.md#22-매칭-요청match-request-지표)·[§2.3](operational-statistics.md#23-매칭-확정confirmation-및-매칭-성공률-지표) | 수요 기준 매칭률과 요청 기준 확정률 혼용 금지 |
| **취소 사유** | [§2.4 취소 사유별 분포](operational-statistics.md#24-취소-거절-기한-만료-및-노쇼cancellation--no-show-지표) | `cancelCause` 코드셋 **미합의** |
| **미이용 사유** | [§2.6 실적·이용](operational-statistics.md#26-돌봄-실적-및-이용-지표-icare-31-icare-32) + [satisfaction-reviews 미이용 코드](satisfaction-reviews.md#4-미합의-쟁점-및-공단-정책-협의-필요-항목) | `usageFlag=UNUSED`·`unusedReasonCode`. 코드셋·분모 **미합의** |
| 만족·바우처 | [§2.7](operational-statistics.md#27-만족도-및-후기review-지표-icare-35)·[§2.8](operational-statistics.md#28-바우처voucher-청구-및-집행-지표-후보-icare-3741) | 카드/집행률은 각 이슈 합의 후 |
| 당일 요약 카드 | [§3 실시간 모니터링](operational-statistics.md#3-실시간-운영-모니터링-지표-관리자-대시보드-요약-카드) | 엑셀 정기 추출과 동일 스냅샷인지 **미합의** |

---

## 3. 관리자 화면 계약 후보

### 3.1 진입·인가

- 경로: `/admin/statistics`(구현됨). 메뉴 라벨「운영 통계·엑셀」은 NavigationCatalog의 ADMIN 링크로 연결되었다.
- typed ADMIN·`Cache-Control: no-store`. 비ADMIN 403, 미인증 401/로그인.
- 집계 서비스 부재 시 503·불가 안내(다른 ADMIN 조회 화면 패턴과 동일 후보).

### 3.2 공통 필터 후보

| 필터 | 용도 | 미합의 |
| --- | --- | --- |
| 기간 From–To (KST 일자) | 모든 기간 지표 | 시작일 포함·종료일 포함/배타, 최대 기간 |
| 지역(`regionCode`) | 지역별 수요·돌보미 분포 | 시군구 vs 읍면동 단위 |
| 돌봄 유형 | 유형별 수요 | 코드 목록 |
| 시간대 버킷 | 시간대별 수요 | 버킷 정의·다중 구간 수요 배분(한 수요가 여러 버킷?) |
| 취소/미이용 사유 코드 | 사유 분포 드릴다운 | 표준 코드셋 |

필터 변경 시 화면 표·합계·(동일 조건) 엑셀이 **같은 질의 조건**을 쓰도록 한다.

### 3.3 표시 원칙

1. **수요 건수와 요청 건수 라벨 분리** — [ICARE-44 §1](operational-statistics.md#1-통계-산출-핵심-원칙).
2. 분모 0 → `0` 또는 `—`(데이터 없음) 중 하나로 UX 합의. 런타임 오류 금지.
3. 비율은 소수점 자릿수·반올림을 화면·엑셀 **동일** 규칙으로(자리수 자체는 미합의).
4. 원천 미확보 지표(직종 등)는 화면에서 “원천 미연결”로 두고 임의 수치를 채우지 않는다.

---

## 4. 엑셀 출력 계약 후보

### 4.1 파일·시트

- 형식: UTF-8 BOM·RFC 4180 CSV([file-transfer](file-transfer.md) 기준). xlsx·Apache POI는 사용하지 않는다. **대용량 정책·Bounded 한도는 구현 시** [file-transfer](file-transfer.md) 등과 합의.
- 시트(또는 파일) 후보: `수요_지역`, `수요_유형`, `수요_시간대`, `취소_사유`, `미이용_사유`, `요약_합계`.
- 파일명에 회원 실명·상세주소·계좌를 넣지 않는다. 기간·추출시각(KST)만.

### 4.2 열·행

- 그룹 키(지역코드, 유형코드, 시간대 버킷, 사유코드) + 건수 + (해당 시) 비율.
- **행 합계**와 **파일 하단/요약 시트의 총계**가 화면 동일 필터의 합계와 일치해야 한다(§5).
- 드릴다운으로 개별 `demandId`/`matchRequestId`를 넣을지는 **미합의**. 넣을 경우에도 개인 식별·민감 열은 §6 금지 목록을 적용한다.

---

## 5. 화면합계 = 엑셀합계

동일 ADMIN·동일 필터·동일 집계 기준(ICARE-44)에서:

1. 화면에 보이는 **소계·총계**와 엑셀 **동일 지표 총계**는 수치·건수가 같아야 한다.
2. 화면만 반올림하고 엑셀은 원시를 쓰거나, 반대로 어긋나게 하지 않는다. 반올림 규칙을 하나로 고정(합의 후).
3. 추출 시각이 다르면 실시간 카드(§3)는 달라질 수 있다. **기간 확정형 보고서**는 추출 시점 스냅샷을 파일 메타에 기록하고, 화면 “보고서 미리보기”가 있으면 같은 스냅샷 ID/시각을 공유하는 것이 후보이다.
4. 불일치 발견 시 배포·운영 기본값으로 숨기지 않고, 재추출·감사 절차는 후속 합의.

이 원칙은 구현 수용 기준 후보이며, 현재 코드로 검증된 사실이 아니다.

---

## 6. 개인정보 출력 제한

통계 화면·엑셀은 **집계·코드 단위**를 기본으로 한다. 다음을 출력·다운로드하지 않는다(금지 후보).

| 금지·제한 | 근거·연결 |
| --- | --- |
| 상세주소·주소 암호문·아이 민감 페이로드 | [ICARE-44 지역 지표](operational-statistics.md#21-돌봄-수요care-demand-지표) — `regionCode`만 |
| 계좌번호·예금주·증빙 원문 | [bank-accounts](bank-accounts.md) |
| 연락처·실명 전문·생년월일 원문 | 연령대 버킷만 후보. 원문 열 금지 |
| 후기 본문·내부 심사 사유 | [satisfaction-reviews](satisfaction-reviews.md)·심사 문서 |
| 탈퇴·동의 철회 회원의 재식별 가능 키 | [ICARE-44 §1.4](operational-statistics.md#1-통계-산출-핵심-원칙) |

허용 후보: 집계 건수/비율, `regionCode`, 돌봄유형 코드, 시간대 버킷 라벨, 취소·미이용 **사유 코드**, 비식별 감사 건수.

ADMIN이라도 통계 엑셀을 회원 명부·계좌 내보내기로 쓰지 않는다. 최소 건수 미만 셀 숨김(재식별 방지) 여부는 **미합의**.

---

## 7. 미합의 요약

1. 시간대 버킷 정의·다중 구간 배분.
2. 취소·미이용 사유 표준 코드셋과 화면/엑셀 라벨.
3. 개별 ID 드릴다운 허용 범위.
4. 소수점·비율 표시 자릿수(화면=엑셀 동일 전제하에 값만 합의).
5. 실시간 카드와 기간 보고서 엑셀의 스냅샷 공유 여부.
6. 저빈도 셀 억제(k-익명) 적용 여부.

---

## 8. 교차 문서 (읽기 전용)

| 문서 | 관계 |
| --- | --- |
| [operational-statistics.md](operational-statistics.md) | ICARE-44 지표·분모·원천. **미수정** |
| [satisfaction-reviews.md](satisfaction-reviews.md) | 미이용 사유·후기 원천 |
| [matching-policy-draft.md](matching-policy-draft.md) | 취소·AUTO_CANCEL 등 상태 정책 미합의 |
| [file-transfer.md](file-transfer.md) | 업로드/다운로드 보호(엑셀 구현 시) |
| [browser-verification.md](browser-verification.md) | 관리자 메뉴「운영 통계·엑셀」미구현 격리 |

---

## 9. 잔여·다음

1. ICARE-44: 지표·분모·코드셋 공단 합의.
2. ICARE-45 후속: 화면·엑셀 수용 기준 확정 후 TDD 구현(집계 API는 별도 합의).
3. 문서만으로 통계 화면·엑셀·집계 완료 처리하지 않는다.
