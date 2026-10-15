create table gcare_activity_report (
       match_request_id varchar(36) not null,
        activity_flag varchar(16) not null,
        created_at timestamp not null,
        inactive_reason_code varchar(32),
        reported_at timestamp not null,
        reporter_member_id varchar(255) not null,
        updated_at timestamp not null,
        primary key (match_request_id)
    );

create table gcare_admin_audit (
       audit_id varchar(36) not null,
        action varchar(16) not null,
        admin_member_id varchar(255) not null,
        after_revision int8 not null,
        after_status varchar(16),
        before_end_at int8 not null,
        before_revision int8 not null,
        before_start_at int8 not null,
        before_status varchar(16) not null,
        entity_id varchar(36) not null,
        entity_type varchar(32) not null,
        occurred_at timestamp not null,
        reason_enc bytea,
        after_snapshot_id varchar(36),
        primary key (audit_id)
    );

create table gcare_calendar_history (
       snapshot_id varchar(36) not null,
        action varchar(16) not null,
        change_source varchar(16),
        end_at int8 not null,
        kind varchar(16) not null,
        occurred_at timestamp not null,
        reason_enc bytea,
        source_revision int8 not null,
        start_at int8 not null,
        status varchar(16) not null,
        slot_id varchar(36) not null,
        primary key (snapshot_id)
    );

create table gcare_calendar_slot (
       slot_id varchar(36) not null,
        archived_at timestamp,
        change_source varchar(16),
        end_at int8 not null,
        kind varchar(16) not null,
        member_id varchar(255) not null,
        reason_enc bytea,
        revision int8 not null,
        start_at int8 not null,
        updated_at timestamp not null,
        primary key (slot_id)
    );

create table gcare_care_demand (
       demand_id varchar(36) not null,
        address_detail_enc bytea,
        archived_at timestamp,
        care_end_at timestamp,
        care_start_at timestamp,
        care_type varchar(64),
        cctv_present boolean,
        contactable_time varchar(128),
        create_request_key varchar(36) not null,
        created_at timestamp not null,
        member_id varchar(255) not null,
        multi_child_care boolean,
        preferred_pool varchar(64),
        region_code varchar(64),
        revision int8 not null,
        updated_at timestamp not null,
        write_status varchar(16) not null,
        primary key (demand_id)
    );

create table gcare_care_demand_snapshot (
       demand_snapshot_id varchar(36) not null,
        address_detail_enc bytea,
        captured_at timestamp not null,
        condition_payload text not null,
        member_id varchar(255) not null,
        snapshot_no int8 not null,
        source_revision int8 not null,
        demand_id varchar(36) not null,
        primary key (demand_snapshot_id)
    );

create table gcare_child (
       child_id varchar(36) not null,
        allergy_enc bytea,
        archived_at timestamp,
        birth_year_month varchar(7),
        create_request_key varchar(36) not null,
        created_at timestamp not null,
        disability_disease_enc bytea,
        gender varchar(16),
        medication_enc bytea,
        member_id varchar(255) not null,
        notes_enc bytea,
        relation varchar(64),
        revision int8 not null,
        updated_at timestamp not null,
        write_status varchar(16) not null,
        primary key (child_id)
    );

create table gcare_consent (
       item_code varchar(64) not null,
        member_id varchar(255) not null,
        document_version int4 not null,
        revision int8 not null,
        state varchar(16) not null,
        state_changed_at timestamp not null,
        primary key (item_code, member_id)
    );

create table gcare_consent_document (
       document_version int4 not null,
        item_code varchar(64) not null,
        audience varchar(16) not null,
        body text not null,
        effective_at timestamp not null,
        published boolean not null,
        required boolean not null,
        title varchar(255) not null,
        primary key (document_version, item_code)
    );

create table gcare_consent_history (
       history_id varchar(36) not null,
        acted_at timestamp not null,
        action varchar(16) not null,
        document_version int4 not null,
        item_code varchar(64) not null,
        member_id varchar(255) not null,
        revision int8 not null,
        primary key (history_id)
    );

