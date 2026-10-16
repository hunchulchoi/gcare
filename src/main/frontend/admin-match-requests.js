import { compactTime, personText, setCell } from './table-cell.js';
import { showDemoNotification } from './demo-notification.js';
import { statusLabel, statusOptions } from './status-labels.js';
import { createRowModal } from './row-modal.js';

/**
 * Admin match-request list: TanStack core table with server search/filter/sort, a detail panel (event timeline and admin audit entries) and the
 * administrator cancellation of REQUESTED/APPROVED/CONFIRMED requests (ICARE-28, ICARE-27). The cancellation waits for a SweetAlert2 reason dialog, sends the CSRF header,
 * runs one at a time and re-fetches the list and the open detail afterwards.
 */
export const CANCEL_MESSAGES = {
  MATCH_STATE_CONFLICT: '신청 상태가 이미 바뀌어 취소할 수 없습니다. 최신 내용을 다시 불러왔습니다.',
  MATCH_NOT_ADMIN_CANCELLABLE: '요청 중, 승인 또는 확정된 신청만 취소할 수 있습니다. 이미 취소되었거나 거절된 신청은 다시 취소할 수 없습니다.',
  MATCH_VOUCHER_CLAIMED: '바우처가 청구된 이용내역이라 취소할 수 없습니다. 청구를 먼저 처리해 주세요.',
  MATCH_REQUEST_NOT_FOUND: '신청을 찾을 수 없습니다.',
  INVALID_MATCH_ADMIN_CANCEL: '취소 사유를 500자 이하로 입력해 주세요.',
  INVALID_MATCH_NOTE: '업무 메모를 확인해 주세요.',
  SENSITIVE_DATA_UNAVAILABLE: '보호된 사유를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.',
};
export function cancelMessage(status, code) {
  if (Object.prototype.hasOwnProperty.call(CANCEL_MESSAGES, code)) return CANCEL_MESSAGES[code];
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '처리 결과를 확인하지 못했습니다. 목록을 다시 조회해 확인해 주세요.';
}
const EVIDENCE_LABELS = { CONFIRMATION_EVIDENCE: '양측 확정 증거', SENSITIVE_DETAILS_VIEWED: '민감정보 열람 기록', SENSITIVE_ACCESS_ALLOWED: '민감정보 접근 허용', UNKNOWN: '확인 필요' };
export function evidenceLabel(type) {
  if (type == null) return '—';
  return Object.prototype.hasOwnProperty.call(EVIDENCE_LABELS, type) ? EVIDENCE_LABELS[type] : String(type);
}
/** REQUESTED, APPROVED and CONFIRMED requests can be cancelled by an administrator (ICARE-27). */
export function adminCancellable(status) {
  return status === 'REQUESTED' || status === 'APPROVED' || status === 'CONFIRMED';
}
export function registerAdminMatchRequests(doc, swal) {
  if (!doc.querySelector('[data-admin-match-requests]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-admin-match-requests]'),core=view.TableCore;
  const filters=root.querySelector('[data-match-filters]'),retry=root.querySelector('[data-match-retry]');
  const notice=root.querySelector('[data-match-status]'),element=root.querySelector('[data-match-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-match-prev]'),next=root.querySelector('[data-match-next]'),pageLabel=root.querySelector('[data-match-page]');
  const inputs=Array.from(filters.querySelectorAll('input,select,button'));
  if(!core?.createTable){notice.textContent='표 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');inputs.forEach(input=>input.disabled=true);return ()=>{};}
  const fields=['matchRequestId','memberId','caregiverId','createdAt','careStartAt','careEndAt','status','updatedAt','cancelCause'];
  const table=core.createTable({columns:fields.map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.matchRequestId});
  const stateText=value=>statusLabel('matchStatus',value);
  let detailRequest,detailSequence=0,opener=null,currentDetail=null,currentId=null,acting=false,actionController;
  let active=true,locked=false,loading=false,ready=false,page=0,total=0,sequence=0,listRequest;
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){inputs.forEach(input=>input.disabled=locked);prev.disabled=locked||loading||!ready||page===0;next.disabled=locked||loading||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;}
  function clear(){ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function lock(status){locked=true;listRequest?.abort();closeDetail(false);clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  const date=compactTime;
  const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  function valid(row){return row&&uuid(row.matchRequestId)&&uuid(row.demandId)&&uuid(row.demandSnapshotId)&&typeof row.memberId==='string'&&typeof row.caregiverId==='string'&&255>=row.memberId.length&&255>=row.caregiverId.length&&statusOptions('matchStatus').some(option=>option.value===row.status)&&timestamp(row.createdAt)&&timestamp(row.updatedAt)&&Number.isSafeInteger(row.careStartAt)&&Number.isSafeInteger(row.careEndAt)&&timestamp(row.careStartAt)&&timestamp(row.careEndAt)&&row.careEndAt>row.careStartAt&&(row.cancelCause===null||typeof row.cancelCause==='string')&&(row.confirmDeadlineAt==null||Number.isSafeInteger(row.confirmDeadlineAt));}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');for(const [kind,text] of [['id',value.matchRequestId],['text',personText(value.memberName,value.memberId)],['text',personText(value.caregiverName,value.caregiverId)],['time',value.createdAt],['time',value.careStartAt],['time',value.careEndAt],['text',stateText(value.status)],['time',value.updatedAt],['text',statusLabel('cancelCause',value.cancelCause)]]){const td=doc.createElement('td');setCell(td,kind,text);tr.append(td);}
      const cell=doc.createElement('td'),open=doc.createElement('button');open.type='button';open.className='krds-btn small secondary';open.textContent='상세';open.setAttribute('aria-label','매칭 상세 '+value.matchRequestId);
      open.dataset.id=value.matchRequestId;open.addEventListener('click',()=>openDetail(value.matchRequestId,open));cell.append(open);tr.append(cell);body.append(tr);}
  }
  function bound(name){const value=filters.elements[name].value;if(!value)return null;const result=new Date(value+'+09:00').getTime();if(!Number.isSafeInteger(result))throw new Error('기간을 올바르게 입력해 주세요.');return result;}
  async function load(){if(!active||locked)return;const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='매칭 내역을 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,status=filters.elements.status.value;
    try{if(!filters.checkValidity())throw new Error('조회 조건을 올바르게 입력해 주세요.');const from=bound('fromAt'),to=bound('toAt');if(from!==null&&to!==null&&from>=to)throw new Error('기간 종료는 시작보다 뒤여야 합니다.');
      const query=new URLSearchParams({status,sort,page:String(requestedPage),size:String(size)});const term=filters.elements.q.value.trim();if(term)query.set('q',term);if(from!==null)query.set('fromAt',String(from));if(to!==null)query.set('toAt',String(to));
      const result=await fetch(root.dataset.apiUrl+'?'+query,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}if(!result.ok)throw new Error(result.status===400?'조회 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return;
      if(!data||data.nameSearchAvailable!==true||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}],columnFilters:status?[{id:'status',value:status}]:[]}}));ready=true;render(sort);notice.textContent=total===0?'매칭 내역이 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }

  const panel=root.querySelector('[data-match-detail]'),detailStatus=panel.querySelector('[data-detail-status]'),summary=panel.querySelector('[data-detail-summary]');
  const eventBody=panel.querySelector('[data-detail-events] tbody'),auditBody=panel.querySelector('[data-detail-audits] tbody');
  const actionBox=panel.querySelector('[data-detail-actions]'),cancelButton=panel.querySelector('[data-match-cancel]'),closeButton=panel.querySelector('[data-detail-close]'),xButton=panel.querySelector('[data-detail-x]'),detailTitle=panel.querySelector('[data-detail-title]');
  // The dialog is moved under body so the page behind it can be made inert; Esc and the close buttons share closeDetail.
  const modalUi=createRowModal(doc,panel,{title:detailTitle,onEscape:()=>closeDetail(true)});
  const rowButton=id=>[...body.querySelectorAll('button')].find(button=>button.dataset.id===id);
  function row(body,values){const tr=doc.createElement('tr');for(const text of values){const td=doc.createElement('td');td.textContent=text==null||text===''?'—':String(text);tr.append(td);}body.append(tr);}
  function renderDetail(detail){
    const request=detail.request;summary.replaceChildren();
    for(const [term,text] of [['신청 식별자',request.matchRequestId],['이용자',personText(request.memberName,request.memberId)],['돌보미',personText(request.caregiverName,request.caregiverId)],['상태',stateText(request.status)],['돌봄 시작',date(request.careStartAt)],['돌봄 종료',date(request.careEndAt)],['변경 시각',date(request.updatedAt)],['확정 마감',request.confirmDeadlineAt?date(request.confirmDeadlineAt):'—'],['취소 원인',statusLabel('cancelCause',request.cancelCause)],['당사자 취소 사유',request.cancelReason??'—']]){
      const dt=doc.createElement('dt'),dd=doc.createElement('dd');dt.textContent=term;dd.textContent=String(text);summary.append(dt,dd);}
    eventBody.replaceChildren();for(const e of detail.events)row(eventBody,[date(e.occurredAt),stateText(e.fromStatus),stateText(e.toStatus),e.actorMemberId,statusLabel('actorRole',e.actorRole),e.evidenceType==null?null:evidenceLabel(e.evidenceType)]);
    auditBody.replaceChildren();for(const a of detail.audits)row(auditBody,[date(a.occurredAt),a.adminMemberId,a.action==='ADMIN_CANCEL'?'관리자 취소':a.action,stateText(a.beforeStatus),stateText(a.afterStatus),a.reason]);
    actionBox.hidden=!adminCancellable(request.status);cancelButton.disabled=acting;
  }
  function validDetail(d){return d&&d.request&&valid(d.request)&&Array.isArray(d.events)&&d.events.length<=1000&&Array.isArray(d.audits)&&d.audits.length<=1000;}
  function closeDetail(restore){const id=currentId;detailSequence++;detailRequest?.abort();currentDetail=null;currentId=null;summary.replaceChildren();eventBody.replaceChildren();auditBody.replaceChildren();actionBox.hidden=true;detailStatus.textContent='';
    modalUi.hide(restore?(id&&rowButton(id))||notice:null);opener=null;}
  // Opens the modal only after the detail has loaded; with the modal already open (after a cancel) the content is refreshed in place.
  async function openDetail(id,trigger){
    const current=++detailSequence,refresh=modalUi.isOpen();detailRequest?.abort();detailRequest=new AbortController();opener=trigger||opener;
    if(refresh)detailStatus.textContent='상세를 불러오는 중입니다.';else modalUi.busy(trigger);
    try{const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(id),{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'},signal:detailRequest.signal});
      if(!active||current!==detailSequence)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok)throw new Error(result.status===404?'신청을 찾을 수 없습니다.':'상세를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
      const data=await result.json();if(!active||current!==detailSequence)return;
      if(!validDetail(data))throw new Error('상세 응답을 확인할 수 없습니다.');
      currentDetail=data;currentId=id;renderDetail(data);detailStatus.textContent='처리 이력 '+data.events.length+'건, 관리자 정정 '+data.audits.length+'건';modalUi.show();
    }catch(error){if(active&&current===detailSequence&&error.name!=='AbortError'){modalUi.idle();const message=error.message||'상세를 불러오지 못했습니다.';if(modalUi.isOpen())detailStatus.textContent=message;else{notice.textContent=message;notice.focus();}}}
  }
  function csrfHeaders(){
    const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;
    if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
    return {Accept:'application/json','Content-Type':'application/json',[name]:token};
  }
  async function adminCancel(){
    if(!active||acting||!currentDetail||!adminCancellable(currentDetail.request.status))return;
    const detail=currentDetail,id=detail.request.matchRequestId;
    const choice=await swal.fire({title:'관리자 취소',icon:'warning',input:'textarea',inputLabel:'취소 사유(필수, 500자 이하)',inputAttributes:{maxlength:'500','aria-label':'취소 사유'},
      text:'이 신청을 취소합니다.'+(detail.request.status==='CONFIRMED'?' 확정된 일정이 해제되고 돌보미의 상세정보 열람이 차단됩니다.':'')+' 이용자와 돌보미에게 취소 알림이 기록되며 데모 버전에서는 실제로 발송되지 않습니다.',showCancelButton:true,confirmButtonText:'신청 취소',cancelButtonText:'닫기',returnFocus:false,
      inputValidator:value=>(!value||!value.trim()?'취소 사유를 입력해 주세요.':undefined)});
    if(!active||choice?.isConfirmed!==true){cancelButton.focus();return;}
    const reason=String(choice.value??'').trim();if(!reason)return;
    acting=true;cancelButton.disabled=true;actionController=new AbortController();
    try{
      const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(id)+'/cancel',{method:'POST',credentials:'same-origin',cache:'no-store',headers:csrfHeaders(),body:JSON.stringify({reason,expectedStatus:detail.request.status}),signal:actionController.signal});
      if(!active)return;
      if(result.status===401){view.location.assign(root.dataset.loginUrl);return;}
      const data=await result.json().catch(()=>null);
      if(!result.ok){detailStatus.textContent=cancelMessage(result.status,data?.code);}
      else detailStatus.textContent=data?.changed===false?'이미 관리자가 취소한 신청입니다. 새 기록은 만들지 않았습니다.':'신청을 취소했습니다.';
      if(!result.ok&&result.status!==409&&result.status!==404)return;
      await load();if(!active)return;
      await openDetail(id,opener);if(!active)return;
      detailStatus.textContent=result.ok?(data?.changed===false?'이미 관리자가 취소한 신청입니다. 새 기록은 만들지 않았습니다.':'신청을 취소했습니다.'):cancelMessage(result.status,data?.code);
      if(result.ok)for(const preview of (data?.notificationPreviews??[]).filter(p=>p&&typeof p.title==='string').slice(0,2)){if(!active)break;await showDemoNotification(preview,swal,doc);}
    }catch(error){if(active&&error.name!=='AbortError')detailStatus.textContent=error.message;}
    finally{acting=false;if(active){cancelButton.disabled=false;detailStatus.focus();}}
  }
  on(cancelButton,'click',adminCancel);
  on(closeButton,'click',()=>closeDetail(true));on(xButton,'click',()=>closeDetail(true));
  on(filters,'submit',event=>{event.preventDefault();page=0;load();});
  let queryTimer;
  on(filters.elements.q,'input',()=>{clearTimeout(queryTimer);queryTimer=setTimeout(()=>{page=0;load();},300);});
  on(filters,'change',()=>{clearTimeout(queryTimer);page=0;load();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});
  on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  load();return ()=>{active=false;clearTimeout(queryTimer);sequence++;listRequest?.abort();detailRequest?.abort();actionController?.abort();modalUi.destroy();listeners.forEach(remove=>remove());locked=true;clear();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
