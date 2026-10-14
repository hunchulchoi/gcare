/** Own page-controller registration across initial rendering and htmx replacement. */
export function registerPageModules(doc, view, dialog, definitions) {
  // shortcut: one root per controller type; use scoped registration if a page adds repeated widgets.
  const entries=definitions.map(([selector,register])=>({selector,register,root:null,release:null}));
  let active=true;
  function release(entry) {
    const cleanup=entry.release;
    entry.root=null;entry.release=null;
    cleanup?.();
  }
  function mount() {
    if(!active)return;
    for(const entry of entries) {
      const root=doc.querySelector(entry.selector);
      if(root===entry.root)continue;
      release(entry);
      if(root){entry.root=root;entry.release=entry.register(doc,dialog);}
    }
  }
  function beforeCleanup(event) {
    const element=event.detail?.elt;
    if(!element)return;
    for(const entry of entries)if(entry.root&&(element===entry.root||element.contains?.(entry.root)||entry.root.contains?.(element)))release(entry);
  }
  function cleanup() {
    if(!active)return;
    active=false;
    doc.removeEventListener('htmx:load',mount);
    doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);
    view.removeEventListener('pagehide',cleanup);
    for(const entry of entries)release(entry);
  }
  doc.addEventListener('htmx:load',mount);
  doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);
  view.addEventListener('pagehide',cleanup);
  mount();
  return cleanup;
}
