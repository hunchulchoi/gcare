import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

// Files owned by other work streams are not checked here; their owners rewrite the wording.
const EXCLUDED=new Set(['caregiver-search.html','caregiver-search.js','match-requests.html','match-requests.js','caregiver-match-requests.html','caregiver-match-requests.js','fragments.html','home.html','workspace.html','care-demands.html','care-demands.js','children.html','record-form.js','admin-statistics.html','admin-statistics.js']);
const FORBIDDEN=['개발 가정','임시 기준','정책 미합의','미합의','준비 중','stage-','스테이지'];
const sources=[['../src/main/frontend/','.js'],['../src/main/webapp/WEB-INF/templates/','.html'],['../src/main/java/kr/gcare/','.java']];
const visible=(file,text)=>file.endsWith('.html')?text.replace(/<!--[\s\S]*?-->/g,''):text.replace(/\/\*[\s\S]*?\*\//g,'').replace(/(^|\s)\/\/.*$/gm,'$1');
const listFiles=(directory,extension)=>readdirSync(directory,{withFileTypes:true}).flatMap(entry=>entry.isDirectory()?listFiles(new URL(entry.name+'/',directory),extension).map(name=>entry.name+'/'+name):entry.name.endsWith(extension)?[entry.name]:[]);

test('screens do not show internal or developer wording',()=>{
  const found=[];
  for(const [path,extension] of sources) {
    const directory=new URL(path,import.meta.url);
    for(const file of listFiles(directory,extension)) {
      if(EXCLUDED.has(file)) continue;
      const text=visible(file,readFileSync(new URL(file,directory),'utf8'));
      for(const word of FORBIDDEN) if(text.includes(word)) found.push(`${file}: ${word}`);
    }
  }
  assert.deepEqual(found,[]);
});