create table gcare_credential_doc (
       credential_id varchar(36) not null,
        archived_at timestamp,
        byte_size int8 not null,
        content_checksum varchar(64) not null,
        content_enc bytea not null,
        created_at timestamp not null,
        document_type varchar(64) not null,
        document_version int8 not null,
        filename_enc bytea not null,
        media_type varchar(64) not null,
        request_key varchar(36) not null,
        revision int8 not null,
        scan_status varchar(16) not null,
        member_id varchar(255) not null,
        primary key (credential_id)
    );

create table gcare_credential_inspection (
       inspection_id varchar(36) not null,
        content_checksum varchar(64) not null,
        credential_id varchar(255),
        failure_code varchar(64),
        finished_at timestamp,
        member_id varchar(255) not null,
        outcome varchar(32) not null,
        policy_version varchar(64) not null,
        request_key varchar(36) not null,
        revision int8,
        source_revision int8 not null,
        started_at timestamp not null,
        primary key (inspection_id)
    );

create table gcare_credential_selection (
       document_type varchar(64) not null,
        member_id varchar(255) not null,
        credential_id varchar(255),
        revision int8,
        primary key (document_type, member_id)
    );

create table gcare_demand_child (
       demand_id varchar(36) not null,
        child_id varchar(36) not null,
        primary key (demand_id, child_id)
    );

create table gcare_demand_child_snapshot (
       child_snapshot_id varchar(36) not null,
        child_id varchar(36) not null,
        child_payload text not null,
        demand_snapshot_id varchar(36) not null,
        primary key (child_snapshot_id)
    );

create table gcare_image_derivative (
       derivative_id varchar(36) not null,
        byte_size int8 not null,
        content_checksum varchar(64) not null,
        content_enc bytea not null,
        created_at timestamp not null,
        height int4 not null,
        media_type varchar(64) not null,
        owner_kind varchar(32) not null,
        owner_ref varchar(36) not null,
        variant varchar(16) not null,
        width int4 not null,
        primary key (derivative_id)
    );

create table gcare_local_account (
       login_id varchar(64) not null,
        created_at timestamp not null,
        display_name varchar(128) not null,
        enabled boolean not null,
        member_id varchar(255) not null,
        password_hash varchar(72) not null,
        updated_at timestamp not null,
        primary key (login_id)
    );

create table gcare_local_account_role (
       login_id varchar(64) not null,
        member_role varchar(16) not null,
        primary key (login_id, member_role)
    );

create table gcare_match_confirmed_schedule (
       match_request_id varchar(36) not null,
        care_end_at int8 not null,
        care_start_at int8 not null,
        caregiver_id varchar(255) not null,
        primary key (match_request_id)
    );

create table gcare_match_event (
       event_id varchar(36) not null,
        actor_member_id varchar(255) not null,
        actor_role varchar(32) not null,
        evidence_snapshot text,
        from_status varchar(32),
        occurred_at timestamp not null,
        to_status varchar(32) not null,
        match_request_id varchar(36) not null,
        primary key (event_id)
    );

create table gcare_match_request (
       match_request_id varchar(36) not null,
        cancel_cause varchar(32),
        care_end_at int8 not null,
        care_start_at int8 not null,
        caregiver_confirmed boolean not null,
        caregiver_confirmed_at timestamp,
        caregiver_id varchar(255) not null,
        confirmed_at timestamp,
        created_at timestamp not null,
        member_id varchar(255) not null,
        status varchar(32) not null,
        updated_at timestamp not null,
        user_confirmed boolean not null,
        user_confirmed_at timestamp,
        demand_id varchar(36) not null,
        demand_snapshot_id varchar(36) not null,
        primary key (match_request_id)
    );

create table gcare_match_request_child (
       match_request_id varchar(36) not null,
        child_snapshot_id varchar(36) not null,
        primary key (match_request_id, child_snapshot_id)
    );

