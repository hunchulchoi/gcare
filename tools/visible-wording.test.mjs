import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

const EXCLUDED=new Set();
const FORBIDDEN=['개발 가정','임시 기준','정책 미합의','미합의','준비 중','stage-','스테이지','(후보','bytes}','bytes`','}bytes',"' bytes",'(UTC','UTC, '];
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

import { fileSize,categoryText } from '../src/main/frontend/table-cell.js';
import { credentialUploadPolicyText as uploadPolicyText } from '../src/main/frontend/credentials.js';
import { fileSelectedLabel } from '../src/main/frontend/file-transfer.js';
import { nextDay, adminSubmissionSnapshotText } from '../src/main/frontend/profile-history.js';
import { expiryColumnHeaders, memberText } from '../src/main/frontend/admin-review-expiries.js';

test('file sizes are shown in human units, not raw bytes',()=>{
  assert.match(uploadPolicyText({workingAvailable:true,uploadAvailable:true,formats:['PDF'],maxBytes:10485760}),/최대 10 MB/);
  assert.doesNotMatch(fileSelectedLabel({name:'a.pdf',size:2048}),/bytes/);
  assert.doesNotMatch(adminSubmissionSnapshotText({credentials:[{filename:'a',byteSize:2048}]}),/bytes/);
  assert.equal(fileSize(10485760),'10 MB');
});
test('submission end date is made inclusive by sending the next day',()=>{
  assert.equal(nextDay('2026-10-31'),'2026-11-01');
  assert.equal(nextDay('2026-12-31'),'2027-01-01');
});
test('review expiry table leads with labels and hides raw identifiers',()=>{
  const heads=expiryColumnHeaders.join(' ');
  for(const word of ['식별자','식별값','기준 코드','항목 키']) assert.ok(!heads.includes(word),word);
  assert.ok(heads.includes('기준명')&&heads.includes('돌보미'));
  assert.equal(memberText({memberLabel:'김○○ 돌보미',memberId:'e2e-1'}),'김○○ 돌보미');
});
test('category name leads and the code is only a fallback',()=>{
  assert.equal(categoryText('일반 지원','stage-general'),'일반 지원');
  assert.equal(categoryText(null,'stage-general'),'stage-general');
});
