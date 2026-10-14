package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.security.SensitiveFieldCipher;
import kr.gcare.service.*;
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
public class AdminProfileApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private CaregiverProfileService profiles;
    @Autowired private SensitiveFieldCipher cipher;
    private MockMvc mvc;
    private JdbcTemplate jdbc;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("review-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication caregiver=member("applicant-one","Synthetic",MemberRole.CAREGIVER);
    private String first;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "review-terms",1,"Synthetic","Test only",true,"CAREGIVER",true,new Timestamp(0));
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.profile.required-fields","NONE");
        policy.put("gcare.profile.submission-policy-version","review-v1");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("review-test-policy",policy));
        consents.changeOwn(caregiver,"review-terms",1,ConsentState.AGREED,-1L);
        first=submit(caregiver,-1,"first-secret");
        submit(caregiver,0,"second-secret");
        Authentication other=member("applicant-two","Synthetic",MemberRole.CAREGIVER);
        consents.changeOwn(other,"review-terms",1,ConsentState.AGREED,-1L);submit(other,-1,"other-secret");
        jdbc.update("update gcare_profile_revision set submitted_at=? where submission_id=?",Timestamp.valueOf("2026-10-01 00:00:00"),first);
        jdbc.update("update gcare_profile_revision set submitted_at=? where submission_id<>?",Timestamp.valueOf("2026-10-02 00:00:00"),first);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String submit(Authentication actor,long revision,String text) {
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=revision;input.selfIntroduction=text;input.birthYearMonth="1970-05";
        long saved=((Number)profiles.replace(actor,input).get("revision")).longValue();
        ProfileSubmissionInput submission=new ProfileSubmissionInput();submission.expectedRevision=saved;
        return (String)profiles.submit(actor,UUID.randomUUID().toString(),submission).get("submissionId");
    }
    private JsonNode list(String url) throws Exception {
        return json.readTree(mvc.perform(get(url).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    @Test public void filtersAndPagesAllApplicantsWithoutReturningPrivatePayload() throws Exception {
        JsonNode all=list("/api/admin/profile-submissions?size=2&sort=submittedAt,asc");
        assertEquals(3,all.get("total").asInt());assertEquals(2,all.get("items").size());
        assertEquals(first,all.get("items").get(0).get("submissionId").asText());
        assertFalse(all.toString().contains("first-secret"));assertFalse(all.toString().contains("birthYearMonth"));
        assertFalse(all.toString().contains("requestKey"));assertFalse(all.toString().contains("payload"));
        assertEquals(1,list("/api/admin/profile-submissions?size=2&page=1&sort=submittedAt,asc").get("items").size());
        assertEquals(2,list("/api/admin/profile-submissions?memberId=applicant-one").get("total").asInt());
        assertEquals(1,list("/api/admin/profile-submissions?q=applicant-two&policyVersion=review-v1").get("total").asInt());
        assertEquals(0,list("/api/admin/profile-submissions?q=%25").get("total").asInt());
        assertEquals(1,list("/api/admin/profile-submissions?submittedFrom=2026-10-01&submittedBefore=2026-10-02").get("total").asInt());
    }
    @Test public void adminReadsImmutableSubmittedSnapshotAndCorruptListDoesNotDecrypt() throws Exception {
        CaregiverProfileInput edit=new CaregiverProfileInput();edit.expectedRevision=1L;edit.selfIntroduction="edited-working";
        profiles.replace(caregiver,edit);
        mvc.perform(get("/api/admin/profile-submissions/"+first).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(containsString("first-secret")))
            .andExpect(content().string(not(containsString("edited-working")))).andExpect(content().string(containsString("\"credentials\":[]")));
        jdbc.update("update gcare_profile_revision set payload_enc=? where submission_id=?",new byte[]{1,2,3},first);
        assertEquals(3,list("/api/admin/profile-submissions").get("total").asInt());
        mvc.perform(get("/api/admin/profile-submissions/"+first).with(authentication(admin))).andExpect(status().isServiceUnavailable());
    }
    @Test public void rejectsWrongRolesBadFiltersAndMutation() throws Exception {
        mvc.perform(get("/api/admin/profile-submissions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/profile-submissions/"+first).with(authentication(caregiver))).andExpect(status().isForbidden());
        try { profiles.adminSubmission(caregiver,first);fail("Service must enforce administrator role"); }
        catch(CaregiverProfileFailure failure) { assertEquals(403,failure.getStatus()); }
        try { profiles.adminSubmissions(caregiver,0,20,"","","","","","submittedAt,desc");fail("Service must enforce administrator role"); }
        catch(CaregiverProfileFailure failure) { assertEquals(403,failure.getStatus()); }
        for(String query:Arrays.asList("sort=payload,asc","size=101","page=-1","submittedFrom=2026-02-30",
                "submittedFrom=2026-10-02&submittedBefore=2026-10-01"))
            mvc.perform(get("/api/admin/profile-submissions?"+query).with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/profile-submissions/not-an-id").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/profile-submissions/"+first+".json").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/profile-submissions/"+UUID.randomUUID()).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/profile-submissions/"+first).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
    }
    private String file(String owner,String filename) {
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_credential_doc (credential_id,member_id,document_type,document_version,request_key,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision,archived_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,owner,"QUALIFICATION",jdbc.queryForObject("select count(*) from gcare_credential_doc where member_id=?",Long.class,owner)+1,
            UUID.randomUUID().toString(),cipher.encrypt(filename,id,owner,"credentialFilename"),new byte[]{1,2,3},
            String.join("",Collections.nCopies(64,"0")),"application/pdf",39,"QUARANTINED",new Timestamp(0),0,new Timestamp(0));
        return id;
    }
    @Test public void detailIncludesOnlyLinkedEvidenceMetadataAndPreservesArchivedVersion() throws Exception {
        String linked=file("applicant-one","old-synthetic.pdf"),unlinked=file("applicant-one","unlinked-secret.pdf");
        jdbc.update("insert into gcare_profile_submission_credential (submission_id,credential_id) values(?,?)",first,linked);
        JsonNode detail=json.readTree(mvc.perform(get("/api/admin/profile-submissions/"+first).with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,detail.get("credentials").size());assertEquals(linked,detail.get("credentials").get(0).get("credentialId").asText());
        assertEquals("old-synthetic.pdf",detail.get("credentials").get(0).get("filename").asText());
        assertEquals("QUARANTINED",detail.get("credentials").get(0).get("scanStatus").asText());
        assertFalse(detail.get("credentials").get(0).get("archivedAt").isNull());
        assertFalse(detail.toString().contains(unlinked));assertFalse(detail.toString().contains("content_checksum"));
        assertFalse(detail.get("credentials").get(0).has("content"));
        String foreign=file("applicant-two","foreign-secret.pdf");
        jdbc.update("insert into gcare_profile_submission_credential (submission_id,credential_id) values(?,?)",first,foreign);
        mvc.perform(get("/api/admin/profile-submissions/"+first).with(authentication(admin))).andExpect(status().isServiceUnavailable())
            .andExpect(content().string(not(containsString("foreign-secret"))));
    }
    @Test public void adminPageUsesSharedCdnTableAndRoleNavigation() throws Exception {
        mvc.perform(get("/admin/profile-submissions").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-admin-profile-history")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get("/admin").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/admin/profile-submissions\"")));
    }
}
