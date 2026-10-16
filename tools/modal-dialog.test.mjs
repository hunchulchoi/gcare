import test from 'node:test';
import assert from 'node:assert/strict';
import { createModalDialog } from '../src/main/frontend/modal-dialog.js';
import { fakeDocument } from './fixtures/fake-dom.mjs';

function build() {
  const doc = fakeDocument();
  const page = doc.el('main', {}, doc.body);
  const swal = doc.el('div', { class: 'swal2-container' }, doc.body);
  swal.classList.add('swal2-container');
  const modal = doc.el('section', {}, doc.body);
  const dialog = doc.el('div', {}, modal);
  const title = doc.el('h2', { tabindex: '-1' }, dialog);
  const first = doc.el('input', {}, dialog);
  const last = doc.el('button', {}, dialog);
  doc.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  let escapes = 0;
  const handle = createModalDialog(doc, modal, { title, onEscape: () => { escapes++; } });
  return { doc, page, swal, modal, title, first, last, handle, escapes: () => escapes };
}

test('show makes the dialog visible, locks scroll, inerts the page but not SweetAlert2, and focuses the title', () => {
  const f = build();
  f.handle.show();
  assert.equal(f.handle.isOpen(), true);
  assert.ok(f.modal.classList.has('shown') && f.modal.classList.has('in'));
  assert.ok(f.doc.body.classList.has('record-modal-open'));
  assert.equal(f.page.inert, true);
  assert.equal(f.swal.inert, false);
  assert.equal(f.modal.inert, false);
  assert.equal(f.doc.activeElement, f.title);
});

test('hide undoes every side effect of show', () => {
  const f = build();
  f.handle.show(); f.handle.hide();
  assert.equal(f.handle.isOpen(), false);
  assert.equal(f.modal.classList.has('shown'), false);
  assert.equal(f.doc.body.classList.has('record-modal-open'), false);
  assert.equal(f.page.inert, false);
});

test('Esc asks the caller; Tab wraps inside the dialog in both directions', () => {
  const f = build();
  f.handle.show();
  f.modal.dispatch('keydown', { key: 'Escape' });
  assert.equal(f.escapes(), 1);
  f.last.focus();
  const forward = f.modal.dispatch('keydown', { key: 'Tab', shiftKey: false });
  assert.equal(forward.defaultPrevented, true);
  assert.equal(f.doc.activeElement, f.first);
  f.first.focus();
  const backward = f.modal.dispatch('keydown', { key: 'Tab', shiftKey: true });
  assert.equal(backward.defaultPrevented, true);
  assert.equal(f.doc.activeElement, f.last);
});

test('destroy hides the dialog and stops listening for keys', () => {
  const f = build();
  f.handle.show(); f.handle.destroy();
  assert.equal(f.page.inert, false);
  f.modal.dispatch('keydown', { key: 'Escape' });
  assert.equal(f.escapes(), 0);
});
