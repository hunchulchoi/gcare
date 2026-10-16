import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync,readFileSync } from 'node:fs';

const dir=new URL('../src/main/webapp/WEB-INF/templates/',import.meta.url);
const templates=readdirSync(dir).filter(n=>n.endsWith('.html')).map(n=>[n,readFileSync(new URL(n,dir),'utf8')]);

test('data tables use the KRDS table wrapper and tbl data markup',()=>{
  for(const [name,html] of templates) {
    assert.doesNotMatch(html,/data-table-scroll|class="data-table"/,`${name}: legacy table markup`);
    for(const tag of html.match(/<table\b[^>]*>/g)||[]) assert.match(tag,/class="tbl data"/,`${name}: ${tag}`);
    for(const tag of html.match(/<div class="krds-table-wrap[^>]*>/g)||[]) assert.match(tag,/krds-table-wrap scroll/,`${name}: ${tag}`);
  }
  assert.ok(templates.some(([,h])=>h.includes('krds-table-wrap scroll')));
});

test('prev/next paging uses KRDS pagination with page-navi buttons',()=>{
  let count=0;
  for(const [name,html] of templates) {
    assert.doesNotMatch(html,/table-pagination/,`${name}: legacy pagination`);
    for(const nav of html.match(/<nav[^>]*krds-pagination[\s\S]*?<\/nav>/g)||[]) {
      count++;
      assert.match(nav,/class="page-navi prev"/,`${name}: prev`);
      assert.match(nav,/class="page-navi next"/,`${name}: next`);
    }
  }
  assert.ok(count>=20);
});

test('breadcrumbs use KRDS breadcrumb markup',()=>{
  for(const [name,html] of templates) {
    assert.doesNotMatch(html,/location-path/,`${name}: legacy breadcrumb`);
    if(html.includes('aria-label="현재 위치"')) {
      assert.match(html,/krds-breadcrumb-wrap/,name);
      assert.match(html,/<li class="home"><a class="txt"/,name);
      assert.match(html,/aria-current="page"/,name);
    }
  }
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.doesNotMatch(css,/location-path|\.table-pagination|\.data-table/);
});
