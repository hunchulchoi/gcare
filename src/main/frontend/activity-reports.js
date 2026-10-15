/** Caregiver activity-report registration: TanStack core table with server search/filter/sort. */
export function registerActivityReports(doc, swal) {
  if (!doc.querySelector('[data-activity-reports]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-activity-reports]'),core=view.TableCore;
  const filters=root.querySelector('[data-report-filters]'),retry=root.querySelector('[data-list-retry]'),notice=root.querySelector('[data-list-status]');
  const element=root.querySelector('[data-report-table]'),body=element.querySelector('tbody');
  const prev=root.querySelector('[data-report-prev]'),next=root.querySelector('[data-report-next]'),pageLabel=root.querySelector('[data-report-page]');
  const form=root.querySelector('[data-report-form]'),fields=root.querySelector('[data-report-fields]'),save=root.querySelector('[data-report-save]');
  const feedback=root.querySelector('[data-report-feedback]'),detail=root.querySelector('[data-report-detail]'),selection=root.querySelector('[data-report-selection]'),reload=root.querySelector('[data-report-reload]');
  const reasonGroup=root.querySelector('[data-report-reason-group]');
  if(!core?.createTable||!swal?.fire){notice.textContent='화면 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');retry.disabled=true;filters.elements.size.disabled=true;return ()=>{};}
  const dialog=swal.mixin({buttonsStyling:false,confirmButtonText:'등록',cancelButtonText:'돌아가기',hideClass:{popup:''},customClass:{confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary'}});
  const table=core.createTable({columns:['matchRequestId','createdAt','careStartAt','careEndAt','status'].map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualFiltering:true,manualSorting:true,getRowId:row=>row.matchRequestId});
  const states={REQUESTED:'요청 중',APPROVED:'승인',CONFIRMED:'확정',CANCELLED:'취소'};
  const reasons={USER_NO_SHOW:'이용자 부재·연락두절',USER_REFUSAL:'현장 이용 거부',USER_PRE_CANCEL:'사전 취소 미반영',CAREGIVER_EMERGENCY:'돌보미 긴급 사정',CAREGIVER_ABSENT:'돌보미 미출석',WEATHER_DISASTER:'기상·재난',HEALTH_EPIDEMIC:'감염병'};
  let active=true,locked=false,busy=false,listLoading=false,listReady=false,reportLoading=false,page=0,total=0,listSequence=0,reportSequence=0,selected=null,mode='none',listRequest,reportRequest,writeRequest,popup;
  const listeners=[];const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  const eligible=row=>row.status==='CONFIRMED'&&Date.now()>=row.careEndAt;
  const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const timestamp=value=>(typeof value==='number'||typeof value==='string')&&!Number.isNaN(new Date(value).getTime());
  const date=value=>new Date(value).toLocaleString('ko-KR',{timeZone:'Asia/Seoul'});
  function controls(){retry.disabled=locked||busy;filters.elements.size.disabled=locked||busy;prev.disabled=locked||busy||listLoading||!listReady||page===0;next.disabled=locked||busy||listLoading||!listReady||page>=1000000||(page+1)*Number(filters.elements.size.value)>=total;
    for(const button of body.querySelectorAll('button'))button.disabled=locked||busy||listLoading||!listReady;
    fields.disabled=locked||busy||reportLoading||mode!=='new';save.disabled=fields.disabled;reload.disabled=locked||busy||reportLoading||!selected;
    const activeReport=form.elements.activityFlag.value==='ACTIVE';reasonGroup.hidden=activeReport;form.elements.inactiveReasonCode.disabled=fields.disabled||activeReport;form.elements.inactiveReasonCode.required=!activeReport;form.setAttribute('aria-busy',String(busy||reportLoading));
  }
  function say(message){feedback.textContent=message;feedback.focus();}
  function close(){if(popup&&dialog.getPopup()===popup)dialog.close();popup=null;}
  function clearReport(){reportSequence++;reportRequest?.abort();reportLoading=false;selected=null;mode='none';form.reset();detail.textContent='';feedback.textContent='';selection.textContent='목록에서 신청을 선택해 주세요.';controls();}
  function lock(status){locked=true;listLoading=false;element.setAttribute('aria-busy','false');listSequence++;listRequest?.abort();writeRequest?.abort();close();clearReport();listReady=false;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();pageLabel.textContent='조회 권한을 확인해 주세요.';controls();notice.textContent=status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'돌보미 권한과 필수 동의를 확인해 주세요.';say(notice.textContent);if(status===401)view.location.assign(root.dataset.loginUrl);}
  function authError(result){if(result.status===401||result.status===403){lock(result.status);return true;}return false;}
  function validRow(row){return row&&uuid(row.matchRequestId)&&uuid(row.demandId)&&uuid(row.demandSnapshotId)&&typeof row.caregiverId==='string'&&255>=row.caregiverId.length&&Object.prototype.hasOwnProperty.call(states,row.status)&&timestamp(row.createdAt)&&Number.isSafeInteger(row.careStartAt)&&Number.isSafeInteger(row.careEndAt)&&timestamp(row.careStartAt)&&timestamp(row.careEndAt)&&row.careEndAt>row.careStartAt;}
  function validReport(value,row){return value&&value.matchRequestId===row.matchRequestId&&value.reporterMemberId===row.caregiverId&&value.editable===false&&value.reasonCodesFinal===false&&timestamp(value.reportedAt)&&timestamp(value.createdAt)&&timestamp(value.updatedAt)&&(value.activityFlag==='ACTIVE'?value.inactiveReasonCode===null:value.activityFlag==='INACTIVE'&&Object.prototype.hasOwnProperty.call(reasons,value.inactiveReasonCode));}
  function render(){body.replaceChildren();for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');for(const text of [value.matchRequestId,date(value.createdAt),date(value.careStartAt),date(value.careEndAt),states[value.status]]){const td=doc.createElement('td');td.textContent=String(text);tr.append(td);}const td=doc.createElement('td');if(eligible(value)){const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';button.dataset.id=value.matchRequestId;button.textContent='실적 열기';button.setAttribute('aria-label',value.matchRequestId+' '+date(value.careStartAt)+' 실적 열기');td.append(button);}else td.textContent='확정·돌봄 종료 후 가능';tr.append(td);body.append(tr);}controls();}
  function csrfHeaders(){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');return {Accept:'application/json',[name]:token};}
  async function loadList(){if(!active||locked||busy)return;const current=++listSequence;listRequest?.abort();listRequest=new AbortController();clearReport();listLoading=true;listReady=false;notice.textContent='신청 목록을 불러오는 중입니다.';element.setAttribute('aria-busy','true');controls();const size=Number(filters.elements.size.value),requestedPage=page;
    try{const result=await fetch(root.dataset.listUrl+'?'+new URLSearchParams({page:String(requestedPage),size:String(size)}),{credentials:'same-origin',cache:'no-store',headers:csrfHeaders(),signal:listRequest.signal});if(!active||current!==listSequence||locked)return false;if(authError(result))return false;if(!result.ok)throw new Error('신청 목록을 불러오지 못했습니다. 다시 조회해 주세요.');const data=await result.json();if(!active||current!==listSequence||locked)return false;
      if(!data||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!validRow(row))||!Number.isSafeInteger(data.total)||0>data.total||data.items.length>data.total||data.page!==requestedPage||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다.');
      if(page>0&&data.items.length===0){page=data.total>0?Math.min(1000000,Math.ceil(data.total/size)-1):0;return loadList();}total=data.total;table.setOptions(options=>({...options,data:data.items,state:{pagination:{pageIndex:page,pageSize:size},sorting:[{id:'createdAt',desc:true}]}}));listReady=true;render();notice.textContent=total===0?'본인 받은 신청 내역이 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';return true;
    }catch(error){if(active&&current===listSequence&&!locked&&error.name!=='AbortError'){listReady=false;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}return false;}
    finally{if(active&&current===listSequence){listLoading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  const reportUrl=id=>root.dataset.reportBaseUrl+'/'+encodeURIComponent(id)+'/activity-report';
  function failureMessage(result,data){if(result.status===400&&data?.code==='CARE_SCHEDULE_NOT_ENDED')return '서버 기준 돌봄 종료 시각이 지나야 작성할 수 있습니다.';if(result.status===400)return '입력 값을 확인해 주세요.';if(result.status===404)return '본인 매칭을 찾을 수 없습니다. 목록을 다시 조회해 주세요.';if(result.status===409)return '현재 매칭은 실적를 작성할 수 없습니다. 목록을 다시 확인해 주세요.';return '실적를 처리하지 못했습니다. 선택한 실적를 다시 조회해 주세요.';}
  async function loadReport(row){if(!active||locked)return;clearReport();selected=row;mode='reading';reportLoading=true;const current=reportSequence;reportRequest=new AbortController();selection.textContent=row.matchRequestId+' · '+date(row.careStartAt)+' ~ '+date(row.careEndAt);feedback.textContent='선택한 실적을 불러오는 중입니다.';controls();
    try{const result=await fetch(reportUrl(row.matchRequestId),{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'},signal:reportRequest.signal});if(!active||current!==reportSequence||locked)return;if(authError(result))return;const value=await result.json();if(!active||current!==reportSequence||locked)return;
      if(result.status===404&&value?.code==='ACTIVITY_REPORT_NOT_FOUND'){mode='new';say('등록된 실적이 없습니다. 활동 여부를 입력해 주세요.');return;}
      if(!result.ok)throw new Error(failureMessage(result,value));if(!validReport(value,row))throw new Error('실적 응답을 확인할 수 없습니다.');mode='view';form.elements.activityFlag.value=value.activityFlag;form.elements.inactiveReasonCode.value=value.inactiveReasonCode??'';
      detail.textContent=(value.activityFlag==='ACTIVE'?'활동':'미활동 · 후보 사유: '+reasons[value.inactiveReasonCode])+'\n제출 시각: '+date(value.reportedAt);say('등록된 실적입니다. 현재 수정은 제공하지 않습니다.');
    }catch(error){if(active&&current===reportSequence&&!locked&&error.name!=='AbortError'){mode='error';form.reset();detail.textContent='';say(error.message);}}
    finally{if(active&&current===reportSequence){reportLoading=false;controls();}}
  }
  async function submitReport(event){event.preventDefault();if(!active||locked||busy||reportLoading||mode!=='new'||!selected||!form.reportValidity())return;const row=selected,activeReport=form.elements.activityFlag.value==='ACTIVE';const input={activityFlag:form.elements.activityFlag.value,inactiveReasonCode:activeReport?null:form.elements.inactiveReasonCode.value};
    busy=true;controls();let sent=false,confirmed=false;writeRequest=new AbortController();
    try{const headers={...csrfHeaders(),'Content-Type':'application/json'};
      const decision=await dialog.fire({title:'실적을 등록할까요?',text:'선택한 돌봄의 활동·미활동 결과를 등록합니다. 현재 수정 기능은 없습니다.',showCancelButton:true,didOpen:node=>{popup=node;}});popup=null;if(!active||locked||decision.isConfirmed!==true)return;confirmed=true;sent=true;
      const result=await fetch(reportUrl(row.matchRequestId),{method:'POST',credentials:'same-origin',headers,body:JSON.stringify(input),signal:writeRequest.signal});if(!active||locked)return;if(authError(result))return;const value=await result.json();if(!active||locked)return;
      if(result.status===400){sent=false;throw new Error(failureMessage(result,value));}if(result.status===409&&value?.code==='ACTIVITY_REPORT_ALREADY_EXISTS'){await loadReport(row);if(active&&!locked&&mode==='view')say('이미 등록된 실적을 확인했습니다. 중복 등록하지 않았습니다.');return;}
      if(result.status!==201||!validReport(value,row))throw new Error(failureMessage(result,value));await loadReport(row);if(active&&!locked&&mode==='view')say('실적을 등록하고 저장된 내용을 조회했습니다.');
    }catch(error){if(active&&!locked&&error.name!=='AbortError'){if(sent){await loadReport(row);if(active&&!locked)say('등록 결과를 다시 확인해 주세요. '+error.message);}else say(error.message);}}
    finally{if(active){busy=false;controls();if(!confirmed&&save.isConnected)save.focus();}}
  }
  on(filters,'submit',event=>{event.preventDefault();loadList();});on(filters.elements.size,'change',()=>{if(!busy&&!locked){page=0;loadList();}});
  on(prev,'click',()=>{if(!prev.disabled){page--;loadList();}});on(next,'click',()=>{if(!next.disabled){page++;loadList();}});
  on(body,'click',event=>{const button=event.target.closest('button[data-id]');if(!button||button.disabled||busy||locked||!listReady||listLoading)return;const row=table.getRowModel().rows.find(item=>item.original.matchRequestId===button.dataset.id)?.original;if(row&&eligible(row))loadReport(row);});
  on(reload,'click',()=>{if(selected&&!reload.disabled)loadReport(selected);});on(form.elements.activityFlag,'change',controls);on(form,'submit',submitReport);
  loadList();return ()=>{active=false;listSequence++;listRequest?.abort();writeRequest?.abort();close();clearReport();listeners.forEach(remove=>remove());locked=true;table.setOptions(options=>({...options,data:[]}));body.replaceChildren();controls();notice.textContent='';pageLabel.textContent='';element.setAttribute('aria-busy','false');};
}
