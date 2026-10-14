package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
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
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class CaregiverProfileApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc; private JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private final Authentication user = member("profile-owner", "Test", MemberRole.CAREGIVER);
    private Map<String,Object> policy;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.execute("alter table gcare_consent_history drop constraint if exists test_history_revision");
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        policy=new HashMap<>();policy.put("gcare.profile.deletion-mode","CLEAR_WORKING");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("profile-test-policy",policy));
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String payload(long revision) {
        return "{\"gender\":\"test\",\"birthYearMonth\":\"1970-05\",\"qualifications\":[\"synthetic-qualification\"],"
            +"\"experiences\":[\"synthetic-experience\"],\"availableAgeBands\":[\"test-age\"],\"careTypes\":[\"test-type\"],"
            +"\"regionCodes\":[\"test-region\"],\"activityTime\":\"synthetic-time\",\"desiredHourlyRate\":12345.67,"
            +"\"emergencyCareAvailable\":false,\"selfIntroduction\":\"synthetic-introduction\",\"expectedRevision\":"+revision+"}";
    }
    private JsonNode save(long revision) throws Exception {
        return json.readTree(mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf())
            .contentType("application/json").content(payload(revision))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test public void storesAllFieldsEncryptedAndRetriesWithoutRevisionChange() throws Exception {
        JsonNode a=save(-1), b=save(-1);assertEquals(a.get("revision"),b.get("revision"));
        assertFalse(a.has("memberId"));assertEquals("1970-05",a.get("birthYearMonth").asText());
        byte[] packet=jdbc.queryForObject("select payload_enc from gcare_profile_working where member_id=?",byte[].class,"profile-owner");
        assertFalse(new String(packet,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-introduction"));
        mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(containsString("synthetic-qualification")));
    }
    @Test public void missingWorkingBufferHasExplicitEmptyState() throws Exception {
        Authentication other=member("empty-profile","Test",MemberRole.CAREGIVER);
        consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get("/api/caregiver/profile").with(authentication(other))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"exists\":false"))).andExpect(content().string(containsString("\"revision\":-1")));
    }
    @Test public void unsupportedResponseFormatDoesNotSaveWorkingProfile() throws Exception {
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).accept("application/xml")
            .contentType("application/json").content(payload(-1))).andExpect(status().isNotAcceptable());
        mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"exists\":false")));
    }
    @Test public void staleReplacementAndUnknownOwnerInputAreRejected() throws Exception {
        JsonNode a=save(-1);long revision=a.get("revision").asLong();
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision+5))).andExpect(status().isConflict());
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("\"gender\":", "\"memberId\":\"other\",\"gender\":"))).andExpect(status().isBadRequest());
    }
    @Test public void rolesCsrfAndLatestConsentAreRequired() throws Exception {
        mvc.perform(get("/api/caregiver/profile").with(authentication(member("plain-user","Test",MemberRole.USER)))).andExpect(status().isForbidden());
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).contentType("application/json").content(payload(-1))).andExpect(status().isForbidden());
        Authentication other=member("unconsented-profile","Test",MemberRole.CAREGIVER);
        mvc.perform(put("/api/caregiver/profile").with(authentication(other)).with(csrf()).contentType("application/json").content(payload(-1)))
            .andExpect(status().isForbidden());
    }
    @Test public void malformedDateNegativeRateAndDuplicateCodesAreRejected() throws Exception {
        for(String bad:Arrays.asList(payload(-1).replace("1970-05","1970-13"),payload(-1).replace("12345.67","-1"),
                payload(-1).replace("[\"test-region\"]","[\"test-region\",\"test-region\"]"))) {
            mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json").content(bad))
                .andExpect(status().isBadRequest());
        }
    }
    @Test public void deletionRequiresPolicyAndStrongRevisionThenLeavesNoDraftData() throws Exception {
        long revision=save(-1).get("revision").asLong();policy.put("gcare.profile.deletion-mode","");
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf()).header("If-Match","\""+revision+"\""))
            .andExpect(status().isServiceUnavailable());
        policy.put("gcare.profile.deletion-mode","CLEAR_WORKING");
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf()).header("If-Match","\"999\""))
            .andExpect(status().isPreconditionFailed());
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf()).header("If-Match","\""+revision+"\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"exists\":false"))).andExpect(content().string(not(containsString("synthetic-introduction"))));
    }
    @Test public void fullReplacementIsPrivateAndRevokedConsentStopsRead() throws Exception {
        long revision=save(-1).get("revision").asLong();
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content("{\"selfIntroduction\":\"new-draft\",\"expectedRevision\":"+revision+"}"))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString("synthetic-qualification"))));
        Authentication other=member("separate-profile","Test",MemberRole.CAREGIVER);
        consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get("/api/caregiver/profile").with(authentication(other))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("new-draft"))));
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andExpect(status().isForbidden());
    }
    @Test public void clearedWorkingBufferCanBeRestartedWithItsCurrentRevision() throws Exception {
        long revision=save(-1).get("revision").asLong();
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf()).header("If-Match","\""+revision+"\""))
            .andExpect(status().isNoContent());
        JsonNode empty=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(save(empty.get("revision").asLong()).get("exists").asBoolean());
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_profile_working where member_id=?",Integer.class,"profile-owner"));
    }
    private JsonNode submit(long revision,String key) throws Exception {
        return json.readTree(mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",key).contentType("application/json").content("{\"expectedRevision\":"+revision+"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    private void submissionPolicy() {
        policy.put("gcare.profile.required-fields","gender,birthYearMonth,qualifications,emergencyCareAvailable");
        policy.put("gcare.profile.submission-policy-version","synthetic-v1");
    }
    @Test public void submissionIsImmutableAfterEditingAndClearingWorkingBuffer() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();
        JsonNode submitted=submit(revision,UUID.randomUUID().toString());String id=submitted.get("submissionId").asText();
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","later-draft"))).andExpect(status().isOk());
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf()).header("If-Match","\""+(revision+1)+"\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/caregiver/profile/submissions/"+id).with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("synthetic-introduction"))).andExpect(content().string(not(containsString("later-draft"))));
        byte[] packet=jdbc.queryForObject("select payload_enc from gcare_profile_revision where submission_id=?",byte[].class,id);
        assertFalse(new String(packet,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-introduction"));
    }
    @Test public void retriesKeepOneSubmissionAndKeyTracksOriginalWorkingRevision() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();String key=UUID.randomUUID().toString();
        JsonNode a=submit(revision,key),b=submit(revision,key);
        assertEquals(a.get("submissionId"),b.get("submissionId"));
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+revision+"}" )).andExpect(status().isConflict());
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","later-draft"))).andExpect(status().isOk());
        assertEquals(a.get("submissionId"),submit(revision,key).get("submissionId"));
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"expectedRevision\":"+(revision+1)+"}"))
            .andExpect(status().isConflict());
        JsonNode next=submit(revision+1,UUID.randomUUID().toString());assertEquals(2,next.get("submissionNo").asInt());
        assertEquals(Integer.valueOf(2),jdbc.queryForObject("select count(*) from gcare_profile_revision",Integer.class));
    }
    @Test public void submissionRequiresConfiguredPolicyRequiredFieldsAndCurrentRevision() throws Exception {
        long revision=save(-1).get("revision").asLong();
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"expectedRevision\":"+revision+"}"))
            .andExpect(status().isServiceUnavailable());
        submissionPolicy();policy.put("gcare.profile.required-fields","unknownField");
        mvc.perform(get("/api/caregiver/profile/form-policy").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"submissionAvailable\":false")));
        submissionPolicy();policy.put("gcare.profile.required-fields","selfIntroduction");
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content("{\"expectedRevision\":"+revision+"}" )).andExpect(status().isOk());
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"expectedRevision\":"+(revision+1)+"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"expectedRevision\":"+revision+"}"))
            .andExpect(status().isConflict());
    }
    @Test public void ownHistoryIsPagedAndOtherMembersCannotReadSnapshot() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();String id=submit(revision,UUID.randomUUID().toString()).get("submissionId").asText();
        mvc.perform(get("/api/caregiver/profile/submissions?page=0&size=1").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"total\":1"))).andExpect(content().string(not(containsString("synthetic-introduction"))));
        Authentication other=member("other-submission","Test",MemberRole.CAREGIVER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get("/api/caregiver/profile/submissions/"+id).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get("/api/caregiver/profile/submissions?q=synthetic&sort=submittedAt,asc").with(authentication(other)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get("/api/caregiver/profile/submissions?page=-1").with(authentication(user))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"expectedRevision\":"+revision+"}" )).andExpect(status().isForbidden());
    }
    @Test public void submittedWorkingStateAndPolicySnapshotSurvivePolicyChange() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();String key=UUID.randomUUID().toString();
        JsonNode submission=submit(revision,key);
        mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"writeStatus\":\"SUBMITTED\"")));
        policy.put("gcare.profile.required-fields","selfIntroduction");policy.put("gcare.profile.submission-policy-version","synthetic-v2");
        mvc.perform(get("/api/caregiver/profile/submissions/"+submission.get("submissionId").asText()).with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-v1")))
            .andExpect(content().string(containsString("emergencyCareAvailable")));
        policy.put("gcare.profile.required-fields","");
        assertEquals(submission.get("submissionId"),submit(revision,key).get("submissionId"));
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","edited-after-submit"))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"writeStatus\":\"DRAFT\"")));
    }
    @Test public void encryptedSnapshotCannotBeMovedToAnotherSubmission() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();
        String first=submit(revision,UUID.randomUUID().toString()).get("submissionId").asText();
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","next-version"))).andExpect(status().isOk());
        String second=submit(revision+1,UUID.randomUUID().toString()).get("submissionId").asText();
        byte[] packet=jdbc.queryForObject("select payload_enc from gcare_profile_revision where submission_id=?",byte[].class,first);
        jdbc.update("update gcare_profile_revision set payload_enc=? where submission_id=?",packet,second);
        mvc.perform(get("/api/caregiver/profile/submissions/"+second).with(authentication(user)))
            .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("synthetic-introduction"))));
    }
    @Test public void caregiverPageHasSeparateDraftAndSubmitActions() throws Exception {
        submissionPolicy();
        mvc.perform(get("/caregiver/profile").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-profile-manager")))
            .andExpect(content().string(containsString("data-profile-submit")))
            .andExpect(content().string(containsString("name=\"desiredHourlyRate\"")))
            .andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get("/caregiver").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/caregiver/profile\"")));
    }
    @Test public void submissionHistoryFiltersWholeResultBeforePagingAndSortsStably() throws Exception {
        submissionPolicy();long revision=save(-1).get("revision").asLong();
        submit(revision,UUID.randomUUID().toString());
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","second"))).andExpect(status().isOk());
        policy.put("gcare.profile.submission-policy-version","synthetic-v2");submit(revision+1,UUID.randomUUID().toString());
        JsonNode selected=json.readTree(mvc.perform(get("/api/caregiver/profile/submissions?q=v2&size=1&sort=submissionNo,asc")
            .with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,selected.get("total").asInt());assertEquals(2,selected.get("items").get(0).get("submissionNo").asInt());
        mvc.perform(get("/api/caregiver/profile/submissions?policyVersion=synthetic-v1&sourceRevision=0")
            .with(authentication(user))).andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":1")));
        JsonNode ordered=json.readTree(mvc.perform(get("/api/caregiver/profile/submissions?size=1&sort=submissionNo,asc")
            .with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2,ordered.get("total").asInt());assertEquals(1,ordered.get("items").get(0).get("submissionNo").asInt());
        JsonNode secondPage=json.readTree(mvc.perform(get("/api/caregiver/profile/submissions?size=1&page=1&sort=submissionNo,asc")
            .with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2,secondPage.get("total").asInt());assertEquals(2,secondPage.get("items").get(0).get("submissionNo").asInt());
        mvc.perform(get("/api/caregiver/profile/submissions?q=%25").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get("/api/caregiver/profile/submissions?sort=payload,asc").with(authentication(user)))
            .andExpect(status().isBadRequest());
    }
    @Test public void fullHistoryPageLoadsTanStackAndAuthenticatedControls() throws Exception {
        mvc.perform(get("/caregiver/profile/submissions").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-profile-history")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("data-table-filters")));
    }
    @Test public void digitsOnlySearchMatchesSubmissionNumberRatherThanPolicyDigits() throws Exception {
        submissionPolicy();policy.put("gcare.profile.submission-policy-version","12");
        long revision=save(-1).get("revision").asLong();submit(revision,UUID.randomUUID().toString());
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(revision).replace("synthetic-introduction","second"))).andExpect(status().isOk());
        submit(revision+1,UUID.randomUUID().toString());
        JsonNode result=json.readTree(mvc.perform(get("/api/caregiver/profile/submissions?q=2").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,result.get("total").asInt());assertEquals(2,result.get("items").get(0).get("submissionNo").asInt());
        JsonNode tied=json.readTree(mvc.perform(get("/api/caregiver/profile/submissions?sort=policyVersion,asc").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2,tied.get("items").get(0).get("submissionNo").asInt());
    }
}
