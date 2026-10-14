import {formatDemandTime} from './care-demands.js';
import {calendarInputError,adminCalendarChangeReasonError} from './calendar-slots.js';
const uuid=v=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v);
const time=v=>{const offset=-new Date(v).getTimezoneOffset(),minutes=Math.abs(offset),pad=n=>String(n).padStart(2,'0');return `${formatDemandTime(v).replace('T',' ')} UTC${offset>=0?'+':'-'}${pad(Math.floor(minutes/60))}:${pad(minutes%60)}`;};
const actionLabel=v=>v==='UPDATED'?'시간 정정':v==='ARCHIVED'?'보관 삭제':'종류 확인 필요';
export function calendarAuditError(d,slot,detail=false){
 if(!d||d.entityId!==slot||d.entityType!=='BLOCKED_SLOT'||!uuid(d.auditId)||!uuid(d.afterSnapshotId)
   ||!Number.isSafeInteger(d.beforeRevision)||d.beforeRevision<0||!Number.isSafeInteger(d.afterRevision)||d.afterRevision!==d.beforeRevision+1
   ||d.beforeStatus!=='STORED'||!['UPDATED','ARCHIVED'].includes(d.action)||d.afterStatus!==(d.action==='UPDATED'?'STORED':'ARCHIVED')
   ||calendarInputError({kind:'BLOCKED',startAt:d.beforeStartAt,endAt:d.beforeEndAt})||calendarInputError({kind:'BLOCKED',startAt:d.afterStartAt,endAt:d.afterEndAt})
   ||typeof d.adminMemberId!=='string'||!d.adminMemberId.trim()||d.adminMemberId!==d.adminMemberId.trim()||d.adminMemberId.length>255||/[\u0000-\u001f\u007f-\u009f]/.test(d.adminMemberId)
   ||!Number.isSafeInteger(d.occurredAt)||!Number.isFinite(new Date(d.occurredAt).getTime()))return '정정 이력 응답을 확인할 수 없습니다.';
 try{encodeURIComponent(d.adminMemberId);}catch(_){return '처리자 응답을 확인할 수 없습니다.';}
 return detail?adminCalendarChangeReasonError(d.changeReason):null;
}
export function calendarAuditText(d){return `감사 ID: ${d.auditId}\n일정 ID: ${d.entityId}\n변경 종류: ${actionLabel(d.action)}\n처리자 ID: ${d.adminMemberId}\n변경 시각: ${time(d.occurredAt)}\n\n정정 전 · 버전 ${d.beforeRevision} · 저장\n${time(d.beforeStartAt)} ~ ${time(d.beforeEndAt)}\n\n정정 후 · 버전 ${d.afterRevision} · ${d.afterStatus==='ARCHIVED'?'보관':'저장'}\n${time(d.afterStartAt)} ~ ${time(d.afterEndAt)}\n사본 ID: ${d.afterSnapshotId}\n\n정정 사유: ${d.changeReason}`;}
export function registerCalendarAudit(doc,dialog){
 const root=doc.querySelector('[data-calendar-audit]');if(!root)return ()=>{};
 const find=name=>root.querySelector(`[data-audit-${name}]`),form=find('filters'),element=find('table'),body=element.querySelector('tbody'),status=find('status');
 const core=window.TableCore;
 if(!core?.createTable||!core?.getCoreRowModel){status.textContent='조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';return ()=>{};}
 const columns=[{accessorKey:'auditId',header:'감사 ID'},{accessorKey:'action',header:'변경 종류'},{accessorKey:'adminMemberId',header:'처리자 ID'},{id:'revision',accessorFn:r=>r.afterRevision,header:'변경 버전'},{accessorKey:'occurredAt',header:'변경 시각'},{id:'detail',header:'당시 내용'}];
 const table=core.createTable({data:[],columns,getCoreRowModel:core.getCoreRowModel(),state:{columnPinning:{left:[],right:[]}},onStateChange(){},renderFallbackValue:null,manualSorting:true,manualPagination:true,getRowId:r=>r.auditId});
 let active=true,blocked=false,loading=false,failed=false,busy=false,page=0,total=0,sort='revision,desc',sequence=0,timer,readAbort,ownsDialog=false;
 const detailAbort=new AbortController();
 function controls(){for(const c of root.querySelectorAll('[data-audit-sort]'))c.disabled=blocked||!active;for(const c of form.elements)c.disabled=blocked||!active;find('prev').disabled=blocked||loading||failed||page===0;find('next').disabled=blocked||loading||failed||(page+1)*Number(form.elements.size.value)>=total;for(const c of root.querySelectorAll('[data-audit-id]'))c.disabled=blocked||loading||busy;}
 function render(){
  body.replaceChildren();for(const row of table.getRowModel().rows){const tr=doc.createElement('tr');for(const cell of row.getVisibleCells()){const td=doc.createElement('td'),v=cell.getValue();
   if(cell.column.id==='detail'){const b=doc.createElement('button');b.type='button';b.className='krds-btn small tertiary';b.dataset.auditId=row.id;b.textContent='정정 내용';b.setAttribute('aria-label',`${row.id} 정정 내용`);td.append(b);}
   else td.textContent=cell.column.id==='action'?actionLabel(v):cell.column.id==='occurredAt'?time(v):String(v??'-');tr.append(td);}body.append(tr);}
  if(!table.getRowModel().rows.length){const tr=doc.createElement('tr'),td=doc.createElement('td');td.colSpan=columns.length;td.textContent=loading?'조회 중입니다.':failed?'이력을 불러오지 못했습니다.':'조회 조건에 맞는 정정 이력이 없습니다.';tr.append(td);body.append(tr);}
  element.setAttribute('aria-busy',String(loading));find('page').textContent=`${page+1} / ${Math.max(1,Math.ceil(total/Number(form.elements.size.value)))} 페이지`;
  for(const th of element.querySelectorAll('th[data-audit-sort-column]')){const selected=sort.startsWith(th.dataset.auditSortColumn+',')?sort.endsWith('asc')?'ascending':'descending':'none';th.setAttribute('aria-sort',selected);th.querySelector('button').textContent=columns.find(c=>(c.id||c.accessorKey)===th.dataset.auditSortColumn).header+(selected==='ascending'?' ↑':selected==='descending'?' ↓':'');}controls();
 }
 function invalidate(){sequence++;readAbort?.abort();loading=true;failed=false;total=0;table.setOptions(o=>({...o,data:[]}));status.textContent='조회 중입니다.';render();}
 function lost(){root.querySelector('[data-audit-context]')?.replaceChildren();blocked=true;sequence++;readAbort?.abort();detailAbort.abort();form.elements.q.value='';total=0;loading=false;failed=true;table.setOptions(o=>({...o,data:[]}));if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}status.textContent='조회 권한이 변경되었습니다. 화면을 다시 불러와 주세요.';render();}
 async function request(url,signal){
  const response=await fetch(url,{headers:{Accept:'application/json'},credentials:'same-origin',cache:'no-store',signal});if(!active||blocked)throw new DOMException('Disposed','AbortError');
  if(response.status===401||response.status===403){lost();if(response.status===401)window.location.assign(root.dataset.loginUrl);throw new DOMException('Access lost','AbortError');}
  if(!response.ok)throw Error(response.status===400?'조회 조건을 확인해 주세요.':response.status===404?'정정 이력을 찾을 수 없습니다.':'정정 이력을 불러오지 못했습니다. 다시 조회해 주세요.');
  const value=await response.json();if(!active||blocked)throw new DOMException('Disposed','AbortError');return value;
 }
 async function load(){
  if(!active||blocked)return;invalidate();const current=sequence;readAbort=new AbortController();const size=Number(form.elements.size.value);
  if(!form.reportValidity()){failed=true;loading=false;status.textContent='조회 조건을 확인해 주세요.';render();return;}
  const query=new URLSearchParams({q:form.elements.q.value,action:form.elements.action.value,sort,page:String(page),size:String(size)});
  try{const result=await request(`${root.dataset.apiUrl}?${query}`,readAbort.signal);if(!active||blocked||sequence!==current)return;
   if(!Array.isArray(result.items)||!Number.isSafeInteger(result.total)||result.total<0||result.page!==page||result.size!==size||result.items.length>size||result.items.some(r=>calendarAuditError(r,root.dataset.slotId)))throw Error('정정 목록 응답을 확인할 수 없습니다.');
   const last=Math.max(0,Math.ceil(result.total/size)-1);if(page>last){page=last;load();return;}total=result.total;table.setOptions(o=>({...o,data:result.items}));status.textContent=`조회 결과 ${total.toLocaleString('ko-KR')}건입니다.`;
  }catch(error){if(active&&!blocked&&current===sequence&&error.name!=='AbortError'){failed=true;status.textContent=error.message;}}
  finally{if(active&&!blocked&&current===sequence){loading=false;render();}}
 }
 async function detail(id,trigger){
  if(!active||blocked||busy||!uuid(id))return;busy=true;controls();
  try{const value=await request(`${root.dataset.apiUrl}/${id}`,detailAbort.signal);const error=calendarAuditError(value,root.dataset.slotId,true);if(error||value.auditId!==id)throw Error(error||'정정 이력 식별자를 확인할 수 없습니다.');ownsDialog=true;
   try{await dialog.fire({title:'관리자 정정 당시 내용',text:calendarAuditText(value),returnFocus:false,customClass:{htmlContainer:'profile-snapshot',confirmButton:'krds-btn medium primary'}});}finally{ownsDialog=false;}
  }catch(error){if(active&&!blocked&&error.name!=='AbortError'){status.textContent=error.message;status.focus();}}
  finally{busy=false;if(active&&!blocked){controls();if(trigger.isConnected&&!trigger.disabled)trigger.focus();else status.focus();}}
 }
 const header=doc.createElement('tr');for(const c of columns){const th=doc.createElement('th'),id=c.id||c.accessorKey;th.scope='col';if(['revision','occurredAt'].includes(id)){th.dataset.auditSortColumn=id;const b=doc.createElement('button');b.type='button';b.className='table-sort';b.dataset.auditSort=id;b.textContent=c.header;th.append(b);}else th.textContent=c.header;header.append(th);}element.querySelector('thead').replaceChildren(header);
 function filters(event){event.preventDefault();clearTimeout(timer);page=0;load();}
 function input(event){if(event.target.name!=='q')return;clearTimeout(timer);invalidate();timer=setTimeout(()=>{page=0;load();},350);}
 function change(){clearTimeout(timer);page=0;load();}
 function click(event){const b=event.target.closest('button');if(!b||blocked)return;if(b.dataset.auditSort){sort=`${b.dataset.auditSort},${sort===b.dataset.auditSort+',asc'?'desc':'asc'}`;page=0;load();}else if(b.hasAttribute('data-audit-prev')){page--;load();}else if(b.hasAttribute('data-audit-next')){page++;load();}else if(b.hasAttribute('data-audit-retry'))load();else if(b.dataset.auditId)detail(b.dataset.auditId,b);}
 function cleanup(){root.querySelector('[data-audit-context]')?.replaceChildren();active=false;blocked=true;sequence++;clearTimeout(timer);readAbort?.abort();detailAbort.abort();form.elements.q.value='';body.replaceChildren();table.setOptions(o=>({...o,data:[]}));status.textContent='';find('page').textContent='';if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}for(const c of root.querySelectorAll('input,select,button'))c.disabled=true;form.removeEventListener('submit',filters);form.removeEventListener('input',input);form.removeEventListener('change',change);root.removeEventListener('click',click);window.removeEventListener('pagehide',cleanup);doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);}
 function beforeCleanup(event){if(event.detail?.elt===root||event.detail?.elt?.contains(root))cleanup();}
 form.addEventListener('submit',filters);form.addEventListener('input',input);form.addEventListener('change',change);root.addEventListener('click',click);window.addEventListener('pagehide',cleanup);doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);load();return cleanup;
}
