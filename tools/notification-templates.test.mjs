import test from 'node:test';
import assert from 'node:assert/strict';
import {validateTemplateFields,templateSnapshotText,registerNotificationTemplateEditor} from '../src/main/frontend/notification-templates.js';
const valid=()=>({code:'review',version:1,name:'알림 작성본',channel:'SMS',eventKind:'REVIEW_ITEM_DECIDED',body:'본문 <literal>\n#{unknown}'});
test('draft input preserves literal text and accepts explicit channel and positive int version',()=>{
  assert.equal(validateTemplateFields(valid()),null);assert.equal(validateTemplateFields({...valid(),channel:'ALIMTALK',version:2147483647}),null);
});
test('invalid natural keys, unsupported channel and empty text are rejected',()=>{
  for(const changed of [{code:'bad.code'},{version:0},{version:1.5},{version:2147483648},{channel:'EMAIL'},{eventKind:'UNKNOWN'},{name:' title '},{body:' '},{body:'x'.repeat(4001)}])assert.ok(validateTemplateFields({...valid(),...changed}));
});
test('draft text rejects malformed Unicode and control characters while keeping CRLF and tabs',()=>{
  assert.ok(validateTemplateFields({...valid(),body:'\ud800'}));assert.ok(validateTemplateFields({...valid(),body:'\u0000'}));
  assert.equal(validateTemplateFields({...valid(),body:'first\r\n\tsecond'}),null);
});
test('immutable snapshot text names original version and literal body without implying provider approval',()=>{
  const text=templateSnapshotText({templateCode:'review',templateVersion:2,sourceRevision:1,body:'<script>literal</script>',status:'DRAFT',channel:'SMS',changedAt:0});
  assert.match(text,/버전 2/);assert.match(text,/<script>literal<\/script>/);assert.match(text,/업체 승인·실제 발송/);
});
test('template editor ignores unrelated pages',()=>assert.equal(typeof registerNotificationTemplateEditor({querySelector:()=>null},{}),'function'));
test('successful save followed by missing detail locks editor and removes body',async()=>{
  const previousWindow=globalThis.window,previousFetch=globalThis.fetch;
  const windowMock=new EventTarget();windowMock.TableCore={createTable(){},getCoreRowModel(){}};globalThis.window=windowMock;
  const form=new EventTarget();form.elements=Object.fromEntries(Object.entries(valid()).map(([key,value])=>[key,{value,focus(){},isConnected:true}]));
  form.setAttribute=()=>{};form.reportValidity=()=>true;form.reset=()=>{};
  const feedback={textContent:'',focus(){},isConnected:true},title={textContent:''};
  const controls=Object.fromEntries(['fields','save','archive','new'].map(key=>[key,{disabled:false,focus(){},isConnected:true}]));
  const root=new EventTarget();root.dataset={apiUrl:'/templates'};
  root.querySelector=selector=>selector==='[data-template-form]'?form:selector==='[data-template-feedback]'?feedback:selector==='[data-template-title]'?title:controls[selector.slice(15,-1)];
  root.querySelectorAll=()=>Object.values(controls);
  const doc=new EventTarget();doc.querySelector=selector=>selector==='[data-notification-template-editor]'?root:{content:'synthetic'};
  let requests=0;
  globalThis.fetch=async()=>++requests===1?{ok:true,status:201,json:async()=>({templateCode:'review',templateVersion:1,...valid(),revision:0,status:'DRAFT'})}:{ok:false,status:404};
  const cleanup=registerNotificationTemplateEditor(doc,{fire:async()=>({isConfirmed:true})});
  try {
    form.dispatchEvent(new Event('submit',{cancelable:true}));
    for(let attempt=0;attempt<20&&!feedback.textContent;attempt++)await new Promise(resolve=>setImmediate(resolve));
    assert.equal(requests,2);assert.match(feedback.textContent,/처리는 완료/);
    assert.equal(root.dataset.templateBlocked,'true');assert.equal(controls.save.disabled,true);assert.equal(form.elements.body.value,'');
  } finally {cleanup();globalThis.window=previousWindow;globalThis.fetch=previousFetch;}
});
test('disposed editor does not refill a body from delayed JSON decoding',async()=>{
  const previousWindow=globalThis.window,previousFetch=globalThis.fetch;
  const windowMock=new EventTarget();windowMock.TableCore={createTable(){},getCoreRowModel(){}};globalThis.window=windowMock;
  const form=new EventTarget();form.elements=Object.fromEntries(Object.entries(valid()).map(([key,value])=>[key,{value,focus(){},isConnected:true}]));
  form.setAttribute=()=>{};form.reset=()=>{};
  const feedback={textContent:'',focus(){},isConnected:true},title={textContent:''};
  const controls=Object.fromEntries(['fields','save','archive','new'].map(key=>[key,{disabled:false,focus(){},isConnected:true}]));
  const root=new EventTarget();root.dataset={apiUrl:'/templates'};
  root.querySelector=selector=>selector==='[data-template-form]'?form:selector==='[data-template-feedback]'?feedback:selector==='[data-template-title]'?title:controls[selector.slice(15,-1)];
  root.querySelectorAll=()=>Object.values(controls);
  const doc=new EventTarget();doc.querySelector=selector=>selector==='[data-notification-template-editor]'?root:{content:'synthetic'};
  let resolveJson;globalThis.fetch=async()=>({ok:true,status:200,json:()=>new Promise(resolve=>{resolveJson=resolve;})});
  const cleanup=registerNotificationTemplateEditor(doc,{});
  try {
    const event=new Event('template:edit');event.detail={code:'review',version:1};root.dispatchEvent(event);
    for(let attempt=0;attempt<20&&!resolveJson;attempt++)await new Promise(resolve=>setImmediate(resolve));
    assert.equal(typeof resolveJson,'function');cleanup();
    resolveJson({templateCode:'review',templateVersion:1,...valid(),body:'늦은 합성 본문',revision:0,status:'DRAFT'});
    await new Promise(resolve=>setImmediate(resolve));assert.equal(form.elements.body.value,'');assert.equal(controls.save.disabled,true);
  } finally {cleanup();globalThis.window=previousWindow;globalThis.fetch=previousFetch;}
});
