import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

test('user-facing activity report messages use the correct Korean object particle',()=>{
  const sources=[['../src/main/frontend/','.js'],['../src/main/webapp/WEB-INF/templates/','.html']];
  for(const [path,extension] of sources) {
    const directory=new URL(path,import.meta.url);
    for(const file of readdirSync(directory).filter(name=>name.endsWith(extension))) {
      assert.equal(readFileSync(new URL(file,directory),'utf8').includes('실적를'),false,`${file}: 실적를 → 실적을`);
    }
  }
});
