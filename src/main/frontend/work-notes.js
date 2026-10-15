/** ICARE-58 append-only work-note timeline. User text is rendered with textContent only. */
export const WORK_NOTE_MAX=2000;
const PAGE_SIZE=20;
const own=(object,key)=>Object.prototype.hasOwnProperty.call(object,key);
const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const VISIBILITY={PUBLIC:'당사자·관리자 공개',INTERNAL:'관리자 전용(내부)'};
const ROLES={ADMIN:'관리자',CAREGIVER:'돌보미',USER:'이용자'};
const STAGES={NOTE:'메모',PROFILE_SUBMITTED:'사전정보 제출',REVIEW_APPROVE:'심사 항목 승인',REVIEW_SUPPLEMENT:'심사 보완 요청',REVIEW_REJECT:'심사 반려',
  MATCH_REQUESTED:'돌봄 신청',MATCH_CANCELLED:'신청 취소',MATCH_APPROVED:'돌보미 승인',MATCH_DECLINED:'돌보미 거절',MATCH_CONFIRMED_USER:'이용자 확정',MATCH_CONFIRMED_CAREGIVER:'돌보미 확정'};
export const WORK_NOTE_VISIBILITY=VISIBILITY;

export function workNoteInputError(input) {
  if(!input||!own(VISIBILITY,input.visibility))return '공개 범위를 선택해 주세요.';
  const body=input.body;
  if(typeof body!=='string'||!body.trim())return '메모 내용을 입력해 주세요.';
  if(body.length>WORK_NOTE_MAX)return `메모는 ${WORK_NOTE_MAX.toLocaleString('ko-KR')}자 이내로 입력해 주세요.`;
  if(/[\u0000-\u0008\u000b-\u001f\u007f-\u009f]/.test(body))return '메모에 사용할 수 없는 제어 문자가 있습니다.';
  try{encodeURIComponent(body);}catch(_){return '메모에 표시할 수 없는 문자가 있습니다.';}
  return null;
}
export function validWorkNote(item) {
  return Boolean(item)&&uuid(item.noteId)&&typeof item.stage==='string'&&typeof item.body==='string'&&own(VISIBILITY,item.visibility)
    &&typeof item.authorRole==='string'&&typeof item.mine==='boolean'&&Number.isFinite(item.createdAt)
    &&(item.authorMemberId===undefined||typeof item.authorMemberId==='string');
}
export function validWorkNotePage(value,page,size) {
  return Boolean(value)&&Array.isArray(value.items)&&Number.isSafeInteger(value.total)&&value.total>=0&&value.page===page&&value.size===size
    &&value.items.length<=size&&value.items.every(validWorkNote);
}
export function workNoteMeta(item) {
  const time=new Date(item.createdAt).toLocaleString('ko-KR',{timeZone:'Asia/Seoul'});
  const author=`${ROLES[item.authorRole]||'역할 확인 불가'}${item.mine?'(본인)':''}${item.authorMemberId?` ${item.authorMemberId}`:''}`;
  return `${time} · ${STAGES[item.stage]||item.stage} · ${author} · ${VISIBILITY[item.visibility]}`;
}
export function renderWorkNotes(doc,list,items) {
  list.replaceChildren(...items.map(item=>{
    const entry=doc.createElement('li'),meta=doc.createElement('p'),body=doc.createElement('p');
    meta.textContent=workNoteMeta(item);body.textContent=item.body;body.style.whiteSpace='pre-wrap';
    entry.append(meta,body);return entry;
  }));
}

