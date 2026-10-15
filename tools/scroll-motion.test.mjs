import test from 'node:test';
import assert from 'node:assert/strict';

const fixture=({reduce=false,observer=true}={})=>{
 const classes=()=>{const set=new Set();return {add:c=>set.add(c),remove:c=>set.delete(c),contains:c=>set.has(c)};};
 const items=[0,1,2].map(i=>({i,classList:classes()}));
 const root={classList:classes(),querySelectorAll:selector=>selector==='[data-reveal]'?items:[]};
 const observed=new Set();let callback=null,disconnected=false;
 const view={matchMedia:()=>({matches:reduce})};
 if(observer)view.IntersectionObserver=class{constructor(cb){callback=cb;}observe(el){observed.add(el);}unobserve(el){observed.delete(el);}disconnect(){disconnected=true;observed.clear();}};
 const doc={defaultView:view,querySelector:()=>root};
 const enter=item=>callback([{target:item,isIntersecting:true}]);
 return {doc,root,items,observed,enter,isDisconnected:()=>disconnected};
};

test('sections are revealed once as they scroll into view',async()=>{
 const {registerScrollMotion}=await import('../src/main/frontend/scroll-motion.js');const f=fixture();
 const release=registerScrollMotion(f.doc);
 assert.ok(f.root.classList.contains('motion-on'));assert.equal(f.observed.size,3);
 f.enter(f.items[1]);
 assert.ok(f.items[1].classList.contains('is-visible'));assert.ok(!f.items[0].classList.contains('is-visible'));assert.equal(f.observed.has(f.items[1]),false);
 release();assert.ok(f.isDisconnected());assert.ok(!f.root.classList.contains('motion-on'));
});

test('reduced motion preference keeps content static and visible',async()=>{
 const {registerScrollMotion}=await import('../src/main/frontend/scroll-motion.js');const f=fixture({reduce:true});
 registerScrollMotion(f.doc)?.();
 assert.ok(!f.root.classList.contains('motion-on'));assert.equal(f.observed.size,0);
});

test('browsers without IntersectionObserver keep content visible',async()=>{
 const {registerScrollMotion}=await import('../src/main/frontend/scroll-motion.js');const f=fixture({observer:false});
 registerScrollMotion(f.doc)?.();
 assert.ok(!f.root.classList.contains('motion-on'));
});
