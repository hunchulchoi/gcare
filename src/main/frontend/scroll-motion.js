/**
 * Reveals [data-reveal] blocks inside [data-scroll-motion] as they scroll into view. Content stays visible when
 * the browser lacks IntersectionObserver or the viewer asks for reduced motion, because the hidden start state
 * only applies under the motion-on class this module adds.
 */
export function registerScrollMotion(doc) {
  const view=doc.defaultView;
  const root=doc.querySelector('[data-scroll-motion]');
  if(!root||!view?.IntersectionObserver||view.matchMedia?.('(prefers-reduced-motion: reduce)').matches)return undefined;
  const observer=new view.IntersectionObserver(entries=>{
    for(const entry of entries){
      if(!entry.isIntersecting)continue;
      entry.target.classList.add('is-visible');
      observer.unobserve(entry.target);
    }
  },{rootMargin:'0px 0px -10% 0px',threshold:0.15});
  root.classList.add('motion-on');
  for(const element of root.querySelectorAll('[data-reveal]'))observer.observe(element);
  return ()=>{observer.disconnect();root.classList.remove('motion-on');};
}
