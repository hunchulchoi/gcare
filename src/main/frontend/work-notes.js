import { fileSelectedLabel } from './file-transfer.js';
/** ICARE-58 append-only work-note timeline. User text is rendered with textContent only. */
export const WORK_NOTE_MAX=2000;
const PAGE_SIZE=20;
const own=(object,key)=>Object.prototype.hasOwnProperty.call(object,key);
const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const VISIBILITY={PUBLIC:'당사자·관리자 공개',INTERNAL:'관리자 전용(내부)'};
const ROLES={ADMIN:'관리자',CAREGIVER:'돌보미',USER:'이용자'};
const STAGES={NOTE:'메모',PROFILE_SUBMITTED:'사전정보 제출',REVIEW_APPROVE:'심사 항목 승인',REVIEW_SUPPLEMENT:'심사 보완 요청',REVIEW_REJECT:'심사 반려',
  MATCH_REQUESTED:'돌봄 신청',MATCH_CANCELLED:'신청 취소',MATCH_APPROVED:'돌보미 승인',MATCH_DECLINED:'돌보미 거절',MATCH_CONFIRMED_USER:'이용자 확정',MATCH_CONFIRMED_CAREGIVER:'돌보미 확정',MATCH_ADMIN_CANCELLED:'관리자 취소',MATCH_CONFIRMED_CANCELLED:'확정 후 취소',
  VOUCHER_CLAIM_SUBMITTED:'바우처 청구 제출',VOUCHER_CLAIM_APPROVED:'바우처 청구 승인',VOUCHER_CLAIM_REJECTED:'바우처 청구 반려',VOUCHER_CLAIM_PAID:'바우처 지급 기록',PAYOUT_CORRECTED:'바우처 지급 정정'};
export const WORK_NOTE_VISIBILITY=VISIBILITY;
export const ATTACHMENT_MAX=3;
const ATTACHMENT_STATUS=['QUARANTINED','CLEAN','REJECTED'];
const ATTACHMENT_EXTENSION=/^[^/\\]+\.(pdf|png|jpe?g)$/i;

/** Early feedback only; the server validates type, size, signature and image limits again. */
export function attachmentInputError(files) {
  const list=Array.from(files||[]);
  if(list.length>ATTACHMENT_MAX)return `첨부 파일은 메모당 ${ATTACHMENT_MAX}개까지 올릴 수 있습니다.`;
  for(const file of list) {
    if(!file||typeof file.name!=='string'||!ATTACHMENT_EXTENSION.test(file.name))return 'PDF, PNG, JPG 파일만 첨부할 수 있습니다.';
    if(!(file.size>0))return '빈 파일은 첨부할 수 없습니다.';
  }
  return null;
}
function validAttachment(file) {
  return Boolean(file)&&uuid(file.attachmentId)&&typeof file.filename==='string'&&ATTACHMENT_STATUS.includes(file.status)&&Number.isFinite(file.byteSize)
    &&typeof file.image==='boolean'&&(file.inspectionOutcome===null||file.inspectionOutcome===undefined||typeof file.inspectionOutcome==='string');
}
function attachmentStatus(file) {
  if(file.status==='CLEAN')return '검사 완료';
  if(file.status==='REJECTED')return '악성코드 검출로 차단됨';
  return file.inspectionOutcome==='SCANNER_UNAVAILABLE'||!file.inspectionOutcome?'검사 대기(검사기를 사용할 수 없으면 나중에 다시 시도)':'검사 대기(파일 확인 필요)';
}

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
    &&(item.authorMemberId===undefined||typeof item.authorMemberId==='string')
    &&(item.attachments===undefined||Array.isArray(item.attachments)&&item.attachments.every(validAttachment));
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
function attachmentEntry(doc,item,file,base) {
  const entry=doc.createElement('li'),status=doc.createElement('span');
  const size=`${Math.max(1,Math.ceil(file.byteSize/1024)).toLocaleString('ko-KR')}KB`;
  status.textContent=` (${size} · ${attachmentStatus(file)})`;
  if(file.status==='CLEAN') {
    const url=`${base}/${item.noteId}/attachments/${file.attachmentId}/content`,link=doc.createElement('a');
    if(file.image) {
      const thumb=doc.createElement('img');thumb.src=`${url}?variant=thumbnail`;thumb.alt=file.filename;thumb.loading='lazy';thumb.style.maxWidth='160px';entry.append(thumb);
    }
    link.href=url;link.textContent=file.filename;entry.append(link,status);return entry;
  }
  const name=doc.createElement('span');name.textContent=file.filename;entry.append(name,status);
  if(file.status==='QUARANTINED'&&item.mine) {
    const retry=doc.createElement('button');retry.type='button';retry.className='krds-btn small secondary';retry.textContent='검사 다시 시도';
    retry.dataset.attachmentRetry=file.attachmentId;retry.dataset.noteId=item.noteId;entry.append(retry);
  }
  return entry;
}
export function renderWorkNotes(doc,list,items,base='') {
  list.replaceChildren(...items.map(item=>{
    const entry=doc.createElement('li'),meta=doc.createElement('p'),body=doc.createElement('p');
    meta.textContent=workNoteMeta(item);body.textContent=item.body;body.style.whiteSpace='pre-wrap';
    entry.append(meta,body);
    if(item.attachments?.length) {
      const files=doc.createElement('ul');files.setAttribute('aria-label','첨부 파일');
      files.append(...item.attachments.map(file=>attachmentEntry(doc,item,file,base)));entry.append(files);
    }
    return entry;
  }));
}

