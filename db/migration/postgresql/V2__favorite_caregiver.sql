create table gcare_favorite_caregiver (
       favorite_id varchar(36) not null,
        caregiver_id varchar(255) not null,
        created_at timestamp not null,
        member_id varchar(255) not null,
        primary key (favorite_id)
    );

alter table if exists gcare_favorite_caregiver
       add constraint uk_favorite_member_caregiver unique (member_id, caregiver_id);

