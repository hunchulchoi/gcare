# ICARE-61 매칭·이용 흐름 데모 데이터 (AGY)

이 문서는 매칭 생성부터 확정, 활동 실적, 만족도 후기, 바우처 청구·정산, 업무 메모 첨부, 알림 발송까지 매칭·이용 라이프사이클 데모 데이터를 생성하고 검증하는 스크립트에 대한 안내서다.

소유 범위: `tools/demo-seed/flows.*`, `tools/demo-seed/README-flows.md`. 앱 코드(`src/`) 및 타 에이전트 소유 파일(`caregivers.*`, `users.*`)은 수정하지 않는다.

---

## 1. 실행 환경 및 사전 준비

- 대상 서버: `http://127.0.0.1:18080/gcare` (로컬 Tomcat 9 + ClamAV + PostgreSQL 스테이지 DB)
- 사전 조건:
  - 선행 에이전트(Codex: `demo-cg-*`, Cursor: `demo-user-*`)가 계정, 프로필, 돌봄 수요 데이터를 사전 생성 완료해야 한다.
  - 자격증명 파일:
    - 관리자: `~/.config/gcare/stage-app.env` (`GCARE_ADMIN_PASSWORD`)
    - 돌보미: `~/.config/gcare/demo-caregivers.env`
    - 이용자: `~/.config/gcare/demo-users.env`
  - 비밀값은 저장소 밖 파일(권한 `600`)에서 읽기만 하며, 화면·로그·저장소에 노출하지 않는다.

---

## 2. 생성 스크립트 구성

| 파일 | 역할 |
| --- | --- |
| `tools/demo-seed/flows_images.py` | 업무 메모 첨부용 합성 이미지/문서 20장(PNG 11, JPEG 6, PDF 3) 생성 (`~/.local/share/gcare-demo-assets/flows/`에 저장) |
| `tools/demo-seed/flows.py` | 매칭 요청, 승인/거절, 확정, 취소, 실적/후기, 바우처 청구/지급, 메모/첨부, 알림 발송 등 전 흐름 자동화 |
| `tools/demo-seed/flows.test.py` | 스크립트 오프라인 단위 테스트 (UUID 결정성, 합성 자산 규격 검증) |
| `tools/demo-seed/README-flows.md` | 본 실행 및 검증 가이드 |

---

## 3. 실행 방법

```sh
# 0. 의존성: 시스템 Python에는 없으므로 가상환경에 설치한다(2026-10-15 조정 담당 확인)
# python3 -m venv /tmp/gcare-flows-venv && /tmp/gcare-flows-venv/bin/pip install requests pillow pymupdf
# 이후 python3 대신 /tmp/gcare-flows-venv/bin/python 으로 실행한다.

# 1. 합성 이미지 및 문서 생성 (20장)
python3 tools/demo-seed/flows_images.py

# 2. 오프라인 단위 테스트 검증
python3 tools/demo-seed/flows.test.py

# 3. 매칭 및 이용 흐름 데모 데이터 생성 실행
python3 tools/demo-seed/flows.py
```

스크립트는 멱등적(Idempotent)으로 동작하므로 반복 실행해도 동일한 매칭이 중복 생성되지 않는다.

---

## 4. 데이터 구성 및 상태 다양성 (약 40~60건)

