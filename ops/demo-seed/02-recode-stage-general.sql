-- 선택 사항: 지원 분류 코드 stage-general을 demo-general로 옮긴다.
-- 청구·지원 대상 화면의 "지원 분류" 열은 이름이 아니라 코드를 보여 주므로, 코드가 화면에 보이는 것이 문제일 때만 실행한다.
-- 주의: 과거 청구·금액 규칙·이력 행의 분류 코드도 함께 바뀐다(데모 DB 전용). 운영 DB에는 실행하지 않는다.
-- 여러 번 실행해도 결과가 같다. 먼저 01-demo-display-names.sql을 실행한다.
-- 이후 tools/demo-seed/users.py는 stage-general을 찾으므로 그대로는 다시 실행할 수 없다.
begin;

insert into gcare_voucher_category (category_code, name, revision, updated_at, archived_at)
select 'demo-general', name, revision, updated_at, archived_at
  from gcare_voucher_category old
 where old.category_code = 'stage-general'
   and not exists (select 1 from gcare_voucher_category n where n.category_code = 'demo-general');

update gcare_voucher_category_event   set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_amount_rule      set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_claim            set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_claim_item       set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_eligible_user    set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_eligible_event   set category_code = 'demo-general' where category_code = 'stage-general';
update gcare_voucher_eligible_event   set before_category_code = 'demo-general' where before_category_code = 'stage-general';

delete from gcare_voucher_category
 where category_code = 'stage-general'
   and exists (select 1 from gcare_voucher_category n where n.category_code = 'demo-general');

commit;

select category_code, name from gcare_voucher_category order by category_code;
