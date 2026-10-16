#!/usr/bin/env python3
"""ICARE-13/29/61 demo rows for the admin notification-template and review-category drafts.

Both screens write through the application API, so template bodies are encrypted by the app and
revision/audit history rows are created the normal way. Existing codes are kept, not rewritten.
Run it only against the demo server, by the coordinator.
"""
import html
import os
from pathlib import Path
import re
import sys

BASE = os.environ.get('GCARE_DEMO_BASE_URL', 'http://127.0.0.1:18080/gcare').rstrip('/')
ADMIN_LOGIN = os.environ.get('GCARE_DEMO_ADMIN_LOGIN', 'stage-admin')
ENV_FILE = Path(os.environ.get('GCARE_DEMO_ENV_FILE', str(Path.home() / '.config/gcare/stage-app.env')))

# Targets follow the review item model: PROFILE (사전정보), CREDENTIAL (증빙), OTHER (기타).
REVIEW_CATEGORIES = [
    ('demo-profile-basic', '기본 프로필 심사 (데모)', 'PROFILE'),
    ('demo-profile-intro', '자기소개·경력 심사 (데모)', 'PROFILE'),
    ('demo-credential-identity', '신분 확인 증빙 심사 (데모)', 'CREDENTIAL'),
    ('demo-credential-training', '교육 이수 증빙 심사 (데모)', 'CREDENTIAL'),
    ('demo-credential-health', '건강 관련 증빙 심사 (데모)', 'CREDENTIAL'),
    ('demo-other-check', '기타 확인 사항 (데모)', 'OTHER'),
]

# The only business event the app supports is REVIEW_ITEM_DECIDED (decision results APPROVE, SUPPLEMENT, REJECT);
# the channels are ALIMTALK and SMS. Bodies are plain text without variables and say they are demo text.
_RESULTS = [
    ('approve', '승인', '제출하신 프로필 항목이 승인되었습니다.'),
    ('supplement', '보완 요청', '제출하신 프로필 항목에 보완이 필요합니다. 내용을 확인하고 다시 제출해 주세요.'),
    ('reject', '반려', '제출하신 프로필 항목이 승인되지 않았습니다. 사유는 심사 결과 화면에서 확인해 주세요.'),
]
_CHANNELS = [('alimtalk', 'ALIMTALK', '알림톡'), ('sms', 'SMS', 'SMS')]
TEMPLATES = [
    {
        'code': f'demo-review-{result}-{channel}', 'version': 1,
        'name': f'항목 심사 {label} 안내 · {channel_label} (데모)',
        'channel': channel_code, 'eventKind': 'REVIEW_ITEM_DECIDED',
        'body': f'[아이돌봄] {text}\n로그인 후 심사 결과 화면에서 자세한 내용을 확인할 수 있습니다.\n(시연용 예시 문안이며 승인된 발송 문안이 아닙니다.)',
    }
    for result, label, text in _RESULTS for channel, channel_code, channel_label in _CHANNELS
]


def env_file(path):
    values = {}
    for line in path.read_text(encoding='utf-8').splitlines():
        if '=' in line and not line.lstrip().startswith('#'):
            key, value = line.split('=', 1)
            values[key.strip()] = value.strip().strip('"\'')
    return values


class App:
    def __init__(self, login, password):
        import requests
        self.session = requests.Session()
        page = self.session.get(BASE + '/login', timeout=30)
        token = re.search(r'name="_csrf"[^>]*value="([^"]+)"', page.text)
        if not token:
            raise RuntimeError('login CSRF missing')
        response = self.session.post(BASE + '/login', data={
            'loginId': login, 'password': password, '_csrf': html.unescape(token.group(1))}, timeout=30, allow_redirects=True)
        if '/login' in response.url:
            raise RuntimeError('login failed')
        page = self.session.get(BASE + '/account', timeout=30)
        token = re.search(r'<meta name="csrf-token" content="([^"]+)"', page.text)
        header = re.search(r'<meta name="csrf-header" content="([^"]+)"', page.text)
        if not token or not header:
            raise RuntimeError('session CSRF missing')
        self.session.headers.update({html.unescape(header.group(1)): html.unescape(token.group(1))})

    def request(self, method, path, **kwargs):
        return self.session.request(method, BASE + path, timeout=kwargs.pop('timeout', 60), **kwargs)

    def close(self):
        self.request('DELETE', '/api/session')


def ensure(app, found_path, put_path, body):
    found = app.request('GET', found_path, headers={'Accept': 'application/json'})
    if found.status_code == 200:
        return 'kept'
    if found.status_code != 404:
        raise RuntimeError(f'GET {found_path}: HTTP {found.status_code}')
    saved = app.request('PUT', put_path, json={**body, 'expectedRevision': -1}, headers={'Accept': 'application/json'})
    if saved.status_code not in (200, 201):
        raise RuntimeError(f'PUT {put_path}: HTTP {saved.status_code}')
    return 'saved'


def seed(app):
    outcome = {'review-categories': {}, 'notification-templates': {}}
    for code, name, target in REVIEW_CATEGORIES:
        path = '/api/admin/review-categories/' + code
        outcome['review-categories'][code] = ensure(app, path, path, {'name': name, 'targetKind': target})
    for item in TEMPLATES:
        path = f"/api/admin/notification-templates/{item['code']}/versions/{item['version']}"
        body = {key: item[key] for key in ('name', 'channel', 'eventKind', 'body')}
        outcome['notification-templates'][item['code']] = ensure(app, path, path, body)
    return outcome


def main():
    app = App(ADMIN_LOGIN, env_file(ENV_FILE)['GCARE_ADMIN_PASSWORD'])
    try:
        for group, rows in seed(app).items():
            for code, state in rows.items():
                print(f'{group} {code}: {state}')
    finally:
        app.close()


if __name__ == '__main__':
    sys.exit(main())
