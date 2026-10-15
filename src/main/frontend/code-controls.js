/** Builds code-based form controls (selects and KRDS checkbox groups) from the shared code catalog. */
import { codeLabel, codeOptions } from './code-labels.js';
import { krdsCheck } from './krds-check.js';

/** Returns the catalog value for a stored code, resolving aliases such as F/M/여 to FEMALE/MALE. Unknown codes stay as stored. */
export function canonicalCode(group, code) {
  if (code == null || code === '') return '';
  const options = codeOptions(group);
  if (options.some(option => option.value === code)) return String(code);
  const label = codeLabel(group, code);
  return options.find(option => option.label === label)?.value ?? String(code);
}

function option(doc, value, text) {
  const element = doc.createElement('option');
  element.value = value; element.textContent = text;
  return element;
}

/** Fills a select with an empty choice and the catalog options; `current` keeps an unknown stored code selectable. */
export function fillSelect(doc, select, group, emptyLabel, current = '') {
  const value = canonicalCode(group, current);
  select.replaceChildren(option(doc, '', emptyLabel), ...codeOptions(group).map(item => option(doc, item.value, item.label)));
  if (value && ![...select.options].some(item => item.value === value)) select.append(option(doc, value, value));
  select.value = value;
}

/** Renders a checkbox group in `container`; stored codes missing from the catalog get an extra checked box labelled with the raw code. */
export function renderCheckGroup(doc, container, group, selected = []) {
  const chosen = new Set(selected.map(code => canonicalCode(group, code)));
  const items = codeOptions(group);
  const known = new Set(items.map(item => item.value));
  const all = [...items, ...[...chosen].filter(code => !known.has(code)).map(code => ({ value: code, label: code }))];
  container.replaceChildren(...all.map(item => {
    const input = doc.createElement('input');
    input.type = 'checkbox'; input.value = item.value; input.checked = chosen.has(item.value);
    return krdsCheck(doc, input, item.label);
  }));
}

export function readCheckGroup(container) {
  return [...container.querySelectorAll('input[type="checkbox"]')].filter(input => input.checked).map(input => input.value);
}
