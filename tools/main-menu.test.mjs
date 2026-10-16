import test from 'node:test';
import assert from 'node:assert/strict';

const node=(extra={})=>{const el=new EventTarget();const set=new Set();const attrs={};
 Object.assign(el,{classList:{add:c=>set.add(c),remove:c=>set.delete(c),toggle:(c,on)=>on?set.add(c):set.delete(c),contains:c=>set.has(c)},
  setAttribute:(k,v)=>{attrs[k]=String(v);},getAttribute:k=>attrs[k]??null,focus(){el.focused=true;},contains(other){return other===el||(el.children||[]).some(child=>child.contains?.(other));}},extra);return el;};
const fixture=()=>{
 const doc=new EventTarget();
 const wraps=[node(),node()];const triggers=wraps.map(wrap=>node({nextElementSibling:wrap}));
 const root=node({children:[...triggers,...wraps],querySelectorAll:selector=>selector==='.gnb-main-trigger:not(.is-link)'?triggers:[]});
 doc.querySelector=selector=>selector==='[data-main-menu]'?root:null;
 const click=target=>{const event=new Event('click');Object.defineProperty(event,'target',{value:target});target.dispatchEvent(event);doc.dispatchEvent(event);};
 return {doc,root,triggers,wraps,click};
};

test('a main trigger opens its panel and closes the other one',async()=>{
 const {registerMainMenu}=await import('../src/main/frontend/main-menu.js');const f=fixture();const release=registerMainMenu(f.doc);
 f.click(f.triggers[0]);
 assert.ok(f.wraps[0].classList.contains('is-open'));assert.equal(f.triggers[0].getAttribute('aria-expanded'),'true');
 f.click(f.triggers[1]);
 assert.ok(!f.wraps[0].classList.contains('is-open'));assert.equal(f.triggers[0].getAttribute('aria-expanded'),'false');assert.ok(f.wraps[1].classList.contains('is-open'));
 f.click(f.triggers[1]);
 assert.ok(!f.wraps[1].classList.contains('is-open'));
 release();
});

test('outside click and Escape close the open panel; Escape returns focus to its trigger',async()=>{
 const {registerMainMenu}=await import('../src/main/frontend/main-menu.js');const f=fixture();const release=registerMainMenu(f.doc);
 f.click(f.triggers[0]);f.click(node());
 assert.ok(!f.wraps[0].classList.contains('is-open'));
 f.click(f.triggers[0]);const key=new Event('keydown');key.key='Escape';f.doc.dispatchEvent(key);
 assert.ok(!f.wraps[0].classList.contains('is-open'));assert.ok(f.triggers[0].focused);
 release();f.click(f.triggers[1]);assert.ok(!f.wraps[1].classList.contains('is-open'));
});
