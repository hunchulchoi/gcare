#!/usr/bin/env python3
"""ICARE-61 caregiver fixtures. Only local account registration uses SQL."""
import argparse
import datetime as dt
import hashlib
import html
import json
import mimetypes
import os
from pathlib import Path
import re
import secrets
import shlex
import sys
import uuid

import requests

ROOT = Path(__file__).resolve().parents[2]
PASSWORDS = Path.home() / '.config/gcare/demo-caregivers.env'
ASSETS = Path.home() / '.local/share/gcare-demo-assets/caregivers'
BASE = os.environ.get('GCARE_DEMO_BASE_URL', 'http://127.0.0.1:18080/gcare').rstrip('/')
REGIONS = ['SEOUL-GN', 'SEOUL-SC', 'SEOUL-MP', 'GYEONGGI-SN', 'GYEONGGI-GY', 'INCHEON-NAM', 'SEOUL-SP', 'GYEONGGI-YI']
TYPES = ['ONE_TO_ONE', 'AFTER_SCHOOL', 'INFANT', 'SICK_CHILD', 'EMERGENCY']
QUALS = ['보육교사 과정 이수(데모)', '간호조무사 과정 이수(데모)', '아이돌보미 수료(데모)', '아동 안전교육 수료(데모)', '유아 놀이교육 수료(데모)']


def env_file(path):
    values = {}
    for line in Path(path).read_text().splitlines():
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        key, value = line.removeprefix('export ').split('=', 1)
        values[key.strip()] = shlex.split(value)[0] if value.strip() else ''
    return values


def stable(value):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'gcare-demo-caregivers-v1/' + value))


class App:
    def __init__(self, login, password):
        self.session = requests.Session()
        page = self.session.get(BASE + '/login', timeout=30)
        token = re.search(r'name="_csrf"[^>]*value="([^"]+)"', page.text)
        assert token, 'Login CSRF missing'
        response = self.session.post(BASE + '/login', data={'loginId': login, 'password': password, '_csrf': html.unescape(token[1])}, timeout=30)
        assert '/login' not in response.url, 'Login failed: ' + login
        page = self.session.get(BASE + '/account', timeout=30)
        token = re.search(r'<meta name="csrf-token" content="([^"]+)"', page.text)
        header = re.search(r'<meta name="csrf-header" content="([^"]+)"', page.text)
        assert token and header, 'Session CSRF missing'
        self.session.headers.update({html.unescape(header[1]): html.unescape(token[1]), 'Accept': 'application/json'})

    def call(self, method, path, **kwargs):
        response = self.session.request(method, BASE + path, timeout=90, **kwargs)
        if response.status_code not in (200, 201, 204):
            try:
                code = response.json().get('code', 'NO_CODE')
            except ValueError:
                code = 'NON_JSON'
            raise RuntimeError(f'{method} {path}: HTTP {response.status_code} {code}')
        return None if response.status_code == 204 else response.json()

    def get(self, path, **kwargs):
        return self.call('GET', path, **kwargs)


def probe():
    cfg = env_file(Path.home() / '.config/gcare/stage-app.env')
    a = App('stage-admin', cfg['GCARE_ADMIN_PASSWORD'])
    for path in ['/api/admin/profile-visibility/current', '/api/admin/review-categories?size=100']:
        print(path, json.dumps(a.get(path), ensure_ascii=False))
    c = App('stage-caregiver', cfg['GCARE_CAREGIVER_PASSWORD'])
    for path in ['/api/me/consents', '/api/caregiver/profile/form-policy', '/api/caregiver/credentials/form-policy']:
        print(path, json.dumps(c.get(path), ensure_ascii=False))


