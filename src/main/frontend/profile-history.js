import { setCell, fileSize } from './table-cell.js';
import { emptyStateNode } from './empty-state.js';
import { profileSnapshotText } from './caregiver-profile.js';
import {templateSnapshotText,templateChannelLabel} from './notification-templates.js';
import {businessKeyText} from './status-labels.js';

/** Day after a YYYY-MM-DD date; the server treats the end date as exclusive, so sending the next day makes it inclusive. */
export function nextDay(value) {
  const d = new Date(`${value}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + 1);
  return d.toISOString().slice(0, 10);
}

export function adminSubmissionSnapshotText(detail) {
  const files=(detail.credentials || []).map(file => {
    const scan={QUARANTINED:'검사 미완료',REJECTED:'차단',CLEAN:'검사 완료'}[file.scanStatus] || '검사 상태 확인 필요';
    return `${file.documentType} · 파일 버전 ${file.documentVersion} · ${file.filename} · ${fileSize(file.byteSize)} · ${scan}${file.archivedAt?' · 보관 삭제됨':''}`;
  });
  return `회원 ID: ${detail.memberId}\n제출 ID: ${detail.submissionId}\n제출 기준 버전: ${detail.policyVersion}\n제출 당시 사본입니다. 심사 결과는 별도 이력에서 확인합니다.\n\n${profileSnapshotText(detail)}\n\n제출에 연결된 증빙\n${files.length?files.join('\n'):'연결된 증빙이 없습니다.'}`;
}
export function decisionLabel(value) {
  const labels={APPROVE:'항목 승인',SUPPLEMENT:'보완',REJECT:'반려'};return typeof labels[value]==='string'?labels[value]:'판단 확인 필요';
}
export function decisionSnapshotText(d) {
  return `결정 ID: ${d.decisionId}\n제출 ID: ${d.submissionId}\n기준: ${d.categoryCode} · ${d.categoryName}\n기준 사본: ${d.categoryPublicationId}\n증빙 ID: ${d.credentialId||'사전정보 항목'}\n항목 내 결정 번호: ${d.decisionNo}\n직전 결정: ${d.previousDecisionId||'없음'}\n판단: ${decisionLabel(d.result)}\n사유: ${d.reason}\n심사자 ID: ${d.reviewerMemberId}\n심사 정책: ${d.policyVersion}\n승인 기간: ${d.validFrom?`${d.validFrom} ~ ${d.validTo}`:'설정 없음'}\n결정 시각: ${new Date(d.decidedAt).toLocaleString('ko-KR')}\n\n항목별 기록이며 회원 승인·공개 자격 확정과 구분합니다.`;
}
export function caregiverDecisionSnapshotText(d){return `${d.current===true?'최신 항목 판단':d.current===false?'과거 항목 판단':'현재 여부 확인 필요'}\n기준: ${d.categoryCode} · ${d.categoryName}\n제출 ID: ${d.submissionId}\n결정 ID: ${d.decisionId}\n대상: ${d.credentialId?`${d.documentType} · 버전 ${d.documentVersion} · ${d.credentialId}`:'사전정보 항목'}\n판단: ${decisionLabel(d.result)}\n승인 기간 기록: ${d.validFrom?`${d.validFrom} ~ ${d.validTo}`:'기간 기록 없음'}\n결정 시각: ${new Date(d.decidedAt).toLocaleString('ko-KR')}\n\n사유 공개 정책은 확인 중입니다.\n항목 판단이며 회원 승인·공개 자격 확정과 구분합니다.`;}
const EVENT_KINDS={REVIEW_ITEM_DECIDED:'항목 심사 변경',MATCH_REQUESTED:'돌봄 신청 도착',MATCH_APPROVED:'돌보미 수락',MATCH_DECLINED:'돌보미 거절',MATCH_CONFIRMED:'매칭 확정',MATCH_ADMIN_CANCELLED:'관리자 매칭 취소',MATCH_CONFIRM_REMINDER:'매칭 확정 안내',MATCH_AUTO_CANCELLED:'매칭 자동 취소',MATCH_CONFIRMED_CANCELLED:'확정 매칭 취소',REVIEW_EXPIRY_NOTICE:'승인 만료 안내',ACTIVITY_REPORT_REMINDER:'실적 입력 안내',SATISFACTION_REVIEW_REMINDER:'후기 작성 안내',VOUCHER_CLAIM_APPROVED:'바우처 청구 승인',VOUCHER_CLAIM_REJECTED:'바우처 청구 반려',VOUCHER_CLAIM_PAID:'바우처 지급 완료'};
export const eventKindLabel=kind=>Object.prototype.hasOwnProperty.call(EVENT_KINDS,kind)?EVENT_KINDS[kind]:'종류 확인 필요';
export function notificationEventSnapshotText(d){return `이벤트 ID: ${d.eventId}\n종류: ${eventKindLabel(d.eventKind)}\n업무 키: ${businessKeyText(d.businessSendKey)}\n원본 결정 ID: ${d.businessEventId}\n제출 ID: ${d.submissionId}\n대상 회원 ID: ${d.recipientMemberId}\n기록 시각: ${new Date(d.createdAt).toLocaleString('ko-KR')}\n\n업무 변경 기록이며 실제 발송 성공을 의미하지 않습니다.\n실제 연락처·업체 발송·재시도는 운영 정책이 확정되면 적용됩니다.`;}

export function registerProfileHistory(doc, dialog) {
  const root = doc.querySelector('[data-profile-history]');
  if (!root) return () => {};
  const admin=root.hasAttribute('data-admin-profile-history');
  const decisions=root.hasAttribute('data-review-decision-history');
  const notifications=root.hasAttribute('data-notification-events');
  const templates=root.hasAttribute('data-notification-templates'),templateHistory=root.hasAttribute('data-notification-template-history');
  const protectedRows=decisions||notifications||templates;
  const ownerResults=root.hasAttribute('data-caregiver-review-results');
  const filterIds=templates?['channel','status']:notifications?['eventKind','recipientMemberId']:ownerResults?['view','result','categoryCode']:decisions?['result','categoryCode']:admin?['memberId','policyVersion','submittedFrom','submittedBefore']:['policyVersion','sourceRevision'];
  const status = root.querySelector('[data-table-status]');
  if(protectedRows)status.tabIndex=-1;
  const retry = root.querySelector('[data-table-retry]');
  const core = window.TableCore;
  if (!core?.createTable || !core?.getCoreRowModel) {
    status.textContent = '조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    retry.disabled = false;
    const reload = () => window.location.reload();
    retry.addEventListener('click', reload);
    return () => retry.removeEventListener('click', reload);
  }
  if(protectedRows)root.dataset.reviewBlocked='false';
  const form = root.querySelector('[data-table-filters]');
  const element = root.querySelector('[data-submission-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const columns = templates?templateHistory?[
    {accessorKey:'sourceRevision',header:'변경 버전'},{accessorKey:'name',header:'당시 이름',enableSorting:false},
    {accessorKey:'channel',header:'채널',enableSorting:false},{accessorKey:'status',header:'보관 상태',enableSorting:false},
    {accessorKey:'action',header:'행위'},{accessorKey:'actorMemberId',header:'변경 관리자',enableSorting:false},
    {accessorKey:'changedAt',header:'변경 시각'},{id:'detail',header:'불변 사본',enableSorting:false},
  ]:[
    {accessorKey:'templateCode',header:'코드'},{accessorKey:'templateVersion',header:'버전'},{accessorKey:'name',header:'이름'},
    {accessorKey:'channel',header:'채널'},{accessorKey:'status',header:'보관 상태',enableSorting:false},
    {accessorKey:'revision',header:'변경 버전',enableSorting:false},{accessorKey:'updatedAt',header:'수정 시각'},
    {id:'detail',header:'관리',enableSorting:false},
  ]:notifications?[
    {accessorKey:'eventId',header:'이벤트 ID'},{accessorKey:'eventKind',header:'종류',enableSorting:false},
    {accessorKey:'businessSendKey',header:'업무 키',enableSorting:false},{accessorKey:'recipientMemberId',header:'대상 회원 ID'},
    {accessorKey:'createdAt',header:'기록 시각'},{id:'detail',header:'추적',enableSorting:false},
  ]:decisions?[
    {accessorKey:'decisionNo',header:'항목 내 결정 번호'},{accessorKey:'categoryCode',header:'기준 코드',enableSorting:false},
    {accessorKey:'categoryName',header:'당시 기준 이름',enableSorting:false},{accessorKey:'credentialId',header:'증빙 ID',enableSorting:false},
    {accessorKey:'result',header:'판단'},{accessorKey:'reviewerMemberId',header:'심사자 ID'},
    {accessorKey:'validFrom',header:'승인 시작일',enableSorting:false},{accessorKey:'validTo',header:'승인 종료일',enableSorting:false},
    {accessorKey:'decidedAt',header:'결정 시각'},{id:'detail',header:'결정 사본',enableSorting:false},
  ]:[
    { accessorKey:'submissionNo', header:'제출 번호' },
    { accessorKey:'sourceRevision', header:'작성본 버전' },
    { accessorKey:'policyVersion', header:'제출 기준 버전' },
    { accessorKey:'submittedAt', header:'제출 시각' },
    { id:'detail', header:'제출 사본', enableSorting:false },
  ];
  if(admin)columns.unshift({accessorKey:'memberId',header:'회원 ID'});
  if(ownerResults){columns.splice(columns.findIndex(column=>column.accessorKey==='reviewerMemberId'),1);columns.find(column=>column.accessorKey==='credentialId').header='대상 증빙';columns.find(column=>column.id==='detail').header='항목 결과';}
  const table = core.createTable({
    columns, data: [], state: {}, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => templates?templateHistory?row.snapshotId:row.templateId:notifications?row.eventId:decisions?row.decisionId:row.submissionId,
    manualSorting: true, manualFiltering: true, manualPagination: true,
    enableMultiSort: false, enableSortingRemoval: false, autoResetPageIndex: false,
  });
  let state = { ...table.initialState, sorting: [{ id: templates?templateHistory?'sourceRevision':'templateCode':notifications?'createdAt':decisions?'decidedAt':admin?'submittedAt':'submissionNo', desc:!(templates&&!templateHistory) }],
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
        if(cell.column.id==='detail'&&templates){
          const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';
          if(templateHistory){button.textContent='사본 확인';button.dataset.templateSnapshotId=row.original.snapshotId;button.setAttribute('aria-label',`변경 버전 ${row.original.sourceRevision} 사본 확인`);}
          else {button.textContent=row.original.status==='DRAFT'?'확인·수정':'확인';button.dataset.templateCode=row.original.templateCode;button.dataset.templateVersion=row.original.templateVersion;button.setAttribute('aria-label',`${row.original.templateCode} 버전 ${row.original.templateVersion} ${button.textContent}`);}
          td.append(button);
          if(!templateHistory){const link=doc.createElement('a');link.href=`${root.dataset.historyBaseUrl}/${encodeURIComponent(row.original.templateCode)}/versions/${row.original.templateVersion}/history`;link.textContent='변경 사본';link.className='krds-btn small tertiary';td.append(link);}
        } else if (cell.column.id === 'detail') {
          const button=doc.createElement('button');button.type='button';button.className='krds-btn small tertiary';
          button.textContent=notifications?'이벤트 확인':decisions?'사유·사본 확인':'사본 확인';if(notifications)button.dataset.notificationId=row.original.eventId;else if(decisions)button.dataset.decisionId=row.original.decisionId;else button.dataset.submissionId=row.original.submissionId;
          button.setAttribute('aria-label',notifications?`${row.original.eventId} 이벤트 확인`:decisions?`${row.original.categoryCode} 결정 ${row.original.decisionNo} 사유·사본 확인`:`제출 ${row.original.submissionNo} 사본 확인`);td.append(button);
          if(notifications){const link=doc.createElement('a');link.href=`${root.dataset.reviewBaseUrl}/${encodeURIComponent(row.original.submissionId)}/review`;link.textContent='원본 심사';link.className='krds-btn small tertiary';td.append(link);}
          if(admin&&root.dataset.reviewBaseUrl){const link=doc.createElement('a');link.href=`${root.dataset.reviewBaseUrl}/${encodeURIComponent(row.original.submissionId)}/review`;link.textContent='항목별 심사';link.className='krds-btn small tertiary';td.append(link);}
          if(!decisions&&root.dataset.resultsBaseUrl){const link=doc.createElement('a');link.href=`${root.dataset.resultsBaseUrl}/${encodeURIComponent(row.original.submissionId)}/review-results`;link.textContent='항목 결과';link.className='krds-btn small tertiary';td.append(link);}
          if(ownerResults&&state.columnFilters.some(filter=>filter.id==='view'&&filter.value==='CURRENT')&&['SUPPLEMENT','REJECT'].includes(row.original.result)) {
            const link=doc.createElement('a');link.href=row.original.targetKind==='CREDENTIAL'?root.dataset.credentialsUrl:root.dataset.profileUrl;
            link.textContent=row.original.targetKind==='CREDENTIAL'?'증빙 확인·수정':'작성본 수정';link.className='krds-btn small tertiary';td.append(link);
          }
        } else if (['submittedAt','decidedAt','createdAt','changedAt','updatedAt'].includes(cell.column.id)) setCell(td,'time',value);
        else if(templates&&cell.column.id==='channel')td.textContent=templateChannelLabel(value);
        else if(templates&&cell.column.id==='status')td.textContent=value==='DRAFT'?'작성본':value==='ARCHIVED'?'보관':'상태 확인 필요';
        else if(templates&&cell.column.id==='action')td.textContent=value==='CREATED'?'생성':value==='UPDATED'?'수정':value==='ARCHIVED'?'보관':'행위 확인 필요';
        else if(notifications&&cell.column.id==='eventKind')td.textContent=eventKindLabel(value);
        else if(notifications&&cell.column.id==='businessSendKey')td.textContent=businessKeyText(value);
        else if(decisions&&cell.column.id==='result')td.textContent=decisionLabel(value);
        else if(ownerResults&&cell.column.id==='credentialId')td.textContent=value?`${row.original.documentType} · 버전 ${row.original.documentVersion}`:'사전정보';
        else if(/Id$/.test(cell.column.id))setCell(td,'id',value);
        else td.textContent = value == null ? '-' : String(value);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      if (templates && !templateHistory && !loading && !failed && !state.globalFilter && !state.columnFilters.some(filter => filter.value)) {
        td.append(emptyStateNode(doc, { icon: 'list', message: '등록된 템플릿 작성본이 없습니다.', actionLabel: '새 작성본', actionAttribute: 'data-template-new' }));
      } else td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다.' : '조회 조건에 맞는 결과가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    previous.disabled = loading || failed || !table.getCanPreviousPage();
    next.disabled = loading || failed || !table.getCanNextPage();
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요'
      : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
    // Lets an editor dialog highlight the saved row once the refreshed list is on screen.
    if (!loading) root.dispatchEvent?.(new Event('table:rendered'));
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
    if (!active||root.dataset.reviewBlocked==='true') return;
    invalidate();
    const currentSequence = sequence;
    controller = new AbortController();
    const params = new URLSearchParams({ q: state.globalFilter || '', page: String(state.pagination.pageIndex),
      size: String(state.pagination.pageSize), sort: `${state.sorting[0].id},${state.sorting[0].desc ? 'desc' : 'asc'}` });
    for (const filter of state.columnFilters) if (filter.value) params.set(filter.id, filter.id === 'submittedBefore' ? nextDay(filter.value) : filter.value);
    const endpoint = root.dataset.apiUrl;
    try {
      const response = await fetch(`${endpoint}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== currentSequence) return;
      if (response.status === 401) {
        if(protectedRows)root.dispatchEvent(new Event('review:accesslost'));
        window.location.assign(root.dataset.loginUrl);
        throw new Error('LOGIN');
      }
      if(response.status===403&&protectedRows)root.dispatchEvent(new Event('review:accesslost'));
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
      status.textContent = error.message === 'INPUT' ? '검색어와 필터·정렬·페이지 조건을 확인해 주세요.'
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
    } else if (filterIds.includes(event.target.name)) {
      applyFilters();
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
    const edit=event.target.closest('[data-template-code]');
    if(edit&&root.dataset.templateBusy!=='true'&&root.dataset.templateBlocked!=='true'&&root.dataset.reviewBlocked!=='true')root.dispatchEvent(new CustomEvent('template:edit',{detail:{code:edit.dataset.templateCode,version:Number(edit.dataset.templateVersion),trigger:edit}}));
    const detail=event.target.closest('[data-submission-id],[data-decision-id],[data-notification-id],[data-template-snapshot-id]');
    if(detail&&root.dataset.reviewBusy!=='true'&&root.dataset.reviewBlocked!=='true') showDetail(templateHistory?detail.dataset.templateSnapshotId:notifications?detail.dataset.notificationId:decisions?detail.dataset.decisionId:detail.dataset.submissionId,detail);
  }
  let detailController, detailSequence=0, ownsDialog=false, detailBusy=false;
  async function showDetail(id,trigger) {
    if(detailBusy||!active)return;
    detailBusy=true;
    if(protectedRows)root.dataset.reviewDialog='true';
    const current=++detailSequence;detailController?.abort();detailController=new AbortController();trigger.disabled=true;
    try {
      const response=await fetch(`${root.dataset.apiUrl}/${encodeURIComponent(id)}`,{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'},signal:detailController.signal});
      if(!active||current!==detailSequence)return;
      if((response.status===401||response.status===403)&&protectedRows)root.dispatchEvent(new Event('review:accesslost'));
      if(response.status===401){window.location.assign(root.dataset.loginUrl);return;}
      if(!response.ok)throw new Error('DETAIL');
      const detail=await response.json();if(!active||current!==detailSequence)return;
      ownsDialog=true;
      await dialog.fire({title:templateHistory?'작성본 변경 사본':notifications?'발송 업무 이벤트':ownerResults?'본인 항목 결과':decisions?'항목별 결정 사본':`제출 사본 ${detail.submissionNo}`,text:templateHistory?templateSnapshotText(detail):notifications?notificationEventSnapshotText(detail):ownerResults?caregiverDecisionSnapshotText(detail):decisions?decisionSnapshotText(detail):admin?adminSubmissionSnapshotText(detail):profileSnapshotText(detail),returnFocus:false,
        customClass:{htmlContainer:'profile-snapshot',confirmButton:'krds-btn medium primary',cancelButton:'krds-btn medium secondary'}});
    } catch(error) {
      if(active&&current===detailSequence&&error.name!=='AbortError')status.textContent=notifications?'이벤트를 불러오지 못했습니다. 권한을 확인하고 다시 시도해 주세요.':'제출 사본을 불러오지 못했습니다. 권한·동의를 확인하고 다시 시도해 주세요.';
    } finally {
      detailBusy=false;
      if(protectedRows)root.dataset.reviewDialog='false';
      if(current===detailSequence)ownsDialog=false;
      if(active&&trigger.isConnected&&root.dataset.reviewBlocked!=='true'){trigger.disabled=false;trigger.focus();}
      else if(active&&protectedRows)(root.querySelector('[data-review-feedback],[data-template-feedback]')||status).focus();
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
  for(const control of form.querySelectorAll('input,select'))control.disabled=false;
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  function accessLost() {
    if(!protectedRows)return;root.dataset.reviewBlocked='true';sequence++;controller?.abort();loading=false;failed=true;
    if(ownsDialog){dialog.getHtmlContainer?.()?.replaceChildren();dialog.close?.();}
    table.setOptions(options=>({...options,data:[],rowCount:0}));render();
    for(const control of form.querySelectorAll('input,select,button'))control.disabled=true;
    for(const control of element.querySelectorAll('button'))control.disabled=true;
    status.textContent='조회 권한이 변경되었습니다. 화면을 다시 불러와 주세요.';
  }
  root.addEventListener('review:accesslost',accessLost);
  applyFilters();
  function cleanup() {
    active = false;
    detailSequence++; detailController?.abort();
    if(ownsDialog){const content=dialog.getHtmlContainer?.();if(content)content.textContent="";dialog.close?.();}
    sequence += 1;
    controller?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    root.removeEventListener('review:accesslost',accessLost);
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
