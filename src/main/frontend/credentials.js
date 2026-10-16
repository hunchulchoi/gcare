import { setCell, fileSize } from './table-cell.js';
import { codeLabel } from './code-labels.js';
import { appendFileField, fileSelectedLabel } from './file-transfer.js';
const inspectionLabels={PENDING:'검사 진행 중',AV_PASSED:'파일 검증과 악성파일 검사를 통과하여 검사 완료 상태로 전환했습니다.',MALWARE_FOUND:'악성파일이 탐지되어 차단했습니다.',OUTDATED:'파일 정보가 변경되어 결과를 적용하지 않았습니다.',POLICY_CHANGED:'검사 기준이 변경되어 결과를 적용하지 않았습니다.',AUTHORIZATION_CHANGED:'동의 또는 권한이 변경되어 결과를 적용하지 않았습니다.',INTEGRITY_FAILED:'파일 원본 검증에 실패했습니다.',FILE_VALIDATION_FAILED:'파일 형식 또는 이미지 한도 검증에 실패했습니다. 파일은 계속 격리 상태입니다.',SCANNER_UNAVAILABLE:'검사 서비스를 이용하지 못했습니다. 파일은 계속 격리 상태입니다.'};
export function inspectionLabel(outcome){return typeof inspectionLabels[outcome]==='string'?inspectionLabels[outcome]:'검사 결과를 확인해 주세요.';}
export function validateCredentialUpload(file,type,policy){if(!file||file.size===0)return '파일을 선택해 주세요.';if(!policy.documentTypes.includes(type))return '증빙 유형을 선택해 주세요.';if(file.size>policy.maxBytes)return '허용 파일 용량을 초과했습니다.';return null;}

export function credentialUploadPolicyText(policy){
 if(!policy.workingAvailable)return '먼저 사전정보 작성본을 임시저장해 주세요.';
 if(!policy.uploadAvailable)return '파일 등록은 운영 정책이 확정되면 이용할 수 있습니다.';
 return `허용 형식: ${policy.formats.join(', ')} · 최대 ${policy.maxBytes.toLocaleString('ko-KR')}bytes${Number.isSafeInteger(policy.maxImagePixels)?` · 이미지 최대 ${policy.maxImagePixels.toLocaleString('ko-KR')}픽셀`:''}. 업로드 후 전체 검사 완료 전에는 사용할 수 없습니다.`;
}

