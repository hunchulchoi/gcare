import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const templates = new URL('../src/main/webapp/WEB-INF/templates/', import.meta.url);
const read = file => readFileSync(new URL(file, templates), 'utf8');

const fakeDoc = () => {
  const make = (tag, ns) => {
    const attrs = {};
    const node = { tag, ns, className: '', textContent: '', children: [], attrs,
      setAttribute: (k, v) => { attrs[k] = String(v); }, getAttribute: k => attrs[k] ?? null,
      append(...items) { node.children.push(...items); } };
    return node;
  };
  return { createElement: tag => make(tag), createElementNS: (ns, tag) => make(tag, ns) };
};
const find = (node, predicate) => (predicate(node) ? [node] : []).concat(...node.children.map(child => find(child, predicate)));

test('emptyStateNode builds a decorative illustration, one sentence and an optional action link', async () => {
  const { emptyStateNode } = await import('../src/main/frontend/empty-state.js');
  const doc = fakeDoc();
  const node = emptyStateNode(doc, { icon: 'child', message: '등록된 아이정보가 없습니다.', actionLabel: '아이정보 등록', actionHref: '/user/children' });
  assert.equal(node.className, 'empty-state');
  const art = find(node, n => n.className === 'empty-state-art')[0];
  assert.equal(art.getAttribute('aria-hidden'), 'true');
  assert.ok(find(art, n => n.tag === 'svg').length >= 2, 'a background blob and an icon');
  assert.equal(find(node, n => n.className === 'empty-state-message')[0].textContent, '등록된 아이정보가 없습니다.');
  const action = find(node, n => n.tag === 'a')[0];
  assert.equal(action.textContent, '아이정보 등록'); assert.equal(action.getAttribute('href'), '/user/children');
  assert.match(action.className, /krds-btn/);
});

test('emptyStateNode without an action renders no link, and an unknown icon falls back to a generic one', async () => {
  const { emptyStateNode } = await import('../src/main/frontend/empty-state.js');
  const node = emptyStateNode(fakeDoc(), { icon: 'no-such-icon', message: '표시할 내용이 없습니다.' });
  assert.equal(find(node, n => n.tag === 'a').length, 0);
  assert.ok(find(node, n => n.tag === 'path' || n.tag === 'rect').length > 0);
});

test('emptyStateNode keeps working on a document without SVG support and never uses innerHTML', async () => {
  const { emptyStateNode } = await import('../src/main/frontend/empty-state.js');
  const doc = fakeDoc(); delete doc.createElementNS;
  const node = emptyStateNode(doc, { icon: 'list', message: '비어 있습니다.' });
  assert.equal(find(node, n => n.className === 'empty-state-message')[0].textContent, '비어 있습니다.');
  assert.doesNotMatch(readFileSync(new URL('../src/main/frontend/empty-state.js', import.meta.url), 'utf8'), /innerHTML|insertAdjacentHTML/);
});

test('fragments.html defines emptyState(icon, message, actionLabel, actionHref) with a decorative inline SVG and no inline style', () => {
  const html = read('fragments.html');
  const fragment = html.match(/<div th:fragment="emptyState\(icon,message,actionLabel,actionHref\)"[\s\S]*?\n<\/div>/)?.[0] ?? '';
  assert.match(fragment, /class="empty-state"/);
  assert.match(fragment, /class="empty-state-art"[^>]*aria-hidden="true"/);
  assert.match(fragment, /<svg class="empty-state-blob"/);
  assert.match(fragment, /th:text="\$\{message\}"/);
  assert.match(fragment, /th:if="\$\{actionLabel != null and actionHref != null\}"/);
  assert.doesNotMatch(fragment, /style="|fill="#|stroke="#/);
});

test('children and care demand lists use the empty state for the server-rendered empty list', () => {
  assert.match(read('children.html'), /<li th:if="\$\{#lists\.isEmpty\(children\)\}"[^>]*>\s*<div th:replace="fragments :: emptyState\('child'/);
  assert.match(read('care-demands.html'), /<li th:if="\$\{#lists\.isEmpty\(demandCards\)\}"[^>]*>\s*<div th:replace="fragments :: emptyState\('demand'/);
  assert.match(read('workspace.html'), /fragments :: emptyState\(/);
});

test('record-form renders its empty list with the shared helper', () => {
  const source = readFileSync(new URL('../src/main/frontend/record-form.js', import.meta.url), 'utf8');
  assert.match(source, /import \{ emptyStateNode \} from '\.\/empty-state\.js'/);
  assert.match(source, /emptyStateNode\(doc/);
});

test('emptyStateNode renders an action button carrying a data attribute when actionAttribute is given (ICARE-64)', async () => {
  const { emptyStateNode } = await import('../src/main/frontend/empty-state.js');
  const node = emptyStateNode(fakeDoc(), { icon: 'list', message: '등록된 템플릿 작성본이 없습니다.', actionLabel: '새 작성본', actionAttribute: 'data-template-new' });
  const button = find(node, n => n.tag === 'button')[0];
  assert.equal(button.textContent, '새 작성본');
  assert.equal(button.attrs.type, 'button');
  assert.equal(button.attrs['data-template-new'], '');
  assert.equal(find(node, n => n.tag === 'a').length, 0);
});

test('unfiltered empty template and category lists show the empty state with the create action (ICARE-64)', () => {
  const src = file => readFileSync(new URL('../src/main/frontend/' + file, import.meta.url), 'utf8');
  const history = src('profile-history.js'), categories = src('review-categories.js');
  assert.match(history, /emptyStateNode/);
  assert.match(history, /등록된 템플릿 작성본이 없습니다\./);
  assert.match(history, /actionAttribute: 'data-template-new'/);
  assert.match(categories, /emptyStateNode/);
  assert.match(categories, /등록된 (심사 카테고리 초안|지원 분류)가 없습니다\./);
  assert.match(categories, /actionAttribute: 'data-category-new'/);
});
