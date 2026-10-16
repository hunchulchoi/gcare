import {adminSubmissionSnapshotText,decisionLabel} from './profile-history.js';
import {showDemoNotification} from './demo-notification.js';
/** Demo notification previews of a save response: at most two well-formed objects. */
export const savedPreviews=value=>Array.isArray(value?.notificationPreviews)?value.notificationPreviews.filter(p=>p&&typeof p==='object'&&typeof p.title==='string').slice(0,2):[];
const uuid=value=>typeof value==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
function validDate(value){if(typeof value!=='string'||!/^(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(value))return false;const time=new Date(`${value}T00:00:00Z`);return Number.isFinite(time.getTime())&&time.toISOString().slice(0,10)===value;}
export function decisionFormFields(elements,criteria,policy){const dates=elements.result.value==='APPROVE'&&policy?.approvalValidityMode==='EXPLICIT_RANGE';return {result:elements.result.value,reason:elements.reason.value,credentialId:criteria?.targetKind==='CREDENTIAL'?elements.credentialId.value||null:null,
  validFrom:dates?elements.validFrom.value||null:null,validTo:dates?elements.validTo.value||null:null};}
export function decisionControlsState(ready,criteria,code,policy,latestKnown){const selected=Boolean(ready&&criteria&&code===criteria.code&&policy?.decisionAvailable===true);return {fieldsEditable:selected&&latestKnown,credentialSelectable:selected&&criteria.targetKind==='CREDENTIAL'};}
export function decisionInputError(i,criteria,policy,files=[]) {
  if(!criteria||!uuid(criteria.publicationId)||!['PROFILE','CREDENTIAL'].includes(criteria.targetKind))return '심사 가능한 기준 사본을 불러와 주세요.';
  if(policy?.decisionAvailable!==true||typeof policy.policyVersion!=='string'||!/^[A-Za-z0-9_-]{1,64}$/.test(policy.policyVersion)||!['EXPLICIT_RANGE','NO_EXPIRY'].includes(policy.approvalValidityMode))return '심사 기록은 심사 권한과 운영 정책이 확정되면 저장할 수 있습니다.';
  if(!i||!['APPROVE','SUPPLEMENT','REJECT'].includes(i.result))return '판단을 선택해 주세요.';
  if(typeof i.reason!=='string'||!i.reason.trim()||i.reason.length>4000||/[\u0000-\u0008\u000b-\u001f\u007f-\u009f]/.test(i.reason))return '판단 사유를 확인해 주세요.';
  try{encodeURIComponent(i.reason);}catch(_){return '판단 사유를 확인해 주세요.';}
  if(criteria.targetKind==='PROFILE'&&i.credentialId!=null)return '사전정보 항목에는 증빙 ID를 지정할 수 없습니다.';
  const selected=files.find(file=>file.credentialId===i.credentialId);
  if(criteria.targetKind==='CREDENTIAL'&&(!uuid(i.credentialId)||!selected))return '제출에 연결된 증빙을 선택해 주세요.';
  if(i.result==='APPROVE') {
    const evidence=criteria.targetKind==='PROFILE'?files:[selected];
    if(evidence.some(file=>file.scanStatus!=='CLEAN'||file.archivedAt!=null))return '검사 미완료·차단·보관 증빙은 승인할 수 없습니다.';
    if(policy.approvalValidityMode==='EXPLICIT_RANGE') {
      if(!validDate(i.validFrom)||!validDate(i.validTo)||i.validFrom>i.validTo)return '승인 시작일·종료일을 확인해 주세요.';
    } else if(i.validFrom!=null||i.validTo!=null)return '현재 정책은 승인 기간을 지정하지 않습니다.';
  } else if(i.validFrom!=null||i.validTo!=null)return '보완·반려에는 승인 기간을 지정하지 않습니다.';
  return null;
}

export function registerReviewDecisionEditor(doc,dialog) {
  const root=doc.querySelector('[data-review-decision-editor]');if(!root)return ()=>{};
  const criteriaForm=root.querySelector('[data-review-criteria]'),form=root.querySelector('[data-review-form]');
  const sourceText=root.querySelector('[data-review-source]'),summary=root.querySelector('[data-review-criteria-summary]');
  const feedback=root.querySelector('[data-review-feedback]'),policyText=root.querySelector('[data-review-policy]'),previousText=root.querySelector('[data-review-previous]');
  const save=form.querySelector('[data-review-save]');
  let active=true,busy=false,blocked=false,source=null,criteria=null,policy=null,previous=null,latestKnown=false,dirty=false,ownsDialog=false;
  const abort=new AbortController();
  function fields(){return decisionFormFields(form.elements,criteria,policy);}
  function controls() {
    const ready=active&&!busy&&!blocked&&source&&window.TableCore?.createTable&&window.TableCore?.getCoreRowModel;
    for(const control of criteriaForm.querySelectorAll('input,button'))control.disabled=!ready;
    const state=decisionControlsState(ready,criteria,criteriaForm.elements.code.value,policy,latestKnown),selected=state.fieldsEditable;
    for(const control of form.querySelectorAll('input,select,textarea,button'))control.disabled=!selected;
    form.elements.credentialId.disabled=!state.credentialSelectable;
    const dates=selected&&form.elements.result.value==='APPROVE'&&policy.approvalValidityMode==='EXPLICIT_RANGE';
    form.elements.validFrom.disabled=!dates;form.elements.validTo.disabled=!dates;
    save.disabled=!selected||Boolean(decisionInputError(fields(),criteria,policy,source?.credentials||[]));
    root.dataset.reviewBusy=String(busy);
    policyText.textContent=policy?.decisionAvailable===true?`심사 정책: ${policy.policyVersion} · ${policy.approvalValidityMode==='EXPLICIT_RANGE'?'승인 기간 직접 지정':'기간 지정 없음'}`:'심사 기록은 심사 권한과 운영 정책이 확정되면 저장할 수 있습니다.';
    if(selected&&form.elements.result.value){const error=decisionInputError(fields(),criteria,policy,source.credentials);if(error)policyText.textContent+=` · ${error}`;}
  }
  function clearFields(){form.reset();dirty=false;}
  function loseAccess() {
    abort.abort();
    if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}
    blocked=true;source=null;criteria=null;policy=null;previous=null;latestKnown=false;clearFields();criteriaForm.reset();
    form.elements.credentialId.replaceChildren();sourceText.textContent='제출 사본을 표시할 수 없습니다.';summary.textContent='권한을 다시 확인해 주세요.';previousText.textContent='';
    feedback.textContent='조회·심사 권한이 변경되었습니다. 화면을 다시 불러와 주세요.';controls();
  }
  async function request(url,options={}) {
    const response=await fetch(url,{credentials:'same-origin',cache:'no-store',signal:abort.signal,...options,headers:{Accept:'application/json',...options.headers}});
    if(!active||blocked)throw new DOMException('Disposed','AbortError');
    if(response.status===401||response.status===403){root.dispatchEvent(new Event('review:accesslost'));if(response.status===401)window.location.assign(root.dataset.loginUrl);}
    if(!response.ok){const error=new Error(response.status===400?'입력과 조회 조건을 확인해 주세요.':response.status===404?'해당 제출본·적용 기준을 찾을 수 없습니다.':response.status===409?'직전 결정이나 정책이 변경되었습니다. 화면을 다시 불러와 주세요.':response.status===423?'대상 증빙을 승인할 수 없습니다. 검사·보관 상태를 확인해 주세요.':response.status===403?'심사 권한을 확인해 주세요.':'처리 결과를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');error.status=response.status;throw error;}
const value=await response.json();if(!active||blocked)throw new DOMException('Disposed','AbortError');return value;
  }
  async function readPolicy() {
    const value=await request(`${root.dataset.apiUrl}/policy`);
    if(typeof value.decisionAvailable!=='boolean'||value.decisionAvailable&&(!['EXPLICIT_RANGE','NO_EXPIRY'].includes(value.approvalValidityMode)||typeof value.policyVersion!=='string'||!/^[A-Za-z0-9_-]{1,64}$/.test(value.policyVersion)))throw new Error('심사 정책 응답을 확인하지 못했습니다.');
    policy=value;
  }
  async function readLatest() {
    const params=new URLSearchParams({categoryPublicationId:criteria.publicationId,sort:'decisionNo,desc',size:'1'});
    if(criteria.targetKind==='CREDENTIAL'){const id=form.elements.credentialId.value;if(!uuid(id)){latestKnown=false;previous=null;previousText.textContent='증빙을 선택해 주세요.';return;}params.set('credentialId',id);}
    const value=await request(`${root.dataset.apiUrl}?${params}`);
    if(!Array.isArray(value.items)||!Number.isSafeInteger(value.total)||value.total<0||value.items.length>1||value.page!==0||value.size!==1||Boolean(value.total)!==Boolean(value.items.length))throw new Error('직전 결정 응답을 확인하지 못했습니다.');
    const record=value.items[0];
    if(record&&(!uuid(record.decisionId)||record.categoryPublicationId!==criteria.publicationId||record.submissionId!==root.dataset.sourceId
        ||record.credentialId!==(criteria.targetKind==='CREDENTIAL'?form.elements.credentialId.value:null)||!Number.isSafeInteger(record.decisionNo)||record.decisionNo<1))throw new Error('직전 결정 연결을 확인하지 못했습니다.');
    previous=record?.decisionId||null;latestKnown=true;
    previousText.textContent=record?`직전 결정 ${record.decisionNo}: ${decisionLabel(record.result)} · ${record.reviewerMemberId} · ${record.decisionId}`:'이 기준·증빙에 대한 최초 결정입니다.';
  }
  async function ask(options){ownsDialog=true;try{return await dialog.fire({...options,returnFocus:false});}finally{ownsDialog=false;}}
  async function perform(action,trigger) {
    if(!active||busy||blocked||root.dataset.reviewDialog==='true')return;busy=true;controls();let written=false,focus=trigger;
    try {
      if(action==='initial') {
        const data=await request(root.dataset.sourceUrl);
        if(data.submissionId!==root.dataset.sourceId||!Array.isArray(data.credentials)||data.credentials.some(file=>!uuid(file.credentialId)))throw new Error('제출 사본 응답을 확인하지 못했습니다.');
        source=data;sourceText.textContent=adminSubmissionSnapshotText(data);await readPolicy();
      } else if(action==='criteria') {
        if(!criteriaForm.reportValidity())return;
        if(dirty&&!(await ask({title:'입력 내용 교체',text:'현재 입력한 판단·사유를 비우고 기준을 불러올까요?',showCancelButton:true})).isConfirmed){criteriaForm.elements.code.value=criteria?.code||'';return;}
        criteria=null;latestKnown=false;previous=null;clearFields();form.elements.credentialId.replaceChildren();form.dataset.loadedCredential='';summary.textContent='기준을 확인하는 중입니다.';previousText.textContent='';
        const code=criteriaForm.elements.code.value;
        const value=await request(`${root.dataset.categoryUrl}/${encodeURIComponent(code)}/publication`);
        if(value.code!==code||!uuid(value.publicationId)||!['PROFILE','CREDENTIAL'].includes(value.targetKind))throw new Error('이 기준은 현재 화면에서 심사할 수 없습니다. 다른 적용 기준을 선택해 주세요.');
        criteria=value;summary.textContent=`${value.code} · ${value.name} · ${value.targetKind==='PROFILE'?'사전정보':'증빙'} · 기준 사본 ${value.publicationId}`;
        const empty=doc.createElement('option');empty.value='';empty.textContent=value.targetKind==='PROFILE'?'사전정보 항목':'증빙 선택';form.elements.credentialId.append(empty);
        if(value.targetKind==='CREDENTIAL')for(const file of source.credentials){const option=doc.createElement('option');option.value=file.credentialId;option.textContent=`${file.documentType} · 버전 ${file.documentVersion} · ${file.filename} · ${file.scanStatus==='CLEAN'?'검사 완료':'승인 불가'}${file.archivedAt!=null?' · 보관됨':''}`;form.elements.credentialId.append(option);}
        await readPolicy();await readLatest();feedback.textContent='불변 기준 사본을 불러왔습니다.';
      } else if(action==='credential') {
        const selected=form.elements.credentialId.value;
        if(dirty&&!(await ask({title:'심사 증빙 변경',text:'현재 입력한 판단·사유를 비우고 다른 증빙을 선택할까요?',showCancelButton:true})).isConfirmed){form.elements.credentialId.value=form.dataset.loadedCredential||'';return;}
        clearFields();form.elements.credentialId.value=selected;form.dataset.loadedCredential=selected;latestKnown=false;await readLatest();
      } else if(action==='save') {
        const input=fields(),error=decisionInputError(input,criteria,policy,source.credentials);if(error){feedback.textContent=error;focus=feedback;return;}
        const oldPolicy=policy.policyVersion,oldMode=policy.approvalValidityMode,oldPrevious=previous;
        await readPolicy();await readLatest();
        if(!policy.decisionAvailable||policy.policyVersion!==oldPolicy||policy.approvalValidityMode!==oldMode||previous!==oldPrevious)throw new Error('직전 결정이나 심사 정책이 변경되었습니다. 화면을 다시 불러와 주세요.');
        if(!(await ask({title:'항목별 심사 기록',text:`${criteria.code} · ${criteria.name}\n${input.credentialId?`증빙 ${input.credentialId}`:'사전정보 항목'}\n판단: ${decisionLabel(input.result)}\n사유: ${input.reason}\n기간: ${input.validFrom?`${input.validFrom} ~ ${input.validTo}`:'지정 없음'}\n심사 정책: ${policy.policyVersion}\n\n불변 이력으로 저장합니다. 회원 승인·공개 자격 확정은 별도입니다.`,showCancelButton:true})).isConfirmed)return;
        if(!active||blocked)return;
        const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;
        if(!token||!header)throw new Error('요청 보호 정보를 확인하지 못했습니다. 화면을 다시 불러와 주세요.');
        const id=window.crypto?.randomUUID?.();if(!uuid(id))throw new Error('요청 식별자를 생성하지 못했습니다. 보안 연결을 확인해 주세요.');
        const saved=await request(`${root.dataset.apiUrl}/${id}`,{method:'PUT',headers:{'Content-Type':'application/json',[header]:token},body:JSON.stringify({...input,categoryCode:criteria.code,categoryPublicationId:criteria.publicationId,expectedPreviousDecisionId:oldPrevious,policyVersion:oldPolicy})});
        written=true;const selected=form.elements.credentialId.value;clearFields();form.elements.credentialId.value=selected;await readPolicy();await readLatest();
        feedback.textContent='항목별 심사 기록을 저장했습니다.';focus=feedback;root.querySelector('[data-table-filters]').requestSubmit();
        // Demo build: show the notice the caregiver would receive. Nothing is sent.
        for(const preview of savedPreviews(saved)){if(!active)break;ownsDialog=true;try{await showDemoNotification(preview,dialog,doc);}finally{ownsDialog=false;}}
      }
    } catch(error) {
      if(!active||error.name==='AbortError')return;
      if(action==='save'&&!['400','423'].includes(String(error.status))||action==='initial')blocked=true;
      if(blocked){latestKnown=false;form.elements.reason.value='';}
      feedback.textContent=written?'기록은 저장했으나 현재 정보를 불러오지 못했습니다. 화면을 다시 불러와 확인해 주세요.':error.message||'심사 정보를 불러오지 못했습니다.';
      focus=feedback;
    } finally {busy=false;if(active){controls();if(focus?.isConnected&&!focus.disabled)focus.focus();else feedback.focus();}}
  }
  function submit(event){event.preventDefault();if(!event.target.reportValidity())return;perform(event.target===criteriaForm?'criteria':'save',event.submitter||event.target.querySelector('button'));}
  function input(event){if(event.target.name==='credentialId')return;dirty=true;controls();}
  function codeInput(){controls();}
  function change(event){if(event.target.name==='credentialId')perform('credential',event.target);else {if(event.target.name==='result'&&event.target.value!=='APPROVE'){form.elements.validFrom.value='';form.elements.validTo.value='';}dirty=true;controls();}}
  criteriaForm.addEventListener('submit',submit);criteriaForm.addEventListener('input',codeInput);form.addEventListener('submit',submit);form.addEventListener('input',input);form.addEventListener('change',change);
  root.addEventListener('review:accesslost',loseAccess);
  function cleanup(){active=false;abort.abort();if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}source=null;criteria=null;policy=null;previous=null;clearFields();sourceText.replaceChildren();summary.replaceChildren();previousText.replaceChildren();form.elements.credentialId.replaceChildren();
    for(const control of root.querySelectorAll('input,select,textarea,button'))control.disabled=true;
    criteriaForm.removeEventListener('submit',submit);criteriaForm.removeEventListener('input',codeInput);form.removeEventListener('submit',submit);form.removeEventListener('input',input);form.removeEventListener('change',change);root.removeEventListener('review:accesslost',loseAccess);window.removeEventListener('pagehide',cleanup);doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);}
  function beforeCleanup(event){if(event.detail?.elt===root||event.detail?.elt?.contains(root))cleanup();}
  window.addEventListener('pagehide',cleanup);doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);
  perform('initial',feedback);return cleanup;
}
