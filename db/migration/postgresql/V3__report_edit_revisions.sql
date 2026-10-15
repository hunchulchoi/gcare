create table gcare_activity_report_revision (
       revision_id varchar(36) not null,
        activity_flag varchar(16) not null,
        edited_at timestamp not null,
        editor_member_id varchar(255) not null,
        inactive_reason_code varchar(32),
        match_request_id varchar(36) not null,
        revision_no int4 not null,
        primary key (revision_id)
    );

create table gcare_satisfaction_review_revision (
       revision_id varchar(36) not null,
        edited_at timestamp not null,
        editor_member_id varchar(255) not null,
        match_request_id varchar(36) not null,
        review_text_enc bytea,
        revision_no int4 not null,
        score int4,
        unused_reason_code varchar(32),
        usage_flag varchar(16) not null,
        primary key (revision_id)
    );

alter table if exists gcare_activity_report_revision
       add constraint uk_activity_report_revision unique (match_request_id, revision_no);

alter table if exists gcare_satisfaction_review_revision
       add constraint uk_satisfaction_review_revision unique (match_request_id, revision_no);
