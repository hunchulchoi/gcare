import { compactTime, setCell } from './table-cell.js';
import { showDemoNotification } from './demo-notification.js';
import { krdsCheck } from './krds-check.js';

/** Admin review-expiry list: TanStack core table with server search/filter/sort and an expiry notice action. */
export const noticeLabels = { NONE: '미안내', PENDING: '발송 대기', NOTIFIED: '안내함', FAILED: '발송 실패' };
export const dayLabel = days => (days === 0 ? 'D-day' : days > 0 ? `D-${days}` : `D+${-days}`);
/** Unique caregiver and expiry date pairs, the unit a notice is recorded for. */
export function noticeTargets(rows) {
  const seen = new Map();
  for (const row of rows) seen.set(`${row.memberId}|${row.validTo}`, { memberId: row.memberId, validTo: row.validTo });
  return Array.from(seen.values());
}
export const noticeSummary = data => `안내 ${data.created}건을 기록했습니다. 이미 안내했거나 현재 만료 대상이 아니어서 건너뛴 건은 ${data.skipped}건입니다.`;
/** Runs callback once after the calls stop for ms; call() restarts the wait and cancel() drops it. */
export function createDebounce(callback, ms = 300, timers = globalThis) {
  let id = null;
  const cancel = () => { if (id !== null) timers.clearTimeout(id); id = null; };
  return { cancel, call() { cancel(); id = timers.setTimeout(() => { id = null; callback(); }, ms); } };
}

/** Table column headers; raw decision, submission and member identifiers are not shown. */
export const expiryColumnHeaders = ['선택', '돌보미', '기준명', '만료일', 'D-day', '유효 시작', '결정 시각', '만료 상태', '안내 상태'];
export const memberText = row => row.memberLabel || '돌보미';

