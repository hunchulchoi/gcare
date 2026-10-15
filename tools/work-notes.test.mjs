import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {workNoteInputError,validWorkNotePage,workNoteMeta,renderWorkNotes,registerWorkNotes} from '../src/main/frontend/work-notes.js';
const id='aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb';
const note=(change={})=>({noteId:id,subjectType:'PROFILE_SUBMISSION',subjectId:id,stage:'NOTE',linkedEventId:null,authorRole:'CAREGIVER',mine:true,visibility:'PUBLIC',body:'<img src=x onerror=alert(1)>\n둘째 줄',createdAt:0,...change});

test('input requires explicit visibility and a bounded printable body',()=>{
  assert.equal(workNoteInputError({visibility:'PUBLIC',body:'첫째\n둘째\t탭'}),null);
  assert.equal(workNoteInputError({visibility:'INTERNAL',body:'010-0000-0000 상세주소'}),null,'sensitive patterns are not blocked by policy decision');
  for(const input of [null,{visibility:'',body:'x'},{visibility:'SECRET',body:'x'},{visibility:'PUBLIC',body:' '},{visibility:'PUBLIC',body:'x'.repeat(2001)},{visibility:'PUBLIC',body:'a\u0007'},{visibility:'PUBLIC',body:'\ud800'}])
    assert.ok(workNoteInputError(input));
});
test('timeline page validation rejects mismatched pages and malformed items',()=>{
  assert.ok(validWorkNotePage({items:[note()],total:1,page:0,size:20},0,20));
  for(const value of [{items:[note()],total:1,page:1,size:20},{items:[note({noteId:'bad'})],total:1,page:0,size:20},{items:[note({visibility:'OTHER'})],total:1,page:0,size:20},{items:[note({createdAt:'x'})],total:1,page:0,size:20},{items:'x',total:0,page:0,size:20}])
    assert.equal(validWorkNotePage(value,0,20),false);
});
test('meta labels stage, role, self and visibility and shows member id only when the server sent it',()=>{
  const own=workNoteMeta(note());assert.match(own,/메모/);assert.match(own,/돌보미\(본인\)/);assert.match(own,/당사자·관리자 공개/);
  const admin=workNoteMeta(note({authorRole:'ADMIN',mine:false,visibility:'INTERNAL',stage:'REVIEW_SUPPLEMENT',authorMemberId:'admin-1'}));
  assert.match(admin,/심사 보완 요청/);assert.match(admin,/관리자 admin-1/);assert.match(admin,/관리자 전용\(내부\)/);
});
class Element extends EventTarget {
  constructor(tag='div'){super();this.tagName=tag.toUpperCase();this.children=[];this.dataset={};this.attributes={};this.style={};this.textContent='';this.value='';this.disabled=false;this.isConnected=true;}
  set innerHTML(_){throw new Error('innerHTML must not be used');}
  append(...nodes){this.children.push(...nodes);}replaceChildren(...nodes){this.children=[...nodes];}setAttribute(k,v){this.attributes[k]=v;}focus(){this.focused=true;}
  querySelectorAll(){return this.controls||[];}
}
test('rendering uses text nodes only and keeps markup literal',()=>{
  const doc={createElement:tag=>new Element(tag)},list=new Element('ol');
  renderWorkNotes(doc,list,[note()]);
  assert.equal(list.children.length,1);assert.equal(list.children[0].children[1].textContent,note().body);assert.equal(list.children[0].children[1].style.whiteSpace,'pre-wrap');
});
test('unrelated pages do not mount a timeline',()=>assert.equal(typeof registerWorkNotes({querySelector:()=>null},{}),'function'));

function fixture(handler,dialog) {
  const parts=Object.fromEntries(['list','status','save','prev','next','retry','page'].map(n=>[n,new Element(n==='list'?'ol':n==='save'||n==='prev'||n==='next'||n==='retry'?'button':'p')]));
  const form=new Element('form'),body=new Element('textarea'),visibility={value:'PUBLIC'};form.elements={body,visibility};form.controls=[body,parts.save];parts.form=form;
  const root=new Element('section');root.dataset={apiUrl:'/api/work-notes',subjectType:'PROFILE_SUBMISSION',subjectId:id,loginUrl:'/login'};
  root.querySelector=s=>parts[s.match(/data-work-note-([a-z]+)/)?.[1]]||null;
  const doc={querySelector:s=>s==='[data-work-notes]'?root:s.includes('csrf-token')?{content:'synthetic'}:s.includes('csrf-header')?{content:'X-CSRF-TOKEN'}:null,createElement:tag=>new Element(tag)};
  const view={location:{assign(url){view.redirect=url;}},crypto:{randomUUID:()=>id}};
  const beforeWindow=globalThis.window,beforeFetch=globalThis.fetch;globalThis.window=view;globalThis.fetch=handler;
  return {parts,form,body,visibility,root,doc,view,dialog,restore(){globalThis.window=beforeWindow;globalThis.fetch=beforeFetch;}};
}
const tick=()=>new Promise(resolve=>setTimeout(resolve,0));
const response=(value,status=200)=>({status,ok:status>=200&&status<300,json:async()=>value});
const pageOf=(items,url)=>({items,total:items.length,page:Number(new URL(url,'http://x').searchParams.get('page')),size:20});

