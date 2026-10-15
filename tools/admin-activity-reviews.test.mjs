import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-activity-reviews.html',import.meta.url),'utf8');
const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
const load=()=>import('../src/main/frontend/admin-activity-reviews.js');

test('page uses a registered module, context-path URL and no blocking dialogs or sending',()=>{
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/,'inline script must move to a module');
  assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm|x-data|@click/);
  assert.match(template,/data-admin-activity-reviews/);
  assert.match(template,/data-api-url=@\{\/api\/admin\/activity-reviews\}/);
  assert.match(template,/@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js/);
  assert.doesNotMatch(template,/data-prompt-disabled/);
  assert.match(template,/<button[^>]*data-remind[^>]*disabled|<button[^>]*disabled[^>]*data-remind/);
  assert.match(template,/독려 발송/);
  assert.match(app,/import \{ registerAdminActivityReviews \} from '\.\/admin-activity-reviews\.js';/);
  assert.match(app,/\['\[data-admin-activity-reviews\]',registerAdminActivityReviews\]/);
});

test('list query carries server filters, period, sort and page',async()=>{
  const {reviewListParams}=await load();
  const params=reviewListParams({q:' ar-1 ',activityReport:'MISSING',review:'',careEndFrom:'2026-10-01',careEndTo:'2026-10-02',sorting:[{id:'careEndAt',desc:false}],pageIndex:2,pageSize:50});
  assert.equal(params.get('q'),'ar-1');assert.equal(params.get('activityReport'),'MISSING');assert.equal(params.has('review'),false);
  assert.equal(params.get('careEndFrom'),String(new Date(2026,9,1).getTime()));
  assert.equal(params.get('careEndTo'),String(new Date(2026,9,3).getTime()),'end date is inclusive in local time');
  assert.equal(params.get('sort'),'careEndAt,asc');assert.equal(params.get('page'),'2');assert.equal(params.get('size'),'50');
  const empty=reviewListParams({q:'',activityReport:'',review:'',careEndFrom:'',careEndTo:'',sorting:[{id:'careEndAt',desc:true}],pageIndex:0,pageSize:20});
  assert.equal(empty.has('q'),false);assert.equal(empty.has('careEndFrom'),false);assert.equal(empty.get('sort'),'careEndAt,desc');
});

test('labels and error messages are safe text',async()=>{
  const {reportingStatusLabel,errorMessage,activityLabel,reviewLabel}=await load();
  assert.equal(reportingStatusLabel('BOTH_PENDING'),'양측 미등록');assert.equal(reportingStatusLabel('<b>'),'<b>');
  assert.match(errorMessage(400),/조건/);assert.match(errorMessage(403),/관리자/);assert.match(errorMessage(503),/다시/);
  assert.equal(activityLabel({registered:false}),'미등록');assert.match(activityLabel({registered:true,activityFlag:'INACTIVE',inactiveReasonCode:'USER_NO_SHOW'}),/미활동.*이용자 부재/);assert.doesNotMatch(reviewLabel({registered:true,usageFlag:'UNUSED',unusedReasonCode:'MUTUAL_CANCEL'}),/MUTUAL_CANCEL/);
  assert.equal(reviewLabel({registered:false}),'미등록');assert.match(reviewLabel({registered:true,usageFlag:'USED',score:5}),/이용.*5/);
});

test('registration ignores unrelated pages',async()=>{
  const {registerAdminActivityReviews}=await load();
  assert.equal(typeof registerAdminActivityReviews({querySelector:()=>null},{}),'function');
});

test('reminder helpers pick targets, explain outcomes and map errors',async()=>{
  const {reminderEligible,reminderSummary,reminderErrorMessage}=await load();
  assert.equal(reminderEligible({activityReport:{registered:false},satisfactionReview:{registered:false}}),true);
  assert.equal(reminderEligible({activityReport:{registered:true},satisfactionReview:{registered:false}}),true);
  assert.equal(reminderEligible({activityReport:{registered:false},satisfactionReview:{registered:true,completed:true}}),true);
  assert.equal(reminderEligible({activityReport:{registered:true},satisfactionReview:{registered:true,completed:true}}),false);
  assert.equal(reminderEligible({activityReport:{registered:true},satisfactionReview:{registered:true,completed:false}}),true);
  const text=reminderSummary({created:3,skipped:2,skippedByReason:{ALREADY_NOTIFIED:1,ALREADY_REGISTERED:1}});
  assert.match(text,/3건/);assert.match(text,/오늘 이미 안내/);assert.match(text,/이미 등록/);
  assert.match(reminderSummary({created:0,skipped:0,skippedByReason:{}}),/0건/);
  assert.match(reminderErrorMessage(400),/선택/);assert.match(reminderErrorMessage(403),/관리자/);assert.match(reminderErrorMessage(409),/다시/);assert.match(reminderErrorMessage(503),/잠시/);
});

test('module sends reminders with CSRF through a SweetAlert2 confirmation and shows the demo preview',()=>{
  const source=readFileSync(new URL('../src/main/frontend/admin-activity-reviews.js',import.meta.url),'utf8');
  assert.match(source,/method:\s*'POST'/);
  assert.match(source,/csrf-token/);
  assert.match(source,/swal\.fire/);
  assert.match(source,/showDemoNotification/);
  assert.match(source,/dataset\.remindUrl/);
  assert.match(template,/data-remind-url=@\{\/api\/admin\/next-day-notices\/reminders\}/);
  assert.doesNotMatch(source,/\balert\(|\bconfirm\(|hx-confirm/);
});

test('mismatch filter is sent only when selected',async()=>{
  const {reviewListParams}=await load();
  const base={q:'',activityReport:'',review:'',careEndFrom:'',careEndTo:'',sorting:[{id:'careEndAt',desc:true}],pageIndex:0,pageSize:20};
  assert.equal(reviewListParams({...base,mismatch:'true'}).get('mismatch'),'true');
  assert.equal(reviewListParams({...base,mismatch:''}).has('mismatch'),false);
  assert.equal(reviewListParams(base).has('mismatch'),false);
  assert.match(template,/name="mismatch"/);
});
