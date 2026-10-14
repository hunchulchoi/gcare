import test from 'node:test';
import assert from 'node:assert/strict';
import {registerConsents} from '../src/main/frontend/consents.js';
const tick=()=>new Promise(resolve=>setImmediate(resolve));
const deferred=()=>{let resolve;const promise=new Promise(done=>resolve=done);return {promise,resolve};};
const item=()=>({itemCode:'terms',documentVersion:1,savedDocumentVersion:1,revision:0,state:'AGREED',required:true,title:'합성 문안',body:'합성 문안 내용',stateChangedAt:1000});
function fixture(){
 const listeners=new Map(),redirects=[],controls=[],nodes={};let focused;
 const make=(text='')=>({textContent:text,disabled:false,hidden:false,checked:false,focus(){focused=this;}});
 for(const key of ['summary','title','body','version','required','current','hint','feedback'])nodes[key]=make();nodes.title.textContent='합성 문안';nodes.body.textContent='합성 문안 내용';
 const agree=make(),disagree=make(),save=make(),withdraw=make();agree.value='AGREED';disagree.value='DISAGREED';controls.push(agree,disagree,save,withdraw);
 const card={dataset:{itemCode:'terms',version:'1',savedVersion:'1',revision:'0',state:'AGREED',required:'true',changedAt:'1000',changeUrl:'/api/me/consents/terms'},
   querySelector(selector){if(selector==='input[name="choice"]')return agree;if(selector==='input[name="choice"]:checked')return agree.checked?agree:disagree.checked?disagree:null;if(selector==='button[type="submit"]')return save;if(selector==='[data-consent-withdraw]')return withdraw;return nodes[selector.slice(14,-1)];},
   querySelectorAll(selector){return selector==='input[name="choice"]'?[agree,disagree]:controls;},setAttribute(){}};
 const root={dataset:{listUrl:'/api/me/consents',loginUrl:'/login'},contains:node=>node===card,
   querySelector:()=>nodes.summary,querySelectorAll:()=>[card],addEventListener:(name,fn)=>listeners.set(name,fn),removeEventListener:(name)=>listeners.delete(name)};
 const doc=new EventTarget();doc.querySelector=selector=>selector==='[data-consent-manager]'?root:{content:selector.includes('header')?'X-CSRF-TOKEN':'synthetic'};
 const view=new EventTarget();view.location={assign:url=>redirects.push(url),reload(){}};
 return {doc,view,root,card,nodes,controls,agree,save,redirects,focused:()=>focused,submit:()=>listeners.get('submit')({target:{closest:()=>card},preventDefault(){}})};
}
async function withGlobals(f,fetcher,work){const oldWindow=globalThis.window,oldFetch=globalThis.fetch;globalThis.window=f.view;globalThis.fetch=fetcher;try{await work();}finally{globalThis.window=oldWindow;globalThis.fetch=oldFetch;}}
test('cleanup clears consent snapshots, radios and controls while an owned confirmation is pending',async()=>{
 const f=fixture(),pending=deferred();let closed=0,writes=0;const dialog={fire:()=>pending.promise,getHtmlContainer:()=>({textContent:'合成'}),close(){closed++;pending.resolve({isConfirmed:true});}};
 await withGlobals(f,async()=>{writes++;return {ok:true,status:200};},async()=>{
  const release=registerConsents(f.doc,dialog);f.submit();release();release();await tick();
  assert.equal(closed,1);assert.equal(writes,0);assert.equal(f.card.dataset.state,'');assert.equal(f.nodes.current.textContent,'');assert.equal(f.agree.checked,false);assert.ok(f.controls.every(c=>c.disabled));
 });
});
test('idle page departure removes private consent state and locks retained HTML',async()=>{
 const f=fixture();await withGlobals(f,()=>{throw Error('No request expected');},async()=>{
  registerConsents(f.doc,{});f.view.dispatchEvent(new Event('pagehide'));assert.equal(f.nodes.summary.textContent,'');assert.equal(f.card.dataset.savedVersion,'');assert.ok(f.controls.every(c=>c.disabled));
 });
});
test('late refreshed JSON cannot overwrite feedback after cleanup',async()=>{
 const f=fixture(),body=deferred();let refreshStarted=false;
 await withGlobals(f,async(_url,options)=>options?.method?{ok:true,status:200}:{ok:true,status:200,json:()=>{refreshStarted=true;return body.promise;}},async()=>{
  const release=registerConsents(f.doc,{fire:async()=>({isConfirmed:true})});f.submit();await tick();assert.equal(refreshStarted,true);release();f.nodes.feedback.textContent='';body.resolve([item()]);await tick();assert.equal(f.nodes.feedback.textContent,'');
 });
});
test('late unauthorized write response cannot redirect a disposed controller',async()=>{
 const f=fixture(),response=deferred();let started=false;
 await withGlobals(f,()=>{started=true;return response.promise;},async()=>{
  const release=registerConsents(f.doc,{fire:async()=>({isConfirmed:true})});f.submit();await tick();assert.equal(started,true);release();response.resolve({ok:false,status:401});await tick();assert.deepEqual(f.redirects,[]);
 });
});
test('consent refresh validates all codes and field types before changing cards',async()=>{
 const {consentItemsError}=await import('../src/main/frontend/consents.js');assert.equal(consentItemsError([item()],['terms']),null);
 for(const items of [null,{},[],[item(),item()],[{...item(),state:'constructor'}],[{...item(),required:'true'}],[{...item(),documentVersion:1.5}],[{...item(),revision:NaN}],[{...item(),body:null}]])assert.ok(consentItemsError(items,['terms']));
});
test('retained cards cleared by an inner swap refresh before re-enabling input',async()=>{
 const f=fixture(),body=deferred();f.card.dataset.revision='';let reads=0;
 await withGlobals(f,async()=>{reads++;return {ok:true,status:200,json:()=>body.promise};},async()=>{
  const release=registerConsents(f.doc,{});await tick();assert.equal(reads,1);assert.ok(f.controls.every(c=>c.disabled));assert.equal(f.agree.checked,false);
  body.resolve([item()]);await tick();assert.equal(f.agree.checked,true);assert.equal(f.agree.disabled,false);assert.equal(f.card.dataset.revision,'0');release();
 });
});
test('forbidden write removes private state and keeps input locked after feedback',async()=>{
 const f=fixture();let writes=0;
 await withGlobals(f,async()=>{writes++;return {ok:false,status:403};},async()=>{
  const release=registerConsents(f.doc,{fire:async()=>({isConfirmed:true})});f.submit();await tick();assert.equal(writes,1);assert.equal(f.card.dataset.state,'');assert.equal(f.agree.checked,false);assert.ok(f.controls.every(c=>c.disabled));assert.equal(f.focused(),f.nodes.feedback);f.submit();await tick();assert.equal(writes,1);release();
 });
});