| 상태 및 시나리오 | 목표 건수 | 설명 및 API 엔드포인트 |
| --- | --- | --- |
| **요청 대기 (REQUESTED)** | ~3~5건 | 수요당 1~3명 요청, 일부 3명 슬롯 상한 도달 |
| **돌보미 거절 (DECLINED)** | ~3건 | 돌보미 거절 (`POST /api/caregiver/match-requests/{id}/decline`) |
| **승인 후 미확정 (APPROVED)** | ~4건 | 돌보미 승인 후 확정 대기 중 (`confirmDeadlineAt` 마감 시각 표기) |
| **확정 후 취소 (CANCELLED)** | ~6건 | 이용자 취소(`USER_CONFIRMED_CANCEL`), 돌보미 취소(`CAREGIVER_CONFIRMED_CANCEL`), 관리자 직권취소(`ADMIN_CORRECTION`) |
| **자동 취소 (AUTO_CANCEL)** | ~2건 | 마감 기한 도과 건에 대해 관리자 자동 취소 배치 실행 (`POST /api/admin/match-confirmations/process`) |
| **미래 확정 (CONFIRMED)** | ~6건 | 향후 돌봄 예정 건 양측 확정 완료 |
| **과거 완료 (CONFIRMED - ACTIVE & USED)** | ~15건 | 활동 실적 ACTIVE + 이용 후기 USED (점수 1~5점 고른 분포, 바우처 청구 대상) |
| **진술 불일치 - 활동 다툼 (DISPUTED_ACTIVITY)** | ~3건 | 돌보미 ACTIVE vs 이용자 UNUSED (`CAREGIVER_NO_SHOW` 등) |
| **진술 불일치 - 이용 다툼 (DISPUTED_USAGE)** | ~3건 | 돌보미 INACTIVE (`USER_NO_SHOW`) vs 이용자 USED |
| **상호 미이용 (MATCH_UNUSED)** | ~2건 | 기상악화/질병으로 인한 상호 미이용 합의 (INACTIVE & UNUSED) |
| **한쪽 미등록 (PENDING)** | ~4건 | 돌보미 실적 미등록(`CAREGIVER_PENDING`) 또는 이용자 후기 미등록(`USER_PENDING`) |

---

## 5. 바우처 청구 및 정산 흐름

- **지원 대상자 청구**: 후기가 완료된 과거 이용 건 대상
  - 단건 청구 (`POST /api/user/voucher-claims`)
  - 다건 묶음 청구 (2~3건 동시 청구)
  - 이용자 자진 취소 건 (`POST /api/user/voucher-claims/{claimId}/cancel`)
- **관리자 처리**:
  - 관리자 승인 (`POST /api/admin/voucher-claims/{claimId}/approve`)
  - 관리자 반려 (`POST /api/admin/voucher-claims/{claimId}/reject`, 사유 기록)
  - 지급 기록 (`POST /api/admin/voucher-claims/{claimId}/payouts`)
    - 전액 지급 기록
    - 차액 지급 기록 (지원금 공제 사유 `differenceReason` 기재)
    - 지급액 정정 기록 (동일 청구에 2회차 정정 payout 추가)

---

## 6. 업무 메모 및 합성 이미지 첨부 (15~25장)

- **규격**:
  - 크기: 800~2000px, PNG 11장, JPEG 6장, PDF 3장 (총 20장)
  - 워터마크: `데모 견본 · 실제 효력 없음` 굵은 글씨 중앙 배치
  - 사람 얼굴 사진, 실존 기관 로고 및 실제 서식 복제 일체 배제
- **종류**:
  - 돌봄 활동 확인표 (주간/방과후 활동 타임테이블 및 서명란)
  - 간이 영수증 (문구점, 과일가게 등 활동비 지출 증빙)
  - 돌봄 활동 일러스트 (놀이 공간 구성 및 교구 배치 그래픽)
- **첨부 및 검사**:
  - `POST /api/work-notes/{noteId}/attachments`로 업로드
  - ClamAV 실시간 바이러스 검사 통과 (`status: CLEAN`)
  - 썸네일 파생본 및 표시본 생성 확인 (`?variant=thumbnail`)

---

## 7. 알림 및 운영 통계 검증

1. **익일 안내 및 독려**:
   - `POST /api/admin/next-day-notices/process?date=...`
   - `POST /api/admin/next-day-notices/reminders` (과거 미등록 매칭 수동 독려)
2. **알림 발송 처리**:
   - `POST /api/admin/notification-dispatches/process-due?limit=100` 반복 호출로 대기 중인 데모 알림 일괄 발송 완료 (`DEMO_SENT`)
3. **관리자 화면 지표 확인**:
   - `/admin/statistics`: 수요·요청·승인·확정 건수, 승인율, 확정율, 만족도 평균, 바우처 청구/지급액
   - `/admin/activity-reviews`: 전체 매칭 실적/후기 등록 현황 및 진술 불일치(Mismatch) 플래그 표시
   - `/admin/voucher-claims`: 청구 현황 요약 및 지급 내역
   - `/admin/notification-dispatches`: 발송 이력 및 성공 통계
