import {codeLabel} from './code-labels.js';
import {createRowModal} from './row-modal.js';
export function templateChannelLabel(value){return value==='ALIMTALK'?'알림톡':value==='SMS'?'SMS':'채널 확인 필요';}
export function validateTemplateFields(i){
  if(!i||typeof i.code!=='string'||!/^[A-Za-z0-9_-]{1,64}$/.test(i.code)||!Number.isSafeInteger(i.version)||i.version<1||i.version>2147483647)return '코드와 양수 버전을 확인해 주세요.';
  if(typeof i.name!=='string'||!i.name.trim()||i.name!==i.name.trim()||i.name.length>128||/[\u0000-\u001f\u007f-\u009f]/.test(i.name))return '이름을 확인해 주세요.';
  if(!['ALIMTALK','SMS'].includes(i.channel)||i.eventKind!=='REVIEW_ITEM_DECIDED')return '채널과 업무 종류를 확인해 주세요.';
  if(typeof i.body!=='string'||!i.body.trim()||i.body.length>4000||/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f]/.test(i.body))return '본문을 확인해 주세요.';
  try{encodeURIComponent(i.name);encodeURIComponent(i.body);}catch(_){return '이름과 본문 문자를 확인해 주세요.';}return null;
}
export function templateSnapshotText(d){return `작성본: ${d.templateCode} · 버전 ${d.templateVersion}\n변경 버전: ${d.sourceRevision}\n이름: ${d.name}\n채널: ${templateChannelLabel(d.channel)}\n업무 종류: ${d.eventKind==='REVIEW_ITEM_DECIDED'?'항목 심사 변경':codeLabel('notificationEvent',d.eventKind)}\n보관 상태: ${d.status==='ARCHIVED'?'보관':'작성본'}\n행위: ${d.action==='CREATED'?'생성':d.action==='UPDATED'?'수정':d.action==='ARCHIVED'?'보관':'확인 필요'}\n변경 관리자: ${d.actorMemberId}\n기록 시각: ${new Date(d.changedAt).toLocaleString('ko-KR')}\n\n본문\n${d.body}\n\n작성본의 변경 사본이며 업체 승인·실제 발송을 의미하지 않습니다.`;}
export function registerNotificationTemplateEditor(doc,dialog){
  const root=doc.querySelector('[data-notification-template-editor]');if(!root)return ()=>{};
  // The editor form lives in a modal moved under body so the page behind it can be made inert; Esc and the close buttons ask before discarding input.
  const modalElement=root.querySelector('[data-template-modal]'),ui=modalElement||root;
  const form=ui.querySelector('[data-template-form]'),feedback=ui.querySelector('[data-template-feedback]'),title=ui.querySelector('[data-template-title]');
  const listStatus=root.querySelector('[data-table-status]');
  const modalUi=modalElement?createRowModal(doc,modalElement,{title,onEscape:()=>{requestClose();}}):null;
  let returnKey=null,pendingHighlight=null,savedMessage='',savedTimer,closing=false;
  const abort=new AbortController();let active=true,busy=false,blocked=false,dirty=false,source=null,ownsDialog=false;
  function controls(){
    const lock=!active||busy||blocked||!window.TableCore?.createTable||!window.TableCore?.getCoreRowModel;
    form.setAttribute('aria-busy',String(busy));ui.querySelector('[data-template-fields]').disabled=lock||source?.status==='ARCHIVED';
    form.elements.code.readOnly=Boolean(source);form.elements.version.readOnly=Boolean(source);
    ui.querySelector('[data-template-save]').disabled=lock||source?.status==='ARCHIVED';
    ui.querySelector('[data-template-archive]').disabled=lock||!source||source.status!=='DRAFT';root.querySelector('[data-template-new]').disabled=lock;
    root.dataset.templateBusy=String(busy);root.dataset.templateBlocked=String(blocked);
  }
  function clear(){form.reset();source=null;dirty=false;form.elements.body.value='';title.textContent='새 작성본';}
  function fill(d,code,version){
    const i={code:d.templateCode,version:d.templateVersion,name:d.name,channel:d.channel,eventKind:d.eventKind,body:d.body};
    if(d.templateCode!==code||d.templateVersion!==version||!Number.isSafeInteger(d.revision)||d.revision<0||!['DRAFT','ARCHIVED'].includes(d.status)||validateTemplateFields(i))throw new Error('작성본 응답을 확인하지 못했습니다. 화면을 다시 불러와 주세요.');
    clear();for(const [name,value] of Object.entries(i))form.elements[name].value=value;
    source=d;title.textContent=`${code} · 버전 ${version} · ${d.status==='ARCHIVED'?'보관된 작성본':'작성본 수정'} · 변경 버전 ${d.revision}`;dirty=false;
  }
  function fields(){return {code:source?.templateCode||form.elements.code.value,version:source?.templateVersion||Number(form.elements.version.value),name:form.elements.name.value,channel:form.elements.channel.value,eventKind:form.elements.eventKind.value,body:form.elements.body.value};}
  function url(code,version){return `${root.dataset.apiUrl}/${encodeURIComponent(code)}/versions/${version}`;}
  function loseAccess(){abort.abort();blocked=true;clear();if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}feedback.textContent='작성본 권한이 변경되었습니다. 화면을 다시 불러와 주세요.';controls();}
  async function request(endpoint,options={}){
    const headers={Accept:'application/json',...options.headers};
    if(options.method){const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!header)throw new Error('요청 보호 정보를 확인하지 못했습니다.');headers[header]=token;}
    const response=await fetch(endpoint,{credentials:'same-origin',cache:'no-store',signal:abort.signal,...options,headers});
    if(!active||blocked)throw new DOMException('Disposed','AbortError');
    if(response.status===401||response.status===403){root.dispatchEvent(new Event('review:accesslost'));if(response.status===401)window.location.assign(root.dataset.loginUrl);}
    if(!response.ok){const error=new Error(response.status===400?'입력 내용을 확인해 주세요.':response.status===404?'해당 작성본 버전을 찾을 수 없습니다.':response.status===409||response.status===412?'작성본이 변경되었습니다. 화면을 다시 불러와 주세요.':response.status===403?'작성 권한을 확인해 주세요.':'처리 결과를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');error.status=response.status;throw error;}
    const value=response.status===204?null:await response.json();if(!active||blocked)throw new DOMException('Disposed','AbortError');return value;
  }
  async function ask(options){ownsDialog=true;try{return await dialog.fire({...options,returnFocus:false});}finally{ownsDialog=false;}}
  async function discard(){return !dirty||(await ask({title:'입력 내용 교체',text:'저장하지 않은 작성본 입력을 비우고 계속할까요?',showCancelButton:true})).isConfirmed;}
  const rowButton=key=>key?[...root.querySelectorAll('button')].find(button=>button.dataset.templateCode===key.code&&Number(button.dataset.templateVersion)===key.version):null;
  function closeClick(event){if(event.target.closest('[data-template-close],[data-template-x]'))requestClose();}
  // Esc and both close buttons: ask first when there is unsaved input, then return focus to the row button (or 새 작성본) that opened the dialog.
  async function requestClose(){
    if(closing||busy||blocked||!modalUi?.isOpen())return;closing=true;
    try{
      if(dirty&&!(await ask({title:'입력 내용을 닫으시겠습니까?',text:'저장하지 않은 입력 내용이 지워집니다.',showCancelButton:true,confirmButtonText:'입력 닫기'})).isConfirmed)return;
      if(!active)return;const key=returnKey;returnKey=null;clear();modalUi.hide(null);controls();(rowButton(key)||root.querySelector('[data-template-new]')).focus();
    } finally {closing=false;}
  }
  function highlightSaved(){
    if(savedMessage&&listStatus){listStatus.textContent=savedMessage+' '+listStatus.textContent;savedMessage='';}
    const key=pendingHighlight,button=rowButton(key);if(!key||!button)return;
    pendingHighlight=null;const tr=button.closest('tr');tr.classList.add('record-row-saved');clearTimeout(savedTimer);savedTimer=setTimeout(()=>tr.classList.remove('record-row-saved'),3000);button.focus();
  }
  async function run(action,trigger,selection){
    if(!active||busy||blocked||root.dataset.reviewDialog==='true')return;
    busy=true;controls();let written=false,focus=trigger;
    if(action==='edit'&&modalUi)modalUi.busy(trigger);
    try {
      if(action==='new'||action==='edit'){
        if(!(await discard())||!active||blocked)return;
        if(action==='new'){clear();feedback.textContent='새 코드·버전 작성본을 입력해 주세요.';focus=form.elements.code;returnKey=null;if(modalUi){controls();modalUi.show();}}
        else {
          const code=selection?.code,version=selection?.version;if(!/^[A-Za-z0-9_-]{1,64}$/.test(code||'')||!Number.isSafeInteger(version)||version<1||version>2147483647)throw new Error('작성본 식별자를 확인하지 못했습니다.');
          clear();fill(await request(url(code,version)),code,version);feedback.textContent='현재 작성본을 불러왔습니다.';focus=source.status==='DRAFT'?form.elements.body:feedback;returnKey={code,version};if(modalUi){controls();modalUi.show();}
        }
      } else if(action==='save'){
        if(source?.status==='ARCHIVED')return;const i=fields(),problem=validateTemplateFields(i);if(problem){feedback.textContent=problem;focus=feedback;return;}
        const revision=source?.revision??-1;
        if(!(await ask({title:'작성본 저장',text:`${i.code} · 버전 ${i.version}\n${i.name} · ${templateChannelLabel(i.channel)}\n\n입력 본문을 작성본으로 저장합니다. 업체 승인·실제 발송은 별도입니다.`,showCancelButton:true})).isConfirmed||!active||blocked)return;
        const {code,version,...payload}=i;
        const saved=await request(url(code,version),{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({...payload,expectedRevision:revision})});
        written=true;fill(saved,code,version);fill(await request(url(code,version)),code,version);
        feedback.textContent='작성본을 저장했습니다. 발송은 실행하지 않았습니다.';focus=feedback;
        if(modalUi){savedMessage=feedback.textContent;pendingHighlight={code,version};returnKey=null;clear();modalUi.hide(null);focus=listStatus;}
        root.querySelector('[data-table-filters]').requestSubmit();
      } else if(action==='archive'){
        if(source?.status!=='DRAFT')return;
        if(!(await ask({title:'작성본 보관 삭제',text:`${source.templateCode} · 버전 ${source.templateVersion}\n보관하면 이 버전은 다시 수정할 수 없습니다. 본문과 변경 사본은 보존합니다.`,showCancelButton:true})).isConfirmed||!active||blocked)return;
        const {templateCode:code,templateVersion:version,revision}=source;
        await request(url(code,version),{method:'DELETE',headers:{'If-Match':`"${revision}"`}});written=true;clear();feedback.textContent='작성본을 보관했습니다.';focus=feedback;
        if(modalUi){savedMessage=feedback.textContent;returnKey=null;modalUi.hide(null);focus=listStatus;}
        root.querySelector('[data-table-filters]').requestSubmit();
      }
    } catch(error){
      if(!active||error.name==='AbortError')return;
      if(written||(error.status!==400&&error.status!==404))blocked=true;
      if(blocked)form.elements.body.value='';
      feedback.textContent=written?'처리는 완료했으나 현재 작성본을 불러오지 못했습니다. 화면을 다시 불러와 확인해 주세요.':error.message||'작성본 처리 결과를 확인하지 못했습니다.';focus=feedback;
      if(modalUi&&!modalUi.isOpen()){if(listStatus)listStatus.textContent=feedback.textContent;focus=trigger;try{await ask({icon:'error',title:'작성본 확인',text:feedback.textContent});}catch(_){}}
    } finally {
      busy=false;modalUi?.idle();if(active){controls();if(focus?.isConnected&&!focus.disabled)focus.focus();else (modalUi&&!modalUi.isOpen()?listStatus:feedback).focus();}
    }
  }
  function submit(event){event.preventDefault();if(busy||blocked||!form.reportValidity())return;run('save',event.submitter||ui.querySelector('[data-template-save]'));}
  function input(){dirty=true;}
  function click(event){const button=event.target.closest('[data-template-new],[data-template-archive]');if(button)run(button.hasAttribute('data-template-new')?'new':'archive',button);}
  function edit(event){run('edit',event.detail?.trigger,event.detail);}
  form.addEventListener('submit',submit);form.addEventListener('input',input);root.addEventListener('click',click);modalElement?.addEventListener('click',click);modalElement?.addEventListener('click',closeClick);root.addEventListener('table:rendered',highlightSaved);root.addEventListener('template:edit',edit);root.addEventListener('review:accesslost',loseAccess);
  function cleanup(){active=false;abort.abort();if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}clear();blocked=true;controls();for(const control of ui.querySelectorAll('input,select,textarea,button'))control.disabled=true;for(const control of root.querySelectorAll('input,select,textarea,button'))control.disabled=true;modalUi?.destroy();
    form.removeEventListener('submit',submit);form.removeEventListener('input',input);root.removeEventListener('click',click);modalElement?.removeEventListener('click',click);modalElement?.removeEventListener('click',closeClick);root.removeEventListener('table:rendered',highlightSaved);clearTimeout(savedTimer);root.removeEventListener('template:edit',edit);root.removeEventListener('review:accesslost',loseAccess);window.removeEventListener('pagehide',cleanup);doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);}
  function beforeCleanup(event){if(event.detail?.elt===root||event.detail?.elt?.contains(root))cleanup();}
  window.addEventListener('pagehide',cleanup);doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);controls();return cleanup;
}
