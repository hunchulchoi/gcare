const stateLabels = { AGREED: '동의', DISAGREED: '미동의', WITHDRAWN: '철회' };
const failure = message => Object.assign(new Error(message), { userMessage: message });

export function consentItemsError(items,codes){
  if(!Array.isArray(items))return 'INVALID_ITEMS';
  if(items.length!==codes.length||new Set(items.map(item=>item?.itemCode)).size!==items.length||items.some(item=>!codes.includes(item?.itemCode)))return 'ITEMS_CHANGED';
  for(const item of items){
    if(!Number.isSafeInteger(item.documentVersion)||item.documentVersion<1||!Number.isSafeInteger(item.revision)||item.revision < -1
      ||item.savedDocumentVersion!=null&&(!Number.isSafeInteger(item.savedDocumentVersion)||item.savedDocumentVersion<1)
      ||item.state!=null&&!['AGREED','DISAGREED','WITHDRAWN'].includes(item.state)||typeof item.required!=='boolean'
      ||typeof item.title!=='string'||typeof item.body!=='string'
      ||item.stateChangedAt!=null&&(!Number.isSafeInteger(item.stateChangedAt)||!Number.isFinite(new Date(item.stateChangedAt).getTime())))return 'INVALID_ITEMS';
  }
  return null;
}

export function consentHistoryError(events){
  if(!Array.isArray(events))return 'INVALID_HISTORY';
  for(const event of events){
    if(!event||!['AGREED','DISAGREED','WITHDRAWN'].includes(event.action)||!Number.isSafeInteger(event.documentVersion)||event.documentVersion<1
      ||!Number.isSafeInteger(event.actedAt)||!Number.isFinite(new Date(event.actedAt).getTime())||!Number.isSafeInteger(event.revision))return 'INVALID_HISTORY';
  }
  return null;
}

const historyPageSize=20;

