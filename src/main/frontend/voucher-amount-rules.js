/** Admin voucher category amount rules: TanStack core table with server search/filter/sort. */
export function registerVoucherAmountRules(doc, swal) {
  if (!doc.querySelector('[data-voucher-amount-rules]')) return () => {};
  const view = doc.defaultView || window;
  const root=doc.querySelector('[data-voucher-amount-rules]'), core=view.TableCore;
  const form=root.querySelector('[data-amount-form]'), fields=root.querySelector('[data-amount-fields]'), save=root.querySelector('[data-amount-save]');
  const filters=root.querySelector('[data-amount-filters]'), notice=root.querySelector('[data-amount-status]'), feedback=root.querySelector('[data-amount-feedback]');
  const element=root.querySelector('[data-amount-table]'), body=element.querySelector('tbody'), prev=root.querySelector('[data-amount-prev]'), next=root.querySelector('[data-amount-next]');
  const retry=root.querySelector('[data-amount-retry]'), pageLabel=root.querySelector('[data-amount-page]');
  if(!core?.createTable || !swal?.fire){notice.textContent='화면 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';element.setAttribute('aria-busy','false');return ()=>{};}
  const dialog=swal.mixin({buttonsStyling:false,confirmButtonText:'확인',cancelButtonText:'취소',hideClass:{popup:''},customClass:{confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary'}});
  const table=core.createTable({columns:['amountVersion','amount','status','createdAt'].map(accessorKey=>({accessorKey})),data:[],state:{},getCoreRowModel:core.getCoreRowModel(),manualPagination:true,manualSorting:true,manualFiltering:true,getRowId:row=>row.amountRuleId});
  let active=true, locked=false, uncertain=false, ready=false, busy=false, loading=false, sequence=0, page=0, total=0, listRequest, writeRequest, popup;
  const listeners=[];
  const on=(node,event,handler)=>{node.addEventListener(event,handler);listeners.push(()=>node.removeEventListener(event,handler));};
  function controls(){fields.disabled=!ready||locked||uncertain||busy;save.disabled=fields.disabled;retry.disabled=locked||busy;filters.status.disabled=locked||busy;filters.size.disabled=locked||busy;prev.disabled=locked||busy||loading||page===0;next.disabled=locked||busy||loading||(page+1)*Number(filters.size.value)>=total;form.setAttribute('aria-busy',String(busy));}
  function say(message){feedback.textContent=message;feedback.focus();}
  function close(){if(popup&&dialog.getPopup()===popup)dialog.close();popup=null;}
  function lock(status){locked=true;ready=false;listRequest?.abort();close();form.reset();body.replaceChildren();pageLabel.textContent='조회 권한을 확인해 주세요.';controls();say(status===401?'세션이 만료되었습니다. 다시 로그인해 주세요.':'관리자 권한이 필요합니다.');if(status===401)view.location.assign(root.dataset.loginUrl);}
  async function response(result){if(result.status===401||result.status===403){lock(result.status);throw new Error('권한을 확인해 주세요.');}if(!result.ok)throw new Error(result.status===400?'입력 값과 조회 조건을 확인해 주세요.':result.status===404?'지원 분류 또는 금액규칙을 찾을 수 없습니다.':result.status===409?'다른 변경과 충돌했습니다. 목록을 다시 확인해 주세요.':'처리하지 못했습니다. 목록을 다시 확인해 주세요.');return result.status===204?null:result.json();}
  function valid(row){return row&&row.categoryCode===root.dataset.code&&/^[0-9a-f-]{36}$/i.test(row.amountRuleId)&&Number.isSafeInteger(row.amountVersion)&&row.amountVersion>0&&Number.isSafeInteger(row.amount)&&row.amount>0&&['STORED','ARCHIVED'].includes(row.status)&&row.effectiveForClaims===false;}
  function date(value){if(value===null)return '—';const d=new Date(value);return Number.isNaN(d.getTime())?'시각 확인 필요':d.toLocaleString('ko-KR');}
  function render(){
    body.replaceChildren();if(locked)return;for(const row of table.getRowModel().rows){const value=row.original,tr=doc.createElement('tr');
      for(const text of [value.amountVersion,value.amount.toLocaleString('ko-KR'),value.status==='STORED'?'등록':'보관',date(value.createdAt)]){const td=doc.createElement('td');td.textContent=String(text);tr.append(td);}
      const td=doc.createElement('td');for(const action of value.status==='STORED'?['detail','archive']:['detail']){const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';button.dataset.action=action;button.dataset.id=value.amountRuleId;button.textContent=action==='detail'?'상세':'보관';button.disabled=busy||locked;td.append(button);}tr.append(td);body.append(tr);
    }
  }
  async function load(){
    const current=++sequence;listRequest?.abort();listRequest=new AbortController();loading=true;notice.textContent='금액규칙을 불러오는 중입니다.';element.setAttribute('aria-busy','true');controls();
    const size=Number(filters.size.value), query=new URLSearchParams({page:String(page),size:String(size),status:filters.status.value});
    try{const result=await fetch(root.dataset.apiUrl+'?'+query,{credentials:'same-origin',headers:{Accept:'application/json'},signal:listRequest.signal});if(!active||current!==sequence||locked)return false;const data=await response(result);if(!active||current!==sequence||locked)return false;
      if(!data||!Array.isArray(data.items)||data.items.length>size||data.items.some(row=>!valid(row))||!Number.isSafeInteger(data.total)||0>data.total||data.page!==page||data.size!==size)throw new Error('목록 응답을 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
      if(page>0&&data.items.length===0&&data.total>0){page=Math.ceil(data.total/size)-1;return load();}
      total=data.total;table.setOptions(options=>({...options,data:data.items}));ready=true;render();notice.textContent=total===0?'해당 상태의 금액규칙이 없습니다.':'총 '+total+'건';pageLabel.textContent=(page+1)+' / '+Math.max(1,Math.ceil(total/size))+' 페이지';return true;
    }catch(error){if(active&&current===sequence&&!locked&&error.name!=='AbortError'){ready=false;body.replaceChildren();notice.textContent=error.message;pageLabel.textContent='조회하지 못했습니다.';}return false;}
    finally{if(active&&current===sequence){loading=false;element.setAttribute('aria-busy','false');controls();}}
  }
  async function askConfirm(title,text){const result=await dialog.fire({title,text,showCancelButton:true,didOpen:node=>{popup=node;}});return active&&!locked&&result.isConfirmed===true;}
  function headers(){const token=doc.querySelector('meta[name="csrf-token"]')?.content, name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');return {Accept:'application/json','Content-Type':'application/json',[name]:token};}
  async function write(action,id){
    if(!active||busy||locked||!ready||(action==='append'&&uncertain))return;
    const amount=Number(form.amount.value);if(action==='append'&&(!/^[1-9][0-9]{0,15}$/.test(form.amount.value)||!Number.isSafeInteger(amount))){say('기술 입력 범위 안의 양의 정수를 입력해 주세요.');form.amount.focus();return;}
    busy=true;controls();render();let sent=false,succeeded=false;writeRequest=new AbortController();
    try{const requestHeaders=headers();if(!await askConfirm(action==='append'?'새 금액 버전을 등록할까요?':'이 금액규칙을 보관할까요?',action==='append'?amount.toLocaleString('ko-KR')+' · 기존 버전은 유지되며 청구에는 적용되지 않습니다.':'기록과 금액은 보존됩니다.'))return;
      sent=true;const result=await fetch(root.dataset.apiUrl+(action==='archive'?'/'+encodeURIComponent(id):''),{method:action==='append'?'POST':'DELETE',credentials:'same-origin',headers:requestHeaders,...(action==='append'?{body:JSON.stringify({amount})}:{}),signal:writeRequest.signal});if(!active)return;
      if(result.status>=400&&500>result.status)sent=false;const data=await response(result);if(!active||locked)return;
      if(action==='append'&&!valid(data))throw new Error('저장 응답을 확인할 수 없습니다.');succeeded=true;if(action==='append')form.reset();page=0;const loaded=await load();if(active&&!locked)say((action==='append'?'새 버전을 등록했습니다.':'금액규칙을 보관했습니다.')+(loaded?'':' 목록 조회는 실패했습니다. 다시 조회해 주세요.'));
    }catch(error){if(active&&!locked){if(sent&&!succeeded&&action==='append'){uncertain=true;say('등록 결과를 확인할 수 없습니다. 중복 등록을 막기 위해 등록을 잠갔습니다. 목록과 등록 버전을 확인해 주세요.');}else if(error.name!=='AbortError')say(error.message);}}
    finally{if(active){busy=false;controls();render();}}
  }
  async function detail(id){if(busy||locked)return;busy=true;controls();render();writeRequest=new AbortController();try{
    const result=await fetch(root.dataset.apiUrl+'/'+encodeURIComponent(id),{credentials:'same-origin',headers:{Accept:'application/json'},signal:writeRequest.signal});if(!active)return;const row=await response(result);if(!active||locked)return;if(!valid(row))throw new Error('상세 응답을 확인할 수 없습니다.');
    await dialog.fire({title:'금액 버전 '+row.amountVersion,text:'금액 '+row.amount.toLocaleString('ko-KR')+' · '+(row.status==='STORED'?'등록':'보관')+' · 등록 '+date(row.createdAt)+' · 보관 '+date(row.archivedAt)+' · 청구 미적용',didOpen:node=>{popup=node;}});
  }catch(error){if(active&&!locked&&error.name!=='AbortError')say(error.message);}finally{if(active){busy=false;controls();render();}}}
  on(form,'submit',event=>{event.preventDefault();write('append');});on(filters,'submit',event=>{event.preventDefault();if(!busy&&!locked)load();});on(filters,'change',()=>{if(!busy&&!locked){page=0;load();}});
  on(prev,'click',()=>{if(!prev.disabled){page--;load();}});on(next,'click',()=>{if(!next.disabled){page++;load();}});
  on(body,'click',event=>{const button=event.target.closest('button[data-action]');if(!button||!body.contains(button)||button.disabled)return;button.dataset.action==='archive'?write('archive',button.dataset.id):detail(button.dataset.id);});
  load();return ()=>{active=false;sequence++;listRequest?.abort();writeRequest?.abort();close();listeners.forEach(remove=>remove());form.reset();fields.disabled=true;save.disabled=true;retry.disabled=true;prev.disabled=true;next.disabled=true;body.replaceChildren();feedback.textContent='';notice.textContent='';element.setAttribute('aria-busy','false');form.setAttribute('aria-busy','false');};
}
