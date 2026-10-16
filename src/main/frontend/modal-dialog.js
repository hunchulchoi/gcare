/**
 * Shared KRDS modal behaviour: show/hide classes, scroll lock, inert background, focus to the title,
 * Tab trap and Esc. Callers keep their own state and decide what Esc means through onEscape.
 */
export function createModalDialog(doc, modal, { title, onEscape = () => {}, bodyClass = 'record-modal-open' }) {
  let open = false;
  let inerted = [];
  const back = () => modal.querySelector('.modal-back');
  const focusable = () => [...modal.querySelectorAll('button, input, select, textarea, a')].filter(node =>
    !node.disabled && !node.hidden && node.type !== 'hidden' && !node.closest('fieldset[disabled]') && !node.closest('[hidden]'));
  function show() {
    open = true;
    modal.classList.add('shown', 'in');
    back()?.classList.add('in');
    doc.body.classList.add(bodyClass);
    // Background siblings become inert; SweetAlert2 containers stay interactive above the modal.
    inerted = [...doc.body.children].filter(node => node !== modal && !node.classList.contains('swal2-container') && !node.inert);
    for (const node of inerted) node.inert = true;
    title.focus();
  }
  function hide() {
    open = false;
    modal.classList.remove('shown', 'in');
    back()?.classList.remove('in');
    doc.body.classList.remove(bodyClass);
    for (const node of inerted) node.inert = false;
    inerted = [];
  }
  function keydown(event) {
    if (event.key === 'Escape') { event.preventDefault(); onEscape(); return; }
    if (event.key !== 'Tab') return;
    const items = focusable();
    if (!items.length) { event.preventDefault(); title.focus(); return; }
    const first = items[0], last = items[items.length - 1], current = doc.activeElement;
    if (event.shiftKey ? (current === first || current === title || !modal.contains(current)) : (current === last || !modal.contains(current))) {
      event.preventDefault(); (event.shiftKey ? last : first).focus();
    }
  }
  modal.addEventListener('keydown', keydown);
  return { show, hide, isOpen: () => open, destroy() { hide(); modal.removeEventListener('keydown', keydown); } };
}
