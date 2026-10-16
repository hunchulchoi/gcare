/**
 * KRDS accordion toggle for a [data-accordion] container (KRDS ui-script.js is not loaded). One item is open at a time;
 * the button keeps aria-expanded and the KRDS "active" classes in sync. The container may set data-type="multiOpen".
 */
export function registerAccordion(doc) {
  const root = doc.querySelector('[data-accordion]');
  if (!root) return () => {};
  const onClick = event => {
    const button = event.target?.closest?.('.btn-accordion');
    const item = event.target?.closest?.('.accordion-item');
    if (!button || !item) return;
    const open = button.getAttribute('aria-expanded') !== 'true';
    if (open && root.dataset?.type !== 'multiOpen') {
      for (const other of root.querySelectorAll('.accordion-item')) other.classList.remove('active');
      for (const other of root.querySelectorAll('.btn-accordion')) { other.setAttribute('aria-expanded', 'false'); other.classList.remove('active'); }
    }
    button.setAttribute('aria-expanded', open); button.classList.toggle('active', open); item.classList.toggle('active', open);
  };
  root.addEventListener('click', onClick);
  return () => root.removeEventListener('click', onClick);
}
