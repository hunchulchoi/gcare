import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/caregiver-search.html',import.meta.url),'utf8');
const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
const load=()=>import('../src/main/frontend/caregiver-search.js');

test('page uses a registered module, context-path URLs and no blocking dialogs',()=>{
  assert.doesNotMatch(template,/<script(?![^>]*\bsrc=)[^>]*>/,'inline script must move to a module');
  assert.doesNotMatch(template,/\balert\(|\bconfirm\(|hx-confirm|x-data|@click|bootstrap/);
  assert.match(template,/data-caregiver-search/);
  for(const attr of ['api-url=@{/api/caregivers}','profile-url=@{/api/caregivers}','match-url=@{/api/match-requests}','demands-url=@{/api/care-demands}','login-url=@{/login}'])
    assert.ok(template.includes('data-'+attr),attr);
  assert.match(template,/@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js"[^>]*integrity="sha384-[^"]+"[^>]*crossorigin="anonymous"/);
  assert.match(app,/import \{ registerCaregiverSearch \} from '\.\/caregiver-search\.js';/);
  assert.match(app,/\['\[data-caregiver-search\]',registerCaregiverSearch\]/);
});

test('search query carries only filled filters, period, sort and page',async()=>{
  const {searchParams}=await load();
  const params=searchParams({q:' nurse ',regionCode:'R1',careType:'',qualification:'',ageBand:'INFANT',maxHourlyRate:'15000',
    careStartAt:'2026-10-20T09:00',careEndAt:'2026-10-20T13:00',declaredAvailable:true,demandSnapshotId:'',sorting:[{id:'hourlyRate',desc:false}],pageIndex:2,pageSize:50});
  assert.equal(params.get('q'),'nurse');assert.equal(params.get('regionCode'),'R1');assert.equal(params.has('careType'),false);
  assert.equal(params.get('ageBand'),'INFANT');assert.equal(params.get('maxHourlyRate'),'15000');
  assert.equal(params.get('careStartAt'),String(new Date(2026,9,20,9,0).getTime()));
  assert.equal(params.get('careEndAt'),String(new Date(2026,9,20,13,0).getTime()));
  assert.equal(params.get('declaredAvailable'),'true');assert.equal(params.has('demandSnapshotId'),false);
  assert.equal(params.get('sort'),'hourlyRate,asc');assert.equal(params.get('page'),'2');assert.equal(params.get('size'),'50');
});

test('snapshot selection is sent and an unset period is omitted',async()=>{
  const {searchParams}=await load();
  const params=searchParams({q:'',demandSnapshotId:'00000000-0000-4000-8000-000000000001',careStartAt:'',careEndAt:'',declaredAvailable:false,sorting:[{id:'publishedAt',desc:true}],pageIndex:0,pageSize:20});
  assert.equal(params.get('demandSnapshotId'),'00000000-0000-4000-8000-000000000001');
  assert.equal(params.has('careStartAt'),false);assert.equal(params.has('declaredAvailable'),false);assert.equal(params.get('sort'),'publishedAt,desc');
});

test('match request failures are explained in Korean without leaking codes',async()=>{
  const {matchErrorMessage}=await load();
  for(const code of ['MATCH_LIMIT_REACHED','DUPLICATE_MATCH_REQUEST','MATCH_SCHEDULE_CONFLICT','MATCH_CAREGIVER_NOT_ELIGIBLE','MATCH_ALREADY_CONFIRMED']) {
    const message=matchErrorMessage(409,code);
    assert.match(message,/[가-힣]/);assert.doesNotMatch(message,/MATCH_/);
  }
  assert.notEqual(matchErrorMessage(409,'MATCH_LIMIT_REACHED'),matchErrorMessage(409,'DUPLICATE_MATCH_REQUEST'));
  assert.match(matchErrorMessage(404,'DEMAND_SNAPSHOT_NOT_FOUND'),/수요/);
  assert.match(matchErrorMessage(500,undefined),/다시/);
});

test('public fields render as readable text and unknown values stay safe',async()=>{
  const {fieldText,approvalText,availabilityText}=await load();
  assert.equal(fieldText('regionCodes',['R1','R2']),'R1, R2');
  assert.equal(fieldText('desiredHourlyRate',12000),'12,000원');
  assert.equal(fieldText('careTypes',undefined),'-');
  assert.equal(fieldText('selfIntroduction','<b>x</b>'),'<b>x</b>');
  assert.equal(approvalText({validUntil:'2027-01-31'}),'2027-01-31까지 유효');
  assert.equal(approvalText({validUntil:null}),'승인됨 (종료일 없음)');
  assert.equal(availabilityText('DECLARED'),'기간 전체 가능 일정 등록');
  assert.equal(availabilityText('NOT_DECLARED'),'가능 일정 미등록 (충돌 없음)');
  assert.equal(availabilityText('NOT_REQUESTED'),'기간 미지정');
});

test('list errors map to retry guidance',async()=>{
  const {errorMessage}=await load();
  assert.match(errorMessage(400,'INVALID_CAREGIVER_PERIOD'),/기간/);
  assert.match(errorMessage(503,'CAREGIVER_SEARCH_POOL_LIMIT'),/조건/);
  assert.match(errorMessage(403,'ACCESS_DENIED'),/권한|동의/);
  assert.match(errorMessage(500,undefined),/다시 조회/);
});

test('satisfaction summary text shows the average with count or a shortage notice',async()=>{
  const {satisfactionText}=await load();
  assert.equal(satisfactionText({average:4.3,count:12,insufficient:false}),'평균 4.3 (12건)');
  assert.equal(satisfactionText({average:4,count:3,insufficient:false}),'평균 4.0 (3건)');
  assert.equal(satisfactionText({average:null,count:2,insufficient:true}),'후기 부족 (2건)');
  assert.equal(satisfactionText({average:null,count:0,insufficient:true}),'후기 부족 (0건)');
  assert.equal(satisfactionText(undefined),'-');
  assert.equal(satisfactionText({average:'<b>',count:1,insufficient:false}),'-');
});

test('region, care type and age band filters are selects filled from the code catalog',()=>{
  for(const name of ['regionCode','careType','ageBand']) {
    assert.match(template,new RegExp(`<select[^>]*name="${name}"`),`${name} must be a select`);
    assert.doesNotMatch(template,new RegExp(`<input[^>]*name="${name}"`));
  }
  const source=readFileSync(new URL('../src/main/frontend/caregiver-search.js',import.meta.url),'utf8');
  assert.match(source,/fillSelect\(/);
});

test('result cells show Korean labels for stored codes and keep unknown codes',async()=>{
  const {fieldText}=await load();
  assert.equal(fieldText('regionCodes',['SEOUL-GN','ZZ']),'서울 강남구, ZZ');
  assert.equal(fieldText('careTypes',['AFTER_SCHOOL']),'방과후 돌봄');
  assert.equal(fieldText('availableAgeBands',['INFANT','TODDLER']),'영아(만 0~2세), 유아(만 3~4세)');
  assert.equal(fieldText('gender','F'),'여성');
});

test('favorite toggle accessible name contains its visible text', () => {
  const source = readFileSync(new URL('../src/main/frontend/caregiver-search.js', import.meta.url), 'utf8');
  assert.match(source, /aria-label', `\$\{text\}: \$\{label\}`/);
  assert.match(source, /button\.textContent = text;/);
  assert.doesNotMatch(source, /관심 돌보미`\)/);
});

test('results are a responsive card list with a sort select instead of a data table',()=>{
  assert.doesNotMatch(template,/<table\b/);
  assert.match(template,/<ul[^>]*data-caregiver-cards[^>]*>/);
  assert.match(template,/<ul[^>]*class="caregiver-cards"/);
  assert.match(template,/<select[^>]*name="sortKey"/);
  for(const value of ['publishedAt,desc','rating,desc','hourlyRate,asc','hourlyRate,desc','availability,desc']) assert.ok(template.includes(`value="${value}"`),value);
  assert.match(template,/class="krds-pagination"/);
  assert.match(template,/data-table-prev/);
  assert.match(template,/<label for="cs-sort">/);
});

test('explanations are one line each and rule details sit in a disclosure',()=>{
  const intro=template.match(/<h1>돌보미 찾기<\/h1>\s*<p>([^<]*)<\/p>/);
  assert.ok(intro,'intro paragraph');
  assert.ok(intro[1].length<=60,`intro too long: ${intro[1].length}`);
  assert.match(template,/<details[^>]*>\s*<summary>자세히 보기<\/summary>/);
  assert.doesNotMatch(template,/점수나 퍼센트로 순위를 매기지 않습니다\. 표에는/);
});

test('the card list renders cards and an empty state that offers a reset action',()=>{
  const source=readFileSync(new URL('../src/main/frontend/caregiver-search.js',import.meta.url),'utf8');
  assert.match(source,/조건 초기화/);
  assert.match(source,/buildCard\(/);
  assert.doesNotMatch(source,/createElement\('tr'\)|getVisibleCells/);
});
