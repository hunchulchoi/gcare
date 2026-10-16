/**
 * KRDS header main menu: a main trigger opens its .gnb-toggle-wrap panel (one at a time). Outside clicks and
 * Escape close it; Escape returns focus to the trigger. Link-only triggers (.is-link) are plain navigation.
 */
export function registerMainMenu(doc) {
  const root=doc.querySelector('[data-main-menu]');
  if(!root)return undefined;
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
    for(const trigger of triggers)trigger.removeEventListener('click',onTrigger);
    doc.removeEventListener('click',onDocumentClick);
    doc.removeEventListener('keydown',onKey);
  };
}
