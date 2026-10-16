/**
 * KRDS header main menu: a main trigger opens its .gnb-toggle-wrap panel (one at a time). Outside clicks and
 * Escape close it; Escape returns focus to the trigger. Link-only triggers (.is-link) are plain navigation.
 * The same registration also drives the mobile menu (registerMobileMenu) used below 1024px.
 */
export function registerMainMenu(doc) {
  const releaseMobile=registerMobileMenu(doc);
  const root=doc.querySelector('[data-main-menu]');
  if(!root)return releaseMobile;
  const triggers=[...root.querySelectorAll('.gnb-main-trigger:not(.is-link)')];
  let open=null;
  function setOpen(trigger,isOpen){
    trigger.classList.toggle('active',isOpen);
    trigger.setAttribute('aria-expanded',isOpen);
    trigger.nextElementSibling?.classList.toggle('is-open',isOpen);
  }
  function close(){if(open){setOpen(open,false);open=null;}}
  const onTrigger=event=>{
    const trigger=event.currentTarget??event.target;
    const wasOpen=open===trigger;
    close();
    if(!wasOpen){setOpen(trigger,true);open=trigger;}
  };
  const onDocumentClick=event=>{if(open&&!root.contains(event.target))close();};
  const onKey=event=>{
    if(event.key!=='Escape'||!open)return;
    const trigger=open;close();trigger.focus();
  };
  for(const trigger of triggers)trigger.addEventListener('click',onTrigger);
  doc.addEventListener('click',onDocumentClick);
  doc.addEventListener('keydown',onKey);
  return ()=>{
    close();
    releaseMobile();
    for(const trigger of triggers)trigger.removeEventListener('click',onTrigger);
    doc.removeEventListener('click',onDocumentClick);
    doc.removeEventListener('keydown',onKey);
  };
}

/**
 * KRDS mobile menu: [data-mobile-menu-open] opens the [data-mobile-menu] panel. While open the rest of the page is
 * inert, body scroll is locked (KRDS is-gnb-mobile) and Tab stays inside the panel. The close button, a backdrop
 * click, a link inside the panel and Escape close it; focus returns to the opener. Growing to the desktop width closes it.
 */
export function registerMobileMenu(doc) {
  const panel=doc.querySelector('[data-mobile-menu]');
  const opener=doc.querySelector('[data-mobile-menu-open]');
  if(!panel||!opener)return ()=>{};
  const closers=[...panel.querySelectorAll('[data-mobile-menu-close]')];
  const links=[...panel.querySelectorAll('a[href]')];
  const desktop=doc.defaultView?.matchMedia?.('(min-width: 1024px)');
  let isOpen=false;
  let inerted=[];
  const focusable=()=>[...panel.querySelectorAll('a[href], button:not([disabled])')];
  function lockBackground(){
    // Everything outside the panel, level by level up to the body, so the opener's own header content is inert too.
    for(let node=panel;node&&node!==doc.body;node=node.parentElement){
      const parent=node.parentElement;
      if(!parent)break;
      for(const sibling of [...parent.children])if(sibling!==node&&!sibling.inert){sibling.inert=true;inerted.push(sibling);}
    }
  }
  function open(){
    if(isOpen)return;
    isOpen=true;
    panel.classList.add('is-open');
    opener.setAttribute('aria-expanded','true');
    doc.body.classList.add('is-gnb-mobile');
    lockBackground();
    (closers[0]??focusable()[0])?.focus();
  }
  function close(returnFocus=true){
    if(!isOpen)return;
    isOpen=false;
    panel.classList.remove('is-open');
    opener.setAttribute('aria-expanded','false');
    doc.body.classList.remove('is-gnb-mobile');
    for(const node of inerted)node.inert=false;
    inerted=[];
    if(returnFocus)opener.focus();
  }
  const onOpener=()=>{isOpen?close():open();};
  const onClose=()=>close();
  const onPanel=event=>{if(event.target===panel)close();};
  const onKey=event=>{
    if(!isOpen)return;
    if(event.key==='Escape'){close();return;}
    if(event.key!=='Tab')return;
    const items=focusable();
    if(!items.length)return;
    const first=items[0],last=items[items.length-1];
    const inside=panel.contains(doc.activeElement);
    if(event.shiftKey&&(!inside||doc.activeElement===first)){event.preventDefault();last.focus();}
    else if(!event.shiftKey&&(!inside||doc.activeElement===last)){event.preventDefault();first.focus();}
  };
  const onDesktop=event=>{if(event.matches)close(false);};
  opener.addEventListener('click',onOpener);
  panel.addEventListener('click',onPanel);
  for(const closer of closers)closer.addEventListener('click',onClose);
  for(const link of links)link.addEventListener('click',onClose);
  doc.addEventListener('keydown',onKey);
  desktop?.addEventListener?.('change',onDesktop);
  return ()=>{
    close(false);
    opener.removeEventListener('click',onOpener);
    panel.removeEventListener('click',onPanel);
    for(const closer of closers)closer.removeEventListener('click',onClose);
    for(const link of links)link.removeEventListener('click',onClose);
    doc.removeEventListener('keydown',onKey);
    desktop?.removeEventListener?.('change',onDesktop);
  };
}