test('confirmed note posts once with CSRF and idempotency key, then reloads and returns focus',async()=>{
  const stored=[],posts=[],dialogs=[];
  const f=fixture(async(url,options={})=>{if(options.method==='POST'){posts.push(options);stored.push(note({body:JSON.parse(options.body).body}));return response(stored.at(-1),201);}return response(pageOf(stored,url));},
    {fire:async options=>{dialogs.push(options);return {isConfirmed:true};}});
  let release;try{
    release=registerWorkNotes(f.doc,f.dialog);await tick();assert.match(f.parts.status.textContent,/없습니다/);
    f.body.value='안전한 <b>메모</b>';f.form.dispatchEvent(new Event('submit',{cancelable:true}));await tick();await tick();await tick();
    assert.equal(posts.length,1);assert.equal(posts[0].headers['X-CSRF-TOKEN'],'synthetic');assert.equal(posts[0].headers['Idempotency-Key'],id);
    assert.deepEqual(JSON.parse(posts[0].body),{subjectType:'PROFILE_SUBMISSION',subjectId:id,visibility:'PUBLIC',body:'안전한 <b>메모</b>'});
    assert.ok(dialogs[0].showCancelButton);assert.equal(dialogs[0].html,undefined);assert.match(dialogs[0].text,/수정·삭제할 수 없습니다/);
    assert.equal(dialogs.at(-1).icon,'success');assert.equal(f.body.value,'');assert.equal(f.parts.list.children.length,1);assert.ok(f.body.focused);
  }finally{release?.();f.restore();}
});
test('cancelled confirmation sends nothing and invalid input never asks for confirmation',async()=>{
  let posts=0;const dialogs=[];
  const f=fixture(async(url,options={})=>{if(options.method==='POST')posts++;return response(pageOf([],url));},{fire:async options=>{dialogs.push(options);return {isConfirmed:false};}});
  let release;try{
    release=registerWorkNotes(f.doc,f.dialog);await tick();
    f.body.value=' ';f.form.dispatchEvent(new Event('submit',{cancelable:true}));await tick();assert.equal(dialogs[0].icon,'warning');
    f.body.value='메모';f.form.dispatchEvent(new Event('submit',{cancelable:true}));await tick();await tick();
    assert.equal(posts,0);assert.equal(f.body.value,'메모');assert.ok(f.parts.save.focused);
  }finally{release?.();f.restore();}
});
test('404 hides the timeline and locks the form; late responses after cleanup are ignored',async()=>{
  const f=fixture(async()=>response({code:'WORK_NOTE_SUBJECT_NOT_FOUND'},404),{fire:async()=>({isConfirmed:true})});
  let release;try{release=registerWorkNotes(f.doc,f.dialog);await tick();await tick();assert.match(f.parts.status.textContent,/찾을 수 없습니다/);assert.equal(f.parts.save.disabled,true);}
  finally{release?.();f.restore();}
  let finish;const g=fixture(()=>new Promise(r=>finish=r),{fire:async()=>({isConfirmed:true})});
  try{const stop=registerWorkNotes(g.doc,g.dialog);stop();finish(response(pageOf([note()],'/x?page=0')));await tick();assert.equal(g.parts.list.children.length,0);}
  finally{g.restore();}
});
test('app registers the work-note module through the page lifecycle',()=>{
  const app=readFileSync(new URL('../src/main/frontend/app.js',import.meta.url),'utf8');
  assert.match(app,/import \{ registerWorkNotes \} from '\.\/work-notes\.js';/);assert.match(app,/\['\[data-work-notes\]',registerWorkNotes\]/);
});
test('match transition stages have Korean labels',()=>{
  const labels={MATCH_REQUESTED:/돌봄 신청/,MATCH_CANCELLED:/신청 취소/,MATCH_APPROVED:/돌보미 승인/,MATCH_DECLINED:/돌보미 거절/,MATCH_CONFIRMED_USER:/이용자 확정/,MATCH_CONFIRMED_CAREGIVER:/돌보미 확정/};
  for(const [stage,pattern] of Object.entries(labels))assert.match(workNoteMeta(note({stage})),pattern);
});
