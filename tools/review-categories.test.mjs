import test from 'node:test';
import assert from 'node:assert/strict';
import { categoryLabel, validateCategoryFields, registerReviewCategories, canPublishCategory } from '../src/main/frontend/review-categories.js';

const valid=()=>({code:'synthetic',name:'합성 기준',targetKind:'PROFILE'});
test('draft category fields accept administrator input without choosing a default policy',()=>{
  assert.equal(validateCategoryFields(valid()),null);
  assert.equal(validateCategoryFields({...valid(),name:'<literal>'}),null);
  assert.match(validateCategoryFields({...valid(),targetKind:''}),/대상/);
});
test('category code and name boundaries reject whitespace, control and malformed Unicode',()=>{
  assert.match(validateCategoryFields({...valid(),code:'bad.code'}),/코드/);
  for(const name of [' ',' trailing','control\nname','\ud800','x'.repeat(129)])assert.match(validateCategoryFields({...valid(),name}),/이름/);
});
test('category labels distinguish draft, applied and archived metadata',()=>{
  assert.equal(categoryLabel('DRAFT'),'초안');assert.equal(categoryLabel('APPLIED'),'적용 중');
  assert.equal(categoryLabel('ARCHIVED'),'보관');assert.match(categoryLabel('UNKNOWN'),/확인/);
  assert.equal(categoryLabel('PUBLISHED'),'기준 적용');
  assert.match(categoryLabel('constructor'),/확인/);assert.match(categoryLabel('__proto__'),/확인/);
});
test('category registration ignores unrelated pages',()=>{
  assert.equal(typeof registerReviewCategories({querySelector:()=>null},{}),'function');
});
test('publication requires a saved clean draft and an explicit ready policy',()=>{
  const draft={status:'DRAFT',revision:0},policy={publicationAvailable:true,policyVersion:'synthetic-v1'};
  assert.equal(canPublishCategory(draft,policy),true);
  assert.equal(canPublishCategory(null,policy),false);
  assert.equal(canPublishCategory(draft,policy,true),false);
  assert.equal(canPublishCategory({...draft,status:'APPLIED'},policy),false);
  assert.equal(canPublishCategory({...draft,revision:-1},policy),false);
});
test('unready, malformed or unsupported policy values cannot enable publication',()=>{
  const draft={status:'DRAFT',revision:0};
  for(const policy of [null,{}, {publicationAvailable:false,policyVersion:'v1'},
      {publicationAvailable:true,policyVersion:null},{publicationAvailable:true,policyVersion:'bad.value'}])
    assert.equal(canPublishCategory(draft,policy),false);
});

test('voucher classification validates code and name without review targets or publishing',()=>{
  assert.equal(validateCategoryFields({code:'support-a',name:'지원 분류'},true),null);
  assert.match(validateCategoryFields({code:'bad.code',name:'분류'},true),/코드/);
  assert.match(validateCategoryFields({code:'support-a',name:' trailing'},true),/이름/);
  assert.equal(categoryLabel('STORED'),'등록');
});