export function registerCredentials(doc, dialog) {
  const root = doc.querySelector('[data-credential-manager]');
  if (!root) return () => {};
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
  const element = root.querySelector('[data-credential-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  let policy={uploadAvailable:false,archiveAvailable:false,inspectionAvailable:false,documentTypes:[],formats:[]};
  let busy=false,needsReload=false,uploadKey=null;
  const upload=root.querySelector('[data-credential-upload]'),feedback=root.querySelector('[data-credential-feedback]');
  const columns = [
    {accessorKey:'documentType',header:'유형'},{accessorKey:'documentVersion',header:'파일 버전'},
    {accessorKey:'filename',header:'파일명',enableSorting:false},{accessorKey:'byteSize',header:'용량'},
    {accessorKey:'scanStatus',header:'검사 상태'},{accessorKey:'createdAt',header:'등록 시각'},
    {id:'actions',header:'관리',enableSorting:false},
  ];
  const table = core.createTable({
    columns, data: [], state: {}, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => row.credentialId,
    manualSorting: true, manualFiltering: true, manualPagination: true,
    enableMultiSort: false, enableSortingRemoval: false, autoResetPageIndex: false,
  });
  let state = { ...table.initialState, sorting: [{ id: 'createdAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) },
    globalFilter: '', columnFilters: [] };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let controller;
  let debounce;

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
        if (cell.column.id === 'actions') {
          for(const [action,label,enabled] of [
            ['select',row.original.selected?'현재 선택':'현재 증빙으로 선택',!row.original.archived&&!row.original.selected&&policy.selectionAvailable&&policy.documentTypes.includes(row.original.documentType)],
            ['archive','보관 삭제',!row.original.archived&&policy.archiveAvailable],
            ['inspect','검사 요청',!row.original.archived&&row.original.scanStatus==='QUARANTINED'&&policy.inspectionAvailable],['history','검사 이력',true]]) {
            const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';button.textContent=label;
            button.dataset.credentialAction=action;button.dataset.credentialId=row.original.credentialId;button.disabled=busy||needsReload||!enabled;
            button.setAttribute('aria-label',`${row.original.filename} · ${label}`);td.append(button);
          }
          const link=doc.createElement('a');link.className='krds-btn small tertiary';link.textContent='전체 검사 이력';
          link.href=root.dataset.historyBase+'/versions/'+encodeURIComponent(row.original.credentialId)+'/inspections';
          link.setAttribute('aria-label',`${row.original.filename} · 전체 검사 이력`);td.append(link);
        } else if(cell.column.id==='filename'){
          const src=credentialThumbnailUrl(root.dataset.apiUrl,row.original);
          if(src){const img=doc.createElement('img');img.src=src;img.alt=`${row.original.filename} 섬네일`;img.loading='lazy';img.width=64;img.className='credential-thumbnail';img.addEventListener('error',()=>img.remove());td.append(img,doc.createElement('br'));}
          td.append(String(value));
        } else if(cell.column.id==='scanStatus')td.textContent=({QUARANTINED:'검사 미완료',REJECTED:'차단',CLEAN:'검사 완료'})[value]||'확인 필요';
        else if(cell.column.id==='createdAt')setCell(td,'time',value);
        else if(cell.column.id==='documentType')td.textContent=codeLabel('documentType',value);
        else if(cell.column.id==='byteSize'){setCell(td,'num',fileSize(value));td.title=value==null?'':`${Number(value).toLocaleString('ko-KR')} bytes`;}
        else td.textContent = value == null ? '-' : String(value);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다.' : '조회 조건에 맞는 결과가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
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
      status.textContent = `조회 결과 ${result.total.toLocaleString('ko-KR')}건입니다.`;
    } catch (error) {
      if (!active || sequence !== currentSequence || error.name === 'AbortError') return;
      failed = true;
      status.textContent = error.message === 'INPUT' ? '검색어·유형과 조회 조건을 확인해 주세요.'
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
      columnFilters: ['documentType', 'scanStatus', 'archive'].map(id => ({ id, value: form.elements[id].value })),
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
    } else if (event.target.name === 'documentType') {
      applyFilters();
    }
  }
  function change(event) {
    if (event.target.matches('select')) applyFilters();
  }
  function click(event) {
    if(event.target.closest('[data-file-picker]')&&!busy&&!needsReload&&policy.uploadAvailable){upload.elements.file.click();return;}
    if(event.target.closest('[data-file-clear]')&&!busy&&!needsReload){upload.elements.file.value='';uploadChange();return;}
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    const action=event.target.closest('[data-credential-action]');
    if(action&&!busy&&!needsReload)runAction(action.dataset.credentialAction,table.getRow(action.dataset.credentialId).original,action);
  }
  const actionAbort=new AbortController();let ownsDialog=false;
  async function ask(options){if(!active)return {};ownsDialog=true;try{return await dialog.fire(options);}finally{ownsDialog=false;}}
  async function request(url,options={}) {
    const headers={Accept:'application/json',...options.headers};
    if(options.method){const token=doc.querySelector('meta[name="csrf-token"]')?.content,name=doc.querySelector('meta[name="csrf-header"]')?.content;if(!token||!name)throw {message:'보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.'};headers[name]=token;}
    const response=await fetch(url,{credentials:'same-origin',cache:'no-store',...options,headers,signal:actionAbort.signal});
    if(!active)throw {name:'AbortError'};
    if(response.status===401){window.location.assign(root.dataset.loginUrl);throw {message:'다시 로그인해 주세요.'};}
    if(!response.ok)throw {status:response.status,message:response.status===403?'권한과 증빙 동의를 확인해 주세요.':response.status===409||response.status===412?'파일 정보가 변경되었습니다. 화면을 다시 불러와 주세요.':response.status===413?'파일 용량 또는 이미지 픽셀 한도를 초과했습니다.':response.status===429?'다른 파일을 검사 중입니다. 잠시 후 다시 요청해 주세요.':response.status===400?'유형·파일 형식·입력값을 확인해 주세요.':'증빙을 처리하지 못했습니다. 다시 확인해 주세요.'};
    return response.status===204?null:response.json();
  }
  async function loadPolicy(){
    const nextPolicy=await request(root.dataset.apiUrl+'/form-policy');if(!active)return;policy=nextPolicy;
    const selected=upload.elements.type.value;upload.elements.type.replaceChildren();
    const empty=doc.createElement('option');empty.value='';empty.textContent='유형 선택';upload.elements.type.append(empty);
    for(const type of policy.documentTypes){const option=doc.createElement('option');option.value=type;option.textContent=codeLabel('documentType',type);upload.elements.type.append(option);}
    upload.elements.type.value=selected;
    upload.elements.file.accept=policy.formats.map(format=>({PDF:'application/pdf',PNG:'image/png',JPEG:'image/jpeg'})[format]).join(',');
    root.querySelector('[data-upload-policy]').textContent=credentialUploadPolicyText(policy);
    uploadControls();render();
  }
  function uploadControls(){root.querySelector('[data-upload-fields]').disabled=busy||needsReload||!policy.uploadAvailable;root.querySelector('[data-upload-button]').disabled=busy||needsReload||!policy.uploadAvailable;}
  async function runAction(kind,row,trigger){
    if(busy||!active||needsReload)return;busy=true;uploadControls();render();let applied=false;
    try {
      if(kind==='history'){
        const history=await request(`${root.dataset.apiUrl}/versions/${row.credentialId}/inspections`);
        await ask({title:`최근 검사 이력 (총 ${history.total}건 중 최대 20건)`,text:history.items.length?history.items.map(item=>`${new Date(item.startedAt).toLocaleString('ko-KR')} · ${inspectionLabel(item.outcome)}`).join('\n'):'검사 이력이 없습니다.',customClass:{htmlContainer:'profile-snapshot',confirmButton:'krds-btn medium primary'}});return;
      }
      await loadPolicy();
      let file,selection;
      if(kind==='upload'){if(!policy.uploadAvailable)return;file=upload.elements.file.files[0];const problem=validateCredentialUpload(file,upload.elements.type.value,policy);if(problem){feedback.textContent=problem;return;}}
      else if(kind==='select'){if(!policy.selectionAvailable||!policy.documentTypes.includes(row.documentType)||row.archived||row.selected)return;selection=await request(`${root.dataset.apiUrl}/${encodeURIComponent(row.documentType)}/selection`);}
      else if(kind==='archive'&&(!policy.archiveAvailable||row.archived))return;
      else if(kind==='inspect'&&(!policy.inspectionAvailable||row.archived||row.scanStatus!=='QUARANTINED'))return;
      const title={upload:'새 증빙 버전을 업로드하시겠습니까?',select:'이 파일을 현재 증빙으로 선택하시겠습니까?',archive:'파일을 보관 삭제하시겠습니까?',inspect:'파일 검사를 요청하시겠습니까?'}[kind];
      if(!(await ask({title,text:kind==='upload'?file.name:row.filename,showCancelButton:true,confirmButtonText:kind==='inspect'?'검사 요청':'확인'}))?.isConfirmed||!active)return;
      let result;
      if(kind==='upload'){
        if(!uploadKey)uploadKey=crypto.randomUUID();
        result=await request(`${root.dataset.apiUrl}/${encodeURIComponent(upload.elements.type.value)}/versions`,{method:'POST',headers:{'Idempotency-Key':uploadKey},body:appendFileField(file)});
      }else if(kind==='select')result=await request(`${root.dataset.apiUrl}/${encodeURIComponent(row.documentType)}/selection`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({credentialId:row.credentialId,expectedRevision:selection.revision})});
      else if(kind==='archive')result=await request(`${root.dataset.apiUrl}/versions/${row.credentialId}`,{method:'DELETE',headers:{'If-Match':`"${row.revision}"`}});
      else result=await request(`${root.dataset.apiUrl}/versions/${row.credentialId}/inspections`,{method:'POST',headers:{'Content-Type':'application/json','Idempotency-Key':crypto.randomUUID()},body:JSON.stringify({expectedRevision:row.revision})});
      applied=true;
      if(kind==='upload'){upload.elements.file.value='';uploadChange();}
      await loadPolicy();applyFilters();feedback.textContent=kind==='inspect'?inspectionLabel(result.outcome):kind==='upload'?'새 증빙 버전을 등록했습니다. 검사 미완료 상태입니다.':kind==='select'?'현재 증빙을 선택했습니다.':'파일을 보관 삭제했습니다. 원본과 과거 제출 기록은 유지됩니다.';
    }catch(error){
      if(!active||error.name==='AbortError')return;
      if(kind!=='history'&&(applied||!error.status||error.status>=500||error.status===409||error.status===412))needsReload=true;
      if(error.status===403){upload.elements.file.value='';uploadChange();policy.uploadAvailable=false;needsReload=true;invalidate();}
      feedback.textContent=applied?'처리는 완료했으나 현재 정보를 불러오지 못했습니다. 화면을 다시 불러와 확인해 주세요.':error.message||'처리 결과를 확인하지 못했습니다. 화면을 다시 불러와 확인해 주세요.';
      try{await ask({icon:'error',title:'증빙 확인',text:feedback.textContent});}catch(_){ }
    }finally{busy=false;if(active){uploadControls();render();feedback.tabIndex=-1;feedback.focus();}}
  }
  function uploadSubmit(event){event.preventDefault();if(busy||needsReload)return;const problem=validateCredentialUpload(upload.elements.file.files[0],upload.elements.type.value,policy);if(problem){feedback.textContent=problem;return;}if(upload.reportValidity())runAction('upload',null,root.querySelector('[data-upload-button]'));}
  function uploadChange(){uploadKey=null;root.querySelector('[data-file-selected]').textContent=fileSelectedLabel(upload.elements.file.files[0]);}
  upload.addEventListener('submit',uploadSubmit);upload.addEventListener('change',uploadChange);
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
  loadPolicy().then(applyFilters).catch(error=>{if(active){status.textContent=error.message||'증빙 정책을 불러오지 못했습니다.';}});
  function cleanup() {
    active = false;
    actionAbort.abort();upload.elements.file.value='';uploadChange();upload.removeEventListener('submit',uploadSubmit);upload.removeEventListener('change',uploadChange);
    if(ownsDialog){const content=dialog.getHtmlContainer?.();if(content)content.textContent="";dialog.close?.();}
    sequence += 1;
    controller?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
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

/** Thumbnail URL for a CLEAN, unarchived PNG/JPEG row; apiUrl already carries the context path. Null for everything else (PDF, quarantined, rejected). */
export function credentialThumbnailUrl(apiUrl,row){
  if(!apiUrl||!row||row.archived||row.scanStatus!=='CLEAN'||!['image/png','image/jpeg'].includes(row.mediaType)||typeof row.credentialId!=='string')return null;
  return `${apiUrl}/versions/${encodeURIComponent(row.credentialId)}/content?variant=thumbnail`;
}
