import test from 'node:test';
import assert from 'node:assert/strict';
import { cardModel, buildCard } from '../src/main/frontend/caregiver-cards.js';

const item = (over = {}) => ({
  caregiverId: 'demo-cg-09', displayLabel: '김○○ 돌보미', publishedAt: 1,
  fields: { regionCodes: ['SEOUL-GN', 'SEOUL-SC'], careTypes: ['AFTER_SCHOOL'], qualifications: ['보육교사', '간호사', '응급처치', '요양보호사'],
    desiredHourlyRate: 15000, activityTime: '평일 오후', selfIntroduction: '아이와 함께 즐겁게 지냅니다.' },
  approval: { validUntil: '2027-01-31' }, availability: 'DECLARED', favorite: false,
  satisfaction: { average: 4.3, count: 12, insufficient: false }, ...over,
});

test('card model uses the display label and never the raw member id', () => {
  const model = cardModel(item());
  assert.equal(model.label, '김○○ 돌보미');
  assert.equal(model.initial, '김');
  assert.doesNotMatch(JSON.stringify(model), /demo-cg-09/);
  assert.equal(cardModel(item({ displayLabel: undefined })).label, '돌보미');
});

test('card model lists approval and qualification badges, region, types, rate, period and rating from the API only', () => {
  const model = cardModel(item({ availability: 'NOT_REQUESTED' }));
  assert.deepEqual(model.badges.slice(0, 2), [{ text: '승인 2027-01-31까지', tone: 'bg-light-success' }, { text: '보육교사', tone: 'bg-light-information' }]);
  assert.equal(model.badges.length, 5, 'approval, three qualifications and a "+1" overflow badge');
  assert.deepEqual(model.badges.at(-1), { text: '자격 +1', tone: 'bg-light-gray' });
  const facts = Object.fromEntries(model.facts.map(fact => [fact.label, fact.value]));
  assert.equal(facts['활동 지역'], '서울 강남구, 서울 서초구');
  assert.equal(facts['돌봄 유형'], '방과후 돌봄');
  assert.equal(facts['희망 시급'], '15,000원');
  assert.equal(facts['활동 가능 시간'], '평일 오후');
  assert.equal(model.rating, '평균 4.3 (12건)');
});

test('fields the API does not return are omitted instead of faked', () => {
  const model = cardModel(item({ fields: { regionCodes: ['SEOUL-GN'] }, satisfaction: undefined, approval: { validUntil: null }, availability: 'NOT_REQUESTED' }));
  assert.deepEqual(model.facts.map(fact => fact.label), ['활동 지역']);
  assert.equal(model.rating, null);
  assert.equal(model.badges[0].text, '승인');
  assert.equal(model.badges.length, 1);
});

test('availability and the already-requested mark appear as badges only when the API says so', () => {
  assert.ok(cardModel(item({ availability: 'DECLARED' })).badges.some(badge => badge.text === '가능 일정 등록'));
  assert.ok(!cardModel(item({ availability: 'NOT_REQUESTED' })).badges.some(badge => /일정/.test(badge.text)));
  assert.ok(cardModel(item({ alreadyRequested: true })).badges.some(badge => badge.text === '요청함'));
});

function fake() {
  const make = tag => ({ tag, children: [], attrs: {}, dataset: {}, className: '', textContent: '', disabled: false,
    append(...items) { this.children.push(...items); }, setAttribute(name, value) { this.attrs[name] = value; } });
  return { createElement: make };
}
const walk = (node, list = []) => { list.push(node); node.children.forEach(child => walk(child, list)); return list; };

test('card markup has a decorative avatar, a heading with the label and the unchanged request, detail and favorite actions', () => {
  const doc = fake();
  const favorite = () => { const button = doc.createElement('button'); button.dataset.action = 'favorite'; button.dataset.id = 'demo-cg-09'; return button; };
  const card = buildCard(doc, item(), { busy: false, favoriteButton: favorite });
  const nodes = walk(card);
  assert.equal(card.tag, 'li');
  assert.equal(card.dataset.caregiverId, 'demo-cg-09');
  assert.equal(nodes.find(n => n.className === 'caregiver-avatar').attrs['aria-hidden'], 'true');
  assert.equal(nodes.find(n => n.className === 'caregiver-avatar').textContent, '김');
  assert.equal(nodes.find(n => n.tag === 'h3').textContent, '김○○ 돌보미');
  const actions = nodes.filter(n => n.tag === 'button').map(n => `${n.dataset.action}:${n.dataset.id}`);
  assert.deepEqual(actions.sort(), ['detail:demo-cg-09', 'favorite:demo-cg-09', 'request:demo-cg-09']);
  const visible = nodes.map(n => `${n.textContent}${n.attrs['aria-label'] || ''}`).join(' ');
  assert.doesNotMatch(visible, /demo-cg-09/, 'the raw id stays in data attributes only');
  assert.ok(nodes.filter(n => n.tag === 'button' && n.dataset.action !== 'favorite').every(n => /김○○ 돌보미/.test(n.attrs['aria-label'])));
});

test('busy cards disable the actions they build', () => {
  const doc = fake();
  const card = buildCard(doc, item(), { busy: true, favoriteButton: () => doc.createElement('button') });
  assert.ok(walk(card).filter(n => n.tag === 'button' && n.dataset.action).every(n => n.disabled === true));
});
