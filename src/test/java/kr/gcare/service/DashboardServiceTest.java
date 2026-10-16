package kr.gcare.service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.MemberRole;
import kr.gcare.support.ApprovedCaregiverFixture;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;

import static org.junit.Assert.*;

/** Role status cards count only what the rules in docs/krds-design-review.md say, and only the signed-in member's own data. */
@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class DashboardServiceTest {
    private static final long HOUR = 3600_000L;
    private static final String[] TABLES = {"gcare_credential_doc", "gcare_voucher_claim", "gcare_calendar_slot", "gcare_satisfaction_review", "gcare_activity_report",
        "gcare_match_confirmed_schedule", "gcare_match_request", "gcare_care_demand_snapshot", "gcare_demand_child", "gcare_care_demand", "gcare_child",
        "gcare_notification_attempt", "gcare_notification_dispatch", "gcare_notification_event"};
    @Autowired private DashboardService service;
    @Autowired private DataSource dataSource;
    @Autowired private ApplicationContext context;
    private JdbcTemplate jdbc;
    private ApprovedCaregiverFixture caregivers;
    private final long now = System.currentTimeMillis();
    private long credentialVersion;

    @Before public void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("set referential_integrity false");
        wipe();
        jdbc.update("delete from gcare_consent_history");
        jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms", 1, "Test", "Synthetic", true, "CAREGIVER", true, new Timestamp(0));
        caregivers = new ApprovedCaregiverFixture(context, jdbc);
        caregivers.clearData();
    }

    @After public void tearDown() {
        wipe();
        jdbc.update("delete from gcare_consent_history");
        jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        caregivers.cleanup();
        jdbc.execute("set referential_integrity true");
    }

    private void wipe() { for (String table : TABLES) jdbc.update("delete from " + table); }

    private Map<String, DashboardCard> cards(MemberRole role, String member) {
        Map<String, DashboardCard> result = new LinkedHashMap<>();
        for (DashboardCard card : service.cardsFor(role, member)) result.put(card.getLabel(), card);
        return result;
    }

    private String match(String user, String caregiver, String status, long end) {
        String demand = UUID.randomUUID().toString(), snapshot = UUID.randomUUID().toString(), id = UUID.randomUUID().toString();
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            id, user, demand, snapshot, caregiver, status, end - HOUR, end, false, false, new Timestamp(0), new Timestamp(0));
        return id;
    }

    private void report(String id, String flag) {
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,reported_at,created_at,updated_at) values(?,?,?,?,?,?)",
            id, "x", flag, new Timestamp(0), new Timestamp(0), new Timestamp(0));
    }

    private void review(String id, String usage) {
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?)",
            id, "x", "x", usage, true, new Timestamp(0), new Timestamp(0), new Timestamp(0), new Timestamp(0));
    }

    private void child(String member, String status, boolean archived) {
        jdbc.update("insert into gcare_child (child_id,member_id,create_request_key,write_status,revision,created_at,updated_at,archived_at) values(?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), member, UUID.randomUUID().toString(), status, 0, new Timestamp(0), new Timestamp(0), archived ? new Timestamp(1) : null);
    }

    private void demand(String member, String status, Long endAt, boolean archived) {
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,care_end_at,revision,created_at,updated_at,archived_at) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), member, UUID.randomUUID().toString(), status, endAt == null ? null : utc(endAt), 0, new Timestamp(0), new Timestamp(0), archived ? new Timestamp(1) : null);
    }

    /** The persistence unit reads timestamps as UTC (hibernate.jdbc.time_zone), so raw inserts write the UTC wall time. */
    private static Timestamp utc(long millis) { return Timestamp.valueOf(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), java.time.ZoneOffset.UTC)); }

    private void claim(String member, String status) {
        jdbc.update("insert into gcare_voucher_claim (claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), member, UUID.randomUUID().toString(), "f", status, new Timestamp(0), "c", java.sql.Date.valueOf(LocalDate.now()), "a", 0L, 0);
    }

    private void slot(String member, String kind, long end, boolean archived) {
        jdbc.update("insert into gcare_calendar_slot (slot_id,member_id,kind,start_at,end_at,revision,updated_at,archived_at) values(?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), member, kind, end - HOUR, end, 0, new Timestamp(0), archived ? new Timestamp(1) : null);
    }

    private void dispatch(String status) {
        String event = UUID.randomUUID().toString();
        jdbc.update("insert into gcare_notification_event (event_id,business_send_key,event_kind,recipient_member_id,created_at) values(?,?,?,?,?)",
            event, "K:" + event, "MATCH_REQUESTED", "x", new Timestamp(0));
        jdbc.update("insert into gcare_notification_dispatch (dispatch_id,event_id,channel,recipient_member_id,status,attempt_count,version,created_at,updated_at) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), event, "SMS", "x", status, 0, 0, new Timestamp(0), new Timestamp(0));
    }

    private void credential(String member, boolean archived) {
        jdbc.update("insert into gcare_credential_doc (credential_id,member_id,document_type,document_version,request_key,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision,archived_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), member, "QUALIFICATION", ++credentialVersion, UUID.randomUUID().toString(), new byte[] {1}, new byte[] {1}, "c", "image/png", 1L, "CLEAN", new Timestamp(0), 0, archived ? new Timestamp(1) : null);
    }

    @Test public void userCardsCountOnlyTheSignedInMembersOwnData() {
        child("u1", "COMPLETE", false); child("u1", "COMPLETE", false); child("u1", "DRAFT", false); child("u1", "COMPLETE", true); child("u2", "COMPLETE", false);
        demand("u1", "COMPLETE", now + 24 * HOUR, false); demand("u1", "COMPLETE", null, false);
        demand("u1", "COMPLETE", now - HOUR, false); demand("u1", "DRAFT", now + HOUR, false); demand("u1", "COMPLETE", now + HOUR, true); demand("u2", "COMPLETE", now + HOUR, false);
        match("u1", "c1", "REQUESTED", now + 48 * HOUR); match("u1", "c2", "APPROVED", now + 48 * HOUR); match("u2", "c1", "REQUESTED", now + 48 * HOUR);
        match("u1", "c1", "CONFIRMED", now + 72 * HOUR); match("u2", "c1", "CONFIRMED", now + 72 * HOUR);
        String done = match("u1", "c1", "CONFIRMED", now - 24 * HOUR), reviewed = match("u1", "c1", "CONFIRMED", now - 48 * HOUR);
        match("u2", "c1", "CONFIRMED", now - 24 * HOUR); match("u1", "c1", "CANCELLED", now - 24 * HOUR);
        review(reviewed, "USED");
        claim("u1", "SUBMITTED"); claim("u1", "APPROVED"); claim("u1", "PAID"); claim("u1", "REJECTED"); claim("u1", "CANCELLED"); claim("u2", "SUBMITTED");

        Map<String, DashboardCard> cards = cards(MemberRole.USER, "u1");
        assertEquals("2건", cards.get("등록한 자녀").getValue());
        assertEquals("2건", cards.get("진행 중인 돌봄 수요").getValue());
        assertEquals("1건", cards.get("돌보미 답변 대기").getValue());
        assertEquals("1건", cards.get("확정된 돌봄 일정").getValue());
        assertEquals("1건", cards.get("만족도·후기 작성 필요").getValue());
        assertTrue(cards.get("만족도·후기 작성 필요").isAttention());
        assertEquals("2건", cards.get("처리 중인 바우처 청구").getValue());
        assertEquals("아이정보 관리", cards.get("등록한 자녀").getMenu());

        Map<String, DashboardCard> nobody = cards(MemberRole.USER, "u3");
        for (DashboardCard card : nobody.values()) { assertEquals("0건", card.getValue()); assertTrue(card.isEmpty()); assertFalse(card.isAttention()); }
        assertEquals(6, nobody.size());
        assertNotNull(done);
    }

    @Test public void caregiverCardsCountOnlyOwnDataAndShowProfileReviewState() {
        assertEquals("작성 전", cards(MemberRole.CAREGIVER, "cg1").get("프로필 심사 상태").getValue());
        caregivers.resubmit("cg1");
        assertEquals("심사 중", cards(MemberRole.CAREGIVER, "cg1").get("프로필 심사 상태").getValue());
        caregivers.decide("cg1", "SUPPLEMENT", null, null);
        assertEquals("보완 요청", cards(MemberRole.CAREGIVER, "cg1").get("프로필 심사 상태").getValue());
        caregivers.decide("cg1", "REJECT", null, null);
        assertEquals("반려", cards(MemberRole.CAREGIVER, "cg1").get("프로필 심사 상태").getValue());
        caregivers.decide("cg1", "APPROVE", "2000-01-01", "2999-12-31");
        DashboardCard approved = cards(MemberRole.CAREGIVER, "cg1").get("프로필 심사 상태");
        assertEquals("승인", approved.getValue());
        assertFalse(approved.isAttention());
        assertEquals("작성 전", cards(MemberRole.CAREGIVER, "cg2").get("프로필 심사 상태").getValue());

        credential("cg1", false); credential("cg1", false); credential("cg1", true);
        slot("cg1", "AVAILABLE", now + 24 * HOUR, false); slot("cg1", "AVAILABLE", now - 48 * HOUR, false);
        slot("cg1", "BLOCKED", now + 24 * HOUR, false); slot("cg1", "AVAILABLE", now + 24 * HOUR, true); slot("cg2", "AVAILABLE", now + 24 * HOUR, false);
        match("u1", "cg1", "REQUESTED", now + 48 * HOUR); match("u1", "cg2", "REQUESTED", now + 48 * HOUR); match("u1", "cg1", "APPROVED", now + 48 * HOUR);
        String reported = match("u1", "cg1", "CONFIRMED", now - 24 * HOUR);
        match("u1", "cg1", "CONFIRMED", now - 48 * HOUR); match("u1", "cg2", "CONFIRMED", now - 48 * HOUR); match("u1", "cg1", "CONFIRMED", now + 48 * HOUR);
        report(reported, "ACTIVE");

        Map<String, DashboardCard> cards = cards(MemberRole.CAREGIVER, "cg1");
        assertEquals("2건", cards.get("제출한 증빙").getValue());
        assertEquals("1건", cards.get("오늘 이후 가능 일정").getValue());
        assertEquals("1건", cards.get("내 답변 대기 요청").getValue());
        assertEquals("1건", cards.get("활동 실적 등록 필요").getValue());
        assertEquals("받은 신청", cards.get("내 답변 대기 요청").getMenu());
        assertEquals("0건", cards(MemberRole.CAREGIVER, "cg3").get("내 답변 대기 요청").getValue());
    }

    @Test public void adminCardsCountSubmissionsExpiriesRequestsMismatchesClaimsAndFailures() {
        caregivers.resubmit("pending-1");
        caregivers.resubmit("decided-1"); caregivers.decide("decided-1", "APPROVE", "2000-01-01", LocalDate.now().plusDays(10).toString());
        caregivers.resubmit("decided-2"); caregivers.decide("decided-2", "APPROVE", "2000-01-01", LocalDate.now().plusDays(200).toString());
        caregivers.resubmit("pending-2"); caregivers.decide("pending-2", "APPROVE", "2000-01-01", "2999-12-31"); caregivers.resubmit("pending-2");

        match("u1", "c1", "REQUESTED", now + HOUR); match("u2", "c2", "APPROVED", now + HOUR); match("u2", "c2", "CONFIRMED", now + HOUR); match("u2", "c2", "CANCELLED", now + HOUR);
        String conflict = match("u1", "c1", "CONFIRMED", now - 24 * HOUR), agree = match("u1", "c1", "CONFIRMED", now - 48 * HOUR);
        report(conflict, "INACTIVE"); review(conflict, "USED"); report(agree, "ACTIVE"); review(agree, "USED");
        claim("a", "SUBMITTED"); claim("b", "SUBMITTED"); claim("b", "APPROVED"); claim("b", "PAID"); claim("b", "REJECTED");
        dispatch("FAILED"); dispatch("GIVEN_UP"); dispatch("SENT"); dispatch("PENDING");

        Map<String, DashboardCard> cards = cards(MemberRole.ADMIN, "admin");
        assertEquals("2건", cards.get("심사 대기 제출본").getValue());
        assertEquals("1건", cards.get("만료 예정 승인").getValue());
        assertEquals("2건", cards.get("진행 중인 매칭 요청").getValue());
        assertEquals("1건", cards.get("실적·후기 불일치").getValue());
        assertEquals("3건", cards.get("바우처 청구 처리 대기").getValue());
        assertTrue(cards.get("바우처 청구 처리 대기").getHint().contains("심사 대기 2건"));
        assertEquals("2건", cards.get("알림 발송 실패").getValue());
        assertEquals("심사 만료자", cards.get("만료 예정 승인").getMenu());
        assertEquals(6, cards.size());
    }
}
