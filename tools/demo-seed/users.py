#!/usr/bin/env python3
"""ICARE-61 user fixtures. Local accounts use bound SQL. Other rows use the app API."""
import datetime as dt
import html
import json
import os
from pathlib import Path
import re
import secrets
import shlex
import subprocess
import sys
import time
import uuid
from zoneinfo import ZoneInfo

import requests

ROOT = Path(__file__).resolve().parents[2]
PASSWORDS = Path.home() / '.config/gcare/demo-users.env'
ASSETS = Path.home() / '.local/share/gcare-demo-assets/users'
BASE = os.environ.get('GCARE_DEMO_BASE_URL', 'http://127.0.0.1:18080/gcare').rstrip('/')
SEOUL = ZoneInfo('Asia/Seoul')
ANCHOR = dt.date(2026, 10, 15)
REGIONS = ['SEOUL-GN', 'SEOUL-SC', 'SEOUL-MP', 'GYEONGGI-SN', 'GYEONGGI-GY', 'INCHEON-NAM']
TYPES = ['ONE_TO_ONE', 'AFTER_SCHOOL', 'INFANT', 'SICK_CHILD']
RELATIONS = ['자녀', '손자녀', '조카']
PERIODS = {'morning': (9, 12), 'afternoon': (13, 17), 'evening': (18, 21)}
SLOTS = [(-13, 'morning'), (-9, 'afternoon'), (-4, 'evening'), (-7, 'evening'),
         (-1, 'morning'), (0, 'afternoon'), (2, 'evening'), (3, 'afternoon'),
         (6, 'morning'), (10, 'afternoon'), (15, 'evening'), (20, 'morning')]
KOREAN = '영일이삼사오육칠팔구'
CATEGORIES = [
    {'code': 'demo-infant', 'name': '영아돌봄지원 (데모)', 'amount': 160000},
    {'code': 'demo-sick', 'name': '질병아동지원 (데모)', 'amount': 240000},
]
PROOFS = [
    {'n': 1, 'file': 'bank-01.png', 'format': 'png', 'width': 900, 'height': 1400, 'tilt': 0},
    {'n': 2, 'file': 'bank-02.jpg', 'format': 'jpeg', 'width': 1600, 'height': 1000, 'tilt': 0},
    {'n': 3, 'file': 'bank-03.png', 'format': 'png', 'width': 1200, 'height': 1700, 'tilt': -8},
    {'n': 4, 'file': 'bank-04.jpg', 'format': 'jpeg', 'width': 1000, 'height': 1500, 'tilt': 7},
    {'n': 5, 'file': 'bank-05.pdf', 'format': 'pdf', 'width': 1100, 'height': 1500, 'tilt': 0},
    {'n': 6, 'file': 'bank-06.png', 'format': 'png', 'width': 1800, 'height': 1100, 'tilt': 6},
]
ELIGIBLE = [
    (1, 'stage-general', 'proof', None),
    (2, 'stage-general', 'proof', None),
    (3, 'demo-infant', 'proof', None),
    (4, 'demo-infant', 'proof', None),
    (5, 'demo-sick', 'proof', 5),
    (6, 'demo-sick', 'proof', 3),
    (7, 'stage-general', 'account', None),
    (8, 'demo-infant', 'account', 7),
    (11, 'stage-general', 'none', 16),
    (14, 'demo-sick', 'none', None),
]


def stable(value):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'gcare-demo-users-v1/' + value))


def login_id(n):
    return f'demo-user-{n:02d}'


def display_name(n):
    return f'가상이용 {n:02d} (데모)'


def korean_count(n):
    if n < 10:
        return KOREAN[n]
    if n < 20:
        return '십' + (KOREAN[n - 10] if n > 10 else '')
    if n == 20:
        return '이십'
    if n < 30:
        return '이십' + KOREAN[n - 20]
    return '삼십'


def holder_name(n):
    return f'가상이용{korean_count(n)} 데모'


def account_number(n):
    return f'9000{n:012d}'


