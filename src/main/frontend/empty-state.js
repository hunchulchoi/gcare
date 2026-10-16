/**
 * Empty state for client-rendered lists. Server pages use the Thymeleaf fragment
 * `fragments :: emptyState(icon, message, actionLabel, actionHref)`; both build the same markup and share the
 * .empty-state rules in site.css. The illustration is decorative (aria-hidden); the message carries the meaning.
 *
 *   emptyStateNode(document, { icon: 'child', message: '등록된 아이정보가 없습니다.', actionLabel: '아이정보 등록', actionHref: '/user/children' })
 *
 * icon is one of child, demand, search, list (same names as the icons fragment); unknown names fall back to list.
 * actionLabel and actionHref are optional and only render together.
 */
const SVG_NS = 'http://www.w3.org/2000/svg';

const ICONS = {
  child: [['circle', { cx: 9, cy: 8, r: 3.5 }], ['path', { d: 'M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6' }], ['path', { d: 'M18 8v6M15 11h6' }]],
  demand: [['rect', { x: 4, y: 4, width: 16, height: 16, rx: 2 }], ['path', { d: 'M12 8v8M8 12h8' }]],
  search: [['circle', { cx: 11, cy: 11, r: 6.5 }], ['path', { d: 'm20 20-4.2-4.2' }]],
  list: [['rect', { x: 5, y: 3, width: 14, height: 18, rx: 2 }], ['path', { d: 'M9 8h6M9 12h6M9 16h3' }]],
};

const BLOB = [
  ['circle', { class: 'blob-main', cx: 60, cy: 50, r: 40 }],
  ['circle', { class: 'blob-dot', cx: 18, cy: 24, r: 5 }],
  ['circle', { class: 'blob-dot', cx: 104, cy: 30, r: 3.5 }],
  ['circle', { class: 'blob-dot-warm', cx: 98, cy: 78, r: 6 }],
];

function svg(doc, className, viewBox, shapes) {
  const root = doc.createElementNS(SVG_NS, 'svg');
  root.setAttribute('class', className); root.setAttribute('viewBox', viewBox);
  root.setAttribute('aria-hidden', 'true'); root.setAttribute('focusable', 'false');
  for (const [tag, attributes] of shapes) {
    const shape = doc.createElementNS(SVG_NS, tag);
    for (const [name, value] of Object.entries(attributes)) shape.setAttribute(name, value);
    root.append(shape);
  }
  return root;
}

export function emptyStateNode(doc, { icon = 'list', message, actionLabel, actionHref, actionAttribute }) {
  const box = doc.createElement('div'); box.className = 'empty-state';
  const art = doc.createElement('span'); art.className = 'empty-state-art'; art.setAttribute('aria-hidden', 'true');
  if (doc.createElementNS) {
    art.append(svg(doc, 'empty-state-blob', '0 0 120 96', BLOB), svg(doc, 'empty-state-icon', '0 0 24 24', ICONS[icon] || ICONS.list));
  }
  const text = doc.createElement('p'); text.className = 'empty-state-message'; text.textContent = message;
  box.append(art, text);
  if (actionLabel && actionHref) {
    const action = doc.createElement('a'); action.className = 'krds-btn medium secondary';
    action.setAttribute('href', actionHref); action.textContent = actionLabel;
    box.append(action);
  }
  if (actionLabel && actionAttribute) {
    // A button that an existing delegated click handler recognises by its data attribute (e.g. the page's own create action).
    const action = doc.createElement('button'); action.className = 'krds-btn medium secondary';
    action.setAttribute('type', 'button'); action.setAttribute(actionAttribute, ''); action.textContent = actionLabel;
    box.append(action);
  }
  return box;
}
