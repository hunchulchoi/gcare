import test from 'node:test';
import assert from 'node:assert/strict';

test('cached page restoration reloads once, while ordinary page display does not', async () => {
  const previousWindow=globalThis.window,previousDocument=globalThis.document;
  const listeners=new Map();let reloads=0;
  globalThis.window={addEventListener:(name,handler)=>listeners.set(name,handler),location:{reload:()=>reloads++}};
  globalThis.document={addEventListener:()=>{}};
  try {
    await import('../src/main/frontend/app.js');
    listeners.get('pageshow')?.({persisted:false});assert.equal(reloads,0);
    listeners.get('pageshow')?.({persisted:true});assert.equal(reloads,1);
    listeners.get('pageshow')?.({persisted:false});assert.equal(reloads,1);
  } finally {
    if(previousWindow===undefined)delete globalThis.window;else globalThis.window=previousWindow;
    if(previousDocument===undefined)delete globalThis.document;else globalThis.document=previousDocument;
  }
});

test('page departure releases the application htmx feedback listeners', async () => {
  const previousWindow=globalThis.window,previousDocument=globalThis.document;
  const documentListeners=new Map();
  globalThis.window=new EventTarget();globalThis.window.location={reload:()=>{}};
  globalThis.document={
    addEventListener:(name,handler)=>documentListeners.set(name,handler),
    removeEventListener:(name)=>documentListeners.delete(name),querySelector:()=>null,
  };
  try {
    await import('../src/main/frontend/app.js?feedback-cleanup');
    documentListeners.get('DOMContentLoaded')();
    assert.equal(typeof documentListeners.get('htmx:confirm'),'function');
    window.dispatchEvent(new Event('pagehide'));
    assert.equal(documentListeners.has('htmx:confirm'),false);
    assert.equal(documentListeners.has('htmx:configRequest'),false);
    assert.equal(documentListeners.has('htmx:responseError'),false);
  } finally {
    if(previousWindow===undefined)delete globalThis.window;else globalThis.window=previousWindow;
    if(previousDocument===undefined)delete globalThis.document;else globalThis.document=previousDocument;
  }
});
