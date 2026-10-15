#!/usr/bin/env python3
"""ICARE-61 matching & usage flows seed script (AGY role).

Generates and progresses ~40-60 match requests across various lifecycle states:
- Matching requests (1-3 per demand, some reaching 3-request limit)
- Caregiver approve / decline
- Mutual confirmation (양측 확정)
- Approved but pending confirmation (showing confirm deadline)
- Confirmed then canceled (by user, by caregiver, by admin)
- Automatic cancellation execution (POST /api/admin/match-confirmations/process)
- Activity reports (ACTIVE / INACTIVE) and satisfaction reviews (scores 1-5, UNUSED)
- Statement mismatches (DISPUTED_ACTIVITY, DISPUTED_USAGE)
- Voucher claims for eligible users (single, bundled, user-cancelled)
- Admin voucher approvals, rejections, payouts (with difference & correction)
- Work notes (PUBLIC / INTERNAL) with 15-25 synthetic image attachments
- Next-day notice execution and manual reminders
- Demo notification dispatch processing

Idempotent: skips already processed records without creating duplicates.
"""
import argparse
import html
import json
from pathlib import Path
import os
import re
import shlex
import sys
import time
import uuid

import requests

BASE_URL = os.environ.get('GCARE_DEMO_BASE_URL', 'http://127.0.0.1:18080/gcare').rstrip('/')
STAGE_ENV = Path.home() / '.config/gcare/stage-app.env'
CG_ENV = Path.home() / '.config/gcare/demo-caregivers.env'
USER_ENV = Path.home() / '.config/gcare/demo-users.env'
ASSETS_DIR = Path.home() / '.local/share/gcare-demo-assets/flows'


def load_env(path):
    p = Path(path)
    if not p.exists():
        return {}
    values = {}
    for line in p.read_text().splitlines():
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        key, value = line.removeprefix('export ').split('=', 1)
        values[key.strip()] = shlex.split(value)[0] if value.strip() else ''
    return values


class Client:
    """HTTP client maintaining session cookies and CSRF protection headers."""
    def __init__(self, login_id, password):
        self.login_id = login_id
        self.session = requests.Session()
        # 1. Fetch login form CSRF
        page = self.session.get(f"{BASE_URL}/login", timeout=30)
        m = re.search(r'name="_csrf"[^>]*value="([^"]+)"', page.text)
        assert m, f"Login CSRF missing for {login_id}"
        login_csrf = html.unescape(m.group(1))

        # 2. Form login
        resp = self.session.post(
            f"{BASE_URL}/login",
            data={'loginId': login_id, 'password': password, '_csrf': login_csrf},
            timeout=30,
            allow_redirects=True,
        )
        assert '/login?error' not in resp.url and resp.status_code == 200, f"Login failed for {login_id}"

        # 3. Fetch session meta CSRF
        acct = self.session.get(f"{BASE_URL}/account", timeout=30)
        tok_m = re.search(r'<meta name="csrf-token" content="([^"]+)"', acct.text)
        hdr_m = re.search(r'<meta name="csrf-header" content="([^"]+)"', acct.text)
        assert tok_m and hdr_m, f"Session CSRF missing for {login_id}"
        self.csrf_header = html.unescape(hdr_m.group(1))
        self.csrf_token = html.unescape(tok_m.group(1))
        self.session.headers.update({
            self.csrf_header: self.csrf_token,
            'Accept': 'application/json',
        })

    def request(self, method, path, **kwargs):
        url = f"{BASE_URL}{path}"
        headers = kwargs.pop('headers', {})
        # ensure CSRF is present
        headers.setdefault(self.csrf_header, self.csrf_token)
        return self.session.request(method, url, headers=headers, timeout=60, **kwargs)

    def get(self, path, **kwargs):
        return self.request('GET', path, **kwargs)

    def post(self, path, json_data=None, **kwargs):
        return self.request('POST', path, json=json_data, **kwargs)

    def put(self, path, json_data=None, **kwargs):
        return self.request('PUT', path, json=json_data, **kwargs)


def generate_uuid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"gcare-demo-flows-v1/{name}"))


