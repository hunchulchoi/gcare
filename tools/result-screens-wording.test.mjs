import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const frontend=name=>readFileSync(new URL('../src/main/frontend/'+name,import.meta.url),'utf8');
const template=name=>readFileSync(new URL('../src/main/webapp/WEB-INF/templates/'+name,import.meta.url),'utf8').replace(/<!--[\s\S]*?-->/g,'');

for (const [page,column,idHeader] of [['satisfaction-reviews','돌보미','돌보미 식별자'],['activity-reports','이용자','신청 식별자']]) {
  test(`${page} shows the masked ${column} label instead of identifiers and no developer wording`,()=>{
    const html=template(page+'.html'),js=frontend(page+'.js');
    assert.ok(html.includes(`<th scope="col">${column}</th>`));
    assert.ok(!html.includes(idHeader));
    assert.ok(js.includes('displayLabel'));
    assert.doesNotMatch(js,/\['id',value\.(caregiverId|matchRequestId)\]/);
    assert.doesNotMatch(js,/(selection\.textContent=|aria-label',)\s*(row|value)\.(caregiverId|matchRequestId)/);
    for (const text of [html,js]) {
      assert.ok(!text.includes('(후보'));
      assert.ok(!text.includes('후보 사유'));
      assert.ok(!text.includes('아직 제공하지 않습니다'));
    }
    assert.ok(!html.includes('화면 다시 불러오기'));
    assert.ok(html.includes('목록 다시 조회'));
  });
}