export function registerWorkNotes(doc,dialog) {
  const root=doc.querySelector('[data-work-notes]');if(!root)return ()=>{};
  const part=name=>root.querySelector(`[data-work-note-${name}]`);
  const picked=part('file-selected'),list=part('list'),status=part('status'),form=part('form'),save=part('save'),prev=part('prev'),next=part('next'),retry=part('retry'),pageText=part('page');
  let active=true,busy=false,blocked=false,loading=false,page=0,total=0,sequence=0,requestKey=null,fileKeys=[],ownsDialog=false,reader=null;
  const lifetime=new AbortController();
  function showFiles() {
    const files=Array.from(form.elements.file?.files||[]);
    if(picked)picked.textContent=files.length===0?'선택된 파일이 없습니다.':files.length===1?fileSelectedLabel(files[0]):`${files.length}개 파일 선택됨`;
  }
  function chooseFiles(event) {
    if(event.target.closest?.('[data-work-note-file-picker]')&&!busy&&!blocked&&form.elements.file){form.elements.file.click();return;}
    if(event.target.closest?.('[data-work-note-file-clear]')&&!busy&&!blocked&&form.elements.file){form.elements.file.value='';showFiles();}
  }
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
      total=value.total;renderWorkNotes(doc,list,value.items,root.dataset.apiUrl);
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
    const files=Array.from(form.elements.file?.files||[]);
    const error=workNoteInputError(input)||attachmentInputError(files);
    if(error){await tell({icon:'warning',title:'업무 기록 확인',text:error});if(active)(workNoteInputError(input)?form.elements.body:form.elements.file).focus();return;}
    busy=true;controls();
    try {
      const answer=await tell({title:'업무 기록 추가',text:`공개 범위: ${VISIBILITY[input.visibility]}\n\n${input.body}\n\n${files.length?`\n\n첨부: ${files.map(file=>file.name).join(', ')}`:''}\n\n저장 후에는 수정·삭제할 수 없습니다.`,showCancelButton:true,confirmButtonText:'추가',cancelButtonText:'취소'});
      if(!active)return;
      if(!answer.isConfirmed){focus=save;return;}
      const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;
      if(!token||!header)throw new Error('요청 보호 정보를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');
      requestKey??=window.crypto?.randomUUID?.();if(!uuid(requestKey))throw new Error('요청 식별자를 생성하지 못했습니다. 보안 연결을 확인해 주세요.');
      while(fileKeys.length<files.length)fileKeys.push(window.crypto?.randomUUID?.());
      const saved=await request(root.dataset.apiUrl,{method:'POST',signal:lifetime.signal,headers:{'Content-Type':'application/json','Idempotency-Key':requestKey,[header]:token},
        body:JSON.stringify({subjectType:root.dataset.subjectType,subjectId:root.dataset.subjectId,visibility:input.visibility,body:input.body})});
      const failed=[];
      for(const [index,file] of files.entries()) {
        if(!uuid(fileKeys[index])){failed.push(`${file.name}(요청 식별자 생성 실패)`);continue;}
        const data=new FormData();data.append('file',file);
        try {await request(`${root.dataset.apiUrl}/${saved.noteId}/attachments`,{method:'POST',signal:lifetime.signal,headers:{'Idempotency-Key':fileKeys[index],[header]:token},body:data});}
        catch(failure) {
          if(!active||failure.name==='AbortError')throw failure;
          failed.push(`${file.name}(${failure.status===413?'용량 초과':failure.status===400?'형식 확인 필요':failure.status===409?'첨부 한도 초과':'처리 실패'})`);
        }
      }
      requestKey=null;fileKeys=[];form.elements.body.value='';if(form.elements.file)form.elements.file.value='';showFiles();busy=false;
      await load();const last=Math.max(0,Math.ceil(total/PAGE_SIZE)-1);if(active&&page!==last){page=last;await load();}
      if(active&&failed.length)await tell({icon:'warning',title:'일부 첨부 실패',text:`메모는 저장되었지만 다음 파일을 첨부하지 못했습니다.\n${failed.join('\n')}\n파일을 확인한 뒤 새 메모로 다시 첨부해 주세요.`});
      else if(active)await tell({icon:'success',title:'업무 기록 추가',text:'업무 기록을 추가했습니다.'});
    } catch(error) {
      if(!active||error.name==='AbortError')return;
      if(error.status===409||error.status===400){requestKey=null;fileKeys=[];}
      if(error.status===403||error.status===404)lose(error.message);
      await tell({icon:'error',title:'업무 기록 추가 실패',text:error.message||'업무 기록을 추가하지 못했습니다.'});
    } finally {busy=false;if(active){controls();if(focus?.isConnected!==false&&!focus.disabled)focus.focus();else status.focus?.();}}
  }
  async function retryInspection(event) {
    const button=event.target,attachmentId=button?.dataset?.attachmentRetry;if(!attachmentId||!active||busy||blocked||!uuid(attachmentId)||!uuid(button.dataset.noteId))return;
    busy=true;controls();
    try {
      const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;
      if(!token||!header)throw new Error('요청 보호 정보를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');
      await request(`${root.dataset.apiUrl}/${button.dataset.noteId}/attachments/${attachmentId}/inspection`,{method:'POST',signal:lifetime.signal,headers:{[header]:token}});
      busy=false;await load();
    } catch(error) {
      if(!active||error.name==='AbortError')return;
      await tell({icon:'error',title:'검사 다시 시도 실패',text:error.status===429?'다른 파일을 검사하는 중입니다. 잠시 후 다시 시도해 주세요.':'파일 검사를 다시 시도하지 못했습니다. 잠시 후 다시 시도해 주세요.'});
    } finally {busy=false;if(active)controls();}
  }
  function move(delta){return ()=>{if(busy||loading)return;page=Math.max(0,page+delta);load();};}
  const previous=move(-1),following=move(1),again=()=>load();
  list.addEventListener('click',retryInspection);form.addEventListener('submit',submit);form.addEventListener('click',chooseFiles);form.addEventListener('change',showFiles);prev.addEventListener('click',previous);next.addEventListener('click',following);retry.addEventListener('click',again);
  function cleanup() {
    if(!active)return;active=false;lifetime.abort();reader?.abort();
    if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}
    list.removeEventListener('click',retryInspection);form.removeEventListener('submit',submit);form.removeEventListener('click',chooseFiles);form.removeEventListener('change',showFiles);prev.removeEventListener('click',previous);next.removeEventListener('click',following);retry.removeEventListener('click',again);
    list.replaceChildren();form.elements.body.value='';if(form.elements.file)form.elements.file.value='';showFiles();requestKey=null;fileKeys=[];controls();
  }
  load();return cleanup;
}
