import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-voucher-claims.html',import.meta.url),'utf8');
const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
const source=readFileSync(new URL('../src/main/frontend/admin-voucher-claims.js',import.meta.url),'utf8');
const load=()=>import('../src/main/frontend/admin-voucher-claims.js');

test('page uses a registered module and no inline script or blocking dialog',()=>{
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/);
  assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm|x-data|@click/);
  assert.match(template,/data-admin-voucher-claims/);
  assert.match(template,/data-api-url=@\{\/api\/admin\/voucher-claims\}/);
  assert.match(template,/integrity="sha384-[^"]+" crossorigin="anonymous"/);
  assert.match(app,/import \{ registerAdminVoucherClaims \} from '\.\/admin-voucher-claims\.js';/);
  assert.match(app,/\['\[data-admin-voucher-claims\]',registerAdminVoucherClaims\]/);
});

test('list and export share one parameter builder; export has no paging',async()=>{
  const {claimListParams,claimExportParams}=await load();
  const state={q:' ab ',status:'SUBMITTED',memberId:' m1 ',categoryCode:'support-a',submittedFrom:'2026-10-01',submittedTo:'2026-10-02',sorting:[{id:'submittedAt',desc:false}],pageIndex:2,pageSize:50};
  const list=claimListParams(state);
  assert.equal(list.get('q'),'ab');assert.equal(list.get('status'),'SUBMITTED');assert.equal(list.get('memberId'),'m1');assert.equal(list.get('categoryCode'),'support-a');
  assert.equal(list.get('submittedFrom'),String(new Date(2026,9,1).getTime()));assert.equal(list.get('submittedTo'),String(new Date(2026,9,3).getTime()));
  assert.equal(list.get('sort'),'submittedAt,asc');assert.equal(list.get('page'),'2');assert.equal(list.get('size'),'50');
  const exported=claimExportParams(state);
  for(const key of ['q','status','memberId','categoryCode','submittedFrom','submittedTo'])assert.equal(exported.get(key),list.get(key));
  assert.equal(exported.has('page'),false);assert.equal(exported.has('size'),false);assert.equal(exported.has('sort'),false);
  const empty=claimListParams({q:'',status:'',memberId:'',categoryCode:'',submittedFrom:'',submittedTo:'',sorting:[{id:'submittedAt',desc:true}],pageIndex:0,pageSize:20});
  assert.equal(empty.has('q'),false);assert.equal(empty.has('status'),false);
});

test('labels and messages are safe text',async()=>{
  const {statusLabel,errorMessage,exportErrorMessage,proofLabel,formatMoney}=await load();
  assert.equal(statusLabel('SUBMITTED'),'제출됨');assert.equal(statusLabel('<b>'),'<b>');
  assert.match(errorMessage(400),/조건/);assert.match(errorMessage(403),/관리자/);
  assert.match(exportErrorMessage(413),/조건을 좁/);assert.match(exportErrorMessage(400),/조건/);
  assert.match(proofLabel({scanStatus:'CLEAN'}),/완료/);assert.match(proofLabel({scanStatus:'QUARANTINED'}),/격리/);
  assert.equal(formatMoney(30000),'30,000원');
});

test('module exports through current filters with fetch and renders text only',()=>{
  assert.match(source,/downloadResponse/);assert.match(source,/export\.csv/);assert.doesNotMatch(source,/innerHTML|\balert\(|\bconfirm\(/);
  assert.match(source,/AbortController/);assert.match(source,/cleanup/);
});

test('registration ignores unrelated pages',async()=>{
  const {registerAdminVoucherClaims}=await load();
  assert.equal(typeof registerAdminVoucherClaims({querySelector:()=>null},{}),'function');
});
