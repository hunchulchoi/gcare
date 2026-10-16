const labels=Object.freeze({gender:'성별',birthYearMonth:'생년월',qualifications:'자격',experiences:'경력',availableAgeBands:'돌봄 가능 연령',careTypes:'돌봄 유형',regionCodes:'활동 지역',activityTime:'활동 시간',desiredHourlyRate:'희망 시간당 요금',emergencyCareAvailable:'긴급 돌봄 가능 여부',selfIntroduction:'자기소개'});
const names=Object.keys(labels),version=v=>typeof v==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(v),date=v=>Number.isSafeInteger(v)&&Number.isFinite(new Date(v).getTime());
const fields=v=>Array.isArray(v)&&v.length<=names.length&&v.every(n=>names.includes(n))&&new Set(v).size===v.length;
const actor=v=>{if(typeof v!=='string'||!v||v!==v.trim()||v.length>255||/[\u0000-\u001f\u007f-\u009f]/.test(v))return false;try{encodeURIComponent(v);return true;}catch(_){return false;}};
export function visibilityPolicyError(v){return !v||typeof v.saveAvailable!=='boolean'||v.effectiveForSearch!==true||v.effectiveForDetail!==true||!fields(v.allowedFields)||(v.saveAvailable?(!v.allowedFields.length||!version(v.policyVersion)):(v.allowedFields.length!==0||v.policyVersion!==null))?'공개 범위 등록 기준 응답을 확인할 수 없습니다.':null;}
export function visibilityRecordError(v,history=false){return !v||!Number.isSafeInteger(v.revision)||v.revision<0||!fields(v.visibleFields)||!version(v.policyVersion)||(history?(typeof v.eventId!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v.eventId)||!actor(v.actorMemberId)||!date(v.occurredAt)):(v.ruleKey!=='current'||!date(v.updatedAt)||v.effectiveForSearch!==true||v.effectiveForDetail!==true))?'공개 범위 작성본 응답을 확인할 수 없습니다.':null;}
export function visibilitySelectionError(selected,policy){return visibilityPolicyError(policy)||!policy.saveAvailable||!fields(selected)||selected.some(n=>!policy.allowedFields.includes(n))?'허용된 항목의 선택을 확인해 주세요.':null;}
const fieldText=selected=>selected.length?selected.map(n=>labels[n]).join(', '):'선택한 항목 없음';
export function visibilitySnapshotText(v){return `작성본 버전: ${v.revision}\n기준 버전: ${v.policyVersion}\n변경 관리자 ID: ${v.actorMemberId}\n변경 시각: ${new Date(v.occurredAt).toLocaleString('ko-KR')}\n\n선택 항목: ${fieldText(v.visibleFields)}\n\n작성본 변경 이력입니다. 검색·상세 공개에 적용된 기록은 아닙니다.`;}
const sameFields=(a,b)=>a.length===b.length&&a.every(n=>b.includes(n));
export function registerProfileVisibility(doc,dialog){
 const root=doc.querySelector('[data-profile-visibility]');if(!root)return ()=>{};
 const find=n=>root.querySelector(`[data-visibility-${n}]`),form=find('form'),choices=find('choices'),feedback=find('feedback'),summary=find('saved'),notice=find('policy'),filters=find('filters'),element=find('table'),body=element.querySelector('tbody'),status=find('status');
 const core=window.TableCore;if(!core?.createTable||!core?.getCoreRowModel){feedback.textContent='조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';return ()=>{};}
 const columns=[{accessorKey:'revision',header:'작성본 버전'},{accessorKey:'visibleFields',header:'선택 항목'},{accessorKey:'policyVersion',header:'기준 버전'},{accessorKey:'actorMemberId',header:'변경 관리자 ID'},{accessorKey:'occurredAt',header:'변경 시각'},{id:'snapshot',header:'당시 범위'}];
 const table=core.createTable({data:[],columns,state:{columnPinning:{left:[],right:[]}},getCoreRowModel:core.getCoreRowModel(),onStateChange(){},manualSorting:true,manualFiltering:true,manualPagination:true,getRowId:r=>r.eventId,renderFallbackValue:null});
 let active=true,blocked=false,busy=false,dirty=false,needsReload=false,policy=null,current=null,page=0,total=0,sort='revision,desc',loading=false,failed=false,sequence=0,timer,readAbort,ownsDialog=false;
 const actionAbort=new AbortController();
 function controls(){
  find('fields').disabled=blocked||busy||needsReload||!policy?.saveAvailable;find('save').disabled=blocked||busy||needsReload||!policy?.saveAvailable;find('reload').disabled=blocked||busy;
  form.setAttribute('aria-busy',String(busy));for(const c of filters.elements)c.disabled=blocked||busy;
  for(const c of root.querySelectorAll('[data-visibility-sort]'))c.disabled=blocked||busy;
  find('prev').disabled=blocked||busy||loading||failed||page===0;find('next').disabled=blocked||busy||loading||failed||(page+1)*Number(filters.elements.size.value)>=total;
  for(const c of root.querySelectorAll('[data-visibility-event]'))c.disabled=blocked||busy||loading;
 }
 function selected(){return Array.from(choices.querySelectorAll('input[type="checkbox"]')).filter(c=>c.checked).map(c=>c.value);}
 function showContext(){
  choices.replaceChildren();for(const name of policy.allowedFields){const group=doc.createElement('div');group.className='krds-form-check';const input=doc.createElement('input'),label=doc.createElement('label');input.type='checkbox';input.id='visibility-'+name;input.value=name;input.name='visibleFields';input.checked=current?.visibleFields.includes(name)??false;label.htmlFor=input.id;label.textContent=labels[name];group.append(input,label);choices.append(group);}
  summary.textContent=current?`저장된 작성본 버전 ${current.revision} · 기준 ${current.policyVersion} · ${fieldText(current.visibleFields)}`:'저장된 작성본이 없습니다.';
  notice.textContent=!policy.saveAvailable?'저장은 운영 정책이 확정되면 이용할 수 있습니다. 저장된 작성본과 변경 이력을 확인할 수 있습니다.':current?.visibleFields.some(n=>!policy.allowedFields.includes(n))?'저장된 일부 항목은 새 허용 기준에 포함되지 않습니다. 저장하면 현재 선택한 항목으로 바뀝니다.':`등록 기준 버전: ${policy.policyVersion}`;
  dirty=false;needsReload=false;controls();
 }
 function clearPrivate(){choices.replaceChildren();summary.textContent='';notice.textContent='';current=null;policy=null;dirty=false;loading=false;total=0;element.setAttribute('aria-busy','false');table.setOptions(o=>({...o,data:[]}));body.replaceChildren();find('page').textContent='';filters.elements.q.value='';filters.elements.policyVersion.value='';}
 function closeOwnedDialog(){if(!ownsDialog)return;
  // Root disposal must finish even when the CSS animation clock is stalled.
  dialog.update?.({hideClass:{popup:''}});dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();
 }
 function lost(){blocked=true;busy=false;sequence++;readAbort?.abort();actionAbort.abort();clearPrivate();closeOwnedDialog();feedback.textContent='관리자 권한이 변경되었습니다. 화면을 다시 불러와 주세요.';status.textContent=feedback.textContent;controls();feedback.focus();}
 async function request(path,options={},allowMissing=false,signal=actionAbort.signal){
  const headers={Accept:'application/json',...options.headers};if(options.method){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');headers[name]=token;}
  const response=await fetch(root.dataset.apiUrl+path,{credentials:'same-origin',cache:'no-store',...options,headers,signal});if(!active||blocked)throw new DOMException('Disposed','AbortError');
  if(response.status===401||response.status===403){lost();if(response.status===401)window.location.assign(root.dataset.loginUrl);throw new DOMException('Access lost','AbortError');}
  if(response.status===404&&allowMissing)return null;
  if(!response.ok){const error=Error(response.status===409?'작성본 또는 등록 기준이 변경되었습니다. 현재 정보를 다시 불러와 주세요.':response.status===400?'입력값과 조회 조건을 확인해 주세요.':'공개 범위 정보를 불러오지 못했습니다. 다시 확인해 주세요.');error.status=response.status;throw error;}
  const value=await response.json();if(!active||blocked)throw new DOMException('Disposed','AbortError');return value;
 }
 async function context(){const [p,c]=await Promise.all([request('/form-policy'),request('/current',{},true)]);const error=visibilityPolicyError(p)||(c&&visibilityRecordError(c));if(error)throw Error(error);return {policy:p,current:c};}
 async function ask(options){if(!active||blocked)return {};ownsDialog=true;try{return await dialog.fire({...options,returnFocus:false});}finally{ownsDialog=false;}}
 async function run(action,trigger){
  if(busy||blocked||!active)return;busy=true;controls();let written=false;
  try{
   if(action==='reload'){
    if(dirty&&!(await ask({title:'현재 선택을 닫으시겠습니까?',text:'저장하지 않은 항목 선택이 지워집니다.',showCancelButton:true})).isConfirmed)return;
    if(!active||blocked)return;
    const next=await context();if(!active||blocked)return;policy=next.policy;current=next.current;showContext();feedback.textContent='현재 작성본을 불러왔습니다.';
   }else if(action==='save'){
    if(needsReload||!policy?.saveAvailable)return;const chosen=selected(),error=visibilitySelectionError(chosen,policy);if(error){feedback.textContent=error;return;}
    const next=await context();if(!active||blocked)return;
    const changed=next.policy.policyVersion!==policy.policyVersion||next.policy.saveAvailable!==policy.saveAvailable||!sameFields(next.policy.allowedFields,policy.allowedFields)||(next.current?.revision??-1)!==(current?.revision??-1)||(next.current&&current&&(!sameFields(next.current.visibleFields,current.visibleFields)||next.current.policyVersion!==current.policyVersion));
    if(changed){needsReload=true;feedback.textContent='작성본 또는 등록 기준이 변경되었습니다. 현재 정보를 다시 불러와 주세요.';return;}
    if(!(await ask({title:'공개 범위를 저장하시겠습니까?',text:`${fieldText(chosen)}\n\n저장하면 현재 승인된 돌보미의 공개 프로필이 새 공개 범위로 다시 생성됩니다. 이전 공개본은 이력으로 남습니다.`,showCancelButton:true,confirmButtonText:'저장'})).isConfirmed||!active||blocked)return;
    const revision=current?.revision??-1;
    const saved=await request('/current',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({visibleFields:chosen,policyVersion:policy.policyVersion,expectedRevision:revision})});written=true;
    const invalid=visibilityRecordError(saved);if(invalid||![revision,revision+1].includes(saved.revision)||!sameFields(saved.visibleFields,chosen)||saved.policyVersion!==policy.policyVersion)throw Error(invalid||'저장 결과를 확인할 수 없습니다.');
    dirty=false;
    const fresh=await context();if(!active||blocked)return;
    if(!fresh.current||fresh.current.revision!==saved.revision||fresh.current.policyVersion!==saved.policyVersion||!sameFields(fresh.current.visibleFields,saved.visibleFields))throw Error('저장 후 작성본이 변경되었습니다.');
    policy=fresh.policy;current=fresh.current;showContext();feedback.textContent='공개 범위를 저장했습니다. 승인된 돌보미의 공개 프로필을 새 공개 범위로 다시 생성했습니다.';loadHistory();
   }
  }catch(error){if(active&&!blocked&&error.name!=='AbortError'){needsReload=true;feedback.textContent=written?'저장은 완료했으나 현재 작성본을 확인하지 못했습니다. 현재 정보를 다시 불러와 주세요.':error.message||'처리 결과를 확인하지 못했습니다. 현재 정보를 다시 불러와 주세요.';}}
  finally{busy=false;if(active&&!blocked){controls();if(trigger?.isConnected&&!trigger.disabled)trigger.focus();else feedback.focus();}}
 }
 function render(){
  body.replaceChildren();for(const row of table.getRowModel().rows){const tr=doc.createElement('tr');for(const cell of row.getVisibleCells()){const td=doc.createElement('td'),v=cell.getValue();if(cell.column.id==='snapshot'){const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';button.dataset.visibilityEvent=row.id;button.textContent='당시 범위';button.setAttribute('aria-label',`작성본 버전 ${row.original.revision} 당시 범위`);td.append(button);}else td.textContent=cell.column.id==='visibleFields'?fieldText(v):cell.column.id==='occurredAt'?new Date(v).toLocaleString('ko-KR'):String(v);tr.append(td);}body.append(tr);}
  if(!table.getRowModel().rows.length){const tr=doc.createElement('tr'),td=doc.createElement('td');td.colSpan=columns.length;td.textContent=loading?'조회 중입니다.':failed?'이력을 불러오지 못했습니다.':'조회 조건에 맞는 변경 이력이 없습니다.';tr.append(td);body.append(tr);}
  element.setAttribute('aria-busy',String(loading));find('page').textContent=`${page+1} / ${Math.max(1,Math.ceil(total/Number(filters.elements.size.value)))} 페이지`;
  for(const th of element.querySelectorAll('th[data-visibility-sort-column]')){const id=th.dataset.visibilitySortColumn,state=sort.startsWith(id+',')?sort.endsWith('asc')?'ascending':'descending':'none';th.setAttribute('aria-sort',state);th.querySelector('button').textContent=columns.find(c=>c.accessorKey===id).header+(state==='ascending'?' ↑':state==='descending'?' ↓':'');}controls();
 }
 function invalidate(){sequence++;readAbort?.abort();loading=true;failed=false;total=0;table.setOptions(o=>({...o,data:[]}));status.textContent='조회 중입니다.';render();}
 async function loadHistory(){
  if(!active||blocked)return;invalidate();const currentSequence=sequence;readAbort=new AbortController();const size=Number(filters.elements.size.value);
  if(!filters.reportValidity()){loading=false;failed=true;status.textContent='조회 조건을 확인해 주세요.';render();return;}
  const query=new URLSearchParams({q:filters.elements.q.value,policyVersion:filters.elements.policyVersion.value,page:String(page),size:String(size),sort});
  try{const result=await request('/history?'+query,{},false,readAbort.signal);if(!active||blocked||sequence!==currentSequence)return;
   if(!Array.isArray(result.items)||!Number.isSafeInteger(result.total)||result.total<0||result.page!==page||result.size!==size||result.items.length>size||result.items.some(r=>visibilityRecordError(r,true))||new Set(result.items.map(r=>r.eventId)).size!==result.items.length)throw Error('변경 이력 응답을 확인할 수 없습니다.');
   const last=Math.max(0,Math.ceil(result.total/size)-1);if(page>last){page=last;loadHistory();return;}total=result.total;table.setOptions(o=>({...o,data:result.items}));status.textContent=`조회 결과 ${total.toLocaleString('ko-KR')}건입니다.`;
  }catch(error){if(active&&!blocked&&sequence===currentSequence&&error.name!=='AbortError'){failed=true;status.textContent=error.message;}}
  finally{if(active&&!blocked&&sequence===currentSequence){loading=false;render();}}
 }
 async function snapshot(id,trigger){if(busy||blocked||!active)return;const row=table.getRowModel().rows.find(r=>r.id===id);if(!row)return;busy=true;controls();try{await ask({title:'당시 공개 범위 작성본',text:visibilitySnapshotText(row.original),customClass:{htmlContainer:'profile-snapshot',confirmButton:'krds-btn medium primary'}});}catch(error){if(active&&!blocked)status.textContent='이력 안내를 열지 못했습니다.';}finally{busy=false;if(active&&!blocked){controls();if(trigger.isConnected&&!trigger.disabled)trigger.focus();else status.focus();}}}
 const header=doc.createElement('tr');for(const column of columns){const th=doc.createElement('th');th.scope='col';if(['revision','policyVersion','occurredAt'].includes(column.accessorKey)){th.dataset.visibilitySortColumn=column.accessorKey;const button=doc.createElement('button');button.type='button';button.className='table-sort';button.dataset.visibilitySort=column.accessorKey;th.append(button);}else th.textContent=column.header;header.append(th);}element.querySelector('thead').replaceChildren(header);
 function submit(event){event.preventDefault();if(form.reportValidity())run('save',event.submitter);}
 function edited(){dirty=true;}
 function filter(event){event.preventDefault();clearTimeout(timer);page=0;loadHistory();}
 function input(event){if(event.target.name==='policyVersion'){clearTimeout(timer);page=0;loadHistory();return;}if(event.target.name!=='q')return;clearTimeout(timer);invalidate();timer=setTimeout(()=>{page=0;loadHistory();},350);}
 function change(){clearTimeout(timer);page=0;loadHistory();}
 function click(event){const button=event.target.closest('button');if(!button||blocked||busy)return;if(button.hasAttribute('data-visibility-reload'))run('reload',button);else if(button.dataset.visibilitySort){sort=`${button.dataset.visibilitySort},${sort===button.dataset.visibilitySort+',asc'?'desc':'asc'}`;page=0;loadHistory();}else if(button.hasAttribute('data-visibility-prev')){page--;loadHistory();}else if(button.hasAttribute('data-visibility-next')){page++;loadHistory();}else if(button.hasAttribute('data-visibility-retry'))loadHistory();else if(button.dataset.visibilityEvent)snapshot(button.dataset.visibilityEvent,button);}
 function cleanup(){if(!active)return;active=false;blocked=true;busy=false;sequence++;clearTimeout(timer);readAbort?.abort();actionAbort.abort();clearPrivate();feedback.textContent='';status.textContent='';form.setAttribute('aria-busy','false');closeOwnedDialog();for(const c of root.querySelectorAll('input,select,button'))c.disabled=true;form.removeEventListener('submit',submit);form.removeEventListener('input',edited);filters.removeEventListener('submit',filter);filters.removeEventListener('input',input);filters.removeEventListener('change',change);root.removeEventListener('click',click);window.removeEventListener('pagehide',cleanup);doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);}
 function beforeCleanup(event){if(event.detail?.elt===root||event.detail?.elt?.contains(root))cleanup();}
 form.addEventListener('submit',submit);form.addEventListener('input',edited);filters.addEventListener('submit',filter);filters.addEventListener('input',input);filters.addEventListener('change',change);root.addEventListener('click',click);window.addEventListener('pagehide',cleanup);doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);
 run('reload').then(()=>{if(active&&!blocked)loadHistory();});return cleanup;
}
