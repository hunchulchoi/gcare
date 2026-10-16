package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
public class ChildApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;
    private JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private Map<String, Object> policy;
    private final Authentication user = member("child-owner", "Synthetic user", MemberRole.USER);

    @Before public void setup() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("alter table gcare_consent_history drop constraint if exists test_history_revision");
        jdbc.update("delete from gcare_demand_child");
        jdbc.update("delete from gcare_care_demand");
        jdbc.update("delete from gcare_child");
        jdbc.update("delete from gcare_consent_history");
        jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        for (String code : Arrays.asList("terms", "sensitive")) {
            jdbc.update("insert into gcare_consent_document "
                + "(item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
                code, 1, "Test only", "Synthetic text", "terms".equals(code), "USER", true, new Timestamp(0));
            consents.changeOwn(user, code, 1, ConsentState.AGREED, -1L);
        }
        policy = new HashMap<>();
        policy.put("gcare.consent.sensitive-item-code", "sensitive");
        policy.put("gcare.child.required-fields", "gender,relation,birthYearMonth");
        policy.put("gcare.child.deletion-mode", "ARCHIVE");
        ((ConfigurableEnvironment) context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("child-test-policy", policy));
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String payload(String state, long revision) {
        return "{\"gender\":\"test-gender\",\"relation\":\"test-relation\",\"birthYearMonth\":\"2020-05\","
            + "\"allergy\":\"synthetic-allergy\",\"medication\":\"synthetic-medication\","
            + "\"disabilityDisease\":\"synthetic-condition\",\"notes\":\"synthetic-notes\","
            + "\"writeStatus\":\"" + state + "\",\"expectedRevision\":" + revision + "}";
    }
    private JsonNode create(String key) throws Exception {
        MvcResult result = mvc.perform(post("/api/children").with(authentication(user)).with(csrf())
            .header("Idempotency-Key", key).contentType("application/json").content(payload("DRAFT", -1)))
            .andExpect(status().isCreated()).andExpect(header().string("Location", startsWith("/api/children/")))
            .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test public void encryptsSensitiveFieldsAndRetriesDoNotCreateDuplicates() throws Exception {
        String key = UUID.randomUUID().toString();
        JsonNode first = create(key);
        JsonNode repeated = create(key);
        assertEquals(first.get("childId"), repeated.get("childId"));
        byte[] stored = jdbc.queryForObject("select allergy_enc from gcare_child where child_id=?", byte[].class,
            first.get("childId").asText());
        assertFalse(new String(stored, java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-allergy"));
        mvc.perform(get("/api/children/" + first.get("childId").asText()).with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-allergy")));
        mvc.perform(get("/api/children").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("synthetic-allergy"))));
    }
    @Test public void unsupportedResponseFormatDoesNotCreateChild() throws Exception {
        mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).accept("application/xml")
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(payload("DRAFT",-1)))
            .andExpect(status().isNotAcceptable());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_child",Integer.class).intValue());
    }
    @Test public void unsupportedResponseFormatDoesNotWithdrawConsentOrAppendHistory() throws Exception {
        int before=jdbc.queryForObject("select count(*) from gcare_consent_history",Integer.class);
        mvc.perform(put("/api/me/consents/terms").with(authentication(user)).with(csrf()).accept("application/xml")
            .contentType("application/json").content("{\"documentVersion\":1,\"state\":\"WITHDRAWN\",\"expectedRevision\":0}"))
            .andExpect(status().isNotAcceptable());
        assertEquals(ConsentState.AGREED,consents.ownConsent(user,"terms").get("state"));
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_consent_history",Integer.class).intValue());
    }

    @Test public void rejectsOtherOwnerAndCaregiverEvenWithKnownId() throws Exception {
        String id = create(UUID.randomUUID().toString()).get("childId").asText();
        Authentication other = member("other-owner", "Test", MemberRole.USER);
        mvc.perform(get("/api/children/" + id).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(put("/api/children/" + id).with(authentication(other)).with(csrf())
            .contentType("application/json").content(payload("DRAFT", 0))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/children/" + id).with(authentication(other)).with(csrf()).header("If-Match", "\"0\""))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/children/" + id).with(authentication(member("caregiver", "Test", MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden());
    }

    @Test public void revisionAndCompletionPolicyProtectUpdates() throws Exception {
        String id = create(UUID.randomUUID().toString()).get("childId").asText();
        mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload("COMPLETE", 9))).andExpect(status().isConflict());
        policy.put("gcare.child.required-fields", "");
        mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload("COMPLETE", 0))).andExpect(status().isServiceUnavailable());
        policy.put("gcare.child.required-fields", "gender,relation,birthYearMonth");
        mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload("COMPLETE", 0))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"revision\":1")));
    }

    @Test public void withdrawnSensitiveConsentBlocksDetailAndSensitiveWrites() throws Exception {
        String id = create(UUID.randomUUID().toString()).get("childId").asText();
        consents.changeOwn(user, "sensitive", 1, ConsentState.WITHDRAWN, 0L);
        mvc.perform(get("/api/children/" + id).with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload("DRAFT", 0))).andExpect(status().isForbidden());
        mvc.perform(get("/api/children").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("synthetic-allergy"))));
    }

    @Test public void csrfOwnerInjectionAndMalformedDatesAreRejected() throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/children").with(authentication(user)).header("Idempotency-Key", key)
            .contentType("application/json").content(payload("DRAFT", -1))).andExpect(status().isForbidden());
        mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key", key)
            .contentType("application/json").content(payload("DRAFT", -1).replace("}", ",\"memberId\":\"other\"}")))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key", key)
            .contentType("application/json").content(payload("DRAFT", -1).replace("2020-05", "2020-13")))
            .andExpect(status().isBadRequest());
    }

    @Test public void archiveIsVersionedAndRepeatDeleteIsSafe() throws Exception {
        String id = create(UUID.randomUUID().toString()).get("childId").asText();
        mvc.perform(delete("/api/children/" + id).with(authentication(user)).with(csrf()).header("If-Match", "\"9\""))
            .andExpect(status().isPreconditionFailed());
        policy.put("gcare.child.deletion-mode", "");
        mvc.perform(delete("/api/children/" + id).with(authentication(user)).with(csrf()).header("If-Match", "\"0\""))
            .andExpect(status().isServiceUnavailable());
        policy.put("gcare.child.deletion-mode", "ARCHIVE");
        mvc.perform(delete("/api/children/" + id).with(authentication(user)).with(csrf()).header("If-Match", "\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(delete("/api/children/" + id).with(authentication(user)).with(csrf()).header("If-Match", "\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/children/" + id).with(authentication(user))).andExpect(status().isNotFound());
        assertNotNull(jdbc.queryForObject("select archived_at from gcare_child where child_id=?", Timestamp.class, id));
    }

    @Test public void missingSensitivePolicyAndIncompleteRequiredFieldsDoNotSave() throws Exception {
        policy.put("gcare.consent.sensitive-item-code", "");
        mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType("application/json").content(payload("DRAFT", -1))).andExpect(status().isServiceUnavailable());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject("select count(*) from gcare_child", Integer.class));
        policy.put("gcare.consent.sensitive-item-code", "sensitive");
        String id = create(UUID.randomUUID().toString()).get("childId").asText();
        mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload("COMPLETE", 0).replace("\"test-gender\"", "null")))
            .andExpect(status().isBadRequest());
        assertEquals("DRAFT", jdbc.queryForObject("select write_status from gcare_child where child_id=?", String.class, id));
    }

    @Test public void createKeyCannotChangePayloadAndRepeatedPutDoesNotAdvanceRevision() throws Exception {
        String key = UUID.randomUUID().toString();
        String id = create(key).get("childId").asText();
        mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key", key)
            .contentType("application/json").content(payload("DRAFT", -1).replace("synthetic-notes", "changed-notes")))
            .andExpect(status().isConflict());
        for (int repeat = 0; repeat < 2; repeat++) {
            mvc.perform(put("/api/children/" + id).with(authentication(user)).with(csrf())
                .contentType("application/json").content(payload("COMPLETE", 0)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("\"revision\":1")));
        }
        assertEquals(Long.valueOf(1), jdbc.queryForObject("select revision from gcare_child where child_id=?", Long.class, id));
    }

    @Test public void childPageAndFormPolicyReflectPermissionsAndApprovedSettings() throws Exception {
        create(UUID.randomUUID().toString());
        mvc.perform(get("/user/children").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("data-child-manager")))
            .andExpect(content().string(containsString("아이정보")))
            .andExpect(content().string(containsString("test-relation")))
            .andExpect(content().string(containsString("role=\"dialog\"")))
            .andExpect(content().string(containsString("aria-modal=\"true\"")))
            .andExpect(content().string(containsString("aria-labelledby=\"child-modal-title\"")))
            .andExpect(content().string(containsString("class=\"record-card\"")))
            .andExpect(content().string(containsString("test-relation 아이정보 ")))
            .andExpect(content().string(not(containsString("synthetic-allergy"))));
        mvc.perform(get("/api/children/form-policy").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"completeAvailable\":true")));
        policy.put("gcare.child.required-fields", "");
        policy.put("gcare.child.deletion-mode", "");
        mvc.perform(get("/api/children/form-policy").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"completeAvailable\":false")))
            .andExpect(content().string(containsString("\"archiveAvailable\":false")));
        mvc.perform(get("/user/children").with(authentication(member("caregiver", "Test", MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden());
        consents.changeOwn(user, "terms", 1, ConsentState.WITHDRAWN, 0L);
        mvc.perform(get("/user/children").with(authentication(user))).andExpect(status().isForbidden())
            .andExpect(content().string(containsString("/account/consents")))
            .andExpect(content().string(not(containsString("data-child-manager"))));
    }
}