def profile(i):
    return {
        'gender': 'FEMALE' if i % 3 else 'MALE',
        'birthYearMonth': f'{1957 + i % 14}-{1 + i % 12:02d}',
        'qualifications': [QUALS[(i - 1) % 5]],
        'experiences': [f'가상 돌봄연습실 {i:02d}(데모) · {2 + i % 12}년 활동 시나리오'],
        'availableAgeBands': [['INFANT', 'TODDLER'], ['PRESCHOOL'], ['ELEMENTARY_LOWER'], ['ELEMENTARY_UPPER'], ['TODDLER', 'PRESCHOOL']][(i - 1) % 5],
        'careTypes': [TYPES[(i - 1) % 5], TYPES[i % 5]],
        'regionCodes': [REGIONS[(i - 1) % 8], REGIONS[i % 8]],
        'activityTime': ['평일 오전 09:00~13:00', '평일 오후 14:00~18:00', '주말 10:00~16:00', '평일 저녁 17:00~21:00'][i % 4],
        'desiredHourlyRate': 12000 + round((i - 1) * 13000 / 19 / 100) * 100,
        'emergencyCareAvailable': i % 4 == 0,
        'selfIntroduction': f'가상돌봄 {i:02d}(데모)입니다. ' + [
            '그림책과 역할 놀이를 통해 아이의 표현을 기다리는 돌봄을 연습합니다.',
            '방과 후 준비물 정리와 안전한 생활 습관을 함께 익히는 시나리오입니다.',
            '영아의 수면과 식사 리듬을 존중하는 차분한 돌봄을 소개합니다.',
            '컨디션이 좋지 않은 아이를 위한 휴식과 관찰 중심의 가상 프로필입니다.',
            '보호자의 일정 변화에 맞춘 놀이와 일상 지원을 소개합니다.'
        ][(i - 1) % 5] + ' 실제 인물·경력·자격을 나타내지 않는 시연용 정보입니다.'
    }


def outcome(i):
    return 'APPROVE' if i <= 15 else 'SUPPLEMENT' if i <= 17 else 'REJECT' if i == 18 else None