def consents(n):
    return {
        'terms': 'DISAGREED' if n >= 29 else 'AGREED',
        'address': 'AGREED' if n <= 22 or n == 30 else 'DISAGREED',
        'sensitive': 'AGREED' if n <= 18 or 23 <= n <= 25 else 'DISAGREED',
        'voucher-account': 'AGREED' if n <= 16 or n == 30 else 'DISAGREED',
    }


def bucket(day):
    if -3 <= day <= 3:
        return 'this-week'
    return 'past' if day < 0 else 'future'


def slot(index):
    day, period = SLOTS[index % len(SLOTS)]
    date = ANCHOR + dt.timedelta(days=day)
    start_hour, end_hour = PERIODS[period]
    start = dt.datetime(date.year, date.month, date.day, start_hour, tzinfo=SEOUL)
    end = dt.datetime(date.year, date.month, date.day, end_hour, tzinfo=SEOUL)
    return {
        'day': day, 'period': period, 'bucket': bucket(day),
        'careStartAt': int(start.timestamp() * 1000), 'careEndAt': int(end.timestamp() * 1000),
    }


def plan(today):
    users, slot_index = [], 0
    for n in range(1, 31):
        chosen = consents(n)
        children, demands = [], []
        if chosen['terms'] == 'AGREED':
            child_count = (n % 3) + 1
            demand_count = ((n + 1) % 3) + 1
            for k in range(child_count):
                body = {
                    'gender': 'F' if (n + k) % 2 else 'M',
                    'relation': RELATIONS[(n + k) % 3],
                    'birthYearMonth': f'{2016 + ((n + k) % 10):04d}-{(k * 3 + n) % 12 + 1:02d}',
                    'writeStatus': 'COMPLETE', 'expectedRevision': -1,
                }
                if chosen['sensitive'] == 'AGREED' and k % 3 != 2:
                    samples = [
                        {'allergy': '가상 과일 주의 (데모)'},
                        {'medication': '가상 시럽 1회 (데모)'},
                        {'disabilityDisease': '가상 기록 없음 (데모)', 'notes': '데모 관찰 메모'},
                    ]
                    body.update(samples[k % 3])
                children.append({'key': stable(f'{login_id(n)}/child/{k}'), 'body': body})
            for index in range(demand_count):
                when = slot(slot_index)
                slot_index += 1
                draft = chosen['address'] != 'AGREED' or (index == demand_count - 1 and n % 4 == 0)
                indexes = list(range(child_count)) if child_count >= 2 and index == 0 else [0]
                body = {
                    'regionCode': REGIONS[(n + index) % len(REGIONS)],
                    'careType': TYPES[(n + index) % len(TYPES)],
                    'contactableTime': {'morning': '오전', 'afternoon': '오후', 'evening': '저녁'}[when['period']],
                    'careStartAt': when['careStartAt'], 'careEndAt': when['careEndAt'],
                    'multiChildCare': len(indexes) >= 2, 'cctvPresent': n % 2 == 0,
                    'writeStatus': 'DRAFT' if draft else 'COMPLETE', 'expectedRevision': -1,
                }
                if n % 2:
                    body['preferredPool'] = '가까운 활동 (데모)'
                if chosen['address'] == 'AGREED':
                    body['addressDetail'] = f'가상시 샘플구 데모로 {n}-{index + 1} (데모)'
                demands.append({'key': stable(f'{login_id(n)}/demand/{index}'), 'childIndexes': indexes,
                                'body': body, 'bucket': when['bucket'], 'period': when['period']})
        users.append({'n': n, 'loginId': login_id(n), 'memberId': login_id(n), 'displayName': display_name(n),
                      'consents': chosen, 'children': children, 'demands': demands})
    eligible = []
    for n, category, mode, soon in ELIGIBLE:
        start = today - dt.timedelta(days=30)
        end = today + dt.timedelta(days=soon if soon else 180)
        eligible.append({'n': n, 'memberId': login_id(n), 'categoryCode': category, 'mode': mode,
                         'validFrom': start.isoformat(), 'validTo': end.isoformat()})
    return {'users': users, 'categories': CATEGORIES, 'eligible': eligible, 'proofs': PROOFS}


