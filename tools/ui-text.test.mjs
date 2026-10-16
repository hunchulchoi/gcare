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

test('checkboxes and radios use the KRDS form-check structure so the control is drawn',()=>{
  const directory=new URL('../src/main/webapp/WEB-INF/templates/',import.meta.url);
  for(const file of readdirSync(directory).filter(name=>name.endsWith('.html'))) {
    const html=readFileSync(new URL(file,directory),'utf8');
    for(const match of html.matchAll(/<input\b[^>]*type="(?:checkbox|radio)"[^>]*>/g)) {
      const before=html.slice(Math.max(0,match.index-300),match.index);
      const wrapper=before.slice(before.lastIndexOf('<div'));
      assert.match(wrapper,/krds-form-check/,`${file}: ${match[0].slice(0,60)} must sit in div.krds-form-check`);
    }
  }
});

test('section headings inside a filter grid span the whole row',()=>{
  const html=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/caregiver-search.html',import.meta.url),'utf8');
  const form=html.slice(html.indexOf('<form data-search-filters'),html.indexOf('</form>',html.indexOf('<form data-search-filters')));
  for(const heading of form.matchAll(/<h2\b[^>]*>/g)) assert.match(heading[0],/table-filters-heading/,'heading in filter grid needs table-filters-heading');
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/\.table-filters-heading\s*\{[^}]*grid-column:\s*1\s*\/\s*-1/);
});

test('fieldset legends stay visible although KRDS hides legend by default',()=>{
  // KRDS output.css puts legend in its screen-reader-only rule with !important; app legends are visible group titles.
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  const rule=css.match(/fieldset\s*>\s*legend[^{]*\{([^}]*)\}/);
  assert.ok(rule,'site.css needs a fieldset > legend rule');
  for(const declaration of [/position:\s*static\s*!important/,/width:\s*auto\s*!important/,/height:\s*auto\s*!important/,/overflow:\s*visible\s*!important/,/clip:\s*auto\s*!important/]) assert.match(rule[1],declaration);
});

test('the hidden attribute wins over KRDS button display rules',()=>{
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/(^|\n)\[hidden\]\s*\{\s*display:\s*none\s*!important;?\s*\}/);
});

test('birth year-month inputs use Korean year and month selects instead of the locale-rendered month input',()=>{
  const directory=new URL('../src/main/webapp/WEB-INF/templates/',import.meta.url);
  for(const file of ['children.html','caregiver-profile.html']) {
    const html=readFileSync(new URL(file,directory),'utf8');
    assert.doesNotMatch(html,/name="birthYearMonth"[^>]*type="month"|type="month"[^>]*name="birthYearMonth"/,`${file}: birthYearMonth must not be <input type=month>`);
  }
  const children=readFileSync(new URL('children.html',directory),'utf8');
  assert.match(children,/<select[^>]*data-birth-year/);
  assert.match(children,/<select[^>]*data-birth-month/);
});

test('server-rendered region and care type values are marked for Korean relabelling',()=>{
  const html=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/care-demand-snapshots.html',import.meta.url),'utf8');
  for(const match of html.matchAll(/<[^>]*th:text="\$\{[a-z]+\.(careType|regionCode)[^"]*"[^>]*>/g)) assert.match(match[0],/data-code-group/,match[0]);
  assert.doesNotMatch(html,/지역 코드/);
});

test('buttons placed directly in a form manager column keep their natural width',()=>{
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/\.child-manager\s*>\s*\.krds-btn[^{]*\{[^}]*align-self:\s*flex-start/);
});

test('data tables size columns to content so single-line id and date cells never overlap',()=>{
  // KRDS output.css sets table { table-layout: fixed }, which lets nowrap cells spill into the next column.
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/\.krds-table-wrap \.tbl\.data\s*\{[^}]*table-layout:\s*auto/);
});

test('table cells wrap Korean by word so short text columns are not squeezed to one character',()=>{
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  const rule=css.match(/\.krds-table-wrap \.tbl\.data :is\(th, td\) \{([^}]*)\}/)[1];
  assert.match(rule,/word-break:\s*keep-all/);
  assert.doesNotMatch(rule,/overflow-wrap:\s*anywhere/);
});

test('templates keep presentation in site.css instead of inline style attributes', async () => {
  const { readdirSync, readFileSync } = await import('node:fs');
  const dir = new URL('../src/main/webapp/WEB-INF/templates/', import.meta.url);
  const offenders = readdirSync(dir).filter(name => name.endsWith('.html') && /\sstyle="/.test(readFileSync(new URL(name, dir), 'utf8')));
  assert.deepEqual(offenders, []);
});

test('document areas focused only as skip or announcement targets never draw the focus ring; controls keep the KRDS ring', () => {
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8');
  assert.match(css, /:not\(a, button, input, select, textarea, summary\)\[tabindex="-1"\]:focus[^{]*\{[^}]*outline:\s*none[^}]*box-shadow:\s*none/);
  assert.match(css, /\.krds-table-wrap\[tabindex\]:focus:not\(:focus-visible\)/);
  assert.doesNotMatch(css, /(^|\n):focus:not\(:focus-visible\)\s*\{/);
});

test('form controls use the KRDS medium size and filter boxes use tighter KRDS spacing', () => {
  const dir = new URL('../src/main/webapp/WEB-INF/templates/', import.meta.url);
  const offenders = readdirSync(dir).filter(name => name.endsWith('.html'))
    .filter(name => /class="krds-(input|form-select)"/.test(readFileSync(new URL(name, dir), 'utf8')));
  assert.deepEqual(offenders, []);
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8');
  assert.match(css, /\.table-filters \{[^}]*gap: var\(--krds-gap-4\);[^}]*padding: var\(--krds-padding-6\);/);
});

test('the mobile menu toggle stays hidden on desktop even though KRDS button rules set display', () => {
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8');
  assert.match(css, /\.site-header \.header-menu-toggle \{ display: none; \}/);
  assert.match(css, /@media \(max-width: 1023px\) \{\s*\.site-header \.header-menu-toggle \{ display: inline-flex;/);
});

test('site.css keeps balanced braces after parallel appends', () => {
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  assert.equal((css.match(/\{/g) || []).length, (css.match(/\}/g) || []).length);
});