def run_flows():
    print(f"Connecting to {BASE_URL}...")
    stage_cfg = load_env(STAGE_ENV)
    cg_cfg = load_env(CG_ENV)
    user_cfg = load_env(USER_ENV)

    admin_pw = stage_cfg.get('GCARE_ADMIN_PASSWORD')
    if not admin_pw:
        print("ERROR: GCARE_ADMIN_PASSWORD missing in stage-app.env", file=sys.stderr)
        return

    admin = Client('stage-admin', admin_pw)
    print("Logged in as stage-admin.")

    # Check available demo caregivers
    cg_passwords = {}
    for k, v in cg_cfg.items():
        if k.startswith('demo-cg-'):
            cg_passwords[k] = v
        elif k.endswith('_PASSWORD'):
            num = k.removeprefix('DEMO_CG_').removesuffix('_PASSWORD')
            login_id = f"demo-cg-{num.lower()}"
            cg_passwords[login_id] = v
    print(f"Loaded {len(cg_passwords)} caregiver credentials.")

    # Check available demo users
    user_passwords = {}
    for k, v in user_cfg.items():
        if k.startswith('demo-user-'):
            user_passwords[k] = v
        elif k.endswith('_PASSWORD'):
            num = k.removeprefix('DEMO_USER_').removesuffix('_PASSWORD')
            login_id = f"demo-user-{num.lower()}"
            user_passwords[login_id] = v
    print(f"Loaded {len(user_passwords)} user credentials.")

    if not user_passwords:
        print("WARNING: demo-users.env has no users yet. Waiting for Cursor to complete user fixtures.")
        return

    # Cache user & caregiver sessions
    user_clients = {}
    for u_id, u_pw in user_passwords.items():
        try:
            user_clients[u_id] = Client(u_id, u_pw)
        except Exception as e:
            print(f"Could not login user {u_id}: {e}")

    cg_clients = {}
    for c_id, c_pw in cg_passwords.items():
        try:
            cg_clients[c_id] = Client(c_id, c_pw)
        except Exception as e:
            print(f"Could not login caregiver {c_id}: {e}")

    # Discover published searchable caregivers
    search_resp = list(user_clients.values())[0].get('/api/caregivers?size=100').json()
    searchable_cgs = [item['caregiverId'] for item in search_resp.get('items', [])]
    print(f"Searchable caregivers ({len(searchable_cgs)}): {searchable_cgs}")

    # Discover demands per user
    user_demands = []
    for u_id, client in user_clients.items():
        demands_resp = client.get('/api/care-demands').json()
        demand_items = demands_resp if isinstance(demands_resp, list) else demands_resp.get('items', [])
        for d in demand_items:
            d_id = d['demandId']
            snaps_resp = client.get(f"/api/care-demands/{d_id}/snapshots?size=20").json()
            snaps = snaps_resp.get('items', [])
            if snaps:
                user_demands.append({
                    'userId': u_id,
                    'client': client,
                    'demandId': d_id,
                    'snapshot': snaps[0],  # latest snapshot
                })
    print(f"Total user care demands with snapshots: {len(user_demands)}")

    # Check existing match requests
    admin_matches_resp = admin.get('/api/admin/match-requests?size=100').json()
    existing_matches = admin_matches_resp.get('items', [])
    print(f"Existing match requests in DB: {len(existing_matches)}")
    existing_by_snap_cg = {(m['demandSnapshotId'], m['caregiverId']): m for m in existing_matches}

    # Match Creation Strategy:
    # We want ~50 matches in varied states across demands and caregivers.
    created_matches = []
    now_ms = int(time.time() * 1000)

    # Prepare available image assets for work-note attachments
    image_files = sorted([f.name for f in ASSETS_DIR.glob('*') if f.is_file()])
    print(f"Available attachment assets: {len(image_files)} files in {ASSETS_DIR}")
    asset_idx = 0

    def next_asset():
        nonlocal asset_idx
        if not image_files:
            return None
        fn = image_files[asset_idx % len(image_files)]
        asset_idx += 1
        return ASSETS_DIR / fn

    # Loop over demands and assign 1~3 caregivers
    demand_req_counts = {}
    req_index = 0

    for d_idx, d_info in enumerate(user_demands):
        snap = d_info['snapshot']
        snap_id = snap['demandSnapshotId']
        u_client = d_info['client']
        u_id = d_info['userId']

        # Determine how many requests for this demand (1, 2, or 3)
        # Make some reach the 3-limit!
        if d_idx % 4 == 0:
            target_cg_count = 3  # reaches 3-limit!
        elif d_idx % 4 in (1, 2):
            target_cg_count = 2
        else:
            target_cg_count = 1

        chosen_cgs = []
        for i in range(target_cg_count):
            cg_id = searchable_cgs[(req_index + i) % len(searchable_cgs)]
            if cg_id not in chosen_cgs:
                chosen_cgs.append(cg_id)
        req_index += target_cg_count

        for cg_idx, cg_id in enumerate(chosen_cgs):
            key = (snap_id, cg_id)
            if key in existing_by_snap_cg:
                created_matches.append({
                    'match': existing_by_snap_cg[key],
                    'user': u_client,
                    'userId': u_id,
                    'caregiverId': cg_id,
                    'snapshot': snap,
                })
                continue

            # Create match request
            payload = {
                'demandSnapshotId': snap_id,
                'caregiverId': cg_id,
                'note': {
                    'body': f"돌보미님 안녕하세요. 등록해주신 프로필을 보고 돌봄을 요청드립니다. (수요 {snap_id[:8]}, 데모)",
                    'visibility': 'PUBLIC',
                },
            }
            res = u_client.post('/api/match-requests', json_data=payload)
            if res.status_code == 201:
                match_data = res.json()
                created_matches.append({
                    'match': match_data,
                    'user': u_client,
                    'userId': u_id,
                    'caregiverId': cg_id,
                    'snapshot': snap,
                })
                existing_by_snap_cg[key] = match_data
            else:
                print(f"Request failed for {u_id} -> {cg_id}: {res.status_code} {res.text}")

    print(f"Total matches tracked: {len(created_matches)}")

    # State Transitions Allocation
    # Plan ~50 matches:
    # 1. DECLINED: ~3
    # 2. OPEN REQUESTED (no decision): ~4
    # 3. APPROVED PENDING CONFIRMATION: ~4
    # 4. CONFIRMED THEN CANCELLED (User, Caregiver, Admin): ~6
    # 5. CONFIRMED FUTURE: ~6
    # 6. CONFIRMED PAST (Activity Reports, Reviews, Disputed, Voucher Claims): ~28-32

    declined_count = 0
    open_requested_count = 0
    approved_pending_count = 0
    confirmed_cancelled_count = 0
    past_confirmed_matches = []
    voucher_claim_matches = []

    for idx, item in enumerate(created_matches):
        m = item['match']
        m_id = m['matchRequestId']
        cg_id = item['caregiverId']
        u_client = item['user']
        u_id = item['userId']
        cg_client = cg_clients.get(cg_id)
        if not cg_client:
            continue

        curr_status = m.get('status', 'REQUESTED')
        care_start = m.get('careStartAt', 0)
        care_end = m.get('careEndAt', 0)
        is_past = care_end < now_ms

        # Target classification
        if idx % 15 == 1 and declined_count < 3 and curr_status == 'REQUESTED':
            # Caregiver Declines
            res = cg_client.post(f"/api/caregiver/match-requests/{m_id}/decline", json_data={
                'note': {'body': '해당 일정에 다른 선약이 있어 아쉽게도 수락하지 못합니다.(데모)', 'visibility': 'PUBLIC'}
            })
            if res.status_code == 200:
                declined_count += 1
                m['status'] = 'CANCELLED'
            continue

        if idx % 15 == 2 and open_requested_count < 4 and curr_status == 'REQUESTED':
            # Leave as REQUESTED
            open_requested_count += 1
            continue

        # Otherwise approve
        if curr_status == 'REQUESTED':
            res = cg_client.post(f"/api/caregiver/match-requests/{m_id}/approve", json_data={
                'note': {'body': '요청해주신 돌봄 일정을 확인하였으며 정성껏 돌보겠습니다.(데모)', 'visibility': 'PUBLIC'}
            })
            if res.status_code == 200:
                curr_status = 'APPROVED'
                m['status'] = 'APPROVED'

        if idx % 15 == 3 and approved_pending_count < 4 and curr_status == 'APPROVED':
            # Leave as APPROVED but not confirmed (shows confirm deadline)
            approved_pending_count += 1
            continue

        # Progress to CONFIRMED
        if curr_status == 'APPROVED':
            # User confirms
            u_client.post(f"/api/match-requests/{m_id}/confirm", json_data={
                'note': {'body': '이용자 최종 확정합니다.(데모)', 'visibility': 'PUBLIC'}
            })
            # Caregiver confirms
            res = cg_client.post(f"/api/caregiver/match-requests/{m_id}/confirm", json_data={
                'note': {'body': '돌보미 최종 확정합니다.(데모)', 'visibility': 'PUBLIC'}
            })
            if res.status_code == 200:
                curr_status = 'CONFIRMED'
                m['status'] = 'CONFIRMED'

        # If CONFIRMED and not past, can test cancellations
        if curr_status == 'CONFIRMED' and not is_past and confirmed_cancelled_count < 6:
            if confirmed_cancelled_count % 3 == 0:
                # User confirmed cancel
                res = u_client.post(f"/api/match-requests/{m_id}/confirmed-cancel", json_data={
                    'reason': '가족 일정 변경으로 인한 부득이한 취소(데모)',
                    'note': {'body': '급한 가족 행사로 인해 돌봄을 취소합니다.(데모)', 'visibility': 'PUBLIC'},
                })
                if res.status_code == 200:
                    confirmed_cancelled_count += 1
                    m['status'] = 'CANCELLED'
                    continue
            elif confirmed_cancelled_count % 3 == 1:
                # Caregiver confirmed cancel
                res = cg_client.post(f"/api/caregiver/match-requests/{m_id}/confirmed-cancel", json_data={
                    'reason': '돌보미 개인 건강 사정으로 취소(데모)',
                    'note': {'body': '갑작스런 감기 몸살로 일정을 취소하게 되어 죄송합니다.(데모)', 'visibility': 'PUBLIC'},
                })
                if res.status_code == 200:
                    confirmed_cancelled_count += 1
                    m['status'] = 'CANCELLED'
                    continue
            elif confirmed_cancelled_count % 3 == 2:
                # Admin cancel
                res = admin.post(f"/api/admin/match-requests/{m_id}/cancel", json_data={
                    'reason': '관리자 중재 및 일정 정정에 따른 직권 취소(데모)',
                    'note': {'body': '양측 협의에 따른 관리자 일정 정리(데모)', 'visibility': 'INTERNAL'},
                })
                if res.status_code == 200:
                    confirmed_cancelled_count += 1
                    m['status'] = 'CANCELLED'
                    continue

        if curr_status == 'CONFIRMED' and is_past:
            past_confirmed_matches.append(item)

    print(f"Categorized matches: Declined={declined_count}, OpenRequested={open_requested_count}, "
          f"ApprovedPending={approved_pending_count}, ConfirmedCancelled={confirmed_cancelled_count}, "
          f"PastConfirmed={len(past_confirmed_matches)}")

    # Run auto-cancellation process for expired approvals
    admin_proc_resp = admin.post('/api/admin/match-confirmations/process')
    if admin_proc_resp.status_code == 200:
        print(f"Match confirmations process: {admin_proc_resp.json()}")

    # Activity Reports and Satisfaction Reviews on Past Confirmed Matches
    print(f"Processing Activity Reports & Reviews for {len(past_confirmed_matches)} past confirmed matches...")
    for idx, item in enumerate(past_confirmed_matches):
        m = item['match']
        m_id = m['matchRequestId']
        cg_id = item['caregiverId']
        u_client = item['user']
        cg_client = cg_clients.get(cg_id)
        if not cg_client:
            continue

        # Sub-distribution:
        # Case 1: MATCH_COMPLETED (ACTIVE & USED, score 1-5) -> idx % 7 in (0, 1, 2)
        # Case 2: DISPUTED_USAGE (INACTIVE vs USED) -> idx % 7 == 3
        # Case 3: DISPUTED_ACTIVITY (ACTIVE vs UNUSED) -> idx % 7 == 4
        # Case 4: MATCH_UNUSED (INACTIVE vs UNUSED) -> idx % 7 == 5
        # Case 5: Partial missing (CAREGIVER_PENDING or USER_PENDING) -> idx % 7 == 6

        cat = idx % 7
        score = (idx % 5) + 1  # 1 to 5 distribution!

        if cat in (0, 1, 2):
            # Normal completion
            cg_client.post(f"/api/caregiver/match-requests/{m_id}/activity-report", json_data={
                'activityFlag': 'ACTIVE',
            })
            rev_res = u_client.post(f"/api/user/match-requests/{m_id}/satisfaction-review", json_data={
                'usageFlag': 'USED',
                'score': score,
                'reviewText': f"돌봄 활동을 꼼꼼하게 잘 진행해 주셨습니다. 만족도 평점 {score}점 드립니다.(데모)",
            })
            if rev_res.status_code == 201 and rev_res.json().get('voucherClaimEligible'):
                voucher_claim_matches.append((u_client, m_id))

        elif cat == 3:
            # DISPUTED_USAGE: Caregiver INACTIVE, User USED
            cg_client.post(f"/api/caregiver/match-requests/{m_id}/activity-report", json_data={
                'activityFlag': 'INACTIVE',
                'inactiveReasonCode': 'USER_NO_SHOW',
            })
            u_client.post(f"/api/user/match-requests/{m_id}/satisfaction-review", json_data={
                'usageFlag': 'USED',
                'score': 2,
                'reviewText': "정상적으로 아동을 인계하였는데 미활동으로 기록되어 확인 요청드립니다.(데모)",
            })

        elif cat == 4:
            # DISPUTED_ACTIVITY: Caregiver ACTIVE, User UNUSED
            cg_client.post(f"/api/caregiver/match-requests/{m_id}/activity-report", json_data={
                'activityFlag': 'ACTIVE',
            })
            u_client.post(f"/api/user/match-requests/{m_id}/satisfaction-review", json_data={
                'usageFlag': 'UNUSED',
                'unusedReasonCode': 'CAREGIVER_NO_SHOW',
                'reviewText': "약속된 시간에 돌보미 선생님이 방문하지 않으셨습니다.(데모)",
            })

        elif cat == 5:
            # MATCH_UNUSED: agreed unused
            cg_client.post(f"/api/caregiver/match-requests/{m_id}/activity-report", json_data={
                'activityFlag': 'INACTIVE',
                'inactiveReasonCode': 'WEATHER_DISASTER',
            })
            u_client.post(f"/api/user/match-requests/{m_id}/satisfaction-review", json_data={
                'usageFlag': 'UNUSED',
                'unusedReasonCode': 'MUTUAL_CANCEL',
                'reviewText': "기상 악화로 인해 상호 합의 하에 취소하였습니다.(데모)",
            })

        elif cat == 6:
            # Pending one side
            if idx % 2 == 0:
                # Caregiver pending (only user review)
                u_client.post(f"/api/user/match-requests/{m_id}/satisfaction-review", json_data={
                    'usageFlag': 'USED',
                    'score': 4,
                    'reviewText': "돌봄 활동 유익했습니다. 돌보미님 실적 입력 기다립니다.(데모)",
                })
            else:
                # User pending (only caregiver report)
                cg_client.post(f"/api/caregiver/match-requests/{m_id}/activity-report", json_data={
                    'activityFlag': 'ACTIVE',
                })

    # Work Notes and 15-25 Attachments
    print("Appending work notes and uploading 15-25 synthetic attachments...")
    uploaded_count = 0
    for idx, item in enumerate(created_matches):
        if uploaded_count >= 20:
            break
        m_id = item['match']['matchRequestId']
        u_client = item['user']
        cg_id = item['caregiverId']
        cg_client = cg_clients.get(cg_id)

        # Append a note
        note_key = generate_uuid(f"note-{m_id}-{idx}")
        author_client = cg_client if idx % 2 == 0 and cg_client else u_client
        vis = 'PUBLIC' if idx % 2 == 0 else 'INTERNAL'
        body = f"돌봄 활동 세부 기록표 및 간식 지출 증빙 메모입니다. (데모 매칭 {m_id[:8]})"

        note_res = author_client.post(
            "/api/work-notes",
            json_data={
                'subjectType': 'MATCH_REQUEST',
                'subjectId': m_id,
                'stage': 'NOTE',
                'visibility': vis,
                'body': body,
            },
            headers={'Idempotency-Key': note_key},
        )
        if note_res.status_code in (200, 201):
            note_id = note_res.json().get('noteId')
            # Upload 1 or 2 attachments to this note
            for _ in range(1 if idx % 3 == 0 else 2):
                if uploaded_count >= 20:
                    break
                asset_path = next_asset()
                if not asset_path:
                    break
                att_key = generate_uuid(f"att-{note_id}-{uploaded_count}")
                with open(asset_path, 'rb') as f:
                    mime = 'application/pdf' if asset_path.suffix == '.pdf' else 'image/png' if asset_path.suffix == '.png' else 'image/jpeg'
                    files = {'file': (asset_path.name, f, mime)}
                    att_res = author_client.post(
                        f"/api/work-notes/{note_id}/attachments",
                        files=files,
                        headers={'Idempotency-Key': att_key},
                    )
                    if att_res.status_code in (200, 201):
                        att_data = att_res.json()
                        att_id = att_data.get('attachmentId')
                        uploaded_count += 1
                        # Verify thumbnail/content access
                        thumb = author_client.get(f"/api/work-notes/{note_id}/attachments/{att_id}/content?variant=thumbnail")
                        print(f"Uploaded attachment {asset_path.name} to note {note_id[:8]}: {att_data.get('scanStatus')}, thumb status: {thumb.status_code}")

    # Voucher Claims Processing
    print("Processing voucher claims...")
    # Group claimable by user
    claims_by_user = {}
    for u_client, m_id in voucher_claim_matches:
        claims_by_user.setdefault(u_client, []).append(m_id)

    created_claim_ids = []
    for u_client, match_ids in claims_by_user.items():
        if not match_ids:
            continue
        # Check claimable endpoint
        claimable_res = u_client.get("/api/user/voucher-claims/claimable").json()
        available_ids = [it['matchRequestId'] for it in claimable_res.get('items', [])]
        valid_ids = [mid for mid in match_ids if mid in available_ids]
        if not valid_ids:
            continue

        # 1. Single claim
        single_id = valid_ids[:1]
        c_key1 = generate_uuid(f"claim-single-{single_id[0]}")
        c1_res = u_client.post(
            "/api/user/voucher-claims",
            json_data={
                'matchRequestIds': single_id,
                'note': {'body': '바우처 단건 지원금 청구(데모)', 'visibility': 'PUBLIC'},
            },
            headers={'Idempotency-Key': c_key1},
        )
        if c1_res.status_code in (200, 201):
            c1_id = c1_res.json().get('claimId')
            created_claim_ids.append((u_client, c1_id))

        # 2. Bundled claim (if at least 2 remaining)
        bundle_ids = valid_ids[1:3]
        if len(bundle_ids) >= 2:
            c_key2 = generate_uuid(f"claim-bundle-{bundle_ids[0]}")
            c2_res = u_client.post(
                "/api/user/voucher-claims",
                json_data={
                    'matchRequestIds': bundle_ids,
                    'note': {'body': '바우처 묶음 다건 지원금 청구(데모)', 'visibility': 'PUBLIC'},
                },
                headers={'Idempotency-Key': c_key2},
            )
            if c2_res.status_code in (200, 201):
                c2_id = c2_res.json().get('claimId')
                created_claim_ids.append((u_client, c2_id))

    print(f"Created {len(created_claim_ids)} voucher claims.")

    # Voucher Administrative Processing (Approve, Reject, Payout with difference & correction, Cancel)
    for c_idx, (u_client, claim_id) in enumerate(created_claim_ids):
        if c_idx == 0:
            # User cancels
            res = u_client.post(f"/api/user/voucher-claims/{claim_id}/cancel")
            print(f"Claim {claim_id[:8]} user-cancelled: {res.status_code}")
        elif c_idx == 1:
            # Admin rejects
            res = admin.post(f"/api/admin/voucher-claims/{claim_id}/reject", json_data={
                'reason': '첨부된 계좌사본 식별 불가 및 서류 미비(데모)',
                'note': {'body': '서류 보완 후 재청구 바랍니다.(데모)', 'visibility': 'PUBLIC'},
            })
            print(f"Claim {claim_id[:8]} admin-rejected: {res.status_code}")
        elif c_idx == 2:
            # Admin approves only (remains APPROVED)
            res = admin.post(f"/api/admin/voucher-claims/{claim_id}/approve", json_data={
                'note': {'body': '적격 심사 완료 및 승인(데모)', 'visibility': 'INTERNAL'},
            })
            print(f"Claim {claim_id[:8]} admin-approved: {res.status_code}")
        else:
            # Admin approves then records payout
            admin.post(f"/api/admin/voucher-claims/{claim_id}/approve")
            detail = admin.get(f"/api/admin/voucher-claims/{claim_id}").json()
            tot = detail.get('totalAmount', 20000)

            if c_idx % 2 == 0:
                # Standard exact payout
                p_key = generate_uuid(f"payout-{claim_id}")
                p_res = admin.post(
                    f"/api/admin/voucher-claims/{claim_id}/payouts",
                    json_data={
                        'paidOn': '2026-10-14',
                        'amount': tot,
                        'transferReference': f"PAY-{claim_id[:6]}",
                    },
                    headers={'Idempotency-Key': p_key},
                )
                print(f"Claim {claim_id[:8]} paid standard {tot:,}원: {p_res.status_code}")
            else:
                # Payout with difference and secondary correction
                diff_amount = max(0, tot - 5000)
                p_key1 = generate_uuid(f"payout-diff-{claim_id}")
                p_res1 = admin.post(
                    f"/api/admin/voucher-claims/{claim_id}/payouts",
                    json_data={
                        'paidOn': '2026-10-14',
                        'amount': diff_amount,
                        'transferReference': f"PAY-DIFF-{claim_id[:6]}",
                        'differenceReason': '지자체 바우처 보조금 공제 정산(데모)',
                    },
                    headers={'Idempotency-Key': p_key1},
                )
                print(f"Claim {claim_id[:8]} paid with diff {diff_amount:,}원: {p_res1.status_code}")
                # Secondary correction payout
                p_key2 = generate_uuid(f"payout-corr-{claim_id}")
                p_res2 = admin.post(
                    f"/api/admin/voucher-claims/{claim_id}/payouts",
                    json_data={
                        'paidOn': '2026-10-15',
                        'amount': tot,
                        'transferReference': f"PAY-CORR-{claim_id[:6]}",
                        'differenceReason': '공제 오류 정정 및 전액 재정산(데모)',
                    },
                    headers={'Idempotency-Key': p_key2},
                )
                print(f"Claim {claim_id[:8]} payout corrected to {tot:,}원: {p_res2.status_code}")

    # Next-Day Notices and Manual Reminders
    print("Executing next-day notice process and manual reminders...")
    nd_proc = admin.post('/api/admin/next-day-notices/process?date=2026-10-15')
    print(f"Next-day notice process: {nd_proc.status_code} {nd_proc.json() if nd_proc.status_code == 200 else nd_proc.text}")

    # Manual reminder for past confirmed matches
    unregistered_past_ids = [
        item['match']['matchRequestId']
        for idx, item in enumerate(past_confirmed_matches)
        if idx % 7 in (5, 6)
    ]
    if unregistered_past_ids:
        rem_res = admin.post('/api/admin/next-day-notices/reminders', json_data={'matchRequestIds': unregistered_past_ids[:10]})
        print(f"Next-day manual reminders ({len(unregistered_past_ids[:10])} IDs): {rem_res.status_code}")

    # Process all pending Notification Dispatches
    print("Processing notification dispatches via demo sender...")
    for _ in range(5):
        disp_res = admin.post('/api/admin/notification-dispatches/process-due?limit=100')
        if disp_res.status_code == 200:
            summary = disp_res.json()
            print(f"Dispatches processed batch: {summary}")
            if summary.get('claimed', 0) == 0:
                break
        else:
            print(f"Dispatch process-due failed: {disp_res.status_code}")
            break

    # Final Verification
    print("\n--- Final Verification ---")
    stats_summary = admin.get('/api/admin/statistics/summary').json()
    print("Admin Statistics Summary:", json.dumps(stats_summary.get('metrics', {}), indent=2, ensure_ascii=False))

    act_reviews = admin.get('/api/admin/activity-reviews?size=10').json()
    print(f"Admin Activity Reviews (total {act_reviews.get('total', 0)}): first {len(act_reviews.get('items', []))} items")

    v_claims = admin.get('/api/admin/voucher-claims?size=10').json()
    print(f"Admin Voucher Claims (total {v_claims.get('total', 0)}): summary = {v_claims.get('summary')}")

    disp_stats = admin.get('/api/admin/notification-dispatches/stats').json()
    print(f"Notification Dispatches Stats: total={disp_stats.get('total')}, byStatus={disp_stats.get('byStatus')}")
    print("\nFlows seeding completed successfully.")


if __name__ == '__main__':
    run_flows()