export function registerConsents(doc, dialog) {
  const root = doc.querySelector('[data-consent-manager]');
  if (!root) return () => {};
  const cards = [...root.querySelectorAll('[data-consent-card]')];
  const controller = new AbortController();
  let busy = false;
  let active = true;
  let needsRefresh = cards.some(card=>card.dataset.revision==='');
  let ownsDialog=false;

  function summary() {
    const missing = cards.filter(card => card.dataset.required === 'true'
      && !(card.dataset.state === 'AGREED' && card.dataset.savedVersion === card.dataset.version)).length;
    root.querySelector('[data-consent-summary]').textContent = missing
      ? `필수 항목 ${missing}건의 동의가 필요합니다.` : '현재 문안의 필수 항목에 모두 동의했습니다.';
  }

  function update(card, item) {
    card.dataset.version = String(item.documentVersion);
    card.dataset.savedVersion = item.savedDocumentVersion == null ? '' : String(item.savedDocumentVersion);
    card.dataset.revision = String(item.revision);
    card.dataset.state = item.state || '';
    card.dataset.required = String(item.required);
    card.querySelector('[data-consent-title]').textContent = item.title;
    card.querySelector('[data-consent-body]').textContent = item.body;
    card.querySelector('[data-consent-version]').textContent = String(item.documentVersion);
    card.querySelector('[data-consent-required]').textContent = item.required ? '필수' : '선택';
    const date = item.stateChangedAt == null ? '' : new Date(item.stateChangedAt).toLocaleString('ko-KR');
    card.querySelector('[data-consent-current]').textContent = item.state
      ? `저장된 상태: ${stateLabels[item.state] || '확인 필요'} · 문안 버전 ${item.savedDocumentVersion}${date ? ` · ${date}` : ''}`
      : '아직 선택하지 않았습니다.';
    for (const input of card.querySelectorAll('input[name="choice"]')) {
      input.checked = item.documentVersion === item.savedDocumentVersion && input.value === item.state;
    }
    card.querySelector('[data-consent-withdraw]').hidden = item.state !== 'AGREED';
    card.querySelector('[data-consent-hint]').hidden = item.state !== 'AGREED';
  }

  function enableControls() {
    for (const card of cards) {
      for (const control of card.querySelectorAll('button, input')) {
        control.disabled = !active || busy || needsRefresh || (control.value === 'DISAGREED' && card.dataset.state === 'AGREED');
      }
      card.setAttribute('aria-busy', String(busy));
    }
  }

  function clearPrivate(){
    root.querySelector('[data-consent-summary]').textContent='';
    for(const card of cards){
      for(const key of ['state','savedVersion','revision','changedAt'])card.dataset[key]='';
      card.querySelector('[data-consent-current]').textContent='';card.querySelector('[data-consent-feedback]').textContent='';
      for(const input of card.querySelectorAll('input[name="choice"]'))input.checked=false;
      card.querySelector('[data-consent-withdraw]').hidden=true;card.querySelector('[data-consent-hint]').hidden=true;
      resetHistory(card);
    }
  }
  const historyState=new WeakMap();
  function historyParts(card){
    return {list:card.querySelector('[data-consent-history-list]'),toggle:card.querySelector('[data-consent-history-toggle]'),
      more:card.querySelector('[data-consent-history-more]'),status:card.querySelector('[data-consent-history-status]')};
  }
  function resetHistory(card){
    const state=historyState.get(card);if(state){state.controller?.abort();historyState.delete(card);}
    const {list,toggle,more,status}=historyParts(card);
    if(list){list.textContent='';list.hidden=true;}
    if(status)status.textContent='';
    if(more)more.hidden=true;
    if(toggle){toggle.setAttribute?.('aria-expanded','false');toggle.textContent='동의 이력 보기';}
  }
  async function loadHistory(card,reset){
    const {list,toggle,more,status}=historyParts(card);
    if(!list||!card.dataset.historyUrl)return;
    let state=historyState.get(card);
    if(state)state.controller.abort();
    const previous=state;
    state={controller:new AbortController(),page:reset||!previous?0:previous.page,open:true};
    historyState.set(card,state);
    if(reset)list.textContent='';
    list.hidden=false;toggle.setAttribute('aria-expanded','true');toggle.textContent='동의 이력 닫기';
    status.textContent='이력을 불러오는 중입니다.';more.hidden=true;
    const signal=state.controller.signal;
    const abort=()=>controller.signal.aborted||signal.aborted;
    const onAbort=()=>state.controller.abort();
    controller.signal.addEventListener('abort',onAbort,{once:true});
    try{
      const response=await fetch(`${card.dataset.historyUrl}?page=${state.page}&size=${historyPageSize}`,{
        headers:{Accept:'application/json'},credentials:'same-origin',cache:'no-store',signal});
      if(abort())return;
      if(response.status===401){window.location.assign(root.dataset.loginUrl);return;}
      if(!response.ok)throw failure('이력을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
      const events=await response.json();
      if(abort())return;
      if(consentHistoryError(events))throw failure('이력을 불러오지 못했습니다. 응답을 확인하지 못했습니다.');
      for(const event of events){
        const row=doc.createElement('li');
        const date=new Date(event.actedAt).toLocaleString('ko-KR');
        row.textContent=`${stateLabels[event.action]} · 문안 버전 ${event.documentVersion} · ${date}`;
        list.append(row);
      }
      status.textContent=events.length||state.page?'':'이력이 없습니다.';
      state.page+=1;
      more.hidden=events.length<historyPageSize;
    }catch(error){
      if(abort()||error.name==='AbortError')return;
      status.textContent=error.userMessage||'이력을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
    }finally{controller.signal.removeEventListener('abort',onAbort);}
  }
  function historyClick(event){
    const toggle=event.target.closest('[data-consent-history-toggle]');
    const more=event.target.closest('[data-consent-history-more]');
    const card=(toggle||more)?.closest('[data-consent-card]');
    if(!card||!cards.includes(card)||!active)return false;
    if(more)loadHistory(card,false);
    else if(historyState.get(card)?.open){resetHistory(card);toggle.focus?.();}
    else loadHistory(card,true);
    return true;
  }
  function disposed(){if(!active)throw new DOMException('Consent disposed','AbortError');}
  function accessLost(status){clearPrivate();needsRefresh=true;enableControls();if(status===401)window.location.assign(root.dataset.loginUrl);}
  async function ask(options){ownsDialog=true;try{return await dialog.fire({...options,returnFocus:false});}finally{ownsDialog=false;}}
  async function refresh() {
    const response = await fetch(root.dataset.listUrl, {
      headers: { Accept: 'application/json' }, credentials: 'same-origin',
      cache: 'no-store', signal: controller.signal,
    });
    disposed();
    if (response.status === 401||response.status===403) {
      accessLost(response.status);
      throw failure(response.status===401?'다시 로그인해 주세요.':'현재 동의 상태의 조회 권한을 확인해 주세요.');
    }
    if (!response.ok) throw failure('현재 동의 상태를 불러올 수 없습니다.');
    const items = await response.json();
    disposed();
    const problem=consentItemsError(items,cards.map(card=>card.dataset.itemCode));
    if(problem){clearPrivate();needsRefresh=true;enableControls();if(problem==='ITEMS_CHANGED')window.location.reload();throw failure(problem==='ITEMS_CHANGED'?'동의 항목이 변경되어 화면을 다시 불러옵니다.':'동의 상태 응답을 확인하지 못했습니다. 화면을 다시 불러와 주세요.');}
    const byCode = new Map(items.map(item => [item.itemCode, item]));
    for (const card of cards) update(card, byCode.get(card.dataset.itemCode));
    summary();
  }

  async function change(card, state, trigger) {
    if (busy || needsRefresh || !active) return;
    const feedback = card.querySelector('[data-consent-feedback]');
    feedback.tabIndex=-1;
    if (!state) {
      feedback.textContent = '동의 여부를 선택해 주세요.';
      card.querySelector('input[name="choice"]').focus();
      return;
    }
    busy = true;
    enableControls();
    let saved = false;
    let writeStarted = false;
    let resyncNeeded = false;
    try {
      const result = await ask({
        title: state === 'WITHDRAWN' ? '동의를 철회하시겠습니까?' : '선택을 저장하시겠습니까?',
        text: `${card.querySelector('[data-consent-title]').textContent}: ${stateLabels[state]}`,
        showCancelButton: true, confirmButtonText: state === 'WITHDRAWN' ? '철회' : '저장',
      });
      if (!active || result?.isConfirmed !== true) return;
      const token = doc.querySelector('meta[name="csrf-token"]')?.content;
      const header = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !header) throw failure('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
      writeStarted = true;
      const response = await fetch(card.dataset.changeUrl, {
        method: 'PUT', credentials: 'same-origin', signal: controller.signal,
        headers: { Accept: 'application/json', 'Content-Type': 'application/json', [header]: token },
        body: JSON.stringify({
          documentVersion: Number(state === 'WITHDRAWN' ? card.dataset.savedVersion : card.dataset.version),
          state, expectedRevision: Number(card.dataset.revision),
        }),
      });
      disposed();
      if (response.status === 401) {
        accessLost(response.status);
        throw failure('다시 로그인해 주세요.');
      }
      if (response.status === 409) {
        resyncNeeded = true;
        await refresh();
        resyncNeeded = false;
        throw failure('문안이나 동의 상태가 변경되었습니다. 현재 내용을 확인하고 다시 선택해 주세요.');
      }
      if(response.status===403)accessLost(403);
      if (!response.ok) throw failure(response.status === 403
        ? '권한 또는 보안 정보를 확인해 주세요. 필요하면 다시 로그인해 주세요.'
        : '선택을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.');
      saved = true;
      await refresh();
      disposed();
      feedback.textContent = `${stateLabels[state]} 상태를 저장했습니다.`;
      if(historyState.get(card)?.open)loadHistory(card,true);
    } catch (error) {
      if (!active || error.name === 'AbortError') return;
      const uncertain = writeStarted && error instanceof TypeError;
      needsRefresh = needsRefresh || saved || uncertain || resyncNeeded;
      feedback.textContent = saved
        ? '선택은 저장했으나 현재 상태를 불러오지 못했습니다. 화면을 다시 불러와 확인해 주세요.'
        : uncertain ? '저장 결과를 확인하지 못했습니다. 화면을 다시 불러와 현재 상태를 확인해 주세요.'
          : error.userMessage || '요청을 처리하지 못했습니다. 화면을 다시 불러와 확인해 주세요.';
      try { await ask({ icon: 'error', title: '동의 상태 확인', text: feedback.textContent }); }
      catch (_) { /* Inline feedback remains available if the dialog CDN is unavailable. */ }
    } finally {
      busy = false;
      if (active) {
        enableControls();
        if(needsRefresh)feedback.focus();
        else if (!trigger.disabled && !trigger.hidden) trigger.focus();
        else card.querySelector('[data-consent-current]').focus();
      }
    }
  }

  function submit(event) {
    const card = event.target.closest('[data-consent-card]');
    if (!card || !root.contains(card)) return;
    event.preventDefault();
    change(card, card.querySelector('input[name="choice"]:checked')?.value, card.querySelector('button[type="submit"]'));
  }
  function withdraw(event) {
    if(historyClick(event))return;
    const button = event.target.closest('[data-consent-withdraw]');
    if (button && root.contains(button)) change(button.closest('[data-consent-card]'), 'WITHDRAWN', button);
  }
  root.addEventListener('submit', submit);
  root.addEventListener('click', withdraw);
  for (const card of cards) {
    card.querySelector('[data-consent-current]').tabIndex = -1;
    if(!needsRefresh)update(card, {
      documentVersion: Number(card.dataset.version), savedDocumentVersion: card.dataset.savedVersion ? Number(card.dataset.savedVersion) : null,
      revision: Number(card.dataset.revision), state: card.dataset.state, required: card.dataset.required === 'true',
      stateChangedAt: card.dataset.changedAt ? Number(card.dataset.changedAt) : null,
      title: card.querySelector('[data-consent-title]').textContent, body: card.querySelector('[data-consent-body]').textContent,
    });
  }
  if(needsRefresh){
    clearPrivate();root.querySelector('[data-consent-summary]').textContent='현재 동의 상태를 다시 확인하고 있습니다.';
    refresh().then(()=>{if(active){needsRefresh=false;enableControls();}}).catch(error=>{if(active&&error.name!=='AbortError'){root.querySelector('[data-consent-summary]').textContent=error.userMessage||'현재 상태를 확인하지 못했습니다. 화면을 다시 불러와 주세요.';}});
  }else summary();
  enableControls();
  const cleanup = () => {
    if(!active)return;
    active = false;busy=false;needsRefresh=true;
    controller.abort();clearPrivate();enableControls();
    if(ownsDialog){const content=dialog.getHtmlContainer?.();if(content)content.textContent='';dialog.close?.();ownsDialog=false;}
    root.removeEventListener('submit', submit);
    root.removeEventListener('click', withdraw);
    window.removeEventListener('pagehide', cleanup);
    doc.removeEventListener('htmx:beforeCleanupElement',beforeCleanup);
  };
  function beforeCleanup(event){if(event.detail?.elt===root||event.detail?.elt?.contains(root))cleanup();}
  doc.addEventListener('htmx:beforeCleanupElement',beforeCleanup);
  window.addEventListener('pagehide', cleanup);
  return cleanup;
}
