/** Admin match-request list, read-only: TanStack core table with server search/filter/sort. */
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
  const states={REQUESTED:'요청 중',APPROVED:'승인',CONFIRMED:'확정',CANCELLED:'취소'};
  let active=true,locked=false,loading=false,ready=false,page=0,total=0,sequence=0,listRequest;
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){inputs.forEach(input=>input.disabled=locked);prev.disabled=locked||loading||!ready||page===0;next.disabled=locked||loading||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;}
  function clear(){ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function lock(status){locked=true;listRequest?.abort();clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  function date(value){return new Date(value).toLocaleString('ko-KR',{timeZone:'Asia/Seoul'});}
  const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  function valid(row){return row&&uuid(row.matchRequestId)&&uuid(row.demandId)&&uuid(row.demandSnapshotId)&&typeof row.memberId==='string'&&typeof row.caregiverId==='string'&&255>=row.memberId.length&&255>=row.caregiverId.length&&Object.prototype.hasOwnProperty.call(states,row.status)&&timestamp(row.createdAt)&&timestamp(row.updatedAt)&&Number.isSafeInteger(row.careStartAt)&&Number.isSafeInteger(row.careEndAt)&&timestamp(row.careStartAt)&&timestamp(row.careEndAt)&&row.careEndAt>row.careStartAt&&(row.cancelCause===null||typeof row.cancelCause==='string');}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');for(const text of [value.matchRequestId,value.memberId,value.caregiverId,date(value.createdAt),date(value.careStartAt),date(value.careEndAt),states[value.status],date(value.updatedAt),value.cancelCause??'—']){const td=doc.createElement('td');td.textContent=String(text);tr.append(td);}body.append(tr);}
  }
  function bound(name){const value=filters.elements[name].value;if(!value)return null;const result=new Date(value+'+09:00').getTime();if(!Number.isSafeInteger(result))throw new Error('기간을 올바르게 입력해 주세요.');return result;}
  async function load(){if(!active||locked)return;const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='매칭 내역을 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,status=filters.elements.status.value;
    try{if(!filters.checkValidity())throw new Error('조회 조건을 올바르게 입력해 주세요.');const from=bound('fromAt'),to=bound('toAt');if(from!==null&&to!==null&&from>=to)throw new Error('기간 종료는 시작보다 뒤여야 합니다.');
      const query=new URLSearchParams({status,sort,page:String(requestedPage),size:String(size)});if(from!==null)query.set('fromAt',String(from));if(to!==null)query.set('toAt',String(to));
      const result=await fetch(root.dataset.apiUrl+'?'+query,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}if(!result.ok)throw new Error(result.status===400?'조회 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return;
      if(!data||data.nameSearchAvailable!==false||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}],columnFilters:status?[{id:'status',value:status}]:[]}}));ready=true;render(sort);notice.textContent=total===0?'매칭 내역이 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  on(filters,'submit',event=>{event.preventDefault();page=0;load();});
  on(filters,'change',()=>{page=0;load();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});
  on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  load();return ()=>{active=false;sequence++;listRequest?.abort();listeners.forEach(remove=>remove());locked=true;clear();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
