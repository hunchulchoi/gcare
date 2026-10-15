import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/favorite-caregivers.html', import.meta.url), 'utf8');
const search = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/caregiver-search.html', import.meta.url), 'utf8');
const searchScript = readFileSync(new URL('../src/main/frontend/caregiver-search.js', import.meta.url), 'utf8');
const app = readFileSync(new URL('../src/main/frontend/app.js', import.meta.url), 'utf8');
const load = () => import('../src/main/frontend/favorite-caregivers.js');

test('page uses a registered module, context-path URLs and no blocking dialogs', () => {
  assert.doesNotMatch(template, /<script(?![^>]*\bsrc=)[^>]*>/, 'inline script must move to a module');
  assert.doesNotMatch(template, /\balert\(|\bconfirm\(|hx-confirm|x-data|@click|bootstrap/);
  assert.match(template, /data-favorite-caregivers/);
  for (const attr of ['api-url=@{/api/user/favorite-caregivers}', 'profile-url=@{/api/caregivers}', 'search-url=@{/user/caregivers}', 'login-url=@{/login}']) {
    assert.ok(template.includes('data-' + attr), attr);
  }
  assert.match(template, /@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js"[^>]*integrity="sha384-[^"]+"[^>]*crossorigin="anonymous"/);
  assert.match(app, /import \{ registerFavoriteCaregivers \} from '\.\/favorite-caregivers\.js';/);
  assert.match(app, /\['\[data-favorite-caregivers\]',registerFavoriteCaregivers\]/);
});

test('search page exposes the favorite endpoint and a favorites-only filter', () => {
  assert.ok(search.includes('data-favorites-url=@{/api/user/favorite-caregivers}'));
  assert.match(search, /name="favoriteOnly"/);
  assert.match(searchScript, /aria-pressed/);
  assert.match(searchScript, /import \{[^}]*setFavorite[^}]*\} from '\.\/favorite-caregivers\.js';/);
});

test('list query carries only filled conditions, sort and page', async () => {
  const { favoriteParams } = await load();
  const params = favoriteParams({ q: ' abc ', status: '', sorting: [{ id: 'createdAt', desc: true }], pageIndex: 1, pageSize: 20 });
  assert.equal(params.get('q'), 'abc');
  assert.equal(params.has('status'), false);
  assert.equal(params.get('sort'), 'createdAt,desc');
  assert.equal(params.get('page'), '1');
  assert.equal(params.get('size'), '20');
  assert.equal(favoriteParams({ q: '', status: 'UNAVAILABLE', sorting: [{ id: 'caregiverId', desc: false }], pageIndex: 0, pageSize: 50 }).get('status'), 'UNAVAILABLE');
});

test('status and summary text are readable and unavailable rows show no profile', async () => {
  const { statusText, summaryText, errorMessage, writeErrorMessage } = await load();
  assert.equal(statusText('AVAILABLE'), '현재 승인됨');
  assert.match(statusText('UNAVAILABLE'), /승인|공개/);
  assert.equal(summaryText({ status: 'UNAVAILABLE', fields: { regionCodes: ['R1'] } }), '-');
  assert.equal(summaryText({ status: 'AVAILABLE', fields: { regionCodes: ['R1', 'R2'], desiredHourlyRate: 12000 } }), '지역 R1, R2 · 시급 12,000원');
  assert.equal(summaryText({ status: 'AVAILABLE', fields: {} }), '공개된 항목 없음');
  assert.match(errorMessage(403), /권한|동의/);
  assert.match(errorMessage(500), /다시/);
  assert.match(writeErrorMessage(409, 'FAVORITE_LIMIT_REACHED'), /100/);
  assert.match(writeErrorMessage(404, 'FAVORITE_CAREGIVER_NOT_FOUND'), /승인/);
  assert.doesNotMatch(writeErrorMessage(409, 'FAVORITE_LIMIT_REACHED'), /FAVORITE_/);
});

test('search query sends favoriteOnly only when checked', async () => {
  const { searchParams } = await import('../src/main/frontend/caregiver-search.js');
  const base = { q: '', sorting: [{ id: 'publishedAt', desc: true }], pageIndex: 0, pageSize: 20 };
  assert.equal(searchParams({ ...base, favoriteOnly: true }).get('favoriteOnly'), 'true');
  assert.equal(searchParams({ ...base, favoriteOnly: false }).has('favoriteOnly'), false);
});

test('setFavorite sends PUT or DELETE with the CSRF header and no body', async () => {
  const { setFavorite } = await load();
  const calls = [];
  const doc = { querySelector: name => ({ content: name.includes('token') ? 'T' : 'X-CSRF' }) };
  const fetcher = async (url, init) => { calls.push([url, init]); return { ok: true, status: init.method === 'DELETE' ? 204 : 200 }; };
  await setFavorite(doc, '/gcare/api/user/favorite-caregivers', 'cg 1', true, undefined, fetcher);
  await setFavorite(doc, '/gcare/api/user/favorite-caregivers', 'cg 1', false, undefined, fetcher);
  assert.equal(calls[0][0], '/gcare/api/user/favorite-caregivers/cg%201');
  assert.equal(calls[0][1].method, 'PUT');
  assert.equal(calls[1][1].method, 'DELETE');
  assert.equal(calls[0][1].headers['X-CSRF'], 'T');
  assert.equal(calls[0][1].body, undefined);
});

test('favorites table has a satisfaction column that is empty for unavailable caregivers',async()=>{
  const {satisfactionColumnText}=await load();
  assert.equal(satisfactionColumnText({status:'AVAILABLE',satisfaction:{average:4.3,count:12,insufficient:false}}),'평균 4.3 (12건)');
  assert.equal(satisfactionColumnText({status:'AVAILABLE',satisfaction:{average:null,count:2,insufficient:true}}),'후기 부족 (2건)');
  assert.equal(satisfactionColumnText({status:'UNAVAILABLE'}),'-');
});
