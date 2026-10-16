import { setCell } from './table-cell.js';
import { emptyStateNode } from './empty-state.js';
import { createRowModal } from './row-modal.js';
const labels={PROFILE:'사전정보',CREDENTIAL:'증빙',OTHER:'기타',STORED:'등록',DRAFT:'초안',APPLIED:'적용 중',ARCHIVED:'보관',CREATED:'생성',UPDATED:'수정',PUBLISHED:'기준 적용'};
export function categoryLabel(value){return typeof labels[value]==='string'?labels[value]:'상태 확인 필요';}
export function canPublishCategory(source,policy,dirty=false){
  return Boolean(source?.status==='DRAFT'&&Number.isSafeInteger(source.revision)&&source.revision>=0&&!dirty
    &&policy?.publicationAvailable===true&&typeof policy.policyVersion==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(policy.policyVersion));
}
export function validateCategoryFields(input,voucher=false){
  if(!input||typeof input.code!=='string'||!/^[A-Za-z0-9_-]{1,64}$/.test(input.code))return '카테고리 코드를 확인해 주세요.';
  if(typeof input.name!=='string'||!input.name.trim()||input.name!==input.name.trim()||input.name.length>128||/[\u0000-\u001f\u007f-\u009f]/.test(input.name))return '이름을 확인해 주세요. 앞뒤 공백과 제어문자를 사용할 수 없습니다.';
  try{encodeURIComponent(input.name);}catch(_){return '이름을 확인해 주세요.';}
  if(!voucher&&!['PROFILE','CREDENTIAL','OTHER'].includes(input.targetKind))return '심사 대상을 선택해 주세요.';
  return null;
}

