import { createModalDialog } from './modal-dialog.js';
/**
 * Row-detail/edit modal for list screens: the dialog moves directly under body (so the page can be made inert), only the clicked
 * row button shows the loading state, and the caller decides where focus goes when the dialog closes.
 */
export function createRowModal(doc, modal, { title, onEscape = () => {} }) {
  doc.body.append(modal);
  const shell = createModalDialog(doc, modal, { title, onEscape });
  let pending = null, label = '';
  function idle() {
    if (!pending) return;
    pending.removeAttribute('aria-busy');
    pending.textContent = label;
    pending = null;
  }
  return {
    isOpen: () => shell.isOpen(),
    /** Marks only this button as loading; other row buttons stay usable. */
    busy(button) {
      idle();
      if (!button) return;
      pending = button; label = button.textContent;
      button.textContent = '불러오는 중';
      button.setAttribute('aria-busy', 'true');
    },
    idle,
    show() { idle(); if (!shell.isOpen()) shell.show(); },
    hide(target) { idle(); if (shell.isOpen()) shell.hide(); if (target && target.isConnected !== false) target.focus(); },
    destroy() { idle(); shell.destroy(); modal.remove(); },
  };
}
