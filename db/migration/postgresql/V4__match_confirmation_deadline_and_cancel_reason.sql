alter table if exists gcare_match_request
       add column cancel_reason_enc bytea;

alter table if exists gcare_match_request
       add column confirm_deadline_at timestamp;
