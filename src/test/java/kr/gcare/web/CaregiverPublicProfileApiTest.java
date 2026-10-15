package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.*;
import kr.gcare.support.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class CaregiverPublicProfileApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private ProfileVisibilityService visibility;
    @Autowired private CaregiverProfileService profiles;
    private MockMvc mvc;private JdbcTemplate jdbc;private ApprovedCaregiverFixture caregivers;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication user=member("public-user","Test",MemberRole.USER);
    private final Authentication admin=member("public-admin","Test",MemberRole.ADMIN);
    private long ruleRevision=-1;
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);clearRules();
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.profile.visibility-policy-version","vis-v1");
        policy.put("gcare.profile.visibility-allowed-fields","qualifications,careTypes,selfIntroduction,desiredHourlyRate");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("public-profile-policy",policy));
        caregivers=new ApprovedCaregiverFixture(context,jdbc);caregivers.clearData();
        caregivers.customizeProfile(i->{i.careTypes=Arrays.asList("INFANT");i.qualifications=Arrays.asList("nurse");i.gender="F";i.desiredHourlyRate=new java.math.BigDecimal("12000");});
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @After public void cleanup() {
        if(caregivers!=null)caregivers.cleanup();
        if(jdbc!=null)clearRules();
        if(context!=null)((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("public-profile-policy");
    }
    private void clearRules(){jdbc.update("delete from gcare_profile_visibility_event");jdbc.update("delete from gcare_profile_visibility_rule");}
    private void rule(String... fields) {
        ProfileVisibilityInput input=new ProfileVisibilityInput();input.expectedRevision=ruleRevision;input.policyVersion="vis-v1";input.visibleFields=Arrays.asList(fields);
        ruleRevision=((Number)visibility.save(admin,input).value.get("revision")).longValue();
    }
    private JsonNode pub(Authentication actor,String caregiver,int expected) throws Exception {
        MvcResult r=mvc.perform(get("/api/caregivers/"+caregiver+"/public-profile").with(authentication(actor)))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }
    @Test public void approvedProfileExposesOnlyVisibleFieldsFromApprovedSubmission() throws Exception {
        rule("qualifications","selfIntroduction");caregivers.approve("cg-1");
        JsonNode view=pub(user,"cg-1",200);
        assertEquals("cg-1",view.get("caregiverId").asText());
        JsonNode fields=view.get("fields");
        assertEquals(new HashSet<>(Arrays.asList("qualifications","selfIntroduction")),names(fields));
        assertEquals("nurse",fields.get("qualifications").get(0).asText());
        String body=view.toString();assertFalse(body.contains("12000"));assertFalse(body.toLowerCase().contains("phone"));
        assertFalse(view.has("active"));assertFalse(view.has("submissionId"));
    }
    @Test public void unapprovedOrUnknownCaregiverIsNotFound() throws Exception {
        rule("careTypes");pub(user,"nobody",404);
        caregivers.resubmit("cg-2");pub(user,"cg-2",404);
    }
    @Test public void noPublishedRuleMeansNothingIsServed() throws Exception {
        caregivers.approve("cg-3");pub(user,"cg-3",404);
    }
    @Test public void laterWorkingDraftEditsDoNotChangePublicProfile() throws Exception {
        rule("selfIntroduction","careTypes");caregivers.approve("cg-4");
        String before=pub(user,"cg-4",200).get("fields").toString();
        Authentication cg=member("cg-4","Test",MemberRole.CAREGIVER);CaregiverProfileInput edit=new CaregiverProfileInput();
        edit.expectedRevision=jdbc.queryForObject("select revision from gcare_profile_working where member_id='cg-4'",Long.class);
        edit.selfIntroduction="edited-after-approval";edit.careTypes=Arrays.asList("ELDER");profiles.replace(cg,edit);
        assertEquals(before,pub(user,"cg-4",200).get("fields").toString());
    }
    @Test public void supplementOrRejectOrExpiryRemovesPublicServingButKeepsHistory() throws Exception {
        rule("careTypes");caregivers.approve("cg-5");pub(user,"cg-5",200);
        caregivers.decide("cg-5","SUPPLEMENT",null,null);pub(user,"cg-5",404);
        JsonNode adminView=pub(admin,"cg-5",200);assertFalse(adminView.get("active").asBoolean());
        caregivers.decide("cg-5","APPROVE","2000-01-01","2999-12-31");pub(user,"cg-5",200);
        assertEquals("re-approval of the same rule version reuses the row",1,jdbc.queryForObject("select count(*) from gcare_profile_public where member_id='cg-5'",Integer.class).intValue());
        caregivers.decide("cg-5","APPROVE","2000-01-01","2000-12-31");pub(user,"cg-5",404);
        caregivers.decide("cg-5","REJECT",null,null);pub(user,"cg-5",404);
    }
    @Test public void visibilityChangeAppliesToExistingApprovalsWithHistory() throws Exception {
        rule("careTypes");caregivers.approve("cg-6");
        assertEquals(Collections.singleton("careTypes"),names(pub(user,"cg-6",200).get("fields")));
        rule("selfIntroduction");
        JsonNode view=pub(user,"cg-6",200);assertEquals(Collections.singleton("selfIntroduction"),names(view.get("fields")));
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_profile_public where member_id='cg-6'",Integer.class).intValue());
        assertEquals(2,pub(admin,"cg-6",200).get("versionNo").asInt());
    }
    @Test public void rolesAndInputAreChecked() throws Exception {
        rule("careTypes");caregivers.approve("cg-7");
        mvc.perform(get("/api/caregivers/cg-7/public-profile")).andExpect(status().isUnauthorized());
        pub(member("cg-7","Test",MemberRole.CAREGIVER),"cg-7",403);
        pub(user,"-bad",400);
        pub(admin,"cg-7",200);
    }
    private Set<String> names(JsonNode node){Set<String> result=new HashSet<>();node.fieldNames().forEachRemaining(result::add);return result;}
}
