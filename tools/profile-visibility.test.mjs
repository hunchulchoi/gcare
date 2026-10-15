import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {visibilityPolicyError,visibilityRecordError,visibilitySelectionError,visibilitySnapshotText,registerProfileVisibility} from '../src/main/frontend/profile-visibility.js';
const policy=()=>({saveAvailable:true,allowedFields:['qualifications','careTypes'],policyVersion:'synthetic-v1',effectiveForSearch:true,effectiveForDetail:true});
const record=()=>({ruleKey:'current',revision:0,visibleFields:['careTypes'],policyVersion:'synthetic-v1',updatedAt:0,effectiveForSearch:true,effectiveForDetail:true});
test('explicit policy accepts only known unique fields and disabled policy has no implicit public defaults',()=>{
 assert.equal(visibilityPolicyError(policy()),null);assert.equal(visibilityPolicyError({...policy(),saveAvailable:false,allowedFields:[],policyVersion:null}),null);
 for(const change of [{allowedFields:['unknown']},{allowedFields:['careTypes','careTypes']},{allowedFields:[]},{policyVersion:null},{effectiveForDetail:false}])assert.ok(visibilityPolicyError({...policy(),...change}));
});
test('current draft rejects malformed revisions fields dates and unexpected activation',()=>{
 assert.equal(visibilityRecordError(record()),null);assert.equal(visibilityRecordError({...record(),visibleFields:[]}),null);
 for(const change of [{ruleKey:'wrong'},{revision:-1},{revision:0.5},{visibleFields:['phone']},{visibleFields:['careTypes','careTypes']},{updatedAt:9e15},{effectiveForSearch:false}])assert.ok(visibilityRecordError({...record(),...change}));
});
test('selections keep empty set explicit and cannot bypass allowed fields',()=>{
 assert.equal(visibilitySelectionError([],policy()),null);assert.equal(visibilitySelectionError(['careTypes'],policy()),null);
 for(const fields of [null,['birthYearMonth'],['careTypes','careTypes'],['constructor']])assert.ok(visibilitySelectionError(fields,policy()));
 assert.ok(visibilitySelectionError([], {...policy(),saveAvailable:false}));
});
test('history validates immutable identity actor and revision before displaying snapshot',()=>{
 const history={eventId:'11111111-1111-4111-8111-111111111111',revision:3,visibleFields:['qualifications'],policyVersion:'synthetic-v1',actorMemberId:'admin',occurredAt:0};
 assert.equal(visibilityRecordError(history,true),null);
 for(const changed of [{eventId:'bad'},{eventId:{}},{actorMemberId:''},{actorMemberId:'bad\nactor'},{occurredAt:null},{visibleFields:null}])assert.ok(visibilityRecordError({...history,...changed},true));
 assert.match(visibilitySnapshotText(history),/작성본/);assert.match(visibilitySnapshotText(history),/자격/);assert.match(visibilitySnapshotText(history),/검색·상세/);
});
test('unrelated pages do not mount an editor',()=>assert.equal(typeof registerProfileVisibility({querySelector:()=>null},{}),'function'));

