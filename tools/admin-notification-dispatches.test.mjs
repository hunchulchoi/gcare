import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-notification-dispatches.html',import.meta.url),'utf8');
const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
const load=()=>import('../src/main/frontend/admin-notification-dispatches.js');
const demo=()=>import('../src/main/frontend/demo-notification.js');

test('page uses a registered module, context-path URL, CDN with SRI and no blocking dialogs',()=>{
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/);
  assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm|x-data|@click/);
  assert.match(template,/data-admin-notification-dispatches/);
  assert.match(template,/data-api-url=@\{\/api\/admin\/notification-dispatches\}/);
  assert.match(template,/@tanstack\/table-core@8\.21\.3[^"]*"[^>]*integrity="sha384-[^"]+"[^>]*crossorigin="anonymous"/);
  assert.match(template,/데모 버전입니다 — 실제로 발송되지 않습니다/);
  assert.match(app,/import \{ registerAdminNotificationDispatches \} from '\.\/admin-notification-dispatches\.js';/);
  assert.match(app,/\['\[data-admin-notification-dispatches\]',registerAdminNotificationDispatches\]/);
});

test('list and stats share filters; list adds sort and page',async()=>{
  const {filterParams,listParams}=await load();
  const state={q:' REVIEW ',status:'SENT',channel:'',eventKind:'K',recipientMemberId:'cg-1',createdFrom:'2026-10-01',createdTo:'2026-10-02'};
  const stats=filterParams(state);
  assert.equal(stats.get('q'),'REVIEW');assert.equal(stats.get('status'),'SENT');assert.equal(stats.has('channel'),false);assert.equal(stats.get('recipientMemberId'),'cg-1');
  assert.equal(stats.get('createdFrom'),String(new Date(2026,9,1).getTime()));assert.equal(stats.get('createdTo'),String(new Date(2026,9,3).getTime()));
  assert.equal(stats.has('sort'),false);assert.equal(stats.has('page'),false);
  const list=listParams({...state,sorting:[{id:'createdAt',desc:false}],pageIndex:2,pageSize:50});
  assert.equal(list.get('sort'),'createdAt,asc');assert.equal(list.get('page'),'2');assert.equal(list.get('size'),'50');assert.equal(list.get('status'),'SENT');
});

test('labels keep demo completion distinct from real success and escape nothing as html',async()=>{
  const {statusLabel,resultLabel,statCards,processSummary,errorMessage}=await load();
  assert.notEqual(statusLabel('SENT'),statusLabel('DEMO_SENT'));assert.match(statusLabel('DEMO_SENT'),/미발송/);assert.match(resultLabel('DEMO'),/미발송/);
  assert.equal(statusLabel('<b>'),'<b>');
  const cards=Object.fromEntries(statCards({total:4,byStatus:{SENT:1,DEMO_SENT:2},attemptsByResult:{DEMO:2},byChannel:{}}));
  assert.equal(cards['실제 발송 성공'],1);assert.equal(cards['데모 완료(미발송)'],2);assert.equal(cards['시도: 데모'],2);
  assert.match(processSummary({claimed:3,sent:1,demo:2}),/데모 2/);
  assert.match(errorMessage(403),/관리자/);
});

test('demo dialog content is built from text nodes only',async()=>{
  const {buildDemoContent,showDemoNotification,DEMO_NOTICE}=await demo();
  const make=tag=>({tag,children:[],style:{},className:'',textContent:'',append(...c){this.children.push(...c);}});
  const doc={createElement:make};
  const root=buildDemoContent(doc,{title:'<img onerror=x>',body:'line',values:{eventKind:'K'}});
  const flat=n=>[n,...n.children.flatMap(flat)];
  assert.ok(flat(root).some(n=>n.textContent==='<img onerror=x>'));assert.ok(flat(root).some(n=>n.textContent===DEMO_NOTICE));
  assert.ok(flat(root).every(n=>n.innerHTML===undefined));
  let call;
  await showDemoNotification({title:'t',body:'b'},{fire:o=>{call=o;return Promise.resolve({});}},doc);
  assert.equal(call.title,DEMO_NOTICE);assert.equal(typeof call.html,'object');
});

test('registration ignores unrelated pages',async()=>{
  const {registerAdminNotificationDispatches}=await load();
  assert.equal(typeof registerAdminNotificationDispatches({querySelector:()=>null},{}),'function');
});
