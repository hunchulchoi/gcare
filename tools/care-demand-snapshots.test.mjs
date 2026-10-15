import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/care-demand-snapshots.html',import.meta.url),'utf8');
const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
const load=()=>import('../src/main/frontend/care-demand-snapshots.js');

test('snapshot page uses a registered module, context-path URLs and no blocking browser dialogs',()=>{
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/,'inline script must move to a module');
  assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm/);
  assert.doesNotMatch(template,/x-data|@click/,'the module owns the table and detail DOM');
  assert.match(template,/data-demand-snapshots/);
  assert.match(template,/data-api-url=@\{\/api\/care-demands\/\{id\}\/snapshots\(id=\$\{demandId\}\)\}/);
  assert.match(template,/@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js/);
  assert.match(app,/import \{ registerDemandSnapshots \} from '\.\/care-demand-snapshots\.js';/);
  assert.match(app,/\['\[data-demand-snapshots\]',registerDemandSnapshots\]/);
});

test('list query carries server search, captured range, sort and page without sensitive values',async()=>{
  const {snapshotListParams}=await load();
  const params=snapshotListParams({q:' 12 ',capturedFrom:'2026-10-01',capturedTo:'2026-10-02',sorting:[{id:'capturedAt',desc:false}],pageIndex:2,pageSize:50});
  assert.equal(params.get('q'),'12');
  assert.equal(params.get('capturedFrom'),String(new Date(2026,9,1).getTime()));
  assert.equal(params.get('capturedTo'),String(new Date(2026,9,3).getTime()),'end date is inclusive in local time');
  assert.equal(params.get('sort'),'capturedAt,asc');assert.equal(params.get('page'),'2');assert.equal(params.get('size'),'50');
  const empty=snapshotListParams({q:'',capturedFrom:'',capturedTo:'',sorting:[{id:'snapshotNo',desc:true}],pageIndex:0,pageSize:20});
  assert.equal(empty.has('q'),false);assert.equal(empty.has('capturedFrom'),false);assert.equal(empty.get('sort'),'snapshotNo,desc');
});

test('detail URL keeps the server context path and encodes identifiers',async()=>{
  const {snapshotDetailUrl}=await load();
  assert.equal(snapshotDetailUrl('/gcare/api/care-demands/d1/snapshots','a/b?c'),'/gcare/api/care-demands/d1/snapshots/a%2Fb%3Fc');
});

test('snapshot labels and error messages are safe text for unknown values',async()=>{
  const {snapshotErrorMessage,yesNo,genderLabel}=await load();
  assert.match(snapshotErrorMessage(400),/조건/);assert.match(snapshotErrorMessage(403),/권한/);
  assert.match(snapshotErrorMessage(404),/찾을 수 없/);assert.match(snapshotErrorMessage(503),/다시/);
  assert.equal(yesNo(true),'예');assert.equal(yesNo(false),'아니요');assert.equal(yesNo('x'),'-');
  assert.equal(genderLabel('M'),'남아');assert.equal(genderLabel('<b>'),'<b>');assert.equal(genderLabel(null),'-');
});

test('snapshot registration ignores unrelated pages',async()=>{
  const {registerDemandSnapshots}=await load();
  assert.equal(typeof registerDemandSnapshots({querySelector:()=>null},{}),'function');
});
