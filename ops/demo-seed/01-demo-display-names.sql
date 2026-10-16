-- 데모 화면에 보이는 내부 용어를 바꾼다. 여러 번 실행해도 결과가 같고 데모 행만 바꾼다.
-- 로그인 아이디와 분류 코드(기본 키)는 바꾸지 않는다. 코드까지 바꾸려면 02-recode-stage-general.sql을 따로 검토한다.
-- 시각 컬럼은 UTC로 저장한다.
begin;

update gcare_local_account
   set display_name = '운영 관리자 (데모)', updated_at = (now() at time zone 'UTC')
 where login_id = 'stage-admin'
   and display_name <> '운영 관리자 (데모)';

update gcare_local_account
   set display_name = '이용자 (데모)', updated_at = (now() at time zone 'UTC')
 where login_id = 'stage-user'
   and display_name like '스테이지%';

update gcare_local_account
   set display_name = '돌보미 (데모)', updated_at = (now() at time zone 'UTC')
 where login_id = 'stage-caregiver'
   and display_name like '스테이지%';

-- 지원 분류 표시 이름. 수정 이력(revision)을 올려 낙관적 잠금과 맞춘다.
update gcare_voucher_category
   set name = '일반 돌봄 지원 (데모)', revision = revision + 1, updated_at = (now() at time zone 'UTC')
 where category_code = 'stage-general'
   and name <> '일반 돌봄 지원 (데모)';

commit;

-- 확인용 조회(변경 없음)
select login_id, display_name from gcare_local_account where login_id like 'stage-%' order by login_id;
select category_code, name, revision from gcare_voucher_category where category_code = 'stage-general';
