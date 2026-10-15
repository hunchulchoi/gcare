package kr.gcare.service;

import java.sql.Timestamp;
import java.util.*;
import javax.persistence.*;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.persistence.consent.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class ConsentPersistenceTest {
    @Autowired private ConsentService service;
    @Autowired private EntityManagerFactory factory;
    @Autowired private DataSource dataSource;
    @Autowired private WebApplicationContext context;
    private JdbcTemplate jdbc;
    private MockMvc mvc;
    private final Authentication user = member("owner-one", "Synthetic user", MemberRole.USER);
    private final Authentication admin = member("admin-one", "Synthetic admin", MemberRole.ADMIN);

    @Before public void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("alter table gcare_consent_history drop constraint if exists test_history_revision");
        jdbc.update("delete from gcare_consent_history");
        jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        seed("terms", 1, true, "<script>synthetic text</script>");
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void seed(String code, int version, boolean required, String body) {
        jdbc.update("insert into gcare_consent_document "
            + "(item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            code, version, "Synthetic document", body, required, "BOTH", true, new Timestamp(0));
    }

    @Test public void savesOrderedAgreementWithdrawalAndReagreement() {
        assertEquals(-1L, service.ownConsents(user).get(0).get("revision"));
        assertEquals("REQUIRED_CONSENT_MISSING", assertThrows(ConsentFailure.class,
            () -> service.requireRequiredConsents(user)).getCode());
        Consent agreed = service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        assertEquals(Long.valueOf(0), agreed.getRevision());
        service.requireRequiredConsents(user);
        service.changeOwn(user, "terms", 1, ConsentState.WITHDRAWN, 0L);
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, 1L);
        List<ConsentHistory> history = service.ownHistory(user, "terms", 0, 20);
        assertEquals(3, history.size());
        assertEquals(ConsentState.AGREED, history.get(0).getAction());
        assertEquals(ConsentState.WITHDRAWN, history.get(1).getAction());
        assertEquals(ConsentState.AGREED, history.get(2).getAction());
        assertEquals(2L, history.get(2).getRevision());
    }

    @Test public void repeatsAreIdempotentAndStaleChangesAreRejected() {
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, 0L);
        assertEquals(1, service.ownHistory(user, "terms", 0, 20).size());
        assertEquals(409, assertThrows(ConsentFailure.class,
            () -> service.changeOwn(user, "terms", 1, ConsentState.WITHDRAWN, -1L)).getStatus());
        assertEquals("CONSENT_WITHDRAWAL_REQUIRED", assertThrows(ConsentFailure.class,
            () -> service.changeOwn(user, "terms", 1, ConsentState.DISAGREED, 0L)).getCode());
    }

    @Test public void newDocumentRequiresReagreementAndOldAgreementCanBeWithdrawn() {
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        seed("terms", 2, true, "new synthetic text");
        assertFalse((Boolean) service.ownConsent(user, "terms").get("satisfied"));
        assertThrows(ConsentFailure.class, () -> service.requireRequiredConsents(user));
        service.changeOwn(user, "terms", 1, ConsentState.WITHDRAWN, 0L);
        service.changeOwn(user, "terms", 2, ConsentState.AGREED, 1L);
        service.requireRequiredConsents(user);
    }

    @Test public void historyFailureRollsBackCurrentStateAndRevision() {
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        jdbc.execute("alter table gcare_consent_history add constraint test_history_revision check (revision < 1)");
        assertThrows(DataIntegrityViolationException.class,
            () -> service.changeOwn(user, "terms", 1, ConsentState.WITHDRAWN, 0L));
        assertEquals(ConsentState.AGREED, service.adminCurrent(admin, "owner-one").get(0).getState());
        assertEquals(Long.valueOf(0), service.adminCurrent(admin, "owner-one").get(0).getRevision());
        assertEquals(1, service.ownHistory(user, "terms", 0, 20).size());
    }

    @Test public void criteriaFiltersEscapeWildcardsAndCountBeforePagination() {
        seed("under_score", 1, false, "synthetic");
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        service.changeOwn(member("owner-two", "Test", MemberRole.USER), "terms", 1, ConsentState.DISAGREED, -1L);
        service.changeOwn(member("owner-three", "Test", MemberRole.USER), "under_score", 1, ConsentState.AGREED, -1L);
        Map<String, Object> page = service.adminPage(admin, false, "", "", "", null, "memberId,asc", 0, 1);
        assertEquals(3L, page.get("total"));
        assertEquals(1, ((List<?>) page.get("items")).size());
        assertEquals(1L, service.adminPage(admin, false, "_", "", "", null, "changedAt,desc", 0, 20).get("total"));
        assertEquals(0L, service.adminPage(admin, false, "%", "", "", null, "changedAt,desc", 0, 20).get("total"));
        assertEquals(1L, service.adminPage(admin, true, "", "owner-two", "terms", ConsentState.DISAGREED,
            "revision,desc", 0, 20).get("total"));
        assertThrows(ConsentFailure.class, () -> service.adminPage(admin, false, "", "", "", null,
            "memberId;drop table,asc", 0, 20));
        assertThrows(ConsentFailure.class, () -> service.adminPage(user, false, "", "", "", null,
            "changedAt,desc", 0, 20));
    }

    @Test public void jpaVersionRejectsASecondStaleWriter() {
        service.changeOwn(user, "terms", 1, ConsentState.DISAGREED, -1L);
        EntityManager first = factory.createEntityManager();
        EntityManager second = factory.createEntityManager();
        try {
            first.getTransaction().begin();
            second.getTransaction().begin();
            Consent a = first.find(Consent.class, new ConsentKey("owner-one", "terms"));
            Consent b = second.find(Consent.class, new ConsentKey("owner-one", "terms"));
            a.change(1, ConsentState.AGREED, new Date());
            first.getTransaction().commit();
            b.change(1, ConsentState.WITHDRAWN, new Date());
            assertThrows(OptimisticLockException.class, () -> second.flush());
        } finally {
            if (first.getTransaction().isActive()) first.getTransaction().rollback();
            if (second.getTransaction().isActive()) second.getTransaction().rollback();
            first.close(); second.close();
        }
        assertEquals(ConsentState.AGREED, service.adminCurrent(admin, "owner-one").get(0).getState());
    }

    @Test public void jsonApiRequiresCsrfRejectsOwnerInjectionAndProtectsAdmin() throws Exception {
        String json = "{\"documentVersion\":1,\"state\":\"AGREED\",\"expectedRevision\":-1}";
        mvc.perform(put("/api/me/consents/terms").with(authentication(user))
            .contentType("application/json").content(json)).andExpect(status().isForbidden());
        mvc.perform(put("/api/me/consents/terms").with(authentication(user)).with(csrf())
            .contentType("application/json").content(json.replace("}", ",\"memberId\":\"other\"}")))
            .andExpect(status().isBadRequest());
        mvc.perform(put("/api/me/consents/terms").with(authentication(user)).with(csrf())
            .contentType("application/json").content(json)).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/admin/consents").with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/consents").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":1")));
        assertNull(service.ownConsent(member("other", "Test", MemberRole.USER), "terms").get("state"));
    }

    @Test public void ownConsentsGetAllowsUserAndCaregiverRejectsAnonymousAndAdminOnly() throws Exception {
        mvc.perform(get("/api/me/consents")).andExpect(status().isUnauthorized())
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(get("/api/me/consents").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/me/consents").with(authentication(member("caregiver-one", "Synthetic caregiver", MemberRole.CAREGIVER))))
            .andExpect(status().isOk());
        // URL isMember allows ADMIN; ownConsents service requires USER or CAREGIVER → 403 ACCESS_DENIED.
        mvc.perform(get("/api/me/consents").with(authentication(admin))).andExpect(status().isForbidden())
            .andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void thymeleafRendersSafeConsentAndAdminPages() throws Exception {
        service.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        mvc.perform(get("/account/consents").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("data-consent-card")))
            .andExpect(content().string(containsString("data-consent-history-toggle")))
            .andExpect(content().string(containsString("data-history-url=\"/api/me/consents/terms/history\"")))
            .andExpect(content().string(containsString("&lt;script&gt;synthetic text&lt;/script&gt;")))
            .andExpect(content().string(not(containsString("<script>synthetic text</script>"))));
        mvc.perform(get("/admin/consents").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("@tanstack/table-core@8.21.3")));
        mvc.perform(get("/account/consents").with(authentication(admin))).andExpect(status().isForbidden());
    }
}
