import { compactTime, personText, setCell, categoryText, fileSize } from './table-cell.js';
import { createRowModal } from './row-modal.js';
/** Admin voucher eligible-user list, register, edit and upload: TanStack core table with server search/filter/sort. */
export function registerAdminVoucherEligibleUsers(doc, swal) {
  if (!doc.querySelector('[data-admin-voucher-eligible]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-admin-voucher-eligible]'),core=view.TableCore;
  const filters=root.querySelector('[data-eligible-filters]'),retry=root.querySelector('[data-eligible-retry]');
  const notice=root.querySelector('[data-eligible-status]'),element=root.querySelector('[data-eligible-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-eligible-prev]'),next=root.querySelector('[data-eligible-next]'),pageLabel=root.querySelector('[data-eligible-page]');
  const registerForm=root.querySelector('[data-eligible-register]'),registerFields=root.querySelector('[data-eligible-register-fields]');
  const registerSave=root.querySelector('[data-eligible-register-save]'),registerFeedback=root.querySelector('[data-eligible-register-feedback]');
  const uploadForm=root.querySelector('[data-eligible-upload]'),uploadFields=root.querySelector('[data-eligible-upload-fields]');
  const uploadSave=root.querySelector('[data-eligible-upload-save]'),uploadFeedback=root.querySelector('[data-eligible-upload-feedback]');
  const editPanel=root.querySelector('[data-eligible-edit-panel]'),editForm=root.querySelector('[data-eligible-edit-form]'),editFields=root.querySelector('[data-eligible-edit-fields]');
  const editSave=root.querySelector('[data-eligible-edit-save]'),editCancel=root.querySelector('[data-eligible-edit-cancel]'),editFeedback=root.querySelector('[data-eligible-edit-feedback]');
  const editX=editPanel.querySelector('[data-eligible-edit-x]'),editTitle=editPanel.querySelector('[data-eligible-edit-title]');
  const filterInputs=Array.from(filters.querySelectorAll('input,select,button'));
  if(!core?.createTable||!swal?.fire){notice.textContent='화면 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');return ()=>{};}
  const dialog=swal.mixin({buttonsStyling:false,confirmButtonText:'확인',cancelButtonText:'취소',hideClass:{popup:''},customClass:{confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary'}});
  const fields=['memberId','categoryCode','eligibilityStatus','approvedAt','validFrom','validTo'];
  const table=core.createTable({columns:fields.map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.memberId});
  let active=true,locked=false,loading=false,busy=false,ready=false,dirty=false,closing=false,savedTimer,page=0,total=0,sequence=0,listRequest,writeRequest,popup,editing=null;
  // The edit form lives in a modal moved under body so the page behind it can be made inert; Esc and the close buttons ask before discarding input.
  const modalUi=createRowModal(doc,editPanel,{title:editTitle,onEscape:()=>{requestClose();}});
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){
    filterInputs.forEach(input=>input.disabled=locked||busy);
    registerFields.disabled=!ready||locked||busy;registerSave.disabled=registerFields.disabled;
    uploadFields.disabled=!ready||locked||busy;uploadSave.disabled=uploadFields.disabled;
    editFields.disabled=locked||busy;editSave.disabled=locked||busy;editCancel.disabled=locked||busy;
    body.querySelectorAll('button[data-eligible-action]').forEach(button=>button.disabled=locked||busy||loading);
    prev.disabled=locked||loading||busy||!ready||page===0;
    next.disabled=locked||loading||busy||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;
  }
  function clear(){ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function closeEdit(){editing=null;dirty=false;modalUi.hide(null);editForm.reset();editFeedback.textContent='';}
  function lock(status){locked=true;listRequest?.abort();writeRequest?.abort();close();closeEdit();clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  function close(){if(popup&&dialog.getPopup()===popup)dialog.close();popup=null;}
  const date=compactTime;
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  const day=value=>value===null||(typeof value==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(value));
  function valid(row){return row&&typeof row.memberId==='string'&&row.memberId.length>0&&255>=row.memberId.length&&typeof row.categoryCode==='string'&&row.categoryCode.length>0&&64>=row.categoryCode.length&&(row.eligibilityStatus==='APPROVED'||row.eligibilityStatus==='DELETED')&&timestamp(row.approvedAt)&&day(row.validFrom)&&day(row.validTo)&&Number.isSafeInteger(row.revision)&&row.revision>=0;}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');for(const [kind,text] of [['text',personText(value.memberName,value.memberId)],['text',categoryText(value.categoryName,value.categoryCode)],['text',value.eligibilityStatus==='DELETED'?'삭제(보관)':'승인'],['time',value.approvedAt],['date',value.validFrom||'제한 없음'],['date',value.validTo||'제한 없음']]){const td=doc.createElement('td');setCell(td,kind,text);tr.append(td);}
      const actions=doc.createElement('td');
      if(value.eligibilityStatus==='APPROVED')for(const [action,label] of [['edit','수정'],['delete','삭제']]){const button=doc.createElement('button');button.type='button';button.className='krds-btn small '+(action==='delete'?'tertiary':'secondary');button.dataset.eligibleAction=action;button.dataset.memberId=value.memberId;button.textContent=label;button.setAttribute('aria-label',value.memberId+' '+label);actions.append(button);}
      else actions.textContent='-';
      tr.append(actions);body.append(tr);}
  }
  function csrfHeaders(json){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');const headers={Accept:'application/json',[name]:token};if(json)headers['Content-Type']='application/json';return headers;}
  async function load(){if(!active||locked)return false;const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='지원 대상자 명단을 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,query=filters.elements.q.value.trim(),category=filters.elements.categoryCodeFilter.value.trim(),status=filters.elements.status.value,validOn=filters.elements.validOnFilter.value;
    try{if(!filters.checkValidity())throw new Error('조회 조건을 올바르게 입력해 주세요.');
      const params=new URLSearchParams({sort,page:String(requestedPage),size:String(size),status});if(query)params.set('q',query);if(category)params.set('categoryCode',category);if(validOn)params.set('validOn',validOn);
      const result=await fetch(root.dataset.apiUrl+'?'+params,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return false;
      if(result.status===401||result.status===403){lock(result.status);return false;}if(!result.ok)throw new Error(result.status===400?'조회 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return false;
      if(!data||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}]}}));ready=true;render(sort);notice.textContent=total===0?'지원 대상자가 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';return true;
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}return false;}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  async function ask(title,text,confirmButtonText){const result=await dialog.fire({title,text,showCancelButton:true,...(confirmButtonText?{confirmButtonText}:{}),didOpen:node=>{popup=node;}});return active&&!locked&&result.isConfirmed===true;}
  async function registerSubmit(){
    if(!active||busy||locked||!ready)return;const memberId=registerForm.memberId.value.trim(),categoryCode=registerForm.categoryCode.value.trim();
    if(!registerForm.checkValidity()){registerFeedback.textContent='회원 식별값과 분류 코드를 확인해 주세요.';registerFeedback.focus();return;}
    const validFrom=registerForm.validFrom.value||null,validTo=registerForm.validTo.value||null;
    if(validFrom&&validTo&&validFrom>validTo){registerFeedback.textContent='유효 종료일은 시작일 이후여야 합니다.';registerFeedback.focus();return;}
    busy=true;controls();writeRequest=new AbortController();
    try{if(!await ask('지원 대상자를 등록할까요?',memberId+' · '+categoryCode))return;
      const result=await fetch(root.dataset.apiUrl,{method:'POST',credentials:'same-origin',headers:csrfHeaders(true),body:JSON.stringify({memberId,categoryCode,validFrom,validTo}),signal:writeRequest.signal});if(!active||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok){const code=(await result.json().catch(()=>({}))).code;throw new Error(result.status===409?'이미 등록된 회원입니다.':result.status===404?'분류 코드를 확인해 주세요.':result.status===400?(code||'입력 값을 확인해 주세요.'):'등록하지 못했습니다.');}
      const data=await result.json();if(!valid(data))throw new Error('등록 응답을 확인할 수 없습니다.');
      registerForm.reset();page=0;const loaded=await load();registerFeedback.textContent='대상자를 등록했습니다.'+(loaded?'':' 목록 조회는 실패했습니다. 다시 조회해 주세요.');registerFeedback.focus();
    }catch(error){if(active&&!locked&&error.name!=='AbortError'){registerFeedback.textContent=error.message;registerFeedback.focus();}}
    finally{if(active){busy=false;controls();}}
  }
  async function uploadSubmit(){
    if(!active||busy||locked||!ready)return;const file=uploadForm.file.files[0];if(!file){uploadFeedback.textContent='CSV 파일을 선택해 주세요.';uploadFeedback.focus();return;}
    busy=true;controls();writeRequest=new AbortController();
    try{if(!await ask('CSV 명단을 업로드할까요?',file.name+' · '+fileSize(file.size)))return;
      const body=new FormData();body.append('file',file);
      const result=await fetch(root.dataset.uploadUrl,{method:'POST',credentials:'same-origin',headers:csrfHeaders(false),body,signal:writeRequest.signal});if(!active||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok)throw new Error(result.status===413?'파일 용량이 너무 큽니다.':result.status===400?'CSV 형식을 확인해 주세요.':'업로드하지 못했습니다.');
      const data=await result.json();if(!data||!Number.isSafeInteger(data.accepted)||!Number.isSafeInteger(data.rejected)||!Array.isArray(data.errors))throw new Error('업로드 응답을 확인할 수 없습니다.');
      uploadForm.reset();page=0;const loaded=await load();
      uploadFeedback.textContent='수용 '+data.accepted+'건 · 거절 '+data.rejected+'건'+(loaded?'':' · 목록 조회 실패');uploadFeedback.focus();
    }catch(error){if(active&&!locked&&error.name!=='AbortError'){uploadFeedback.textContent=error.message;uploadFeedback.focus();}}
    finally{if(active){busy=false;controls();}}
  }
  function writeError(result,code){
    if(result.status===409&&code==='DUPLICATE_ELIGIBLE_USER')return '이미 등록된 회원입니다.';
    if(result.status===409||result.status===412)return code==='ELIGIBLE_USER_DELETED'?'이미 삭제된 대상자입니다. 목록을 다시 불러옵니다.':'다른 관리자가 먼저 변경했습니다. 목록을 다시 불러옵니다.';
    if(result.status===404)return code==='ELIGIBLE_USER_NOT_FOUND'?'대상자를 찾을 수 없습니다. 목록을 다시 불러옵니다.':'분류 코드를 확인해 주세요.';
    if(result.status===400)return code==='INVALID_ELIGIBLE_VALIDITY'?'유효기간(시작일·종료일)을 확인해 주세요.':'입력 값을 확인해 주세요.';
    return '처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
  }
  function openEdit(memberId,trigger){
    const value=table.getRowModel().rows.map(row=>row.original).find(row=>row.memberId===memberId);if(!value)return;
    editing={memberId,revision:value.revision,trigger};editForm.memberId.value=value.memberId;editForm.categoryCode.value=value.categoryCode;
    editForm.validFrom.value=value.validFrom||'';editForm.validTo.value=value.validTo||'';editFeedback.textContent='';dirty=false;modalUi.show();
  }
  const editButton=id=>id?Array.from(body.querySelectorAll('button[data-eligible-action="edit"]')).find(button=>button.dataset.memberId===id):null;
  function cancelEdit(){const id=editing?.memberId;closeEdit();(editButton(id)||notice).focus();}
  async function requestClose(){if(closing||busy||locked||!editing)return;closing=true;try{if(dirty&&!await ask('입력 내용을 닫으시겠습니까?','저장하지 않은 입력 내용이 지워집니다.','입력 닫기'))return;if(active&&!locked&&editing)cancelEdit();}finally{closing=false;}}
  function highlight(id){const button=editButton(id);if(!button){notice.focus();return;}const tr=button.closest('tr');tr.classList.add('record-row-saved');clearTimeout(savedTimer);savedTimer=setTimeout(()=>tr.classList.remove('record-row-saved'),3000);button.focus();}
  async function editSubmit(){
    if(!active||busy||locked||!editing)return;const target=editing,categoryCode=editForm.categoryCode.value.trim(),validFrom=editForm.validFrom.value||null,validTo=editForm.validTo.value||null;
    if(!editForm.checkValidity()){editFeedback.textContent='분류 코드를 확인해 주세요.';editFeedback.focus();return;}
    if(validFrom&&validTo&&validFrom>validTo){editFeedback.textContent='유효 종료일은 시작일 이후여야 합니다.';editFeedback.focus();return;}
    busy=true;controls();writeRequest=new AbortController();let reload=false;
    try{if(!await ask('지원 대상자를 수정할까요?',target.memberId+' · '+categoryCode+' · '+(validFrom||'제한 없음')+' ~ '+(validTo||'제한 없음')))return;
      const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(target.memberId),{method:'PUT',credentials:'same-origin',headers:csrfHeaders(true),body:JSON.stringify({expectedRevision:target.revision,categoryCode,validFrom,validTo}),signal:writeRequest.signal});if(!active||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok){const code=(await result.json().catch(()=>({}))).code;reload=result.status===409||result.status===412||result.status===404;throw new Error(writeError(result,code));}
      const data=await result.json();if(!valid(data))throw new Error('수정 응답을 확인할 수 없습니다.');
      closeEdit();const loaded=await load();notice.textContent=(loaded?'대상자를 수정했습니다. ':'목록 조회는 실패했습니다. 다시 조회해 주세요. ')+notice.textContent;highlight(target.memberId);
    }catch(error){if(active&&!locked&&error.name!=='AbortError'){
      if(reload){closeEdit();busy=false;await load();notice.textContent=error.message+' '+notice.textContent;notice.focus();}
      else{editFeedback.textContent=error.message;editFeedback.focus();}}}
    finally{if(active){busy=false;controls();}}
  }
  async function deleteSubmit(memberId,trigger){
    if(!active||busy||locked||!ready)return;const value=table.getRowModel().rows.map(row=>row.original).find(row=>row.memberId===memberId);if(!value)return;
    busy=true;controls();writeRequest=new AbortController();let message='',reload=false;
    try{if(!await ask('지원 대상자를 삭제할까요?',memberId+'의 지원 자격이 사라집니다. 이력은 보관됩니다.')){if(trigger.isConnected)trigger.focus();return;}
      const headers=csrfHeaders(false);headers['If-Match']='"'+value.revision+'"';
      const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(memberId),{method:'DELETE',credentials:'same-origin',headers,signal:writeRequest.signal});if(!active||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok){const code=(await result.json().catch(()=>({}))).code;reload=true;message=writeError(result,code);}
      else{message='대상자를 삭제했습니다.';reload=true;if(editing?.memberId===memberId)closeEdit();}
    }catch(error){if(active&&!locked&&error.name!=='AbortError')message=error.message||'삭제하지 못했습니다.';return;}
    finally{if(active){busy=false;controls();}}
    if(reload&&active&&!locked){const loaded=await load();notice.textContent=message+(loaded?' '+notice.textContent:' 목록 조회는 실패했습니다.');}
    else if(message)notice.textContent=message;
    if(active)notice.focus();
  }
  on(body,'click',event=>{
    const button=event.target.closest('button[data-eligible-action]');if(!button||button.disabled)return;
    if(button.dataset.eligibleAction==='edit')openEdit(button.dataset.memberId,button);else deleteSubmit(button.dataset.memberId,button);
  });
  on(editForm,'submit',event=>{event.preventDefault();editSubmit();});
  on(editCancel,'click',()=>{if(!editCancel.disabled)requestClose();});on(editX,'click',()=>{requestClose();});on(editForm,'input',()=>{dirty=true;});
  on(filters,'submit',event=>{event.preventDefault();page=0;load();});
  on(filters,'change',()=>{page=0;load();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});
  on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  on(registerForm,'submit',event=>{event.preventDefault();registerSubmit();});
  on(uploadForm,'submit',event=>{event.preventDefault();uploadSubmit();});
  load();return ()=>{active=false;sequence++;listRequest?.abort();writeRequest?.abort();close();listeners.forEach(remove=>remove());locked=true;clearTimeout(savedTimer);closeEdit();modalUi.destroy();clear();notice.textContent='';pageLabel.textContent='';registerFeedback.textContent='';uploadFeedback.textContent='';element.setAttribute('aria-busy','false');};
}