create table gcare_notification_attempt (
       attempt_id varchar(36) not null,
        attempt_no int4 not null,
        finished_at timestamp not null,
        parent_attempt_id varchar(36),
        requested_at timestamp not null,
        result varchar(16) not null,
        result_code varchar(64) not null,
        result_message varchar(200),
        vendor_ref varchar(100),
        dispatch_id varchar(36) not null,
        primary key (attempt_id)
    );

create table gcare_notification_dispatch (
       dispatch_id varchar(36) not null,
        attempt_count int4 not null,
        channel varchar(16) not null,
        claimed_at timestamp,
        created_at timestamp not null,
        last_result_code varchar(64),
        last_result_message varchar(200),
        next_attempt_at timestamp,
        recipient_member_id varchar(255) not null,
        status varchar(16) not null,
        updated_at timestamp not null,
        version int8 not null,
        event_id varchar(36) not null,
        fallback_of_dispatch_id varchar(36),
        primary key (dispatch_id)
    );

create table gcare_notification_event (
       event_id varchar(36) not null,
        business_send_key varchar(180) not null,
        created_at timestamp not null,
        event_kind varchar(64) not null,
        match_event_id varchar(36),
        match_request_id varchar(36),
        recipient_member_id varchar(255) not null,
        voucher_claim_id varchar(36),
        review_decision_id varchar(36),
        primary key (event_id)
    );

create table gcare_notify_template (
       template_id varchar(36) not null,
        archived_at timestamp,
        body_enc bytea not null,
        channel varchar(16) not null,
        creator_member_id varchar(255) not null,
        event_kind varchar(64) not null,
        name varchar(128) not null,
        revision int8 not null,
        template_code varchar(64) not null,
        template_version int4 not null,
        updated_at timestamp not null,
        primary key (template_id)
    );

create table gcare_notify_template_history (
       snapshot_id varchar(36) not null,
        action varchar(16) not null,
        actor_member_id varchar(255) not null,
        body_enc bytea not null,
        changed_at timestamp not null,
        channel varchar(16) not null,
        event_kind varchar(64) not null,
        name varchar(128) not null,
        source_revision int8 not null,
        status varchar(16) not null,
        template_id varchar(36) not null,
        primary key (snapshot_id)
    );

create table gcare_profile_public (
       public_id varchar(36) not null,
        fields_enc bytea not null,
        member_id varchar(255) not null,
        published_at timestamp not null,
        rule_policy_version varchar(64) not null,
        rule_revision int8 not null,
        version_no int8 not null,
        submission_id varchar(36) not null,
        primary key (public_id)
    );

create table gcare_profile_revision (
       submission_id varchar(36) not null,
        payload_enc bytea not null,
        policy_version varchar(64) not null,
        request_key varchar(36) not null,
        required_fields varchar(512) not null,
        source_revision int8 not null,
        submission_no int8 not null,
        submitted_at timestamp not null,
        member_id varchar(255) not null,
        primary key (submission_id)
    );

create table gcare_profile_submission_credential (
       submission_id varchar(36) not null,
        credential_id varchar(36) not null,
        primary key (submission_id, credential_id)
    );

create table gcare_profile_visibility_event (
       event_id varchar(36) not null,
        actor_member_id varchar(255) not null,
        occurred_at timestamp not null,
        policy_version varchar(64) not null,
        source_revision int8 not null,
        visible_fields varchar(512) not null,
        rule_key varchar(32) not null,
        primary key (event_id)
    );

create table gcare_profile_visibility_rule (
       rule_key varchar(32) not null,
        policy_version varchar(64) not null,
        revision int8 not null,
        updated_at timestamp not null,
        visible_fields varchar(512) not null,
        primary key (rule_key)
    );

create table gcare_profile_working (
       member_id varchar(255) not null,
        evidence_revision int8 not null,
        payload_enc bytea,
        profile_id varchar(36) not null,
        revision int8 not null,
        updated_at timestamp not null,
        primary key (member_id)
    );

create table gcare_review_category (
       category_code varchar(64) not null,
        active boolean not null,
        archived_at timestamp,
        name varchar(128) not null,
        revision int8 not null,
        target_kind varchar(16) not null,
        updated_at timestamp not null,
        primary key (category_code)
    );