function fixture(handler,dialog={fire:async()=>({isConfirmed:true})}){
 class Element extends EventTarget{
  constructor(tag='div'){super();this.tagName=tag.toUpperCase();this.children=[];this.dataset={};this.attributes={};this.textContent='';this.value='';this.disabled=false;this.isConnected=true;}
  append(...nodes){this.children.push(...nodes);}replaceChildren(...nodes){this.children=[...nodes];}setAttribute(k,v){this.attributes[k]=v;}hasAttribute(k){return k in this.attributes;}focus(){this.focused=true;}reportValidity(){return true;}
  all(){return this.children.flatMap(c=>[c,...c.all()]);}
  querySelectorAll(selector){const all=this.all();if(selector==='input[type="checkbox"]')return all.filter(c=>c.tagName==='INPUT'&&c.type==='checkbox');if(selector==='th[data-visibility-sort-column]')return all.filter(c=>c.tagName==='TH'&&c.dataset.visibilitySortColumn);return [];}
  querySelector(selector){return this.selectors?.[selector]??this.children.find(c=>c.tagName===selector.toUpperCase())??null;}
  closest(selector){return selector==='button'&&this.tagName==='BUTTON'?this:null;}
 }
 const controls=Object.fromEntries(['fields','save','reload','prev','next','retry'].map(n=>[n,new Element('button')]));
 const form=new Element('form'),filters=new Element('form'),choices=new Element(),feedback=new Element(),summary=new Element(),notice=new Element(),status=new Element(),body=new Element('tbody'),head=new Element('thead'),element=new Element('table'),page=new Element();
 const inputs=['q','policyVersion','size'].map(n=>{const c=new Element(n==='size'?'select':'input');c.name=n;c.value=n==='size'?'20':'';return c;});filters.elements=inputs;for(const input of inputs)filters.elements[input.name]=input;
 element.selectors={tbody:body,thead:head};element.querySelectorAll=s=>head.querySelectorAll(s);
 const root=new Element();root.dataset={apiUrl:'/api/admin/profile-visibility',loginUrl:'/login'};
 const objects={...controls,form,filters,choices,feedback,saved:summary,policy:notice,status,table:element,page};root.querySelector=s=>objects[s.match(/data-visibility-([^\]]+)/)?.[1]];
 root.querySelectorAll=s=>s==='[data-visibility-sort]'?head.all().filter(c=>c.dataset.visibilitySort):s==='[data-visibility-event]'?body.all().filter(c=>c.dataset.visibilityEvent):s==='input,select,button'?[...inputs,...Object.values(controls),...choices.all(),...head.all(),...body.all()].filter(c=>['INPUT','SELECT','BUTTON'].includes(c.tagName)):[];
 const doc=new EventTarget();doc.querySelector=s=>s==='[data-profile-visibility]'?root:s.includes('csrf-token')?{content:'synthetic'}:s.includes('csrf-header')?{content:'X-CSRF-TOKEN'}:null;doc.createElement=tag=>new Element(tag);
 const view=new EventTarget();view.location={assign(){view.redirects++;}};view.redirects=0;
 view.TableCore={getCoreRowModel(){},createTable(options){return {setOptions(fn){options=fn(options);},getRowModel(){return {rows:options.data.map(r=>({id:r.eventId,original:r,getVisibleCells(){return options.columns.map(c=>({column:{...c,id:c.id||c.accessorKey},getValue(){return r[c.accessorKey];}}));}}))};}};}};
 const beforeWindow=globalThis.window,beforeFetch=globalThis.fetch;globalThis.window=view;globalThis.fetch=handler;
 return {form,filters,choices,feedback,summary,controls,root,doc,view,body,dialog,restore(){globalThis.window=beforeWindow;globalThis.fetch=beforeFetch;}};
}
const tick=()=>new Promise(resolve=>setTimeout(resolve,0));
const response=(value,status=200)=>({status,ok:status>=200&&status<300,json:async()=>value});
const emptyHistory=url=>({items:[],total:0,page:Number(new URL(url,'http://synthetic').searchParams.get('page')),size:Number(new URL(url,'http://synthetic').searchParams.get('size'))});
test('successful PUT followed by failed current refresh locks editor and prevents another write',async()=>{
 let reads=0,writes=0,confirmations=0;const f=fixture(async(url,options)=>{
  if(options.method==='PUT'){writes++;return response({...record(),revision:1,visibleFields:[]});}
  if(url.endsWith('/form-policy'))return response(policy());
  if(url.endsWith('/current'))return ++reads===3?response({code:'unavailable'},503):response(writes?{...record(),revision:1,visibleFields:[]}:record());
  return response(emptyHistory(url));
 },{fire:async()=>{confirmations++;return {isConfirmed:true};}});
 let release;try{
  release=registerProfileVisibility(f.doc,f.dialog);await tick();await tick();
  for(const c of f.choices.querySelectorAll('input[type="checkbox"]'))c.checked=false;
  f.form.dispatchEvent(new Event('input'));
  f.form.dispatchEvent(new Event('submit'));await tick();await tick();
  assert.equal(writes,1);assert.match(f.feedback.textContent,/저장은 완료/);assert.equal(f.controls.save.disabled,true);assert.equal(f.controls.reload.disabled,false);
  f.form.dispatchEvent(new Event('submit'));await tick();assert.equal(writes,1);
  f.controls.reload.setAttribute('data-visibility-reload','');const click=new Event('click');Object.defineProperty(click,'target',{value:f.controls.reload});f.root.dispatchEvent(click);await tick();
  assert.equal(confirmations,1);assert.match(f.summary.textContent,/버전 1/);
 }finally{release?.();f.restore();}
});
test('cleanup during confirmation clears owned dialog and prevents PUT after late confirmation',async()=>{
 let confirm,writes=0,closed=0,updated;const dialog={fire:()=>new Promise(r=>confirm=r),update:options=>updated=options,close:()=>closed++,getHtmlContainer:()=>({replaceChildren(){}})};
 const f=fixture(async(url,options)=>{if(options.method==='PUT')writes++;return response(url.endsWith('/form-policy')?policy():url.endsWith('/current')?record():emptyHistory(url));},dialog);
 let release;try{
  release=registerProfileVisibility(f.doc,dialog);await tick();await tick();f.form.dispatchEvent(new Event('submit'));await tick();assert.equal(typeof confirm,'function');
  release();confirm({isConfirmed:true});await tick();assert.equal(writes,0);assert.equal(closed,1);assert.deepEqual(updated?.hideClass,{popup:''});assert.equal(f.choices.children.length,0);assert.equal(f.summary.textContent,'');assert.equal(f.controls.save.disabled,true);
 }finally{release?.();f.restore();}
});
test('late JSON after pagehide cannot repopulate choices and late 401 cannot redirect',async()=>{
 for(const lateStatus of [200,401]){
  let finish;const f=fixture(async url=>url.endsWith('/form-policy')?response(policy()):url.endsWith('/current')?lateStatus===200?{status:200,ok:true,json:()=>new Promise(r=>finish=r)}:new Promise(r=>finish=r):response(emptyHistory(url)));
  let release;try{
   release=registerProfileVisibility(f.doc,f.dialog);await tick();f.view.dispatchEvent(new Event('pagehide'));finish(lateStatus===200?record():response(record(),lateStatus));await tick();await tick();
   assert.equal(f.choices.children.length,0);assert.equal(f.summary.textContent,'');assert.equal(f.view.redirects,0);assert.equal(f.controls.save.disabled,true);
  }finally{release?.();f.restore();}
 }
});
test('policy version input fetches immediately and a history 403 clears and locks the whole page',async()=>{
 let denied=false,reads=0,writes=0;const f=fixture(async(url,options)=>{
  if(options.method==='PUT')writes++;
  if(url.endsWith('/form-policy'))return response(policy());if(url.endsWith('/current'))return response(record());
  reads++;return denied?response({code:'ACCESS_DENIED'},403):response(emptyHistory(url));
 });
 let release;try{
  release=registerProfileVisibility(f.doc,f.dialog);await tick();await tick();const before=reads;
  f.filters.elements.policyVersion.value='not-current';const event=new Event('input');Object.defineProperty(event,'target',{value:f.filters.elements.policyVersion});f.filters.dispatchEvent(event);
  assert.equal(reads,before+1);await tick();denied=true;f.filters.dispatchEvent(new Event('submit'));await tick();
  assert.equal(f.choices.children.length,0);assert.equal(f.summary.textContent,'');assert.equal(f.controls.save.disabled,true);assert.match(f.feedback.textContent,/권한/);
  f.form.dispatchEvent(new Event('submit'));await tick();assert.equal(writes,0);
 }finally{release?.();f.restore();}
});
test('unavailable write policy preserves read-only current metadata without enabling save',async()=>{
 const off={...policy(),saveAvailable:false,allowedFields:[],policyVersion:null};
 const f=fixture(async url=>response(url.endsWith('/form-policy')?off:url.endsWith('/current')?record():emptyHistory(url)));
 let release;try{
  release=registerProfileVisibility(f.doc,f.dialog);await tick();await tick();assert.equal(f.controls.save.disabled,true);assert.equal(f.controls.reload.disabled,false);assert.equal(f.choices.children.length,0);assert.match(f.summary.textContent,/버전 0/);
 }finally{release?.();f.restore();}
});
test('old history JSON cannot replace a newer filtered result even if abort is ignored',async()=>{
 let finish;
 const item={eventId:'11111111-1111-4111-8111-111111111111',revision:3,visibleFields:['qualifications'],policyVersion:'synthetic-v1',actorMemberId:'admin',occurredAt:0};
 const f=fixture(async url=>{
  if(url.endsWith('/form-policy'))return response(policy());if(url.endsWith('/current'))return response(record());
  const filter=new URL(url,'http://synthetic').searchParams.get('policyVersion');
  if(filter==='old')return {status:200,ok:true,json:()=>new Promise(r=>finish=r)};
  return response(filter==='new'?{...emptyHistory(url),items:[item],total:1}:emptyHistory(url));
 });
 const edit=value=>{f.filters.elements.policyVersion.value=value;const event=new Event('input');Object.defineProperty(event,'target',{value:f.filters.elements.policyVersion});f.filters.dispatchEvent(event);};
 let release;try{
  release=registerProfileVisibility(f.doc,f.dialog);await tick();await tick();edit('old');await tick();assert.equal(typeof finish,'function');edit('new');await tick();
  assert.equal(f.body.children[0].children[0].textContent,'3');finish({items:[],total:0,page:0,size:20});await tick();
  assert.equal(f.body.children[0].children[0].textContent,'3');assert.match(f.root.querySelector('[data-visibility-status]').textContent,/1건/);
 }finally{release?.();f.restore();}
});
test('permission loss while a snapshot is open ends aria-busy and dismisses the owned dialog',async()=>{
 let denied=false,resolveDialog;const item={eventId:'11111111-1111-4111-8111-111111111111',revision:0,visibleFields:['careTypes'],policyVersion:'synthetic-v1',actorMemberId:'admin',occurredAt:0};
 const dialog={fire:()=>new Promise(r=>resolveDialog=r),update(){},close:()=>resolveDialog?.({isDismissed:true}),getHtmlContainer:()=>({replaceChildren(){}})};
 const f=fixture(async url=>url.endsWith('/form-policy')?response(policy()):url.endsWith('/current')?response(record()):denied?response({code:'ACCESS_DENIED'},403):response({...emptyHistory(url),items:[item],total:1}),dialog);
 let release;try{
  release=registerProfileVisibility(f.doc,dialog);await tick();await tick();const button=f.body.children[0].children[5].children[0];
  const click=new Event('click');Object.defineProperty(click,'target',{value:button});f.root.dispatchEvent(click);await tick();assert.equal(f.form.attributes['aria-busy'],'true');
  denied=true;f.filters.dispatchEvent(new Event('submit'));await tick();assert.equal(f.form.attributes['aria-busy'],'false');assert.equal(f.root.querySelector('[data-visibility-table]').attributes['aria-busy'],'false');assert.equal(f.controls.save.disabled,true);assert.equal(f.summary.textContent,'');
 }finally{release?.();f.restore();}
});

test('save copy matches the server: saving regenerates approved public profiles, so the page never claims they stay unchanged', () => {
  const source = readFileSync(new URL('../src/main/frontend/profile-visibility.js', import.meta.url), 'utf8');
  const page = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/profile-visibility.html', import.meta.url), 'utf8');
  assert.match(page, /다시 생성/);
  assert.doesNotMatch(source, /공개 정보는 변경되지 않/);
  assert.match(source, /다시 생성/);
});
