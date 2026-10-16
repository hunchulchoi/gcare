import { compactTime, setCell } from './table-cell.js';
import { createModalDialog } from './modal-dialog.js';
/** Caregiver activity-report registration: TanStack core table with server search/filter/sort; 보기/수정/작성 open in a KRDS modal. */
export function registerActivityReports(doc, swal) {
  if (!doc.querySelector('[data-activity-reports]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-activity-reports]'),core=view.TableCore;
  const filters=root.querySelector('[data-report-filters]'),retry=root.querySelector('[data-list-retry]'),notice=root.querySelector('[data-list-status]');
  const element=root.querySelector('[data-report-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-report-prev]'),next=root.querySelector('[data-report-next]'),pageLabel=root.querySelector('[data-report-page]');
  const feedback=root.querySelector('[data-report-feedback]'),modal=root.querySelector('[data-report-modal]');
  const part=name=>modal.querySelector('[data-report-'+name+']');
  const form=part('form'),fields=part('fields'),save=part('save'),detail=part('detail'),selection=part('selection'),modalFeedback=part('modal-feedback'),modalTitle=part('modal-title');
  const editButton=part('edit'),cancelButton=part('cancel'),closeButton=part('close'),reasonGroup=part('reason-group');
  if(!core?.createTable||!swal?.fire){notice.textContent='화면 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');retry.disabled=true;filters.elements.size.disabled=true;return ()=>{};}
  // The dialog lives directly under body so the whole page can be made inert while it is open.
  doc.body?.append(modal);
  const dialog=swal.mixin({buttonsStyling:false,confirmButtonText:'등록',cancelButtonText:'돌아가기',hideClass:{popup:''},customClass:{confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary'}});
  const table=core.createTable({columns:['createdAt','displayLabel','careStartAt','careEndAt','status'].map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualFiltering:true,manualSorting:true,getRowId:row=>row.matchRequestId});
  const states={REQUESTED:'요청 중',APPROVED:'승인',CONFIRMED:'확정',CANCELLED:'취소'};
  const reasons={USER_NO_SHOW:'이용자 부재·연락두절',USER_REFUSAL:'현장 이용 거부',USER_PRE_CANCEL:'사전 취소 미반영',CAREGIVER_EMERGENCY:'돌보미 긴급 사정',CAREGIVER_ABSENT:'돌보미 미출석',WEATHER_DISASTER:'기상·재난',HEALTH_EPIDEMIC:'감염병'};
  const labels={view:'보기',edit:'수정',new:'작성'},titles={view:'활동 실적 보기',edit:'활동 실적 수정',new:'활동 실적 작성'};
  let active=true,locked=false,busy=false,listLoading=false,listReady=false,reportLoading=false,closing=false,dirty=false,viewEditable=false,page=0,total=0,listSequence=0,reportSequence=0,selected=null,revision=0,mode='none',loading=null,returnTo=null,savedTimer,listRequest,reportRequest,writeRequest,popup;
  const shell=createModalDialog(doc,modal,{title:modalTitle,onEscape:()=>{closeModal();}});
  const listeners=[];const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  const eligible=row=>row.status==='CONFIRMED'&&Date.now()>=row.careEndAt;
  const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  const date=compactTime;
  function controls(){retry.disabled=locked||busy;filters.elements.size.disabled=locked||busy;prev.disabled=locked||busy||listLoading||!listReady||page===0;next.disabled=locked||busy||listLoading||!listReady||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;
    // Only the clicked button shows the loading state; the other row buttons stay usable.
    for(const button of body.querySelectorAll('button')){button.disabled=locked||busy||listLoading||!listReady;const on=loading!==null&&button.dataset.id===loading.id&&button.dataset.action===loading.action;button.setAttribute('aria-busy',String(on));button.textContent=on?'불러오는 중':labels[button.dataset.action];}
    const editing=mode==='new'||mode==='edit';
    fields.disabled=locked||busy||reportLoading||!editing;save.hidden=!editing;save.disabled=fields.disabled;editButton.hidden=!(mode==='view'&&viewEditable);editButton.disabled=busy||reportLoading;cancelButton.disabled=busy;closeButton.disabled=busy;
    const activeReport=form.elements.activityFlag.value==='ACTIVE';reasonGroup.hidden=activeReport;form.elements.inactiveReasonCode.disabled=fields.disabled||activeReport;form.elements.inactiveReasonCode.required=!activeReport;form.setAttribute('aria-busy',String(busy||reportLoading));
  }
  function say(message){feedback.textContent=message;feedback.focus();}
  function modalSay(message){modalFeedback.textContent=message;}
  function closePopup(){if(popup&&dialog.getPopup()===popup)dialog.close();popup=null;}
  async function fail(message){modalSay(message);if(!active||locked)return;await dialog.fire({icon:'error',title:'처리하지 못했습니다',text:message,confirmButtonText:'확인',didOpen:node=>{popup=node;}});popup=null;}
  function clearReport(){reportSequence++;reportRequest?.abort();reportLoading=false;loading=null;selected=null;revision=0;mode='none';viewEditable=false;dirty=false;save.textContent='실적 등록';form.reset();detail.textContent='';modalFeedback.textContent='';selection.textContent='';if(shell.isOpen())shell.hide();controls();}
  function lock(status){locked=true;listLoading=false;element.setAttribute('aria-busy','false');listSequence++;listRequest?.abort();writeRequest?.abort();closePopup();clearReport();listReady=false;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();pageLabel.textContent='조회 권한을 확인해 주세요.';controls();notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'돌보미 권한과 필수 동의를 확인해 주세요.';say(notice.textContent);if(status===401)view.location.assign(root.dataset.loginUrl);}
  function authError(result){if(result.status===401||result.status===403){lock(result.status);return true;}return false;}
  function validRow(row){return row&&uuid(row.matchRequestId)&&uuid(row.demandId)&&uuid(row.demandSnapshotId)&&typeof row.caregiverId==='string'&&255>=row.caregiverId.length&&typeof row.displayLabel==='string'&&row.displayLabel!==''&&Object.prototype.hasOwnProperty.call(states,row.status)&&timestamp(row.createdAt)&&Number.isSafeInteger(row.careStartAt)&&Number.isSafeInteger(row.careEndAt)&&timestamp(row.careStartAt)&&timestamp(row.careEndAt)&&row.careEndAt>row.careStartAt;}
  function validReport(value,row){return value&&value.matchRequestId===row.matchRequestId&&value.reporterMemberId===row.caregiverId&&typeof value.editable==='boolean'&&Number.isSafeInteger(value.revision)&&value.revision>=1&&timestamp(value.editableUntil)&&value.reasonCodesFinal===false&&timestamp(value.reportedAt)&&timestamp(value.createdAt)&&timestamp(value.updatedAt)&&(value.activityFlag==='ACTIVE'?value.inactiveReasonCode===null:value.activityFlag==='INACTIVE'&&Object.prototype.hasOwnProperty.call(reasons,value.inactiveReasonCode));}
  function actionButton(value,action){const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';button.dataset.id=value.matchRequestId;button.dataset.action=action;button.setAttribute('aria-label',value.displayLabel+' '+date(value.careStartAt)+' 실적 '+labels[action]);return button;}
  function render(){body.replaceChildren();for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');for(const [kind,text] of [['time',value.createdAt],['text',value.displayLabel],['time',value.careStartAt],['time',value.careEndAt],['text',states[value.status]]]){const td=doc.createElement('td');setCell(td,kind,text);tr.append(td);}const td=doc.createElement('td');if(eligible(value)){for(const action of value.reportRegistered===true?['view','edit']:['new'])td.append(actionButton(value,action));}else td.textContent='확정·돌봄 종료 후 가능';tr.append(td);body.append(tr);}controls();}
  function rowButton(id,action){const all=[...body.querySelectorAll('button')].filter(button=>button.dataset.id===id);return all.find(button=>button.dataset.action===action)||all[0];}
  function focusRow(target){const button=target&&rowButton(target.id,target.action);if(button&&button.isConnected&&!button.disabled)button.focus();}
  function highlight(id){const button=rowButton(id);if(!button){feedback.focus();return;}const tr=button.closest('tr');tr.classList.add('record-row-saved');clearTimeout(savedTimer);savedTimer=setTimeout(()=>tr.classList.remove('record-row-saved'),3000);button.focus();}
  function csrfHeaders(){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');return {Accept:'application/json',[name]:token};}
  async function loadList(keepMessage){if(!active||locked||busy)return;const current=++listSequence;listRequest?.abort();listRequest=new AbortController();clearReport();if(keepMessage!==true)feedback.textContent='';listLoading=true;listReady=false;notice.textContent='신청 목록을 불러오는 중입니다.';element.setAttribute('aria-busy','true');controls();const size=Number(filters.elements.size.value),requestedPage=page;
    try{const result=await fetch(root.dataset.listUrl+'?'+new URLSearchParams({page:String(requestedPage),size:String(size)}),{credentials:'same-origin',cache:'no-store',headers:csrfHeaders(),signal:listRequest.signal});if(!active||current!==listSequence||locked)return false;if(authError(result))return false;if(!result.ok)throw new Error('신청 목록을 불러오지 못했습니다. 다시 조회해 주세요.');const data=await result.json();if(!active||current!==listSequence||locked)return false;
      if(!data||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!validRow(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return loadList(keepMessage);}total=data.total;table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:'createdAt',desc:true}]}}));listReady=true;render();notice.textContent=total===0?'본인 받은 신청 내역이 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';return true;
    }catch(error){if(active&&current===listSequence&&!locked&&error.name!=='AbortError'){listReady=false;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}return false;}
    finally{if(active&&current===listSequence){listLoading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  const reportUrl=id=>root.dataset.reportBaseUrl+'/'+encodeURIComponent(id)+'/activity-report';
  function editConflict(code){return code==='REPORT_EDIT_LOCKED'?'바우처 청구에 포함된 이용내역은 수정할 수 없습니다.':code==='REPORT_EDIT_CLOSED'?'수정 가능 기한이 지나 수정할 수 없습니다.':'다른 곳에서 먼저 수정되었습니다. 최신 내용을 불러왔으니 다시 확인해 주세요.';}
  function failureMessage(result,data){if(result.status===400&&data?.code==='CARE_SCHEDULE_NOT_ENDED')return '서버 기준 돌봄 종료 시각이 지나야 작성할 수 있습니다.';if(result.status===400)return '입력 값을 확인해 주세요.';if(result.status===404)return '본인 매칭을 찾을 수 없습니다. 목록을 다시 조회해 주세요.';if(result.status===409)return '현재 매칭은 실적을 작성할 수 없습니다. 목록을 다시 확인해 주세요.';return '실적을 처리하지 못했습니다. 선택한 실적을 다시 조회해 주세요.';}
  // value is null when no report exists yet. action: view keeps the form read-only; edit/new/auto open it for input when still editable.
  function present(row,value,action){
    selection.textContent=row.displayLabel+' · '+date(row.careStartAt)+' ~ '+date(row.careEndAt);dirty=false;
    if(value===null){mode='new';viewEditable=false;form.reset();detail.textContent='';modalSay('등록된 실적이 없습니다. 활동 여부를 입력해 주세요.');}
    else{viewEditable=value.editable;mode=value.editable&&action!=='view'?'edit':'view';form.elements.activityFlag.value=value.activityFlag;form.elements.inactiveReasonCode.value=value.inactiveReasonCode??'';
      detail.textContent=(value.activityFlag==='ACTIVE'?'활동':'미활동 · 사유: '+reasons[value.inactiveReasonCode])+'\n제출 시각: '+date(value.reportedAt)+'\n수정 가능 기한: '+date(value.editableUntil);
      modalSay(value.editable?'등록된 실적입니다. '+date(value.editableUntil)+'까지 수정할 수 있습니다.':'등록된 실적입니다. 수정 기간이 지났거나 바우처 청구에 포함되어 수정할 수 없습니다.');}
    modalTitle.textContent=titles[mode];save.textContent=mode==='edit'?'실적 수정':'실적 등록';
    if(!shell.isOpen())shell.show();
  }
  async function loadReport(row,action){if(!active||locked)return;const current=++reportSequence;reportRequest?.abort();reportRequest=new AbortController();selected=row;reportLoading=true;
    if(shell.isOpen())modalSay('선택한 실적을 불러오는 중입니다.');else{loading={id:row.matchRequestId,action};returnTo=loading;}controls();
    try{const result=await fetch(reportUrl(row.matchRequestId),{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'},signal:reportRequest.signal});if(!active||current!==reportSequence||locked)return;if(authError(result))return;const value=await result.json();if(!active||current!==reportSequence||locked)return;
      if(result.status===404&&value?.code==='ACTIVITY_REPORT_NOT_FOUND'){present(row,null,action);return;}
      if(!result.ok)throw new Error(failureMessage(result,value));if(!validReport(value,row))throw new Error('실적 응답을 확인할 수 없습니다.');revision=value.revision;row.reportRegistered=true;present(row,value,action);
    }catch(error){if(active&&current===reportSequence&&!locked&&error.name!=='AbortError'){loading=null;if(shell.isOpen()){mode='error';viewEditable=false;form.reset();detail.textContent='';controls();await fail(error.message);}else{selected=null;mode='none';say(error.message);}}}
    finally{if(active&&current===reportSequence){reportLoading=false;loading=null;controls();}}
  }
  async function closeModal(){
    if(closing||busy||!shell.isOpen())return;closing=true;
    try{if(dirty&&(mode==='new'||mode==='edit')){const decision=await dialog.fire({title:'입력 내용을 닫으시겠습니까?',text:'저장하지 않은 입력 내용이 지워집니다.',showCancelButton:true,confirmButtonText:'입력 닫기',didOpen:node=>{popup=node;}});popup=null;if(!active||locked||decision.isConfirmed!==true)return;}
      const target=returnTo;clearReport();render();focusRow(target);
    }finally{closing=false;}
  }
  async function afterSave(row,message){const id=row.matchRequestId;clearReport();feedback.textContent=message;await loadList(true);if(active&&!locked)highlight(id);}
  async function submitReport(event){event.preventDefault();if(!active||locked||busy||reportLoading||(mode!=='new'&&mode!=='edit')||!selected||!form.reportValidity())return;const edit=mode==='edit',row=selected,activeReport=form.elements.activityFlag.value==='ACTIVE';const input={activityFlag:form.elements.activityFlag.value,inactiveReasonCode:activeReport?null:form.elements.inactiveReasonCode.value};if(edit)input.expectedRevision=revision;
    busy=true;controls();let sent=false,confirmed=false,saved='';writeRequest=new AbortController();
    try{const headers={...csrfHeaders(),'Content-Type':'application/json'};
      const decision=await dialog.fire({title:edit?'실적을 수정할까요?':'실적을 등록할까요?',text:edit?'수정 전 내용은 이력으로 보존됩니다. 수정 가능 기한 안에서만 변경할 수 있습니다.':'선택한 돌봄의 활동·미활동 결과를 등록합니다. 등록 후 7일 안에는 수정할 수 있습니다.',confirmButtonText:edit?'수정':'등록',showCancelButton:true,didOpen:node=>{popup=node;}});popup=null;if(!active||locked||decision.isConfirmed!==true)return;confirmed=true;sent=true;
      const result=await fetch(reportUrl(row.matchRequestId),{method:edit?'PUT':'POST',credentials:'same-origin',headers,body:JSON.stringify(input),signal:writeRequest.signal});if(!active||locked)return;if(authError(result))return;const value=await result.json();if(!active||locked)return;
      if(result.status===400){sent=false;throw new Error(failureMessage(result,value));}if(edit&&result.status===409&&['REPORT_EDIT_CLOSED','REPORT_EDIT_LOCKED','REPORT_REVISION_STALE'].includes(value?.code)){sent=false;await loadReport(row,'edit');if(active&&!locked)await fail(editConflict(value.code));return;}if(!edit&&result.status===409&&value?.code==='ACTIVITY_REPORT_ALREADY_EXISTS'){await loadReport(row,'auto');if(active&&!locked&&(mode==='view'||mode==='edit'))modalSay('이미 등록된 실적을 확인했습니다. 중복 등록하지 않았습니다.');return;}
      if(result.status!==(edit?200:201)||!validReport(value,row))throw new Error(failureMessage(result,value));row.reportRegistered=true;saved=edit?'실적을 수정했습니다.':'실적을 등록했습니다.';
    }catch(error){if(active&&!locked&&error.name!=='AbortError'){if(sent){await loadReport(row,'auto');if(active&&!locked)await fail('등록 결과를 다시 확인해 주세요. '+error.message);}else await fail(error.message);}}
    finally{if(active){busy=false;controls();if(!confirmed&&save.isConnected)save.focus();}}
    if(saved&&active&&!locked)await afterSave(row,saved);
  }
  on(filters,'submit',event=>{event.preventDefault();loadList();});on(filters.elements.size,'change',()=>{if(!busy&&!locked){page=0;loadList();}});
  on(prev,'click',()=>{if(!prev.disabled){page--;loadList();}});on(next,'click',()=>{if(!next.disabled){page++;loadList();}});
  on(body,'click',event=>{const button=event.target.closest('button[data-id]');if(!button||button.disabled||busy||locked||!listReady||listLoading)return;const action=button.dataset.action;if(loading&&loading.id===button.dataset.id&&loading.action===action)return;const row=table.getRowModel().rows.find(item=>item.original.matchRequestId===button.dataset.id)?.original;if(row&&eligible(row))loadReport(row,action);});
  on(editButton,'click',()=>{if(mode!=='view'||!viewEditable||busy||reportLoading)return;mode='edit';dirty=false;modalTitle.textContent=titles.edit;save.textContent='실적 수정';modalFeedback.textContent='';controls();form.elements.activityFlag.focus();});
  on(cancelButton,'click',()=>{closeModal();});on(closeButton,'click',()=>{closeModal();});
  on(form,'input',()=>{dirty=true;});on(form,'change',()=>{dirty=true;controls();});on(form,'submit',submitReport);
  loadList();return ()=>{active=false;listSequence++;listRequest?.abort();writeRequest?.abort();closePopup();clearTimeout(savedTimer);clearReport();shell.destroy();listeners.forEach(remove=>remove());locked=true;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');modal.remove();};
}