create table gcare_review_category_event (
       event_id varchar(36) not null,
        event_action varchar(16) not null,
        actor_member_id varchar(255) not null,
        name varchar(128) not null,
        occurred_at timestamp not null,
        source_revision int8 not null,
        category_status varchar(16) not null,
        target_kind varchar(16) not null,
        category_code varchar(64) not null,
        primary key (event_id)
    );

create table gcare_review_category_pub (
       publication_id varchar(36) not null,
        actor_member_id varchar(255) not null,
        applied_at timestamp not null,
        applied_revision int8 not null,
        name varchar(128) not null,
        policy_version varchar(64) not null,
        source_revision int8 not null,
        target_kind varchar(16) not null,
        category_code varchar(64) not null,
        primary key (publication_id)
    );

create table gcare_review_decision (
       decision_id varchar(36) not null,
        decided_at timestamp not null,
        decision_no int8 not null,
        item_key varchar(73) not null,
        policy_version varchar(64) not null,
        reason_enc bytea not null,
        result varchar(16) not null,
        reviewer_member_id varchar(255) not null,
        valid_from varchar(10),
        valid_to varchar(10),
        credential_id varchar(36),
        previous_decision_id varchar(36),
        publication_id varchar(36) not null,
        submission_id varchar(36) not null,
        primary key (decision_id)
    );

create table gcare_satisfaction_review (
       match_request_id varchar(36) not null,
        caregiver_id varchar(255) not null,
        completed boolean not null,
        completed_at timestamp not null,
        created_at timestamp not null,
        review_text_enc bytea,
        reviewed_at timestamp not null,
        reviewer_member_id varchar(255) not null,
        score int4,
        unused_reason_code varchar(32),
        updated_at timestamp not null,
        usage_flag varchar(16) not null,
        primary key (match_request_id)
    );

create table gcare_voucher_account (
       member_id varchar(255) not null,
        current_version_id varchar(36) not null,
        revision int8 not null,
        updated_at timestamp not null,
        primary key (member_id)
    );

create table gcare_voucher_account_proof (
       proof_id varchar(36) not null,
        byte_size int8 not null,
        content_checksum varchar(64) not null,
        content_enc bytea not null,
        created_at timestamp not null,
        filename_enc bytea not null,
        media_type varchar(64) not null,
        member_id varchar(255) not null,
        proof_no int4 not null,
        revision int8 not null,
        scan_status varchar(16) not null,
        version_id varchar(36) not null,
        primary key (proof_id)
    );

create table gcare_voucher_account_version (
       version_id varchar(36) not null,
        account_number_enc bytea not null,
        bank_code varchar(8) not null,
        consent_doc_version int4 not null,
        created_at timestamp not null,
        holder_name_enc bytea not null,
        member_id varchar(255) not null,
        version_no int4 not null,
        primary key (version_id)
    );

create table gcare_voucher_amount_rule (
       amount_rule_id varchar(36) not null,
        amount int8 not null,
        amount_version int4 not null,
        archived_at timestamp,
        category_code varchar(64) not null,
        created_at timestamp not null,
        primary key (amount_rule_id)
    );

create table gcare_voucher_category (
       category_code varchar(64) not null,
        archived_at timestamp,
        name varchar(128) not null,
        revision int8 not null,
        updated_at timestamp not null,
        primary key (category_code)
    );

create table gcare_voucher_category_event (
       event_id varchar(36) not null,
        event_action varchar(16) not null,
        actor_member_id varchar(255) not null,
        name varchar(128) not null,
        occurred_at timestamp not null,
        source_revision int8 not null,
        category_status varchar(16) not null,
        category_code varchar(64) not null,
        primary key (event_id)
    );

