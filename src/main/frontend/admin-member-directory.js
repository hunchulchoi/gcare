/** Admin member directory (caregivers / care users), read-only: TanStack core table with server search/filter/sort. */
export function registerAdminMemberDirectory(doc, swal) {
  if (!doc.querySelector('[data-admin-directory]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-admin-directory]'),core=view.TableCore,caregiver=root.dataset.source==='PROFILE_WORKING';
  const filters=root.querySelector('[data-directory-filters]'),notice=root.querySelector('[data-directory-status]');
  const element=root.querySelector('[data-directory-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-directory-prev]'),next=root.querySelector('[data-directory-next]'),pageLabel=root.querySelector('[data-directory-page]');
  const inputs=Array.from(filters.querySelectorAll('input,select,button'));
  if(!core?.createTable){notice.textContent='표 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');inputs.forEach(input=>input.disabled=true);return ()=>{};}
  const fields=caregiver?['memberId','profileId','revision','updatedAt','submissionCount','latestSubmittedAt']:['memberId','demandCount','activeDemandCount','childCount','activeChildCount','updatedAt'];
  const table=core.createTable({columns:fields.map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.memberId});
  let active=true,locked=false,loading=false,ready=false,page=0,total=0,sequence=0,listRequest,timer;
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){inputs.forEach(input=>input.disabled=locked);prev.disabled=locked||loading||!ready||page===0;next.disabled=locked||loading||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;}
  function clear(){ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function lock(status){locked=true;clearTimeout(timer);listRequest?.abort();clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  const count=value=>Number.isSafeInteger(value)&&value>=0;
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  function valid(row){if(!row||typeof row.memberId!=='string'||!row.memberId||row.memberId.length>255||!timestamp(row.updatedAt))return false;
    if(caregiver)return typeof row.profileId==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(row.profileId)&&count(row.revision)&&count(row.submissionCount)&&(row.latestSubmittedAt===null||timestamp(row.latestSubmittedAt));
    return count(row.demandCount)&&count(row.activeDemandCount)&&row.demandCount>=row.activeDemandCount&&count(row.childCount)&&count(row.activeChildCount)&&row.childCount>=row.activeChildCount;
  }
  function date(value){return value===null?'미제출':new Date(value).toLocaleString('ko-KR',{timeZone:'Asia/Seoul'});}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');const cells=caregiver?[value.memberId,value.profileId,value.revision,date(value.updatedAt),value.submissionCount,date(value.latestSubmittedAt)]:[value.memberId,value.demandCount,value.activeDemandCount,value.childCount,value.activeChildCount,date(value.updatedAt)];
      for(const text of cells){const td=doc.createElement('td');td.textContent=String(text);tr.append(td);}body.append(tr);}
  }
  async function load(){if(!active||locked)return;clearTimeout(timer);const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='현황을 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,q=filters.elements.q.value;
    try{if(!filters.checkValidity())throw new Error('검색 조건을 올바르게 입력해 주세요.');const query=new URLSearchParams({q,sort,page:String(requestedPage),size:String(size)});
      const result=await fetch(root.dataset.apiUrl+'?'+query,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}if(!result.ok)throw new Error(result.status===400?'검색 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return;
      if(!data||data.source!==root.dataset.source||data.nameSearchAvailable!==false||data.memberDirectoryAvailable!==false||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}],columnFilters:q?[{id:'memberId',value:q}]:[]}}));ready=true;render(sort);notice.textContent=total===0?'조건에 맞는 작성자가 없습니다.':'총 '+total+'명';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  on(filters,'submit',event=>{event.preventDefault();page=0;load();});
  on(filters.elements.q,'input',()=>{clearTimeout(timer);sequence++;listRequest?.abort();loading=false;clear();notice.textContent='검색어 입력 후 조회합니다.';element.setAttribute('aria-busy','false');page=0;timer=setTimeout(load,300);});
  on(filters.elements.sort,'change',()=>{page=0;load();});on(filters.elements.size,'change',()=>{page=0;load();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  load();return ()=>{active=false;sequence++;clearTimeout(timer);listRequest?.abort();listeners.forEach(remove=>remove());locked=true;clear();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