export function registerAdminReviewExpiries(doc, swal) {
  if (!doc.querySelector('[data-admin-review-expiries]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-admin-review-expiries]'),core=view.TableCore;
  const filters=root.querySelector('[data-expiry-filters]'),retry=root.querySelector('[data-expiry-retry]');
  const notice=root.querySelector('[data-expiry-status]'),element=root.querySelector('[data-expiry-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-expiry-prev]'),next=root.querySelector('[data-expiry-next]'),pageLabel=root.querySelector('[data-expiry-page]');
  const inputs=Array.from(filters.querySelectorAll('input,select,button')),send=root.querySelector('[data-expiry-notice]');
  if(!core?.createTable){notice.textContent='표 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');inputs.forEach(input=>input.disabled=true);return ()=>{};}
  const fields=['decisionId','submissionId','memberId','categoryCode','categoryName','itemKey','validTo','validFrom','decidedAt','daysUntilExpiry','expiryStatus','noticeStatus'];
  const table=core.createTable({columns:fields.map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.decisionId});
  const expiryStates={EXPIRED:'만료',EXPIRING:'만료 예정'};
  let active=true,locked=false,loading=false,sending=false,ready=false,page=0,total=0,sequence=0,listRequest,writeRequest;
  const selected=new Map(),rowTargets=new Map();
  const searchDebounce=createDebounce(()=>{page=0;load();});
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){inputs.forEach(input=>input.disabled=locked);send.disabled=locked||loading||sending||!ready||selected.size===0;prev.disabled=locked||loading||!ready||page===0;next.disabled=locked||loading||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;}
  function clear(){selected.clear();rowTargets.clear();ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function lock(status){locked=true;searchDebounce.cancel();listRequest?.abort();writeRequest?.abort();clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  const dateTime=compactTime;
  const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const day=value=>typeof value==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(value);
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  function valid(row){return row&&uuid(row.decisionId)&&uuid(row.submissionId)&&typeof row.memberId==='string'&&row.memberId.length>0&&255>=row.memberId.length
    &&typeof row.categoryCode==='string'&&typeof row.categoryName==='string'&&uuid(row.categoryPublicationId)&&typeof row.itemKey==='string'&&(row.memberLabel==null||typeof row.memberLabel==='string')
    &&Number.isSafeInteger(row.decisionNo)&&row.result==='APPROVE'&&day(row.validFrom)&&day(row.validTo)&&timestamp(row.decidedAt)
    &&Object.prototype.hasOwnProperty.call(expiryStates,row.expiryStatus)&&Number.isSafeInteger(row.daysUntilExpiry)&&Object.prototype.hasOwnProperty.call(noticeLabels,row.noticeStatus);}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');
      const cell=doc.createElement('td'),box=doc.createElement('input'),key=value.memberId+'|'+value.validTo;box.type='checkbox';box.dataset.expirySelect=key;box.checked=selected.has(key);
      rowTargets.set(key,{memberId:value.memberId,validTo:value.validTo});cell.append(krdsCheck(doc,box,'선택',memberText(value)+' 안내 대상 선택'));tr.append(cell);
      for(const [kind,text] of [['text',memberText(value)],['text',value.categoryName||value.categoryCode],['date',value.validTo],['text',dayLabel(value.daysUntilExpiry)],['date',value.validFrom],['time',value.decidedAt],['text',expiryStates[value.expiryStatus]],['text',noticeLabels[value.noticeStatus]]]){const td=doc.createElement('td');setCell(td,kind,text);tr.append(td);}body.append(tr);}
  }
  function defaults(){const from=filters.elements.validToFrom,to=filters.elements.validToTo;if(from.value&&to.value)return;const now=new Date();const pad=n=>String(n).padStart(2,'0');
    const today=now.getFullYear()+'-'+pad(now.getMonth()+1)+'-'+pad(now.getDate());const end=new Date(now.getTime());end.setDate(end.getDate()+90);
    const until=end.getFullYear()+'-'+pad(end.getMonth()+1)+'-'+pad(end.getDate());if(!from.value)from.value=today;if(!to.value)to.value=until;}
  async function load(){if(!active||locked)return;const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='심사 만료자를 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,query=filters.elements.q.value.trim();
    try{defaults();if(!filters.checkValidity())throw new Error('만료일 시작·종료를 올바르게 입력해 주세요.');
      const validToFrom=filters.elements.validToFrom.value,validToTo=filters.elements.validToTo.value;
      if(!/^\d{4}-\d{2}-\d{2}$/.test(validToFrom)||!/^\d{4}-\d{2}-\d{2}$/.test(validToTo)||validToFrom>validToTo)throw new Error('만료일 종료는 시작과 같거나 뒤여야 합니다.');
      const params=new URLSearchParams({validToFrom,validToTo,sort,page:String(requestedPage),size:String(size)});if(query)params.set('q',query);if(filters.elements.noticeStatus.value)params.set('noticeStatus',filters.elements.noticeStatus.value);
      const result=await fetch(root.dataset.apiUrl+'?'+params,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}if(!result.ok)throw new Error(result.status===400?'조회 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return;
      if(!data||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}],columnFilters:query?[{id:'memberId',value:query}]:[]}}));ready=true;render(sort);notice.textContent=total===0?'해당 기간의 심사 만료자가 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  function csrfHeaders(){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;
    if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');return {Accept:'application/json','Content-Type':'application/json',[name]:token};}
  async function sendNotices(){
    if(!active||locked||sending||selected.size===0)return;const targets=noticeTargets(Array.from(selected.values()));sending=true;controls();
    try{
      const choice=await swal.fire({title:'재승인 안내 기록',text:'선택한 '+targets.length+'건의 승인 만료 안내를 기록합니다. 데모 버전에서는 실제로 발송되지 않습니다. 같은 만료일에 이미 안내한 건은 다시 만들지 않습니다.',icon:'question',showCancelButton:true,confirmButtonText:'안내 기록',cancelButtonText:'취소',returnFocus:false});
      if(!active||locked||choice?.isConfirmed!==true)return;
      writeRequest=new AbortController();
      const result=await fetch(root.dataset.apiUrl+'/notices',{method:'POST',credentials:'same-origin',headers:csrfHeaders(),body:JSON.stringify({targets}),signal:writeRequest.signal});
      if(!active)return;if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok)throw new Error(result.status===400?'선택한 항목을 확인해 주세요.':'안내를 기록하지 못했습니다. 잠시 후 다시 시도해 주세요.');
      const data=await result.json();if(!active||locked)return;
      if(!data||!Array.isArray(data.results)||!Number.isSafeInteger(data.created)||!Number.isSafeInteger(data.skipped))throw new Error('응답을 확인할 수 없습니다. 목록을 다시 조회해 주세요.');
      await load();if(!active||locked)return;notice.textContent=noticeSummary(data);
      const previews=Array.isArray(data.notificationPreviews)?data.notificationPreviews.filter(p=>p&&typeof p==='object'&&typeof p.title==='string').slice(0,1):[];
      for(const preview of previews){if(!active||locked)break;await showDemoNotification(preview,swal,doc);}
    }catch(error){if(active&&!locked&&error.name!=='AbortError')notice.textContent=error.message;}
    finally{sending=false;if(active){controls();notice.focus();}}
  }
  on(filters,'submit',event=>{event.preventDefault();searchDebounce.cancel();page=0;load();});
  on(filters.elements.q,'input',()=>searchDebounce.call());
  on(filters,'change',event=>{if(event.target===filters.elements.q)return;searchDebounce.cancel();page=0;load();});
  on(body,'change',event=>{const key=event.target?.dataset?.expirySelect,target=key&&rowTargets.get(key);if(!target)return;if(event.target.checked)selected.set(key,target);else selected.delete(key);controls();});
  on(send,'click',()=>{sendNotices();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});
  on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  load();return ()=>{active=false;sequence++;searchDebounce.cancel();listRequest?.abort();writeRequest?.abort();listeners.forEach(remove=>remove());locked=true;clear();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