create table gcare_voucher_claim (
       claim_id varchar(36) not null,
        account_version_id varchar(36) not null,
        cancelled_at timestamp,
        category_code varchar(64) not null,
        decided_at timestamp,
        eligible_checked_on date not null,
        eligible_valid_from date,
        eligible_valid_to date,
        item_count int4 not null,
        member_id varchar(255) not null,
        reject_reason_enc bytea,
        request_fingerprint varchar(64) not null,
        request_key varchar(36) not null,
        status varchar(16) not null,
        submitted_at timestamp not null,
        total_amount int8 not null,
        primary key (claim_id)
    );

create table gcare_voucher_claim_item (
       claim_item_id varchar(36) not null,
        amount_rule_id varchar(36) not null,
        amount_version int4 not null,
        care_end_at int8 not null,
        care_start_at int8 not null,
        caregiver_id varchar(255) not null,
        category_code varchar(64) not null,
        claim_id varchar(36) not null,
        line_amount int8 not null,
        match_request_id varchar(36) not null,
        primary key (claim_item_id)
    );

create table gcare_voucher_claim_usage_lock (
       match_request_id varchar(36) not null,
        locked_at timestamp not null,
        claim_id varchar(36) not null,
        primary key (match_request_id)
    );

create table gcare_voucher_eligible_event (
       event_id varchar(36) not null,
        event_action varchar(16) not null,
        actor_member_id varchar(255) not null,
        before_category_code varchar(64),
        before_status varchar(16),
        before_valid_from date,
        before_valid_to date,
        category_code varchar(64) not null,
        eligibility_status varchar(16) not null,
        member_id varchar(255) not null,
        occurred_at timestamp not null,
        source_revision int8,
        valid_from date,
        valid_to date,
        primary key (event_id)
    );

create table gcare_voucher_eligible_user (
       member_id varchar(255) not null,
        approved_at timestamp not null,
        category_code varchar(64) not null,
        deleted_at timestamp,
        eligibility_status varchar(16) not null,
        revision int8 not null,
        updated_at timestamp not null,
        valid_from date,
        valid_to date,
        primary key (member_id)
    );

create table gcare_voucher_payout (
       payout_id varchar(36) not null,
        actor_member_id varchar(255) not null,
        amount int8 not null,
        claim_id varchar(36) not null,
        created_at timestamp not null,
        difference_reason_enc bytea,
        paid_on date not null,
        request_fingerprint varchar(64) not null,
        request_key varchar(36) not null,
        sequence_no int4 not null,
        supersedes_payout_id varchar(36),
        transfer_reference varchar(64),
        primary key (payout_id)
    );

create table gcare_work_note (
       note_id varchar(36) not null,
        author_member_id varchar(255) not null,
        author_role varchar(16) not null,
        body_enc bytea not null,
        case_key varchar(128) not null,
        created_at timestamp not null,
        linked_event_id varchar(64),
        request_key varchar(36) not null,
        stage varchar(32) not null,
        subject_id varchar(64) not null,
        subject_type varchar(32) not null,
        visibility varchar(16) not null,
        primary key (note_id)
    );

create table gcare_work_note_attachment (
       attachment_id varchar(36) not null,
        byte_size int8 not null,
        content_checksum varchar(64) not null,
        content_enc bytea not null,
        created_at timestamp not null,
        filename_enc bytea not null,
        inspected_at timestamp,
        inspection_outcome varchar(32),
        media_type varchar(64) not null,
        request_key varchar(36) not null,
        revision int8 not null,
        scan_status varchar(16) not null,
        uploader_member_id varchar(255) not null,
        note_id varchar(36) not null,
        primary key (attachment_id)
    );

alter table if exists gcare_admin_audit 
       add constraint uk_admin_audit_revision unique (entity_id, after_revision);

alter table if exists gcare_calendar_history 
       add constraint uk_calendar_history_revision unique (slot_id, source_revision);

create index ix_calendar_owner_start on gcare_calendar_slot (member_id, start_at);

alter table if exists gcare_care_demand 
       add constraint uk_demand_create_request unique (member_id, create_request_key);

alter table if exists gcare_care_demand_snapshot 
       add constraint uk_demand_snapshot_no unique (demand_id, snapshot_no);

alter table if exists gcare_child 
       add constraint uk_child_create_request unique (member_id, create_request_key);

