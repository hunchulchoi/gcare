/** Caregiver search result cards (ICARE-19): view model and DOM builder. Only values the search API returns are shown; the raw member id is never visible text. */
import { fieldText, satisfactionText } from './caregiver-search.js';

const QUALIFICATION_BADGES = 3;
const FACTS = [['활동 지역', 'regionCodes'], ['돌봄 유형', 'careTypes'], ['희망 시급', 'desiredHourlyRate'], ['활동 가능 시간', 'activityTime']];

function present(value) {
  return !(value == null || value === '' || (Array.isArray(value) && !value.length));
}

/** Plain data for one card: label, avatar initial, badges, labelled facts and the rating text (null when the API gave none). */
export function cardModel(item) {
  const label = typeof item.displayLabel === 'string' && item.displayLabel ? item.displayLabel : '돌보미';
  const fields = item.fields || {};
  const validUntil = item.approval?.validUntil;
  const badges = [{ text: validUntil ? `승인 ${validUntil}까지` : '승인', tone: 'bg-light-success' }];
  const qualifications = Array.isArray(fields.qualifications) ? fields.qualifications.filter(value => typeof value === 'string' && value) : [];
  for (const value of qualifications.slice(0, QUALIFICATION_BADGES)) badges.push({ text: value, tone: 'bg-light-information' });
  if (qualifications.length > QUALIFICATION_BADGES) badges.push({ text: `자격 +${qualifications.length - QUALIFICATION_BADGES}`, tone: 'bg-light-gray' });
  if (item.availability === 'DECLARED') badges.push({ text: '가능 일정 등록', tone: 'bg-light-success' });
  if (item.alreadyRequested === true) badges.push({ text: '요청함', tone: 'bg-light-information' });
  const facts = [];
  for (const [name, key] of FACTS) if (present(fields[key])) facts.push({ label: name, value: fieldText(key, fields[key]) });
  const rating = item.satisfaction ? satisfactionText(item.satisfaction) : null;
  return {
    label, initial: Array.from(label)[0], badges, facts, rating: rating && rating !== '-' ? rating : null,
    introduction: typeof fields.selfIntroduction === 'string' && fields.selfIntroduction ? fields.selfIntroduction : null,
  };
}

function make(doc, tag, className, text) {
  const node = doc.createElement(tag);
  if (className) node.className = className;
  if (text != null) node.textContent = text;
  return node;
}

/**
 * One list item. Everything is built from text nodes. Actions keep the data-action/data-id contract of the search page
 * (detail, request, favorite); `favoriteButton(id, size)` is supplied by the page because it owns the favorite state.
 */
export function buildCard(doc, item, { busy, favoriteButton }) {
  const model = cardModel(item);
  const card = make(doc, 'li', 'caregiver-card');
  card.dataset.caregiverId = item.caregiverId;
  const head = make(doc, 'div', 'caregiver-card-head');
  const avatar = make(doc, 'span', 'caregiver-avatar', model.initial);
  avatar.setAttribute('aria-hidden', 'true');
  const titles = make(doc, 'div', 'caregiver-card-titles');
  titles.append(make(doc, 'h3', 'caregiver-card-title', model.label));
  if (model.rating) titles.append(make(doc, 'p', 'caregiver-card-rating', `만족도 ${model.rating}`));
  head.append(avatar, titles);
  const badges = make(doc, 'div', 'caregiver-card-badges');
  for (const badge of model.badges) badges.append(make(doc, 'span', `krds-badge ${badge.tone}`, badge.text));
  const facts = make(doc, 'dl', 'caregiver-card-facts');
  for (const fact of model.facts) {
    facts.append(make(doc, 'dt', null, fact.label), make(doc, 'dd', null, fact.value));
  }
  const actions = make(doc, 'div', 'caregiver-card-actions');
  for (const [action, text, style] of [['request', '매칭 요청', 'primary'], ['detail', '프로필 보기', 'tertiary']]) {
    const button = make(doc, 'button', `krds-btn small ${style}`, text);
    button.type = 'button';
    button.dataset.action = action;
    button.dataset.id = item.caregiverId;
    button.setAttribute('aria-label', `${model.label} ${text}`);
    button.disabled = busy === true;
    actions.append(button);
  }
  actions.append(favoriteButton(item.caregiverId, 'small'));
  card.append(head, badges);
  if (model.introduction) card.append(make(doc, 'p', 'caregiver-card-intro', model.introduction));
  card.append(facts, actions);
  return card;
}