export function registerReviewCategories(doc, dialog) {
  const root = doc.querySelector('[data-review-categories]');
  if (!root) return () => {};
  const history=root.hasAttribute('data-category-history');
  const voucher=root.hasAttribute('data-voucher-categories');
  const editableStatus=voucher?'STORED':'DRAFT';
  const filterIds=voucher?['status']:history?['action','status']:['targetKind','status'];
  const status = root.querySelector('[data-table-status]');
  const retry = root.querySelector('[data-table-retry]');
  const core = window.TableCore;
  if (!core?.createTable || !core?.getCoreRowModel) {
    status.textContent = '조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    retry.disabled = false;
    const reload = () => window.location.reload();
    retry.addEventListener('click', reload);
    return () => retry.removeEventListener('click', reload);
  }
  const form = root.querySelector('[data-table-filters]');
  const element = root.querySelector('[data-category-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const columns = history?[
    {accessorKey:'revision',header:'버전'},{accessorKey:'action',header:'변경 종류'},
    {accessorKey:'name',header:'이름',enableSorting:false},{accessorKey:'targetKind',header:'심사 대상',enableSorting:false},
    {accessorKey:'status',header:'상태',enableSorting:false},{accessorKey:'actorMemberId',header:'관리자 ID',enableSorting:false},
    {accessorKey:'occurredAt',header:'변경 시각'},
  ]:[
    {accessorKey:'code',header:'코드'},{accessorKey:'name',header:'이름'},{accessorKey:'targetKind',header:'심사 대상'},
    {accessorKey:'status',header:'상태',enableSorting:false},{accessorKey:'updatedAt',header:'변경 시각'},
    {id:'actions',header:'관리',enableSorting:false},
  ];
  if(voucher){const code=columns.findIndex(c=>c.accessorKey==='code'),name=columns.findIndex(c=>c.accessorKey==='name');[columns[code],columns[name]]=[columns[name],columns[code]];}
  if(voucher)for(let index=columns.length-1;index>=0;index--)if(columns[index].accessorKey==='targetKind')columns.splice(index,1);
  const table = core.createTable({
    columns, data: [], state: {}, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => history?row.eventId:`category:${row.code}`,
    manualSorting: true, manualFiltering: true, manualPagination: true,
    enableMultiSort: false, enableSortingRemoval: false, autoResetPageIndex: false,
  });
  let state = { ...table.initialState, sorting: [{ id: history?'revision':'code', desc:history }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) },
    globalFilter: '', columnFilters: [] };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let controller;
  let debounce;
  let busy=false,needsReload=false;
  // The editor form lives in a modal (moved under body so the page behind it can be made inert); history pages have none.
  const modalElement=root.querySelector('[data-category-modal]'),ui=modalElement||root;
  const editor=ui.querySelector('[data-category-form]');
  const feedback=ui.querySelector('[data-category-feedback]');
  const part=name=>ui.querySelector(`[data-category-${name}]`);
  const modalUi=modalElement?createRowModal(doc,modalElement,{title:part('title'),onEscape:()=>{requestClose();}}):null;
  let source=null,dirty=false,ownsDialog=false,savedMessage='',loadingKey=null,returnCode=null,pendingHighlight=null,savedTimer,closing=false;
  let publicationPolicy={publicationAvailable:false,policyVersion:null},publication=null;
  const actionAbort=new AbortController();

  table.setOptions(options => ({ ...options, state, rowCount: 0, onStateChange: updater => {
    const old = state;
    state = typeof updater === 'function' ? updater(state) : updater;
    const pendingSearch = form.elements.q.value !== state.globalFilter;
    clearTimeout(debounce);
    state = { ...state, globalFilter: form.elements.q.value };
    if (pendingSearch || old.sorting !== state.sorting || old.pagination.pageSize !== state.pagination.pageSize) {
      state = { ...state, pagination: { ...state.pagination, pageIndex: 0 } };
    }
    table.setOptions(current => ({ ...current, state }));
    load();
  } }));

  function render() {
    for (const header of element.querySelectorAll('th[data-sort-column]')) {
      const column = table.getColumn(header.dataset.sortColumn);
      const sorted = column.getIsSorted();
      header.setAttribute('aria-sort', sorted === 'asc' ? 'ascending' : sorted === 'desc' ? 'descending' : 'none');
      header.querySelector('button').textContent = column.columnDef.header + (sorted === 'asc' ? ' ↑' : sorted === 'desc' ? ' ↓' : '');
    }
    body.replaceChildren();
    const rows = table.getRowModel().rows;
    for (const row of rows) {
      const tr = doc.createElement('tr');
      for (const cell of row.getVisibleCells()) {
        const td = doc.createElement('td');
        const value = cell.getValue();
        if(cell.column.id==='actions') {
          for(const action of ['edit','archive']) {
            const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';
            const label=action==='archive'?'보관 삭제':row.original.status===editableStatus?'확인·수정':'확인';
            button.textContent=label;button.dataset.categoryAction=action;button.dataset.categoryCode=row.original.code;
            // Only the clicked 확인·수정 button shows the loading state; the other row buttons stay usable.
            const loadingNow=loadingKey!==null&&loadingKey.code===row.original.code&&loadingKey.action===action;
            if(loadingNow){button.textContent='불러오는 중';button.setAttribute('aria-busy','true');}
            button.disabled=needsReload||(busy&&loadingKey===null)||(action==='archive'&&row.original.status!==editableStatus);
            button.setAttribute('aria-label',`${row.original.code} ${label}`);td.append(button);
          }
          const link=doc.createElement('a');link.className='krds-btn small tertiary';link.textContent='변경 이력';
          link.href=`${root.dataset.historyBaseUrl}/${encodeURIComponent(row.original.code)}/history`;td.append(link);
        } else if(cell.column.id==='updatedAt'||cell.column.id==='occurredAt')setCell(td,'time',value);
        else if(cell.column.id==='action'&&value==='ARCHIVED')td.textContent='보관 삭제';
        else if(['status','targetKind','action'].includes(cell.column.id))td.textContent=categoryLabel(value);
        else td.textContent = value == null ? '-' : String(value);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      if (!history && !loading && !failed && !state.globalFilter && !state.columnFilters.some(filter => filter.value)) {
        td.append(emptyStateNode(doc, { icon: 'list', message: voucher ? '등록된 지원 분류가 없습니다.' : '등록된 심사 카테고리 초안이 없습니다.', actionLabel: voucher ? '새 지원 분류' : '새 초안 작성', actionAttribute: 'data-category-new' }));
      } else td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다.' : '조회 조건에 맞는 결과가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    if(pendingHighlight&&!loading){
      const button=[...body.querySelectorAll('button')].find(item=>item.dataset.categoryCode===pendingHighlight&&item.dataset.categoryAction==='edit');
      if(button){const tr=button.closest('tr');tr.classList.add('record-row-saved');clearTimeout(savedTimer);savedTimer=setTimeout(()=>tr.classList.remove('record-row-saved'),3000);pendingHighlight=null;button.focus();}
    }
    previous.disabled = loading || failed || !table.getCanPreviousPage();
    next.disabled = loading || failed || !table.getCanNextPage();
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요'
      : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
  }

  function invalidate() {
    sequence += 1;
    controller?.abort();
    loading = true;
    failed = false;
    table.setOptions(options => ({ ...options, data: [], rowCount: 0 }));
    status.textContent = '조회 중입니다.';
    render();
  }

  async function load() {
    if (!active) return;
    invalidate();
    const currentSequence = sequence;
    controller = new AbortController();
    const params = new URLSearchParams({ q: state.globalFilter || '', page: String(state.pagination.pageIndex),
      size: String(state.pagination.pageSize), sort: `${state.sorting[0].id},${state.sorting[0].desc ? 'desc' : 'asc'}` });
    for (const filter of state.columnFilters) if (filter.value) params.set(filter.id, filter.value);
    const endpoint = root.dataset.apiUrl;
    try {
      const response = await fetch(`${endpoint}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== currentSequence) return;
      if (response.status === 401) {
        window.location.assign(root.dataset.loginUrl);
        throw new Error('LOGIN');
      }
      if (!response.ok) throw new Error(response.status === 400 ? 'INPUT' : response.status === 403 ? 'ACCESS' : 'STORAGE');
      const result = await response.json();
      if (!active || sequence !== currentSequence) return;
      if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0
          || result.page !== state.pagination.pageIndex || result.size !== state.pagination.pageSize) {
        throw new Error('RESPONSE');
      }
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        table.setPageIndex(lastPage);
        return;
      }
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = `${savedMessage?savedMessage+' ':''}조회 결과 ${result.total.toLocaleString('ko-KR')}건입니다.`;
      savedMessage='';
    } catch (error) {
      if (!active || sequence !== currentSequence || error.name === 'AbortError') return;
      failed = true;
      if(error.message==='ACCESS'||error.message==='LOGIN'){needsReload=true;actionAbort.abort();if(ownsDialog){const content=dialog.getHtmlContainer?.();if(content)content.textContent='';dialog.close?.();}for(const control of form.elements)control.disabled=true;if(editor){editor.reset();source=null;publication=null;publicationPolicy={publicationAvailable:false,policyVersion:null};editorControls();}}
      status.textContent = error.message === 'INPUT' ? '검색어·상태·대상과 조회 조건을 확인해 주세요.'
        : error.message === 'ACCESS' ? '조회 권한을 확인해 주세요.'
        : error.message === 'LOGIN' ? '다시 로그인해 주세요.' : '목록을 불러오지 못했습니다. 다시 조회해 주세요.';
    } finally {
      if (active && sequence === currentSequence) {
        loading = false;
        render();
      }
    }
  }

  function applyFilters() {
    clearTimeout(debounce);
    if (!form.reportValidity()) { invalidate(); loading=false; failed=true; status.textContent="조회 조건을 확인해 주세요."; render(); return; }
    table.setState(old => ({ ...old, globalFilter: form.elements.q.value,
      columnFilters: filterIds.map(id => ({ id, value: form.elements[id].value })),
      pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }
  function submit(event) {
    event.preventDefault();
    if (form.reportValidity()) applyFilters();
  }
  function input(event) {
    if (event.target.name === 'q') {
      clearTimeout(debounce);
      invalidate();
      debounce = setTimeout(applyFilters, 300);
    }
  }
  function change(event) {
    if (event.target.matches('select')) applyFilters();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    const action=event.target.closest('[data-category-action]');
    if(action)runAction(action.dataset.categoryAction,table.getRow(`category:${action.dataset.categoryCode}`).original,action);
    const newButton=event.target.closest('[data-category-new]');if(newButton)runAction('new',null,newButton);
    const publishButton=event.target.closest('[data-category-publish]');if(publishButton)runAction('publish',null,publishButton);
    if(event.target.closest('[data-category-close],[data-category-x]'))requestClose();

  }
  function editorControls() {
    if(!editor)return;
    const locked=busy||needsReload||source&&source.status!==editableStatus;
    part('fields').disabled=Boolean(locked);
    part('save').disabled=Boolean(locked);
    root.querySelector('[data-category-new]').disabled=busy||needsReload;
    if(!voucher)part('publish').disabled=busy||needsReload||!canPublishCategory(source,publicationPolicy,dirty);
    if(!voucher)part('policy').textContent=!source?'저장한 초안을 선택해 주세요.':source.status!==editableStatus?'적용·보관된 정의는 변경할 수 없습니다.':dirty?'변경 내용을 먼저 저장해 주세요.':publicationPolicy.publicationAvailable?`적용 정책: ${publicationPolicy.policyVersion}`:'기준 적용은 운영 정책이 확정되면 이용할 수 있습니다.';
    const link=part('publication');if(link){link.hidden=!publication;
    if(publication)link.href=`${root.dataset.historyBaseUrl}/${encodeURIComponent(source.code)}/publications/${encodeURIComponent(publication.publicationId)}`;
    else link.removeAttribute('href');}
    editor.elements.code.readOnly=Boolean(source);
    part('title').textContent=source?`${voucher&&source.name?source.name:source.code} · ${categoryLabel(source.status)}`:voucher?'새 지원 분류':'새 카테고리 초안';
  }
  function edited(){dirty=true;editorControls();}
  async function ask(options){ownsDialog=true;try{return await dialog.fire({...options,returnFocus:false});}finally{ownsDialog=false;}}
  async function request(url,options={}) {
    const headers={Accept:'application/json',...options.headers};
    if(options.method) {
      const token=doc.querySelector('meta[name="csrf-token"]')?.content,header=doc.querySelector('meta[name="csrf-header"]')?.content;
      if(!token||!header)throw {message:'보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.'};
      headers[header]=token;
    }
    const response=await fetch(url,{credentials:'same-origin',cache:'no-store',...options,headers,signal:actionAbort.signal});
    if(!active||needsReload)throw {name:'AbortError'};
    if(response.status===401){window.location.assign(root.dataset.loginUrl);throw {status:401,message:'다시 로그인해 주세요.'};}
    if(!response.ok)throw {status:response.status,message:response.status===403?'관리 권한을 확인해 주세요.':response.status===409||response.status===412?'카테고리 상태가 변경되었습니다. 화면을 다시 불러와 주세요.':response.status===400?'코드·이름·대상과 입력값을 확인해 주세요.':'카테고리를 처리하지 못했습니다. 다시 확인해 주세요.'};
    const value=response.status===204?null:await response.json();
    if(!active||needsReload)throw {name:'AbortError'};
    return value;
  }
  function fill(value,code) {
    if(!value||value.code!==code||!Number.isSafeInteger(value.revision)||value.revision<0
        ||!(voucher?['STORED','ARCHIVED']:['DRAFT','APPLIED','ARCHIVED']).includes(value.status)||validateCategoryFields(value,voucher)
        ||voucher&&(value.effectiveForClaims!==false||value.active!==(value.status==='STORED')))throw {message:'카테고리 응답을 확인하지 못했습니다. 화면을 다시 불러와 주세요.'};
    source=value;publication=null;publicationPolicy={publicationAvailable:false,policyVersion:null};editor.elements.code.value=value.code;editor.elements.name.value=value.name;
    if(!voucher)editor.elements.targetKind.value=value.targetKind;dirty=false;
  }
  async function loadPublicationState(code) {
    if(voucher)return;
    const policy=await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}/publication-policy`);
    if(!active||needsReload||source?.code!==code)throw {name:'AbortError'};
    if(typeof policy?.publicationAvailable!=='boolean'||policy.publicationAvailable&&policy.policyVersion==null||policy.policyVersion!=null&&(typeof policy.policyVersion!=='string'||!/^[A-Za-z0-9_-]{1,64}$/.test(policy.policyVersion)))
      throw {message:'기준 적용 정책을 확인하지 못했습니다. 화면을 다시 불러와 주세요.'};
    publicationPolicy=policy;
    if(source.status==='APPLIED') {
      try {
        const snapshot=await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}/publication`);
        if(snapshot.code!==code||typeof snapshot.publicationId!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(snapshot.publicationId))
          throw {message:'적용 사본을 확인하지 못했습니다. 화면을 다시 불러와 주세요.'};
        publication=snapshot;
      } catch(error){if(error.status!==404)throw error;publication=null;}
    }
  }
  function save(event) {
    event.preventDefault();if(busy||needsReload)return;
    const input={code:editor.elements.code.value,name:editor.elements.name.value};
    if(!voucher)input.targetKind=editor.elements.targetKind.value;
    const problem=validateCategoryFields(input,voucher);
    if(problem){feedback.textContent=problem;feedback.focus();return;}
    if(editor.reportValidity())runAction('save',input,part('save'));
  }
  const emptyPolicy=()=>({publicationAvailable:false,policyVersion:null});
  const editButtonFor=code=>[...body.querySelectorAll('button')].find(item=>item.dataset.categoryCode===code&&item.dataset.categoryAction==='edit');
  function closeEditor(){editor.reset();source=null;publication=null;publicationPolicy=emptyPolicy();dirty=false;returnCode=null;modalUi?.hide(null);editorControls();}
  // Esc and both close buttons: ask first when there is unsaved input, then return focus to the row button (or 새 작성) that opened the dialog.
  async function requestClose(){
    if(closing||busy||!editor||!modalUi?.isOpen())return;closing=true;
    try{
      if(dirty&&!(await ask({title:'입력 내용을 닫으시겠습니까?',text:'저장하지 않은 입력 내용이 지워집니다.',showCancelButton:true,confirmButtonText:'입력 닫기'}))?.isConfirmed)return;
      if(!active)return;const code=returnCode;closeEditor();(code&&editButtonFor(code)||root.querySelector('[data-category-new]')).focus();
    } finally {closing=false;}
  }
  async function runAction(kind,row,trigger) {
    if(!editor||busy||needsReload||!active)return;
    if(busy&&kind==='edit')return;
    busy=true;if(kind==='edit')loadingKey={code:row.code,action:'edit'};editorControls();render();
    let focusTarget=trigger,applied=false;
    try {
      if(kind==='new'||kind==='edit') {
        if(dirty&&(!(await ask({title:'작성 중인 내용을 바꾸시겠습니까?',text:'저장하지 않은 입력은 지워집니다.',showCancelButton:true}))?.isConfirmed||!active||needsReload))return;
        if(kind==='new'){editor.reset();source=null;publication=null;publicationPolicy={publicationAvailable:false,policyVersion:null};dirty=false;feedback.textContent=voucher?'새 지원 분류를 작성해 주세요.':'새 카테고리 초안을 작성해 주세요.';returnCode=null;editorControls();modalUi.show();focusTarget=editor.elements.code;return;}
        const value=await request(`${root.dataset.apiUrl}/${encodeURIComponent(row.code)}`);fill(value,row.code);await loadPublicationState(row.code);
        feedback.textContent=value.status===editableStatus?(voucher?'등록된 분류를 불러왔습니다.':'현재 초안을 불러왔습니다.'):`${categoryLabel(value.status)} 카테고리는 조회만 할 수 있습니다.`;
        returnCode=row.code;editorControls();modalUi.show();focusTarget=value.status===editableStatus?editor.elements.name:feedback;return;
      }
      if(kind==='publish') {
        if(voucher)return;
        if(!source||source.status!==editableStatus||dirty){feedback.textContent='변경 내용을 저장한 초안만 적용할 수 있습니다.';focusTarget=feedback;return;}
        const code=source.code;await loadPublicationState(code);
        if(!canPublishCategory(source,publicationPolicy,dirty)){feedback.textContent='기준 적용 정책과 현재 상태를 확인해 주세요.';focusTarget=feedback;return;}
        if(!(await ask({title:'저장된 기준을 적용하시겠습니까?',text:`${code} · ${source.name}\n정책: ${publicationPolicy.policyVersion}\n적용 후 이름과 대상을 변경할 수 없습니다. 기준 적용은 회원 승인을 뜻하지 않습니다.`,showCancelButton:true}))?.isConfirmed||!active||needsReload)return;
        await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}/publication`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({expectedRevision:source.revision,policyVersion:publicationPolicy.policyVersion})});applied=true;
        const value=await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}`);fill(value,code);await loadPublicationState(code);
        feedback.textContent='기준을 적용했습니다. 적용 사본을 확인할 수 있습니다.';focusTarget=feedback;applyFilters();return;
      }
      if(kind==='archive'&&row.status!==editableStatus||kind==='save'&&source&&source.status!==editableStatus)return;
      const code=kind==='save'?(source?source.code:row.code):row.code;
      if(!(await ask({title:kind==='save'?(voucher?'지원 분류를 저장하시겠습니까?':'카테고리 초안을 저장하시겠습니까?'):(voucher?'지원 분류를 보관 삭제하시겠습니까?':'초안을 보관 삭제하시겠습니까?'),text:kind==='save'?`${code} · ${row.name}`:`${code} · ${row.name}\n정의와 과거 변경 이력은 유지됩니다.`,showCancelButton:true}))?.isConfirmed||!active||needsReload)return;
      if(kind==='save') {
        const value=await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:row.name,targetKind:row.targetKind,expectedRevision:source?source.revision:-1})});
        applied=true;fill(value,code);await loadPublicationState(code);savedMessage=voucher?'지원 분류를 저장했습니다.':'카테고리 초안을 저장했습니다. 실제 심사에 적용된 기준은 아닙니다.';feedback.textContent=savedMessage;
        pendingHighlight=code;closeEditor();
      } else {
        await request(`${root.dataset.apiUrl}/${encodeURIComponent(code)}`,{method:'DELETE',headers:{'If-Match':`"${row.revision}"`}});
        applied=true;if(source?.code===code){editor.reset();source=null;publication=null;publicationPolicy={publicationAvailable:false,policyVersion:null};dirty=false;}
        savedMessage='보관 삭제했습니다. 과거 변경 이력은 유지됩니다.';feedback.textContent=savedMessage;
      }
      focusTarget=modalUi?.isOpen()?feedback:status;
      applyFilters();
    } catch(error) {
      if(!active||error.name==='AbortError')return;
      if(!error.status||error.status>=500||[401,403,409,412].includes(error.status))needsReload=true;
      if([401,403].includes(error.status)) {
        editor.reset();source=null;publication=null;publicationPolicy=emptyPolicy();dirty=false;modalUi?.hide(null);invalidate();loading=false;failed=true;status.textContent='조회 권한을 확인하고 화면을 다시 불러와 주세요.';
      }
      feedback.textContent=applied?'처리는 완료했으나 현재 정보를 불러오지 못했습니다. 화면을 다시 불러와 확인해 주세요.':error.message||'처리 결과를 확인하지 못했습니다. 화면을 다시 불러와 주세요.';
      if(modalUi?.isOpen())focusTarget=feedback;else{status.textContent=feedback.textContent;focusTarget=trigger;}
      try{await ask({icon:'error',title:'카테고리 확인',text:feedback.textContent});}catch(_){ }
    } finally {
      busy=false;loadingKey=null;
      if(active){
        editorControls();render();
        if(!focusTarget?.isConnected||focusTarget.disabled)focusTarget=[...root.querySelectorAll('[data-category-action]')].find(button=>!button.disabled&&button.dataset.categoryCode===row?.code&&button.dataset.categoryAction===kind)||(modalUi?.isOpen()?feedback:status);
        focusTarget.focus();
      }
    }
  }
  const headerRow = doc.createElement('tr');
  for (const column of table.getAllLeafColumns()) {
    const th = doc.createElement('th');
    th.scope = 'col';
    if (column.getCanSort()) {
      th.dataset.sortColumn = column.id;
      const button = doc.createElement('button');
      button.type = 'button';
      button.className = 'table-sort';
      button.dataset.sort = column.id;
      button.textContent = column.columnDef.header;
      th.append(button);
    } else th.textContent = column.columnDef.header;
    headerRow.append(th);
  }
  element.querySelector('thead').replaceChildren(headerRow);
  form.addEventListener('submit', submit);
  form.addEventListener('input', input);
  form.addEventListener('change', change);
  root.addEventListener('click', click);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  modalElement?.addEventListener('click',click);editor?.addEventListener('submit',save);editor?.addEventListener('input',edited);editor?.addEventListener('change',edited);editorControls();
  applyFilters();
  function cleanup() {
    active = false;
    actionAbort.abort();if(ownsDialog){const content=dialog.getHtmlContainer?.();if(content)content.textContent='';dialog.close?.();}
    if(editor){editor.reset();source=null;publication=null;publicationPolicy={publicationAvailable:false,policyVersion:null};dirty=false;needsReload=true;editorControls();editor.removeEventListener('submit',save);editor.removeEventListener('input',edited);editor.removeEventListener('change',edited);}
    sequence += 1;
    controller?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    modalElement?.removeEventListener('click', click);
    clearTimeout(savedTimer);modalUi?.destroy();
    window.removeEventListener('pagehide', cleanup);
    doc.removeEventListener('htmx:beforeCleanupElement', beforeCleanup);
    body.replaceChildren();
    table.setOptions(options => ({ ...options, data: [] }));
  }
  function beforeCleanup(event) {
    if (event.detail?.elt === root || event.detail?.elt?.contains(root)) cleanup();
  }
  window.addEventListener('pagehide', cleanup);
  doc.addEventListener('htmx:beforeCleanupElement', beforeCleanup);
  return cleanup;
}