alter table if exists gcare_consent_history 
       add constraint uk_consent_history_revision unique (member_id, item_code, revision);

alter table if exists gcare_credential_doc 
       add constraint uk_credential_version unique (member_id, document_type, document_version);

alter table if exists gcare_credential_doc 
       add constraint uk_credential_key unique (member_id, request_key);

alter table if exists gcare_credential_inspection 
       add constraint uk_credential_inspection_key unique (member_id, request_key);

alter table if exists gcare_demand_child_snapshot 
       add constraint uk_demand_snapshot_child unique (demand_snapshot_id, child_id);

alter table if exists gcare_image_derivative 
       add constraint uk_image_derivative_variant unique (owner_kind, owner_ref, variant);

alter table if exists gcare_local_account 
       add constraint uk_local_account_member unique (member_id);

alter table if exists gcare_match_confirmed_schedule 
       add constraint uk_match_confirmed_schedule unique (caregiver_id, care_start_at, care_end_at);

create index ix_match_owner_created on gcare_match_request (member_id, created_at);

create index ix_match_schedule_status on gcare_match_request (care_start_at, care_end_at, status);

alter table if exists gcare_notification_attempt 
       add constraint uk_notification_attempt_no unique (dispatch_id, attempt_no);

create index ix_notification_dispatch_due on gcare_notification_dispatch (status, next_attempt_at);

alter table if exists gcare_notification_dispatch 
       add constraint uk_notification_dispatch_target unique (event_id, recipient_member_id, channel);

alter table if exists gcare_notification_event 
       add constraint uk_notification_business_key unique (business_send_key);

alter table if exists gcare_notify_template 
       add constraint uk_notify_template_version unique (template_code, template_version);

alter table if exists gcare_notify_template_history 
       add constraint uk_notify_template_hist_rev unique (template_id, source_revision);

alter table if exists gcare_profile_public 
       add constraint uk_profile_public_version unique (member_id, version_no);

alter table if exists gcare_profile_revision 
       add constraint uk_profile_submission_no unique (member_id, submission_no);

alter table if exists gcare_profile_revision 
       add constraint uk_profile_submission_key unique (member_id, request_key);

alter table if exists gcare_profile_revision 
       add constraint uk_profile_source_revision unique (member_id, source_revision);

alter table if exists gcare_profile_visibility_event 
       add constraint uk_profile_visibility_revision unique (rule_key, source_revision);

alter table if exists gcare_profile_working 
       add constraint uk_profile_working_profile unique (profile_id);

alter table if exists gcare_review_category_event 
       add constraint uk_review_category_event_rev unique (category_code, source_revision);

alter table if exists gcare_review_category_pub 
       add constraint uk_review_category_pub_source unique (category_code, source_revision);

alter table if exists gcare_review_decision 
       add constraint uk_review_decision_item_no unique (submission_id, item_key, decision_no);

alter table if exists gcare_voucher_account_proof 
       add constraint uk_voucher_proof_no unique (version_id, proof_no);

alter table if exists gcare_voucher_account_version 
       add constraint uk_voucher_account_version_no unique (member_id, version_no);

alter table if exists gcare_voucher_amount_rule 
       add constraint uk_voucher_amount_rule_version unique (category_code, amount_version);

alter table if exists gcare_voucher_category_event 
       add constraint uk_voucher_category_event_rev unique (category_code, source_revision);

create index ix_voucher_claim_member on gcare_voucher_claim (member_id, submitted_at);

alter table if exists gcare_voucher_claim 
       add constraint uk_voucher_claim_request unique (member_id, request_key);

create index ix_voucher_claim_item_claim on gcare_voucher_claim_item (claim_id);

create index ix_voucher_claim_item_usage on gcare_voucher_claim_item (match_request_id);

alter table if exists gcare_voucher_claim_item 
       add constraint uk_voucher_claim_item_usage unique (claim_id, match_request_id);

create index ix_voucher_usage_lock_claim on gcare_voucher_claim_usage_lock (claim_id);

