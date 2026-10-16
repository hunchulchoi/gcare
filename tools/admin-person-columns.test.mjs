import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const load = () => import('../src/main/frontend/table-cell.js');

test('personText shows the name with the id beside it and falls back to the id', async () => {
  const { personText } = await load();
  assert.equal(personText('홍길동', 'demo-cg-04'), '홍길동 (demo-cg-04)');
  assert.equal(personText(null, 'demo-cg-04'), 'demo-cg-04');
  assert.equal(personText('  ', 'demo-cg-04'), 'demo-cg-04');
  assert.equal(personText('홍길동', ''), '홍길동');
  assert.equal(personText(undefined, null), '-');
});

test('admin list columns are headed 이용자/돌보미 and render the name beside the id', () => {
  const match = read('src/main/frontend/admin-match-requests.js');
  const activity = read('src/main/frontend/admin-activity-reviews.js');
  const claims = read('src/main/frontend/admin-voucher-claims.js');
  const eligible = read('src/main/frontend/admin-voucher-eligible-users.js');
  assert.match(match, /personText\(value\.memberName,value\.memberId\)/);
  assert.match(match, /personText\(value\.caregiverName,value\.caregiverId\)/);
  assert.match(match, /\['이용자',personText\(request\.memberName,request\.memberId\)\],\['돌보미',personText\(request\.caregiverName,request\.caregiverId\)\]/);
  assert.match(activity, /header: '이용자'[^\n]*personText\(row\.memberName, row\.memberId\)/);
  assert.match(activity, /header: '돌보미'[^\n]*personText\(row\.caregiverName, row\.caregiverId\)/);
  assert.match(claims, /header: '청구자'[^\n]*personText\(row\.memberName, row\.memberId\)/);
  assert.match(claims, /personText\(detail\.memberName, detail\.memberId\)/);
  assert.match(claims, /personText\(item\.caregiverName, item\.caregiverId\)/);
  assert.match(eligible, /personText\(value\.memberName,value\.memberId\)/);
  for (const [name, code] of [['match', match], ['activity', activity], ['claims', claims]]) assert.doesNotMatch(code, /(이용자|돌보미) 식별자/, name);
});

test('match request page searches names and no longer announces a pending connection', () => {
  const template = read('src/main/webapp/WEB-INF/templates/admin-match-requests.html');
  const source = read('src/main/frontend/admin-match-requests.js');
  assert.doesNotMatch(template, /연결 후 제공|지원하지 않습니다/);
  assert.match(template, /<label for="match-query">[^<]*이름[^<]*<\/label><input id="match-query" name="q" type="search"/);
  assert.match(template, /<th scope="col">이용자<\/th><th scope="col">돌보미<\/th>/);
  assert.match(source, /query\.set\('q'/);
  assert.match(source, /data\.nameSearchAvailable!==true/);
});
