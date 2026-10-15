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

test('processing controls exist in the template without inline script or browser dialogs',()=>{
  for(const hook of ['data-bulk-approve','data-detail-actions','data-action-approve','data-action-reject','data-payout-form','data-detail-payouts','data-payout-difference'])assert.match(template,new RegExp(hook));
  for(const field of ['name="paidOn"','name="amount"','name="transferReference"','name="differenceReason"'])assert.match(template,new RegExp(field));
  assert.match(template,/<label for="vc-paid-on">/);assert.match(template,/<label for="vc-paid-diff">/);
  for(const state of ['APPROVED','REJECTED','PAID','CANCELLED'])assert.match(template,new RegExp(`<option value="${state}">`));
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/);assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm/);
});

test('status labels cover every claim status',async()=>{
  const {statusLabel}=await load();
  assert.deepEqual(['SUBMITTED','CANCELLED','APPROVED','REJECTED','PAID'].map(statusLabel),['제출됨','취소됨','승인됨','반려됨','지급 완료']);
});

test('payout body needs a reason only when the amount differs from the claim total',async()=>{
  const {payoutBody,payoutNeedsReason}=await load();
  assert.equal(payoutNeedsReason(50000,'50000'),false);assert.equal(payoutNeedsReason(50000,'45000'),true);
  const same=payoutBody({paidOn:'2026-10-15',amount:'50000',transferReference:' TR-1 ',differenceReason:'ignored'},50000);
  assert.deepEqual(same.body,{paidOn:'2026-10-15',amount:50000,transferReference:'TR-1'});
  const differs=payoutBody({paidOn:'2026-10-15',amount:'45000',transferReference:'',differenceReason:' 공제 '},50000);
  assert.deepEqual(differs.body,{paidOn:'2026-10-15',amount:45000,differenceReason:'공제'});
  assert.match(payoutBody({paidOn:'2026-10-15',amount:'45000',differenceReason:'  '},50000).error,/차액 사유/);
  for(const amount of ['','0','-1','1.5','abc'])assert.ok(payoutBody({paidOn:'2026-10-15',amount},50000).error,amount);
  assert.ok(payoutBody({paidOn:'',amount:'1'},1).error);assert.ok(payoutBody({paidOn:'2026-10-15',amount:'1',transferReference:'a'.repeat(65)},1).error);
});

test('messages and summaries are plain text and keep cancelled claims out of the amount',async()=>{
  const {processErrorMessage,bulkSummary,summaryText}=await load();
  assert.match(processErrorMessage(409,'VOUCHER_CLAIM_STATE_CONFLICT'),/이미 바뀌어/);assert.match(processErrorMessage(400,'VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED'),/차액 사유/);
  assert.match(processErrorMessage(403,'ACCESS_DENIED'),/관리자/);assert.match(processErrorMessage(500,'<b>x</b>'),/확인하지 못했습니다/);
  assert.equal(bulkSummary({results:[{result:'APPROVED'},{result:'APPROVED'},{result:'CONFLICT'},{result:'NOT_FOUND'},{result:'ALREADY_APPROVED'}]}),'일괄 승인 결과: 승인 2건, 이미 승인 1건, 상태가 달라 제외 1건, 찾을 수 없음 1건.');
  const text=summaryText({claimCount:2,itemCount:2,amountSum:40000,byStatus:{SUBMITTED:{claimCount:1,amountSum:40000},CANCELLED:{claimCount:1,amountSum:70000},PAID:{claimCount:0,amountSum:0}}});
  assert.match(text,/청구 2건\(취소 포함\)/);assert.match(text,/금액 40,000원\(취소 제외\)/);assert.match(text,/취소됨 1건 70,000원/);assert.doesNotMatch(text,/지급 완료/);
});

test('every write waits for a SweetAlert2 answer, sends CSRF and an idempotency key, and never uses native dialogs',()=>{
  assert.doesNotMatch(source,/\balert\(|\bconfirm\(|innerHTML|hx-confirm/);
  for(const call of ['approveClaim','rejectClaim','approveSelected']){
    const start=source.indexOf(`async function ${call}`);const body=source.slice(start,source.indexOf('\n  }\n',start));
    assert.ok(body.indexOf('await swal.fire')>=0&&body.indexOf('await swal.fire')<body.indexOf('send('),call);
    assert.match(body,/isConfirmed !== true/,call);
  }
  const payout=source.slice(source.indexOf('async function submitPayout'));
  assert.ok(payout.indexOf('await swal.fire')>=0&&payout.indexOf('await swal.fire')<payout.indexOf('send('));assert.match(payout,/isConfirmed !== true/);
  assert.match(source,/csrf-token/);assert.match(source,/csrf-header/);assert.match(source,/'Idempotency-Key'/);assert.match(source,/randomUUID/);
  assert.match(source,/input: 'textarea'/);assert.match(source,/inputValidator/);
  assert.match(source,/if \(!active \|\| acting\) return;/);assert.match(source,/showDemoNotification/);
  assert.match(source,/actionController\?\.abort\(\)/);assert.match(source,/removeEventListener\('change', selection\)/);
});