def register_accounts():
    import bcrypt
    import psycopg
    cfg = env_file(ROOT / '.env')
    PASSWORDS.parent.mkdir(parents=True, exist_ok=True)
    if PASSWORDS.exists():
        assert PASSWORDS.stat().st_mode & 0o777 == 0o600, 'Password file must have mode 600'
        passwords = env_file(PASSWORDS)
    else:
        passwords = {}
    created = 0
    # Connection exceptions are handled by main without printing connection details.
    with psycopg.connect(host=cfg['POSTGRES_HOST'], port=cfg['POSTGRES_PORT'], user=cfg['POSTGRES_USER'],
                         password=cfg['POSTGRES_PASSWORD'], dbname=cfg['POSTGRES_DB']) as conn:
        for i in range(1, 21):
            login = f'demo-cg-{i:02d}'
            key = f'DEMO_CG_{i:02d}_PASSWORD'
            row = conn.execute('select member_id, display_name, password_hash, enabled from gcare_local_account where login_id=%s', (login,)).fetchone()
            if row:
                assert row[0] == login and row[1] == f'가상돌봄 {i:02d}(데모)' and row[3], f'Existing account differs: {login}'
                assert key in passwords and bcrypt.checkpw(passwords[key].encode(), row[2].encode()), f'Existing credentials unavailable: {login}'
            else:
                if key not in passwords:
                    passwords[key] = secrets.token_urlsafe(24)
                    # Persist before SQL so an interrupted run never loses a new account password.
                    fd = os.open(PASSWORDS, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
                    with os.fdopen(fd, 'w') as f:
                        f.write(''.join(f'{k}={v}\n' for k, v in sorted(passwords.items())))
                        f.flush()
                        os.fsync(f.fileno())
                encoded = bcrypt.hashpw(passwords[key].encode(), bcrypt.gensalt(rounds=10, prefix=b'2a')).decode()
                now = dt.datetime.now(dt.timezone.utc).replace(tzinfo=None)
                conn.execute('insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values (%s,%s,%s,%s,true,%s,%s)',
                             (login, login, f'가상돌봄 {i:02d}(데모)', encoded, now, now))
                conn.execute('insert into gcare_local_account_role (login_id,member_role) values (%s,%s)', (login, 'CAREGIVER'))
                conn.commit()
                created += 1
            roles = conn.execute('select member_role from gcare_local_account_role where login_id=%s', (login,)).fetchall()
            assert roles == [('CAREGIVER',)], f'Role differs: {login}'
    print(f'Accounts: {created} created, {20-created} skipped', flush=True)
    return passwords


def make_asset(i, kind):
    from PIL import Image, ImageDraw, ImageFont
    folder = ASSETS / f'demo-cg-{i:02d}'
    folder.mkdir(parents=True, exist_ok=True)
    ext = 'pdf' if kind == 'CRIMINAL' else 'png' if (i + (kind == 'CAREER')) % 2 else 'jpg'
    path = folder / f'demo-cg-{i:02d}-{kind.lower()}.{ext}'
    if path.exists():
        return path
    w, h = [(1200, 900), (1000, 1400), (1400, 1000), (1100, 1500)][i % 4]
    if kind != 'QUALIFICATION':
        w, h = min(w, h), max(w, h)
    image = Image.new('RGB', (w, h), '#edf1f5')
    draw = ImageDraw.Draw(image)
    fontpath = '/System/Library/Fonts/AppleSDGothicNeo.ttc'
    def font(size):
        return ImageFont.truetype(fontpath, size)
    accent = ['#365c74', '#526a4c', '#715c7d', '#97673b'][i % 4]
    draw.rounded_rectangle((35, 35, w-35, h-35), 24, fill='#fffdf7', outline=accent, width=5)
    draw.rectangle((65, 65, w-65, 160), fill=accent)
    draw.text((90, 86), '가상 돌봄 배움터(데모)  /  SAMPLE', font=font(34), fill='white')
    title = {'QUALIFICATION': '돌봄 역량 수료 카드', 'CAREER': '가상 활동 경력 확인서', 'CRIMINAL': '범죄경력 회신 시연 견본'}[kind]
    draw.text((85, 210), title, font=font(49), fill=accent)
    draw.text((85, 295), f'가상돌봄 {i:02d}(데모)', font=font(40), fill='#263444')
    lines = [f'견본번호  DEMO-CG-{i:02d}-{kind}',
             QUALS[(i-1) % 5] if kind == 'QUALIFICATION' else '실제 기관 발급 문서가 아닌 화면 확인용 합성 자료',
             '교육 주제  아동 존중 · 놀이 · 안전한 일상',
             f'활동 시나리오  {2+i%12}년 / 가상의 배움터',
             '인물·자격·심사 결과를 증명하지 않습니다.',
             '연락처·주소·직인·서명·실제 기관 로고 없음']
    for j, line in enumerate(lines):
        y = 390 + j * 68
        draw.line((85, y+46, w-85, y+46), fill='#d7dddf', width=2)
        draw.text((85, y), line, font=font(25), fill='#415160')
    # Decorative abstract blocks, not a real institution logo or seal.
    for j in range(5):
        x = w - 220 + j * 22
        draw.ellipse((x, 275+j*9, x+34, 309+j*9), fill=accent)
    watermark = Image.new('RGBA', image.size)
    wd = ImageDraw.Draw(watermark)
    message = '데모 견본 · 실제 효력 없음'
    size = int(w * 0.060)
    for y in [int(h*.48), int(h*.76)]:
        box = wd.textbbox((0, 0), message, font=font(size))
        wd.rounded_rectangle((35, y-12, w-35, y+size+28), 8, fill=(245, 226, 213, 225))
        wd.text(((w-(box[2]-box[0]))/2, y), message, font=font(size), fill=(150, 55, 42, 240))
    image = Image.alpha_composite(image.convert('RGBA'), watermark).convert('RGB')
    draw = ImageDraw.Draw(image)
    draw.text((85, h-110), 'DEMO ONLY  ·  실제 효력 없음  ·  개인정보 없음', font=font(24), fill=accent)
    image.save(path, format={'png': 'PNG', 'jpg': 'JPEG', 'pdf': 'PDF'}[ext], **({'quality': 91} if ext == 'jpg' else {}))
    return path


def ensure_consents(app):
    for row in app.get('/api/me/consents'):
        if row['itemCode'] in ('caregiver-terms', 'credential') and not row['satisfied']:
            app.call('PUT', '/api/me/consents/' + row['itemCode'], json={
                'documentVersion': row['documentVersion'], 'state': 'AGREED', 'expectedRevision': row['revision']})


def evidence(app, i):
    result = []
    for kind in ['QUALIFICATION', 'CAREER', 'CRIMINAL'][:1+(i-1)%3]:
        path = make_asset(i, kind)
        rows = app.get('/api/caregiver/credentials', params={'size': 100})['items']
        matches = [x for x in rows if x['filename'] == path.name and x['documentType'] == kind]
        assert len(matches) <= 1, 'Duplicate evidence found'
        if matches:
            row = matches[0]
        else:
            with path.open('rb') as f:
                row = app.call('POST', f'/api/caregiver/credentials/{kind}/versions',
                               headers={'Idempotency-Key': stable(f'{i}/{kind}/upload')},
                               files={'file': (path.name, f, mimetypes.guess_type(path)[0])})
        cid = row['credentialId']
        row = app.get('/api/caregiver/credentials/versions/' + cid)
        if row['scanStatus'] == 'QUARANTINED':
            app.call('POST', f'/api/caregiver/credentials/versions/{cid}/inspections',
                     headers={'Idempotency-Key': stable(f'{i}/{kind}/inspect/{row["revision"]}')},
                     json={'expectedRevision': row['revision']})
        row = app.get('/api/caregiver/credentials/versions/' + cid)
        assert row['scanStatus'] == 'CLEAN', f'Inspection not CLEAN: {cid}'
        selection = app.get(f'/api/caregiver/credentials/{kind}/selection')
        if selection.get('credentialId') != cid:
            app.call('PUT', f'/api/caregiver/credentials/{kind}/selection',
                     json={'credentialId': cid, 'expectedRevision': selection['revision']})
        # Verify actual decrypted bytes and generated image variants through owner API.
        variants = [None] if kind == 'CRIMINAL' else [None, 'thumbnail', 'display']
        for variant in variants:
            response = app.session.get(BASE + f'/api/caregiver/credentials/versions/{cid}/content',
                                       params={} if variant is None else {'variant': variant},
                                       headers={'Accept': '*/*'}, timeout=30)
            assert response.status_code == 200 and len(response.content) > 100, f'Content failed: {cid}/{variant}'
            if variant is None:
                assert hashlib.sha256(response.content).digest() == hashlib.sha256(path.read_bytes()).digest(), 'Original bytes changed'
            else:
                from PIL import Image
                import io
                with Image.open(io.BytesIO(response.content)) as im:
                    im.verify()
        result.append(cid)
    return result


def criteria(admin):
    rows = admin.get('/api/admin/review-categories', params={'status': 'APPLIED', 'size': 100})['items']
    chosen = {}
    for kind in ('PROFILE', 'CREDENTIAL'):
        row = next((r for r in rows if r['targetKind'] == kind), None)
        assert row, f'No existing applied {kind} criteria; coordination required'
        chosen[kind] = admin.get('/api/admin/review-categories/' + row['code'] + '/publication')
    return chosen


def review(admin, submission, credential_ids, i, selected):
    if outcome(i) is None:
        return
    path = f'/api/admin/profile-submissions/{submission}/decisions'
    policy = admin.get(path + '/policy')
    assert policy['decisionAvailable'], 'Review policy unavailable'
    existing = admin.get(path, params={'size': 100})['items']
    for kind, cid in [('CREDENTIAL', x) for x in credential_ids] + [('PROFILE', None)]:
        category = selected[kind]
        matching = [x for x in existing if x['categoryPublicationId'] == category['publicationId'] and x.get('credentialId') == cid]
        if matching:
            assert matching[0]['result'] == outcome(i), 'Existing review differs'
            continue
        today = dt.datetime.now(dt.timezone(dt.timedelta(hours=9))).date()
        body = {'categoryCode': category['code'], 'categoryPublicationId': category['publicationId'],
                'credentialId': cid, 'expectedPreviousDecisionId': None, 'result': outcome(i),
                'reason': {'APPROVE': '데모 견본의 프로필과 합성 증빙 확인 완료. 실제 자격 인정이 아닌 시연 데이터입니다.',
                           'SUPPLEMENT': '데모 보완 시나리오: 교육 이수 기간과 활동 설명을 추가해 주세요.',
                           'REJECT': '데모 반려 시나리오: 시연용 심사 기준에 맞지 않는 제출 사례입니다.'}[outcome(i)],
                'policyVersion': policy['policyVersion'], 'validFrom': None, 'validTo': None}
        if outcome(i) == 'APPROVE' and policy['approvalValidityMode'] == 'EXPLICIT_RANGE':
            body.update(validFrom=today.isoformat(), validTo=(today + dt.timedelta(days=7+i if i <= 4 else 180+i)).isoformat())
        admin.call('PUT', path + '/' + stable(f'{i}/review/{category["publicationId"]}/{cid}'), json=body)


def schedules(app, i, anchor):
    if outcome(i) != 'APPROVE':
        return
    rows = app.get('/api/caregiver/calendar-slots', params={'size': 100, 'status': 'ALL'})['items']
    ids = {x['slotId'] for x in rows}
    kinds = ['AVAILABLE'] * (2 + (i-1) % 5) + (['BLOCKED'] if i % 3 == 0 else [])
    for j, kind in enumerate(kinds):
        sid = stable(f'{i}/calendar/{anchor}/{j}')
        if sid in ids:
            continue
        day = dt.date.fromisoformat(anchor) + dt.timedelta(days=1 + (j*5+i%4) % 28)
        hour = 9 + (i % 4)*2
        start = dt.datetime.combine(day, dt.time(hour), tzinfo=dt.timezone(dt.timedelta(hours=9)))
        app.call('PUT', '/api/caregiver/calendar-slots/' + sid, json={
            'kind': kind, 'startAt': int(start.timestamp()*1000),
            'endAt': int((start+dt.timedelta(hours=3)).timestamp()*1000),
            'reason': '가상 개인 일정(데모)' if kind == 'BLOCKED' else None, 'expectedRevision': -1})


def seed(start=1, end=20):
    passwords = register_accounts()
    ASSETS.mkdir(parents=True, exist_ok=True)
    statefile = ASSETS / 'seed-state.json'
    state = json.loads(statefile.read_text()) if statefile.exists() else {
        'anchor': dt.datetime.now(dt.timezone(dt.timedelta(hours=9))).date().isoformat()}
    statefile.write_text(json.dumps(state))
    cfg = env_file(Path.home() / '.config/gcare/stage-app.env')
    admin = App('stage-admin', cfg['GCARE_ADMIN_PASSWORD'])
    selected = criteria(admin)
    visibility = admin.get('/api/admin/profile-visibility/current')
    assert {'careTypes', 'regionCodes'} <= set(visibility['visibleFields']), 'Current visibility does not expose search filters'
    for i in range(start, end+1):
        app = App(f'demo-cg-{i:02d}', passwords[f'DEMO_CG_{i:02d}_PASSWORD'])
        ensure_consents(app)
        current = app.get('/api/caregiver/profile')
        if not current['exists']:
            app.call('PUT', '/api/caregiver/profile', json=dict(profile(i), expectedRevision=current['revision']))
        else:
            assert all(current.get(k) == v for k, v in profile(i).items()), f'Existing profile differs: {i}'
        ids = evidence(app, i)
        current = app.get('/api/caregiver/profile')
        submissions = app.get('/api/caregiver/profile/submissions', params={'size': 100})['items']
        matching = [x for x in submissions if x['sourceRevision'] == current['revision']]
        if matching:
            submission = matching[0]['submissionId']
        else:
            submitted = app.call('POST', '/api/caregiver/profile/submissions',
                                 headers={'Idempotency-Key': stable(f'{i}/submit/{current["revision"]}')},
                                 json={'expectedRevision': current['revision']})
            submission = submitted['submissionId']
        detail = app.get('/api/caregiver/profile/submissions/' + submission)
        assert set(detail['credentialIds']) == set(ids), 'Submitted evidence differs'
        review(admin, submission, ids, i, selected)
        schedules(app, i, state['anchor'])
        print(f'demo-cg-{i:02d}: evidence={len(ids)} result={outcome(i) or "UNREVIEWED"}', flush=True)
    verify()


def verify():
    cfg = env_file(Path.home() / '.config/gcare/stage-app.env')
    user = App('stage-user', cfg['GCARE_USER_PASSWORD'])
    result = user.get('/api/caregivers', params={'q': 'demo-cg-', 'size': 100})
    assert {r['caregiverId'] for r in result['items']} == {f'demo-cg-{i:02d}' for i in range(1, 16)}, 'Approved search pool differs'
    distribution = {}
    for key, values in [('regionCode', REGIONS), ('careType', TYPES)]:
        distribution[key] = {}
        for value in values:
            filtered = user.get('/api/caregivers', params={'q': 'demo-cg-', key: value, 'size': 100})
            assert filtered['total'] > 0, f'Empty demo filter: {value}'
            distribution[key][value] = filtered['total']
    counts = {'accounts': 20, 'consents': 0, 'profiles': 0, 'submissions': 0,
              'credentials': 0, 'clean': 0, 'inspections': 0, 'decisions': 0,
              'available': 0, 'blocked': 0, 'outcomes': {}, 'gender': {}, 'soonExpiring': 0}
    passwords = env_file(PASSWORDS)
    admin = App('stage-admin', cfg['GCARE_ADMIN_PASSWORD'])
    today = dt.datetime.now(dt.timezone(dt.timedelta(hours=9))).date()
    for i in range(1, 21):
        app = App(f'demo-cg-{i:02d}', passwords[f'DEMO_CG_{i:02d}_PASSWORD'])
        consents = app.get('/api/me/consents')
        assert all(c['satisfied'] for c in consents if c['itemCode'] in ('caregiver-terms', 'credential'))
        counts['consents'] += sum(c['satisfied'] for c in consents if c['itemCode'] in ('caregiver-terms', 'credential'))
        current = app.get('/api/caregiver/profile')
        assert current['exists'] and current['writeStatus'] == 'SUBMITTED'
        counts['profiles'] += 1
        gender = current['gender']
        counts['gender'][gender] = counts['gender'].get(gender, 0) + 1
        submissions = app.get('/api/caregiver/profile/submissions')['items']
        assert len(submissions) == 1, 'Expected exactly one submission per caregiver'
        counts['submissions'] += len(submissions)
        files = app.get('/api/caregiver/credentials', params={'size': 100})['items']
        assert len(files) == 1+(i-1)%3 and all(r['scanStatus'] == 'CLEAN' and r['selected'] for r in files)
        counts['credentials'] += len(files)
        counts['clean'] += len(files)
        for row in files:
            inspections = app.get('/api/caregiver/credentials/versions/' + row['credentialId'] + '/inspections')
            assert inspections['total'] == 1, 'Duplicate inspection'
            counts['inspections'] += inspections['total']
        sid = submissions[0]['submissionId']
        decisions = admin.get(f'/api/admin/profile-submissions/{sid}/decisions', params={'size': 100})['items']
        assert len(decisions) == (len(files)+1 if outcome(i) else 0), 'Unexpected decision count'
        assert all(r['result'] == outcome(i) for r in decisions)
        counts['decisions'] += len(decisions)
        label = outcome(i) or 'UNREVIEWED'
        counts['outcomes'][label] = counts['outcomes'].get(label, 0) + 1
        if outcome(i) == 'APPROVE':
            ends = [dt.date.fromisoformat(r['validTo']) for r in decisions if r.get('validTo')]
            assert all(not r.get('validFrom') or r['validFrom'] <= today.isoformat() <= r['validTo'] for r in decisions)
            if ends and min(ends) <= today + dt.timedelta(days=30):
                counts['soonExpiring'] += 1
        slots = app.get('/api/caregiver/calendar-slots', params={'size': 100, 'status': 'ALL'})['items']
        counts['available'] += sum(r['kind'] == 'AVAILABLE' for r in slots)
        counts['blocked'] += sum(r['kind'] == 'BLOCKED' for r in slots)
        assert len(slots) == (2+(i-1)%5+(1 if i%3 == 0 else 0) if outcome(i) == 'APPROVE' else 0)
    assert counts['credentials'] == counts['clean'] == counts['inspections'] == 39
    assert counts['available'] == 60 and counts['blocked'] == 5
    report = {'counts': counts, 'distribution': distribution,
              'verifiedAt': dt.datetime.now(dt.timezone.utc).isoformat()}
    (ASSETS / 'verification.json').write_text(json.dumps(report, ensure_ascii=False, indent=2))
    print('Verified: ' + json.dumps(report, ensure_ascii=False), flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['seed', 'verify', 'probe', 'assets'])
    parser.add_argument('--start', type=int, default=1)
    parser.add_argument('--end', type=int, default=20)
    args = parser.parse_args()
    if not 1 <= args.start <= args.end <= 20:
        parser.error('require 1 <= start <= end <= 20')
    if args.command == 'seed':
        seed(args.start, args.end)
    elif args.command == 'verify':
        verify()
    elif args.command == 'probe':
        probe()
    else:
        for i in range(args.start, args.end+1):
            for kind in ['QUALIFICATION', 'CAREER', 'CRIMINAL'][:1+(i-1)%3]:
                make_asset(i, kind)
        print('Synthetic assets generated outside repository')


if __name__ == '__main__':
    sys.dont_write_bytecode = True
    try:
        main()
    except Exception as error:
        # Database/HTTP library exceptions may contain credentials or form bodies.
        print(str(error) if isinstance(error, (AssertionError, RuntimeError)) else type(error).__name__ + ': failed (details suppressed)', file=sys.stderr)
        sys.exit(1)
