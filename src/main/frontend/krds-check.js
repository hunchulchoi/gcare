let sequence = 0;

/**
 * Wraps a checkbox or radio in the KRDS `div.krds-form-check > input + label` structure; KRDS CSS hides bare inputs and
 * draws the control through the label. `text` is the visible label. `name` is the full accessible name and must contain
 * the visible text (WCAG 2.5.3). Returns the wrapper to insert into the page.
 */
export function krdsCheck(doc, input, text, name) {
  const wrap = doc.createElement('div');
  wrap.className = 'krds-form-check';
  input.id = input.id || `krds-check-${++sequence}`;
  const label = doc.createElement('label');
  label.htmlFor = input.id;
  label.textContent = text;
  if (name) input.setAttribute('aria-label', name);
  wrap.append(input, label);
  return wrap;
}
