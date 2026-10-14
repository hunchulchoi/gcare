import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

test('HTML identifier patterns compile in both Unicode modes and reject punctuation outside the contract',()=>{
  const directory=new URL('../src/main/webapp/WEB-INF/templates/',import.meta.url);let checked=0;
  for(const file of readdirSync(directory).filter(name=>name.endsWith('.html'))) {
    const html=readFileSync(new URL(file,directory),'utf8');
    for(const [control] of html.matchAll(/<input\b[^>]*\bpattern="[^"]*"[^>]*>/g)) {
      const pattern=control.match(/\bpattern="([^"]*)"/)[1];
      for(const mode of ['u','v']) {
        const regex=new RegExp(`^(?:${pattern})$`,mode);
        if(/\bname="(?:code|policyVersion|itemCode|documentType)"/.test(control)) {
          assert.equal(regex.test('valid-code_01'),true,`${file}: valid identifier`);
          assert.equal(regex.test('bad.code'),false,`${file}: invalid punctuation`);
          assert.equal(regex.test(' whitespace'),false,`${file}: invalid whitespace`);
        }
      }
      checked++;
    }
  }
  assert.ok(checked>=6,'Existing identifier controls must be covered');
});
