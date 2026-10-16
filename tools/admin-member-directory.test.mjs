import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../src/main/frontend/admin-member-directory.js', import.meta.url), 'utf8');
const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-member-directory.html', import.meta.url), 'utf8');

test('list rows show name and account state and tolerate members without a profile or demand', () => {
  assert.match(source, /displayName/);
  assert.match(source, /row\.updatedAt!==null/);
  assert.match(source, /row\.profileId===null/);
  assert.match(template, />이름</);
  assert.match(template, />계정 상태</);
});

test('detail is a read-only GET with an encoded member id, abortable, rendered as text and restores focus', () => {
  assert.match(source, /encodeURIComponent\(memberId\)/);
  assert.match(source, /detailRequest\?\.abort\(\)/);
  assert.match(source, /modalUi\.hide\(/); // focus return is asserted behaviourally in admin-member-directory-modal.test.mjs
  assert.doesNotMatch(source, /innerHTML|method:\s*'(POST|PUT|PATCH|DELETE)'|\balert\(|\bconfirm\(|hx-confirm/);
  assert.match(template, /data-directory-detail /);
});

test('detail links stay inside the admin area', () => {
  assert.match(source, /link\.path\.startsWith\('\/admin\/'\)/);
});

test('directory page accepts the source and availability flags the API actually returns', () => {
  const service = readFileSync(new URL('../src/main/java/kr/gcare/service/AdminMemberDirectoryService.java', import.meta.url), 'utf8');
  const page = readFileSync(new URL('../src/main/java/kr/gcare/web/AdminMemberDirectoryPageController.java', import.meta.url), 'utf8');
  const apiSources = service.match(/result\.put\("source",caregiver\?"([A-Z_]+)":"([A-Z_]+)"\)/).slice(1);
  const pageSources = page.match(/"directorySource",caregiver\?"([A-Z_]+)":"([A-Z_]+)"/).slice(1);
  assert.deepEqual(pageSources, apiSources);
  assert.match(service, /"memberDirectoryAvailable",true/);
  assert.equal(source.match(/caregiver=root\.dataset\.source==='([A-Z_]+)'/)[1], apiSources[0], 'caregiver page detection must use the caregiver source value');
  assert.doesNotMatch(source, /memberDirectoryAvailable!==false|nameSearchAvailable!==false/);
});
