import { compactTime, setCell } from './table-cell.js';
/** Admin member directory (caregivers / care users), read-only: TanStack core table with server search/filter/sort. */
import { statusLabel } from './status-labels.js';
import { createRowModal } from './row-modal.js';
export function registerAdminMemberDirectory(doc, swal) {
  if (!doc.querySelector('[data-admin-directory]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-admin-directory]'),core=view.TableCore,caregiver=root.dataset.source==='ACCOUNTS_AND_PROFILE_WORKING';
  const filters=root.querySelector('[data-directory-filters]'),notice=root.querySelector('[data-directory-status]');
  const element=root.querySelector('[data-directory-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-directory-prev]'),next=root.querySelector('[data-directory-next]'),pageLabel=root.querySelector('[data-directory-page]');
  const inputs=Array.from(filters.querySelectorAll('input,select,button'));
  if(!core?.createTable){notice.textContent='표 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');inputs.forEach(input=>input.disabled=true);return ()=>{};}
  const fields=(caregiver?['memberId','displayName','enabled','profileId','revision','updatedAt','submissionCount','latestSubmittedAt']:['memberId','displayName','enabled','demandCount','activeDemandCount','childCount','activeChildCount','updatedAt']);
  const table=core.createTable({columns:fields.map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.memberId});
  let active=true,locked=false,loading=false,ready=false,page=0,total=0,sequence=0,listRequest,timer;
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){inputs.forEach(input=>input.disabled=locked);prev.disabled=locked||loading||!ready||page===0;next.disabled=locked||loading||!ready||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;}
  function clear(){ready=false;total=0;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();}
  function lock(status){locked=true;detailRequest?.abort();clearTimeout(timer);listRequest?.abort();clear();pageLabel.textContent='조회 권한을 확인해 주세요.';notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.';if(status===401)view.location.assign(root.dataset.loginUrl);}
  const count=value=>Number.isSafeInteger(value)&&value>=0;
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  function valid(row){if(!row||typeof row.memberId!=='string'||!row.memberId||row.memberId.length>255||(row.updatedAt!==null&&!timestamp(row.updatedAt)))return false;
    if(!(row.displayName===null||typeof row.displayName==='string')||!(row.enabled===null||typeof row.enabled==='boolean'))return false;
    if(caregiver)return (row.profileId===null||typeof row.profileId==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(row.profileId))&&(row.revision===null||count(row.revision))&&count(row.submissionCount)&&(row.latestSubmittedAt===null||timestamp(row.latestSubmittedAt));
    return count(row.demandCount)&&count(row.activeDemandCount)&&row.demandCount>=row.activeDemandCount&&count(row.childCount)&&count(row.activeChildCount)&&row.childCount>=row.activeChildCount;
  }
  function date(value){return value===null?'없음':compactTime(value);}
  function render(sort){body.replaceChildren();const [key,direction]=sort.split(',');for(const header of element.querySelectorAll('th[data-sort]'))header.setAttribute('aria-sort',header.dataset.sort===key?(direction==='desc'?'descending':'ascending'):'none');
    for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');const identity=[{id:value.memberId},value.displayName??'이름 없음',value.enabled===null?'계정 없음':value.enabled?'사용':'중지'];const cells=caregiver?[...identity,value.profileId?{id:value.profileId}:'없음',value.revision??'없음',date(value.updatedAt),value.submissionCount,date(value.latestSubmittedAt)]:[...identity,value.demandCount,value.activeDemandCount,value.childCount,value.activeChildCount,date(value.updatedAt)];
      for(const text of cells){const td=doc.createElement('td');if(text&&text.id)setCell(td,'id',text.id);else td.textContent=String(text);tr.append(td);}
      const action=doc.createElement('td'),open=doc.createElement('button');open.type='button';open.className='krds-btn small tertiary';open.textContent='상세 보기';open.setAttribute('aria-label',value.memberId+' 상세 보기');open.dataset.id=value.memberId;open.addEventListener('click',()=>showDetail(value.memberId,open));action.append(open);tr.append(action);body.append(tr);}
  }
  const panel=root.querySelector('[data-directory-detail]'),detailStatus=panel.querySelector('[data-directory-detail-status]'),detailList=panel.querySelector('[data-directory-detail-list]'),detailLinks=panel.querySelector('[data-directory-detail-links]');
  let detailRequest,detailOpenId=null,detailSequence=0;
  // The dialog moves under body so the page behind it can be made inert; Esc and both close buttons share closeDetail.
  const modalUi=createRowModal(doc,panel,{title:panel.querySelector('[data-directory-detail-title]'),onEscape:()=>closeDetail()});
  const rowButton=id=>[...body.querySelectorAll('button')].find(button=>button.dataset.id===id);
  const linkLabels={profileSubmissions:'프로필 제출·심사',reviewExpiries:'승인 만료',matchRequests:'매칭 요청',activityReviews:'실적·후기',notificationDispatches:'발송 이력',voucherEligibleUsers:'바우처 지원 대상자',voucherClaims:'바우처 청구'};
  const byStatus=map=>Object.entries(map||{}).map(([key,value])=>statusLabel('matchStatus',key)+' '+value).join(', ')||'없음';
  function summary(data){const rows=[['회원 식별자',data.memberId],['이름',data.displayName??'이름 없음'],['계정 상태',data.enabled===null?'계정 없음':data.enabled?'사용':'중지']];
    if(caregiver){rows.push(['프로필 작성본',data.profile.exists?'있음(버전 '+data.profile.revision+')':'없음'],['제출본',data.submissions.count+'건'],
      ['현재 승인 항목',data.review.currentApprovalCount+'건(만료 '+data.review.expiredCount+'건, 기한 없음 '+data.review.openEndedCount+'건)'],['가장 가까운 만료일',data.review.nextExpiry??'없음'],
      ['승인 공개본',data.publicProfile.published?'공개본 버전 '+data.publicProfile.latestVersion:'없음'],['실적 보고',data.activityReports.count+'건'],['받은 후기',data.satisfactionReviews.count+'건(완료 '+data.satisfactionReviews.completedCount+'건)']);}
    else{rows.push(['돌봄 수요',data.demands.count+'건(미보관 '+data.demands.activeCount+'건)'],['자녀',data.children.count+'명(미보관 '+data.children.activeCount+'명)'],
      ['작성한 후기',data.satisfactionReviews.count+'건(완료 '+data.satisfactionReviews.completedCount+'건)'],
      ['바우처 지원 대상',data.voucher.registered?statusLabel('eligibility',data.voucher.status)+(data.voucher.eligibleToday?', 오늘 청구 가능 기간':', 오늘은 기간 밖'):'미등록']);}
    rows.push(['매칭 요청',data.matchRequests.total+'건('+byStatus(data.matchRequests.byStatus)+')']);return rows;}
  function closeDetail(){detailSequence++;detailRequest?.abort();detailList.replaceChildren();detailLinks.replaceChildren();detailStatus.textContent='';const id=detailOpenId;detailOpenId=null;modalUi.hide(active?(id&&rowButton(id))||notice:null);}
  // The modal opens only after the detail has loaded; a failure is reported in the list status and the modal stays closed.
  async function showDetail(memberId,opener){const current=++detailSequence;detailRequest?.abort();detailRequest=new AbortController();modalUi.busy(opener);
    try{const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(memberId),{credentials:'same-origin',headers:{Accept:'application/json'},signal:detailRequest.signal});if(!active||current!==detailSequence)return;
      if(result.status===401||result.status===403){lock(result.status);return;}
      if(!result.ok)throw new Error(result.status===404?'회원 정보를 찾을 수 없습니다.':'상세를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
      const data=await result.json();if(!active||current!==detailSequence)return;if(!data||data.memberId!==memberId||!Array.isArray(data.links))throw new Error('상세 응답을 확인할 수 없습니다.');
      detailList.replaceChildren();detailLinks.replaceChildren();
      for(const [label,value] of summary(data)){const dt=doc.createElement('dt'),dd=doc.createElement('dd');dt.textContent=label;dd.textContent=String(value);detailList.append(dt,dd);}
      for(const link of data.links){if(typeof link.path!=='string'||!link.path.startsWith('/admin/')||!linkLabels[link.rel])continue;const li=doc.createElement('li'),a=doc.createElement('a');a.href=root.dataset.loginUrl.replace(/login$/,'')+link.path.slice(1);a.textContent=linkLabels[link.rel]+' 화면';li.append(a);detailLinks.append(li);}
      detailStatus.textContent='조회 전용 요약입니다. 연결된 화면에서 회원 식별자로 다시 검색해 주세요.';detailOpenId=memberId;modalUi.show();
    }catch(error){if(active&&current===detailSequence&&error.name!=='AbortError'){modalUi.idle();notice.textContent=error.message;notice.focus();}}
  }
  on(panel.querySelector('[data-directory-detail-close]'),'click',closeDetail);on(panel.querySelector('[data-directory-detail-x]'),'click',closeDetail);
  async function load(){if(!active||locked)return;clearTimeout(timer);const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;clear();notice.textContent='현황을 불러오는 중입니다.';element.setAttribute('aria-busy','true');
    const size=Number(filters.elements.size.value),requestedPage=page,sort=filters.elements.sort.value,q=filters.elements.q.value;
    try{if(!filters.checkValidity())throw new Error('검색 조건을 올바르게 입력해 주세요.');const query=new URLSearchParams({q,sort,page:String(requestedPage),size:String(size)});
      const result=await fetch(root.dataset.apiUrl+'?'+query,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return;
      if(result.status===401||result.status===403){lock(result.status);return;}if(!result.ok)throw new Error(result.status===400?'검색 조건을 확인해 주세요.':'조회하지 못했습니다. 잠시 후 다시 조회해 주세요.');
      const data=await result.json();if(!active||current!==sequence||locked)return;
      if(!data||data.source!==root.dataset.source||data.nameSearchAvailable!==true||data.memberDirectoryAvailable!==true||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return load();}
      total=data.total;const [key,direction]=sort.split(',');table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:key,desc:direction==='desc'}],columnFilters:q?[{id:'memberId',value:q}]:[]}}));ready=true;render(sort);notice.textContent=total===0?'조건에 맞는 작성자가 없습니다.':'총 '+total+'명';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){clear();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  on(filters,'submit',event=>{event.preventDefault();page=0;load();});
  on(filters.elements.q,'input',()=>{clearTimeout(timer);sequence++;listRequest?.abort();loading=false;clear();notice.textContent='검색어 입력 후 조회합니다.';element.setAttribute('aria-busy','false');page=0;timer=setTimeout(load,300);});
  on(filters.elements.sort,'change',()=>{page=0;load();});on(filters.elements.size,'change',()=>{page=0;load();});
  on(prev,'click',()=>{if(!prev.disabled){page--;load().then(()=>{if(active)notice.focus();});}});on(next,'click',()=>{if(!next.disabled){page++;load().then(()=>{if(active)notice.focus();});}});
  load();return ()=>{active=false;sequence++;detailSequence++;detailRequest?.abort();clearTimeout(timer);listRequest?.abort();modalUi.destroy();listeners.forEach(remove=>remove());locked=true;clear();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