export function registerWorkNotes(doc,dialog) {
  const root=doc.querySelector('[data-work-notes]');if(!root)return ()=>{};
  const part=name=>root.querySelector(`[data-work-note-${name}]`);
  const list=part('list'),status=part('status'),form=part('form'),save=part('save'),prev=part('prev'),next=part('next'),retry=part('retry'),pageText=part('page');
  let active=true,busy=false,blocked=false,loading=false,page=0,total=0,sequence=0,requestKey=null,ownsDialog=false,reader=null;
  const lifetime=new AbortController();
  function controls() {
    const editable=active&&!busy&&!blocked;
    for(const control of form.querySelectorAll('input,textarea,button'))control.disabled=!editable;
    prev.disabled=!editable||loading||page<=0;next.disabled=!editable||loading||(page+1)*PAGE_SIZE>=total;retry.disabled=!active||busy||loading||blocked;
    root.dataset.workNoteBusy=String(busy||loading);
  }
  function lose(message){blocked=true;reader?.abort();list.replaceChildren();status.textContent=message;controls();}
  async function request(url,options={}) {
    const response=await fetch(url,{credentials:'same-origin',cache:'no-store',...options,headers:{Accept:'application/json',...options.headers}});
    if(!active)throw new DOMException('Disposed','AbortError');
    if(response.status===401){lose('로그인이 필요합니다.');window.location.assign(root.dataset.loginUrl);throw new DOMException('Login','AbortError');}
    if(!response.ok){const error=new Error(response.status===400?'메모 내용과 공개 범위를 확인해 주세요.':response.status===403?'업무 기록 이용 권한·동의를 확인해 주세요.':response.status===404?'대상 업무를 찾을 수 없습니다.':response.status===409?'같은 요청이 다른 내용으로 이미 처리되었습니다. 화면을 다시 불러와 주세요.':'업무 기록을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.');error.status=response.status;throw error;}
    const value=await response.json();if(!active)throw new DOMException('Disposed','AbortError');return value;
  }
  async function load() {
    if(!active||blocked)return;
    reader?.abort();reader=new AbortController();const mine=++sequence,signal=reader.signal;
    loading=true;list.setAttribute('aria-busy','true');status.textContent='업무 기록을 불러오는 중입니다.';controls();
    try {
      const params=new URLSearchParams({subjectType:root.dataset.subjectType,subjectId:root.dataset.subjectId,page:String(page),size:String(PAGE_SIZE)});
      const value=await request(`${root.dataset.apiUrl}?${params}`,{signal});
      if(mine!==sequence)return;
      if(!validWorkNotePage(value,page,PAGE_SIZE))throw new Error('업무 기록 응답을 확인하지 못했습니다.');
      total=value.total;renderWorkNotes(doc,list,value.items);
      pageText.textContent=total?`${page+1} / ${Math.ceil(total/PAGE_SIZE)} 페이지`:'';
      status.textContent=total?`업무 기록 ${total.toLocaleString('ko-KR')}건`:'아직 업무 기록이 없습니다.';
    } catch(error) {
      if(!active||error.name==='AbortError'||mine!==sequence)return;
      if(error.status===403||error.status===404)lose(error.message);
      else {list.replaceChildren();status.textContent=`${error.message} 다시 불러오기를 선택해 주세요.`;}
    } finally {if(mine===sequence){loading=false;list.setAttribute('aria-busy','false');}if(active)controls();}
  }
  async function tell(options){ownsDialog=true;try{return await dialog.fire({returnFocus:false,...options});}catch(_){return {isConfirmed:false};}finally{ownsDialog=false;}}
  async function submit(event) {
    event.preventDefault();if(!active||busy||blocked)return;
    const input={visibility:form.elements.visibility.value,body:form.elements.body.value};let focus=form.elements.body;
    const error=workNoteInputError(input);
    if(error){await tell({icon:'warning',title:'업무 기록 확인',text:error});if(active)form.elements.body.focus();return;}
    busy=true;controls();
    try {
      const answer=await tell({title:'업무 기록 추가',text:`공개 범위: ${VISIBILITY[input.visibility]}\n\n${input.body}\n\n저장 후에는 수정·삭제할 수 없습니다.`,showCancelButton:true,confirmButtonText:'추가',cancelButtonText:'취소'});
      if(!active)return;
      if(!answer.isConfirmed){focus=save;return;}
      const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;
      if(!token||!header)throw new Error('요청 보호 정보를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');
      requestKey??=window.crypto?.randomUUID?.();if(!uuid(requestKey))throw new Error('요청 식별자를 생성하지 못했습니다. 보안 연결을 확인해 주세요.');
      await request(root.dataset.apiUrl,{method:'POST',signal:lifetime.signal,headers:{'Content-Type':'application/json','Idempotency-Key':requestKey,[header]:token},
        body:JSON.stringify({subjectType:root.dataset.subjectType,subjectId:root.dataset.subjectId,visibility:input.visibility,body:input.body})});
      requestKey=null;form.elements.body.value='';busy=false;
      await load();const last=Math.max(0,Math.ceil(total/PAGE_SIZE)-1);if(active&&page!==last){page=last;await load();}
      if(active)await tell({icon:'success',title:'업무 기록 추가',text:'업무 기록을 추가했습니다.'});
    } catch(error) {
      if(!active||error.name==='AbortError')return;
      if(error.status===409||error.status===400)requestKey=null;
      if(error.status===403||error.status===404)lose(error.message);
      await tell({icon:'error',title:'업무 기록 추가 실패',text:error.message||'업무 기록을 추가하지 못했습니다.'});
    } finally {busy=false;if(active){controls();if(focus?.isConnected!==false&&!focus.disabled)focus.focus();else status.focus?.();}}
  }
  function move(delta){return ()=>{if(busy||loading)return;page=Math.max(0,page+delta);load();};}
  const previous=move(-1),following=move(1),again=()=>load();
  form.addEventListener('submit',submit);prev.addEventListener('click',previous);next.addEventListener('click',following);retry.addEventListener('click',again);
  function cleanup() {
    if(!active)return;active=false;lifetime.abort();reader?.abort();
    if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}
    form.removeEventListener('submit',submit);prev.removeEventListener('click',previous);next.removeEventListener('click',following);retry.removeEventListener('click',again);
    list.replaceChildren();form.elements.body.value='';requestKey=null;controls();
  }
  load();return cleanup;
}