alter table if exists gcare_voucher_payout 
       add constraint uk_voucher_payout_sequence unique (claim_id, sequence_no);

alter table if exists gcare_voucher_payout 
       add constraint uk_voucher_payout_request unique (claim_id, request_key);

create index ix_work_note_case on gcare_work_note (case_key, created_at);

create index ix_work_note_subject on gcare_work_note (subject_type, subject_id, created_at);

alter table if exists gcare_work_note 
       add constraint uk_work_note_request unique (author_member_id, request_key);

create index ix_work_note_attachment_note on gcare_work_note_attachment (note_id, created_at);

alter table if exists gcare_work_note_attachment 
       add constraint uk_work_note_attachment_request unique (note_id, request_key);

alter table if exists gcare_activity_report 
       add constraint FKjy163b14t0d9sem02tlt2rm5p 
       foreign key (match_request_id) 
       references gcare_match_request;

alter table if exists gcare_admin_audit 
       add constraint FKnbg6mmu0q9meusfmrljc6d2lp 
       foreign key (after_snapshot_id) 
       references gcare_calendar_history;

alter table if exists gcare_calendar_history 
       add constraint FK75vyxfd883xl7ap01n6vcng7 
       foreign key (slot_id) 
       references gcare_calendar_slot;

alter table if exists gcare_care_demand_snapshot 
       add constraint FKsuwiy5cnhu9e57n10530wlhax 
       foreign key (demand_id) 
       references gcare_care_demand;

alter table if exists gcare_consent 
       add constraint FK44qy7wxdtmi8p1fpp8y5ox6dt 
       foreign key (document_version, item_code) 
       references gcare_consent_document;

alter table if exists gcare_consent_history 
       add constraint FK8cooop0bw5ne99nqr42ap0r36 
       foreign key (document_version, item_code) 
       references gcare_consent_document;

alter table if exists gcare_credential_doc 
       add constraint FKcbx0tun1fyapunlw5bh8h36b5 
       foreign key (member_id) 
       references gcare_profile_working;

alter table if exists gcare_credential_inspection 
       add constraint FKh24nlruy9u9frw87xce3g552b 
       foreign key (credential_id) 
       references gcare_credential_doc;

alter table if exists gcare_credential_selection 
       add constraint FKkqxnhl9r2f9oagedl498upyak 
       foreign key (credential_id) 
       references gcare_credential_doc;

alter table if exists gcare_credential_selection 
       add constraint FKon07jqemmjmcwv4sei700nghg 
       foreign key (member_id) 
       references gcare_profile_working;

alter table if exists gcare_demand_child 
       add constraint FKfb4w94pu7tan3bxx5fpt1bx3n 
       foreign key (child_id) 
       references gcare_child;

alter table if exists gcare_demand_child 
       add constraint FK8krh1oiiiyrprgm1s926v68bi 
       foreign key (demand_id) 
       references gcare_care_demand;

alter table if exists gcare_demand_child_snapshot 
       add constraint FKdjnra8vec4cf4iyehli4tpahc 
       foreign key (demand_snapshot_id) 
       references gcare_care_demand_snapshot;

alter table if exists gcare_local_account_role 
       add constraint FKkeww7ws3nn1g0sbf1xhpx5bt4 
       foreign key (login_id) 
       references gcare_local_account;

alter table if exists gcare_match_confirmed_schedule 
       add constraint FKro03977jouwtihn73g1a9le5k 
       foreign key (match_request_id) 
       references gcare_match_request;

alter table if exists gcare_match_event 
       add constraint FKdb39q4iwqe4bgiyqeghfhffl0 
       foreign key (match_request_id) 
       references gcare_match_request;

alter table if exists gcare_match_request 
       add constraint FK7gwpnbvlo39g1faya91omonap 
       foreign key (demand_id) 
       references gcare_care_demand;

alter table if exists gcare_match_request 
       add constraint FKf4q6nbcgowg6b7uhofhqi0m4c 
       foreign key (demand_snapshot_id) 
       references gcare_care_demand_snapshot;

