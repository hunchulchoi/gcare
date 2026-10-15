#!/usr/bin/env python3
"""Re-applies each demo account's current consent choice to the newest published consent documents.

Run after tools/demo-seed/consent-documents.sql publishes a new version. Uses only the app REST API
(login form + /api/me/consents). Idempotent: items already on the newest version are skipped.
Passwords are read from files outside the repository and are never printed.

  python3 tools/demo-seed/consents.py [--base http://127.0.0.1:18080/gcare]
"""
import argparse, html, http.cookiejar, json, os, re, sys, urllib.parse, urllib.request

CONFIG = os.path.expanduser('~/.config/gcare')


def accounts():
    """(login ID, password) for every demo user, demo caregiver and stage user/caregiver account."""
    def read(name):
        path = os.path.join(CONFIG, name)
        if not os.path.exists(path): return {}
        pairs = {}
        for line in open(path, encoding='utf-8'):
            line = line.strip()
            if line and not line.startswith('#') and '=' in line:
                key, value = line.split('=', 1)
                pairs[key.strip()] = value.strip().strip('"\'')
        return pairs
    result = [(k, v) for k, v in read('demo-users.env').items() if k.startswith('demo-user-')]
    for key, value in read('demo-caregivers.env').items():
        match = re.fullmatch(r'DEMO_CG_(\d+)_PASSWORD', key)
        if match: result.append(('demo-cg-' + match.group(1), value))
    stage = read('stage-app.env')
    for key, login in (('GCARE_USER_PASSWORD', 'stage-user'), ('GCARE_CAREGIVER_PASSWORD', 'stage-caregiver')):
        if key in stage: result.append((login, stage[key]))
    return sorted(result)


class Session:
    def __init__(self, base):
        self.base = base.rstrip('/')
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.csrf = None

    def request(self, method, path, body=None, form=None):
        headers, data = {}, None
        if form is not None:
            data = urllib.parse.urlencode(form).encode()
            headers['Content-Type'] = 'application/x-www-form-urlencoded'
        elif body is not None:
            data = json.dumps(body).encode()
            headers['Content-Type'] = 'application/json'
        if self.csrf and method != 'GET': headers[self.csrf[0]] = self.csrf[1]
        try:
            with self.opener.open(urllib.request.Request(self.base + path, data=data, method=method, headers=headers), timeout=30) as response:
                return response.status, response.geturl(), response.read().decode('utf-8')
        except urllib.error.HTTPError as error:
            return error.code, error.geturl(), error.read().decode('utf-8', 'replace')

    def login(self, login_id, password):
        _, _, page = self.request('GET', '/login')
        token = re.search(r'name="_csrf"[^>]*value="([^"]+)"', page)
        status, url, page = self.request('POST', '/login', form={'loginId': login_id, 'password': password, '_csrf': html.unescape(token.group(1))})
        if status != 200 or url.endswith('/login?error'): return False
        token = re.search(r'<meta name="csrf-token" content="([^"]+)"', page)
        header = re.search(r'<meta name="csrf-header" content="([^"]+)"', page)
        self.csrf = (header.group(1), html.unescape(token.group(1)))
        return True


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--base', default='http://127.0.0.1:18080/gcare')
    args = parser.parse_args()
    totals = {'updated': 0, 'current': 0, 'unset': 0, 'failed': 0}
    for login_id, password in accounts():
        session = Session(args.base)
        if not session.login(login_id, password):
            print(f'{login_id}: login failed'); totals['failed'] += 1; continue
        status, _, body = session.request('GET', '/api/me/consents')
        if status != 200:
            print(f'{login_id}: consent list {status}'); totals['failed'] += 1; continue
        for item in json.loads(body):
            if item['state'] is None or item['state'] == 'WITHDRAWN': totals['unset'] += 1; continue
            if item['savedDocumentVersion'] == item['documentVersion']: totals['current'] += 1; continue
            status, _, _ = session.request('PUT', '/api/me/consents/' + item['itemCode'], body={
                'documentVersion': item['documentVersion'], 'state': item['state'], 'expectedRevision': item['revision']})
            if status == 200: totals['updated'] += 1
            else: print(f"{login_id} {item['itemCode']}: {status}"); totals['failed'] += 1
    print(json.dumps(totals))
    return 1 if totals['failed'] else 0


if __name__ == '__main__':
    sys.exit(main())
