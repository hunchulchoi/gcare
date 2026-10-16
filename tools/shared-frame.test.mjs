import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

const directory=new URL('../src/main/webapp/WEB-INF/templates/',import.meta.url);
const excluded=new Set(['home.html','login.html','workspace.html']);

test('every sub-page with a page-content main uses the shared breadcrumb fragment before its heading',()=>{
  for(const file of readdirSync(directory).filter(name=>name.endsWith('.html')&&!excluded.has(name))) {
    const html=readFileSync(new URL(file,directory),'utf8');
    const main=html.indexOf('<main id="main" class="inner page-content"');
    if(main<0) continue;
    const crumb=html.indexOf('fragments :: breadcrumb(',main);
    assert.ok(crumb>main,`${file}: needs fragments :: breadcrumb`);
    assert.ok(crumb<html.indexOf('<h1',main),`${file}: breadcrumb must come before the h1`);
    assert.equal(html.includes('class="krds-breadcrumb-wrap"'),false,`${file}: use the shared fragment, not inline breadcrumb markup`);
  }
});

test('the shared header keeps its skip link, demo masthead and logout as a POST form',()=>{
  const html=readFileSync(new URL('fragments.html',directory),'utf8');
  assert.match(html,/class="skip-link"/);
  assert.match(html,/class="demo-masthead-txt"/);
  assert.match(html,/<form class="header-logout" method="post" th:action="@\{\/logout\}"/);
  assert.equal(/style="/.test(html),false,'no inline style attributes');
  assert.equal(html.includes('공식 전자정부'),false);
});

test('the logo mark keeps both figures distinguishable from the white header (no pale primary-10 fill)',()=>{
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/\.site-logo-mark \.mark-child \{ fill: var\(--krds-color-light-primary-40\); \}/);
  assert.match(css,/\.site-logo-mark \.mark-adult \{ fill: var\(--krds-light-color-text-primary\); \}/);
});