alter table if exists gcare_match_request_child 
       add constraint FK21brxtemss7x8tacvtdwd1uf1 
       foreign key (child_snapshot_id) 
       references gcare_demand_child_snapshot;

alter table if exists gcare_match_request_child 
       add constraint FKfryhmt4454vi9s0adimqiyxto 
       foreign key (match_request_id) 
       references gcare_match_request;

alter table if exists gcare_notification_attempt 
       add constraint FKmvplf9axlqo041npta52cohgx 
       foreign key (dispatch_id) 
       references gcare_notification_dispatch;

alter table if exists gcare_notification_dispatch 
       add constraint FKiw7os1w7mf60i8jgwj1mn4iht 
       foreign key (event_id) 
       references gcare_notification_event;

alter table if exists gcare_notification_dispatch 
       add constraint FKpf3v17cmf0oudo617d6abrlwk 
       foreign key (fallback_of_dispatch_id) 
       references gcare_notification_dispatch;

alter table if exists gcare_notification_event 
       add constraint FK7i5a5asxj5eji05s8svirt2md 
       foreign key (review_decision_id) 
       references gcare_review_decision;

alter table if exists gcare_notify_template_history 
       add constraint FKhck01eoxhsx14sfahavsv2gqw 
       foreign key (template_id) 
       references gcare_notify_template;

alter table if exists gcare_profile_public 
       add constraint FKoyegyn5ooi47bg4fs3jrdwtg5 
       foreign key (submission_id) 
       references gcare_profile_revision;

alter table if exists gcare_profile_revision 
       add constraint FKpm5p58rh04wklcf8e8ocyh42p 
       foreign key (member_id) 
       references gcare_profile_working;

alter table if exists gcare_profile_submission_credential 
       add constraint FKntm04w3msp9d14ro6jgrubed9 
       foreign key (credential_id) 
       references gcare_credential_doc;

alter table if exists gcare_profile_submission_credential 
       add constraint FK6uqweygnr5a69ofu7i5aad2q7 
       foreign key (submission_id) 
       references gcare_profile_revision;

alter table if exists gcare_profile_visibility_event 
       add constraint FKq9c287ee8i388gpmf2jne218j 
       foreign key (rule_key) 
       references gcare_profile_visibility_rule;

alter table if exists gcare_review_category_event 
       add constraint FKpilybm3b9ylfmkfwwi11aev8h 
       foreign key (category_code) 
       references gcare_review_category;

alter table if exists gcare_review_category_pub 
       add constraint FKbrrjmwqw403hl8724ri8jhyib 
       foreign key (category_code) 
       references gcare_review_category;

alter table if exists gcare_review_decision 
       add constraint FK7apdjku1qxjniy4hpug7smwga 
       foreign key (credential_id) 
       references gcare_credential_doc;

alter table if exists gcare_review_decision 
       add constraint FK85d7mij4cof0o9ycsrb2pntag 
       foreign key (previous_decision_id) 
       references gcare_review_decision;

alter table if exists gcare_review_decision 
       add constraint FKsqcitl4efqiwrr42gdgyng6bx 
       foreign key (publication_id) 
       references gcare_review_category_pub;

alter table if exists gcare_review_decision 
       add constraint FK25y9l89wq7y815tu0hgr90qbj 
       foreign key (submission_id) 
       references gcare_profile_revision;

alter table if exists gcare_satisfaction_review 
       add constraint FK1dludua4wctsy6barjujrs8k2 
       foreign key (match_request_id) 
       references gcare_match_request;

alter table if exists gcare_voucher_category_event 
       add constraint FKf0fw3m7aylv6f9k7rbkglfmpw 
       foreign key (category_code) 
       references gcare_voucher_category;

alter table if exists gcare_voucher_claim_usage_lock 
       add constraint FK7jugrdgeexbckjckgri1imhmx 
       foreign key (claim_id) 
       references gcare_voucher_claim;

alter table if exists gcare_work_note_attachment 
       add constraint FK39bkuy2jcw2eg1t311252jq9g 
       foreign key (note_id) 
       references gcare_work_note;