def env_file(path):
    values = {}
    if not Path(path).exists():
        return values
    for line in Path(path).read_text().splitlines():
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        key, value = line.removeprefix('export ').split('=', 1)
        values[key.strip()] = shlex.split(value)[0] if value.strip() else ''
    return values


def write_passwords(values):
    PASSWORDS.parent.mkdir(parents=True, exist_ok=True)
    lines = ['# ICARE-61 demo user passwords. Do not copy into the repository.',
             *[f'{key}={values[key]}' for key in sorted(values)]]
    fd = os.open(PASSWORDS, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w') as handle:
        handle.write('\n'.join(lines) + '\n')
    os.chmod(PASSWORDS, 0o600)


def jdbc_env():
    cfg = env_file(ROOT / '.env')
    host, port, name = cfg['POSTGRES_HOST'], cfg['POSTGRES_PORT'], cfg['POSTGRES_DB']
    url = f'jdbc:postgresql://{host}:{port}/{name}'
    return {'GCARE_JDBC_URL': url, 'GCARE_JDBC_USER': cfg['POSTGRES_USER'], 'GCARE_JDBC_PASSWORD': cfg['POSTGRES_PASSWORD']}


def compile_java():
    classes = ASSETS / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    os.chmod(ASSETS, 0o700)
    crypto = Path.home() / '.m2/repository/org/springframework/security/spring-security-core/4.2.20.RELEASE/spring-security-core-4.2.20.RELEASE.jar'
    logging = Path.home() / '.m2/repository/commons-logging/commons-logging/1.2/commons-logging-1.2.jar'
    driver = Path.home() / '.m2/repository/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar'
    subprocess.run(['javac', '-Xlint:-options', '--release', '8', '-encoding', 'UTF-8', '-cp', f'{ROOT}/target/classes:{crypto}',
                    '-d', str(classes), str(ROOT / 'tools/demo-seed/users.provision.java')], check=True)
    subprocess.run(['javac', '-Xlint:-options', '--release', '8', '-encoding', 'UTF-8', '-d', str(classes),
                    str(ROOT / 'tools/demo-seed/users.images.java')], check=True)
    return classes, f'{crypto}:{logging}', driver


def provision(classes, crypto, driver, mode, login, member=None, display=None, secret=None):
    env = os.environ.copy()
    env.update(jdbc_env())
    env['LANG'] = 'C.UTF-8'
    command = ['java', '-Dfile.encoding=UTF-8', '-cp', f'{classes}:{ROOT}/target/classes:{crypto}:{driver}',
               'UsersProvision', mode, login]
    if member:
        command.append(member)
    payload = None if secret is None else (secret + '\n' + display + '\n').encode()
    result = subprocess.run(command, input=payload, capture_output=True, env=env)
    if result.returncode != 0:
        err = result.stderr.decode(errors='replace').strip().splitlines()[-1:]
        raise RuntimeError('account SQL failed ' + (err[0] if err else 'unknown'))
    return result.stdout.decode().strip()


def render_images(classes, rows):
    payload = json.dumps([{
        'file': row['file'], 'format': row['format'], 'width': row['width'], 'height': row['height'],
        'tilt': row['tilt'], 'account': account_number(row['n']), 'holder': holder_name(row['n']),
    } for row in rows], ensure_ascii=False)
    result = subprocess.run(['java', '-Dfile.encoding=UTF-8', '-cp', str(classes), 'UsersImages', str(ASSETS)],
                            input=payload.encode(), capture_output=True)
    if result.returncode != 0:
        raise RuntimeError('image render failed')
    return result.stdout.decode().strip().splitlines()


class App:
    def __init__(self, login, password):
        self.session = requests.Session()
        page = self.session.get(BASE + '/login', timeout=30)
        token = re.search(r'name="_csrf"[^>]*value="([^"]+)"', page.text)
        if not token:
            raise RuntimeError('login CSRF missing')
        response = self.session.post(BASE + '/login', data={
            'loginId': login, 'password': password, '_csrf': html.unescape(token.group(1))}, timeout=30, allow_redirects=True)
        if '/login' in response.url:
            raise RuntimeError('login failed: ' + login)
        page = self.session.get(BASE + '/account', timeout=30)
        token = re.search(r'<meta name="csrf-token" content="([^"]+)"', page.text)
        header = re.search(r'<meta name="csrf-header" content="([^"]+)"', page.text)
        if not token or not header:
            raise RuntimeError('session CSRF missing')
        self.session.headers.update({html.unescape(header.group(1)): html.unescape(token.group(1))})

    def request(self, method, path, **kwargs):
        return self.session.request(method, BASE + path, timeout=kwargs.pop('timeout', 90), **kwargs)

    def call(self, method, path, ok=(200, 201, 204), **kwargs):
        headers = {'Accept': 'application/json'}
        headers.update(kwargs.pop('headers', {}))
        response = self.request(method, path, headers=headers, **kwargs)
        if response.status_code not in ok:
            code = 'NON_JSON'
            try:
                code = response.json().get('code', code)
            except ValueError:
                pass
            raise RuntimeError(f'{method} {path}: HTTP {response.status_code} {code}')
        if response.status_code == 204 or not response.content:
            return None
        content_type = response.headers.get('Content-Type', '')
        if 'json' not in content_type:
            return response
        return response.json()

    def close(self):
        self.request('DELETE', '/api/session')


def ensure_consent(app, code, state):
    current = next(item for item in app.call('GET', '/api/me/consents') if item['itemCode'] == code)
    if current['state']:
        return 'kept'
    app.call('PUT', f'/api/me/consents/{code}', json={
        'documentVersion': current['documentVersion'], 'state': state, 'expectedRevision': current['revision']})
    return 'saved'


def save_user(app, user):
    outcome = {'consents': {}, 'children': 0, 'demands': 0}
    for code, state in user['consents'].items():
        outcome['consents'][code] = ensure_consent(app, code, state)
    if user['consents']['terms'] != 'AGREED':
        return outcome
    child_ids = []
    for child in user['children']:
        saved = app.call('POST', '/api/children', headers={'Idempotency-Key': child['key']}, json=child['body'])
        child_ids.append(saved['childId'])
        outcome['children'] += 1
    for demand in user['demands']:
        body = dict(demand['body'])
        body['childIds'] = [child_ids[index] for index in demand['childIndexes']]
        app.call('POST', '/api/care-demands', headers={'Idempotency-Key': demand['key']}, json=body)
        outcome['demands'] += 1
    return outcome


def ensure_category(app, category):
    found = app.request('GET', '/api/admin/voucher-categories/' + category['code'])
    if found.status_code == 200:
        return 'kept'
    if found.status_code != 404:
        raise RuntimeError('category ' + category['code'] + ' HTTP ' + str(found.status_code))
    app.call('PUT', '/api/admin/voucher-categories/' + category['code'], json={
        'name': category['name'], 'expectedRevision': -1})
    return 'saved'


def ensure_amount(app, category):
    listed = app.call('GET', f"/api/admin/voucher-categories/{category['code']}/amount-rules?size=100")
    if any(item.get('amount') == category['amount'] and item.get('status') == 'STORED' for item in listed['items']):
        return 'kept'
    app.call('POST', f"/api/admin/voucher-categories/{category['code']}/amount-rules", json={'amount': category['amount']})
    return 'saved'


def ensure_eligible(app, row):
    found = app.request('GET', '/api/admin/voucher-eligible-users/' + row['memberId'])
    if found.status_code == 200:
        return 'kept'
    if found.status_code != 404:
        raise RuntimeError('eligible HTTP ' + str(found.status_code))
    app.call('POST', '/api/admin/voucher-eligible-users', json={
        'memberId': row['memberId'], 'categoryCode': row['categoryCode'],
        'validFrom': row['validFrom'], 'validTo': row['validTo']})
    return 'saved'


def media_type(path):
    name = path.name.lower()
    if name.endswith('.png'):
        return 'image/png'
    if name.endswith('.jpg') or name.endswith('.jpeg'):
        return 'image/jpeg'
    return 'application/pdf'


def save_account(app, row, proof):
    current = app.call('GET', '/api/user/voucher-account')
    if current['account'] is None:
        app.call('PUT', '/api/user/voucher-account', json={
            'bankCode': 'DEMO', 'accountNumber': account_number(row['n']), 'holderName': holder_name(row['n']),
            'expectedRevision': current['revision']})
        current = app.call('GET', '/api/user/voucher-account')
    account = current['account']
    result = {'account': 'saved', 'proof': None, 'scanStatus': None}
    if not proof:
        result['proof'] = 'none'
        return result
    path = ASSETS / proof['file']
    response = app.call('POST', '/api/user/voucher-account/proofs',
                        files={'file': (path.name, path.read_bytes(), media_type(path))})
    proof_id = response['proofId']
    status = response['scanStatus']
    result['proof'] = 'kept' if status == 'CLEAN' else 'saved'
    if status == 'QUARANTINED':
        for _ in range(8):
            inspected = app.request('POST', f'/api/user/voucher-account/proofs/{proof_id}/inspection', timeout=120)
            if inspected.status_code == 429:
                time.sleep(3)
                continue
            if inspected.status_code not in (200, 201):
                code = 'NON_JSON'
                try:
                    code = inspected.json().get('code', code)
                except ValueError:
                    pass
                raise RuntimeError('inspect HTTP ' + str(inspected.status_code) + ' ' + code)
            status = inspected.json()['scanStatus']
            break
    if status != 'CLEAN':
        raise RuntimeError(login_id(row['n']) + ' proof ' + str(status))
    result['scanStatus'] = status
    result['proofId'] = proof_id
    result['image'] = proof['format'] != 'pdf'
    return result


def verify(admin, passwords):
    pages = {}
    for path in ('/admin/caregivers', '/admin/care-users', '/admin/voucher-eligible-users', '/admin/voucher-accounts'):
        response = admin.session.get(BASE + path, timeout=30)
        pages[path] = response.status_code
    users = []
    page = 0
    while True:
        listed = admin.call('GET', f'/api/admin/care-users?q=demo-user-&size=100&page={page}')
        users.extend(item for item in listed['items'] if str(item['memberId']).startswith('demo-user-'))
        page += 1
        if page * listed['size'] >= listed['total']:
            break
    details = [admin.call('GET', '/api/admin/care-users/' + item['memberId']) for item in users]
    eligible = admin.call('GET', '/api/admin/voucher-eligible-users?q=demo-user-&size=100')
    demo_eligible = [item for item in eligible['items'] if str(item.get('memberId', '')).startswith('demo-user-')]
    caregivers = admin.call('GET', '/api/admin/caregivers?size=1')
    images = []
    for n, _category, mode, _soon in ELIGIBLE:
        if mode != 'proof':
            continue
        account = admin.call('GET', '/api/admin/voucher-accounts/' + login_id(n))['account']
        proof = account.get('proof') if account else None
        if not proof or proof.get('scanStatus') != 'CLEAN':
            images.append({'loginId': login_id(n), 'scanStatus': None if not proof else proof.get('scanStatus')})
            continue
        row = {'loginId': login_id(n), 'scanStatus': 'CLEAN', 'mediaType': proof.get('mediaType')}
        if proof.get('image'):
            for variant in ('thumbnail', 'display'):
                content = admin.request('GET', f"/api/admin/voucher-accounts/{login_id(n)}/proofs/{proof['proofId']}/content?variant={variant}",
                                        headers={'Accept': 'image/png,image/jpeg'})
                row[variant] = {'status': content.status_code, 'type': content.headers.get('Content-Type', ''), 'bytes': len(content.content)}
        else:
            content = admin.request('GET', f"/api/admin/voucher-accounts/{login_id(n)}/proofs/{proof['proofId']}/content",
                                    headers={'Accept': 'application/pdf'})
            row['original'] = {'status': content.status_code, 'type': content.headers.get('Content-Type', ''), 'bytes': len(content.content)}
        images.append(row)
    return {
        'pages': pages,
        'careUsers': len(users),
        'childCounts': sorted(item['children']['count'] for item in details),
        'demandCounts': sorted(item['demands']['count'] for item in details),
        'voucherToday': sum(1 for item in details if item['voucher'].get('eligibleToday')),
        'eligible': [{'memberId': item['memberId'], 'categoryCode': item.get('categoryCode'), 'validTo': item.get('validTo')} for item in demo_eligible],
        'caregiversTotal': caregivers['total'],
        'images': images,
        'passwordFile': str(PASSWORDS),
        'passwordEntries': len([key for key in passwords if key.startswith('demo-user-')]),
    }


def seed():
    built = plan(dt.datetime.now(SEOUL).date())
    classes, crypto, driver = compile_java()
    passwords = env_file(PASSWORDS)
    accounts = {'inserted': 0, 'exists': 0, 'passwordMissing': []}
    for user in built['users']:
        state = provision(classes, crypto, driver, 'check', user['loginId'])
        if state == 'exists':
            accounts['exists'] += 1
            if user['loginId'] not in passwords:
                accounts['passwordMissing'].append(user['loginId'])
            continue
        if user['loginId'] not in passwords:
            passwords[user['loginId']] = secrets.token_urlsafe(18)
            write_passwords(passwords)
        provision(classes, crypto, driver, 'insert', user['loginId'], user['memberId'], user['displayName'], passwords[user['loginId']])
        accounts['inserted'] += 1
        print(user['loginId'] + ' account inserted', flush=True)
    stage = env_file(Path.home() / '.config/gcare/stage-app.env')
    admin = App('stage-admin', stage['GCARE_ADMIN_PASSWORD'])
    categories = {item['code']: ensure_category(admin, item) for item in built['categories']}
    amounts = {item['code']: ensure_amount(admin, item) for item in built['categories']}
    general = admin.request('GET', '/api/admin/voucher-categories/stage-general')
    if general.status_code != 200:
        raise RuntimeError('stage-general missing')
    saved = []
    for user in built['users']:
        app = App(user['loginId'], passwords[user['loginId']])
        try:
            outcome = save_user(app, user)
        finally:
            app.close()
        saved.append({'loginId': user['loginId'], **outcome})
        print(user['loginId'] + ' profile saved', flush=True)
    eligible = {row['memberId']: ensure_eligible(admin, row) for row in built['eligible']}
    proof_rows = {row['n']: row for row in built['proofs']}
    print('\n'.join(render_images(classes, built['proofs'])), flush=True)
    proofs = []
    for row in built['eligible']:
        if row['mode'] == 'none':
            proofs.append({'loginId': row['memberId'], 'mode': 'none'})
            continue
        app = App(row['memberId'], passwords[row['memberId']])
        try:
            proofs.append({'loginId': row['memberId'], 'mode': row['mode'], **save_account(app, row, proof_rows.get(row['n']))})
        finally:
            app.close()
        print(row['memberId'] + ' voucher account saved', flush=True)
    summary = verify(admin, passwords)
    admin.close()
    summary['accounts'] = accounts
    summary['categories'] = categories
    summary['amounts'] = amounts
    summary['eligibleWrites'] = eligible
    summary['profiles'] = [{'loginId': item['loginId'], 'children': item['children'], 'demands': item['demands']} for item in saved]
    summary['proofs'] = [{key: value for key, value in item.items() if key != 'proofId'} for item in proofs]
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    try:
        seed()
    except Exception as failure:
        print(str(failure), file=sys.stderr)
        sys.exit(1)
