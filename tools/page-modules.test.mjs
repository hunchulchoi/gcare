import test from 'node:test';
import assert from 'node:assert/strict';
const fixture=()=>{
 const doc=new EventTarget(),view=new EventTarget(),roots=new Map(),calls=[];
 doc.querySelector=selector=>roots.get(selector)||null;
 const node=id=>({id,contains(other){return this===other;}});
 const controller=selector=>[selector,()=>{const root=doc.querySelector(selector);calls.push('start:'+root.id);return ()=>calls.push('stop:'+root.id);}];
 const fire=(name,elt)=>doc.dispatchEvent(new CustomEvent(name,{detail:{elt}}));
 return {doc,view,roots,calls,node,controller,fire};
};
test('htmx loaded replacement starts once and releases the removed controller',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture(),first=f.node('first'),second=f.node('second');f.roots.set('[page]',first);
 const release=registerPageModules(f.doc,f.view,{},[f.controller('[page]')]);assert.deepEqual(f.calls,['start:first']);
 f.fire('htmx:load',first);f.fire('htmx:load',first);assert.deepEqual(f.calls,['start:first']);
 f.fire('htmx:beforeCleanupElement',first);f.roots.set('[page]',second);f.fire('htmx:load',second);f.fire('htmx:load',second);
 assert.deepEqual(f.calls,['start:first','stop:first','start:second']);release();
});
test('unrelated swaps preserve existing dirty input and live controller',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture(),root=f.node('kept');root.value='unsaved';f.roots.set('[page]',root);
 const release=registerPageModules(f.doc,f.view,{},[f.controller('[page]')]);f.fire('htmx:beforeCleanupElement',f.node('sidebar'));f.fire('htmx:load',f.node('sidebar'));
 assert.equal(root.value,'unsaved');assert.deepEqual(f.calls,['start:kept']);release();
});
test('ancestor replacement releases every controller including two on the same root',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture(),root=f.node('shared');f.roots.set('[list]',root);f.roots.set('[editor]',root);
 const release=registerPageModules(f.doc,f.view,{},[f.controller('[list]'),f.controller('[editor]')]);f.fire('htmx:beforeCleanupElement',{contains:node=>node===root});
 assert.deepEqual(f.calls,['start:shared','start:shared','stop:shared','stop:shared']);f.roots.clear();release();assert.equal(f.calls.length,4);
});
test('late inserted page mounts and an unannounced replacement releases old bindings',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture();const release=registerPageModules(f.doc,f.view,{},[f.controller('[page]')]);assert.deepEqual(f.calls,[]);
 f.roots.set('[page]',f.node('late'));f.fire('htmx:load');f.roots.set('[page]',f.node('replacement'));f.fire('htmx:load');
 assert.deepEqual(f.calls,['start:late','stop:late','start:replacement']);release();
});
test('page departure cleanup is idempotent and prevents later remounts',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture();f.roots.set('[page]',f.node('page'));const release=registerPageModules(f.doc,f.view,{},[f.controller('[page]')]);
 f.view.dispatchEvent(new Event('pagehide'));release();release();f.roots.set('[page]',f.node('new'));f.fire('htmx:load');assert.deepEqual(f.calls,['start:page','stop:page']);
});

test('owned inner HTML replacement releases and remounts the retained root once',async()=>{
 const {registerPageModules}=await import('../src/main/frontend/page-modules.js');const f=fixture(),root=f.node('retained'),form=f.node('form');root.contains=other=>other===root||other===form;f.roots.set('[page]',root);
 const release=registerPageModules(f.doc,f.view,{},[f.controller('[page]')]);f.fire('htmx:beforeCleanupElement',form);f.fire('htmx:load',root);f.fire('htmx:load',root);
 assert.deepEqual(f.calls,['start:retained','stop:retained','start:retained']);release();
});
