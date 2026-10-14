package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.*;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.WebApplicationContext;
import javax.sql.DataSource;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class ReviewExpiryApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private CaregiverProfileService profiles;
    @Autowired private ReviewCategoryService categories;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("expiry-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication caregiver=member("expiry-caregiver","Synthetic",MemberRole.CAREGIVER);
    private final Authentication user=member("expiry-user","Synthetic",MemberRole.USER);
    private String submission,publication;
    private final Map<String,Object> policy=new HashMap<>();
    @Before public void setup() throws Exception {
        jdbc=new JdbcTemplate(dataSource);
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","submission-test-v1");
        policy.put("gcare.review.criteria-publication-policy-version","criteria-test-v1");
        policy.put("gcare.review.decision-policy-version","decision-test-v1");
        policy.put("gcare.review.decision-authority","ROLE_ADMIN");
        policy.put("gcare.review.approval-validity-mode","EXPLICIT_RANGE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("expiry-test-policy",policy));
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "expiry-terms",1,"Synthetic","Test only",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(caregiver,"expiry-terms",1,ConsentState.AGREED,-1L);
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=-1L;input.selfIntroduction="submitted-private";
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        submission=(String)profiles.submit(caregiver,UUID.randomUUID().toString(),submitted).get("submissionId");
        ReviewCategoryInput definition=new ReviewCategoryInput();definition.expectedRevision=-1L;definition.name="합성 심사 기준";definition.targetKind="PROFILE";
        categories.save(admin,"expiry-check",definition);ReviewCategoryPublicationInput publish=new ReviewCategoryPublicationInput();
        publish.expectedRevision=0L;publish.policyVersion="criteria-test-v1";
        publication=(String)categories.publish(admin,"expiry-check",publish).value.get("publicationId");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String approve(String validFrom,String validTo,String previous) throws Exception {
        ObjectNode n=json.createObjectNode();n.put("categoryCode","expiry-check");n.put("categoryPublicationId",publication);
        n.put("result","APPROVE");n.put("reason","합성 승인");n.put("policyVersion","decision-test-v1");
        if(previous==null)n.putNull("expectedPreviousDecisionId");else n.put("expectedPreviousDecisionId",previous);
        n.put("validFrom",validFrom);n.put("validTo",validTo);
        String id=UUID.randomUUID().toString();
        MvcResult result=mvc.perform(put("/api/admin/profile-submissions/"+submission+"/decisions/"+id)
            .with(authentication(admin)).with(csrf()).contentType("application/json").content(n.toString())).andReturn();
        assertEquals(n.toString()+" -> "+result.getResponse().getContentAsString(),201,result.getResponse().getStatus());
        return id;
    }
    private JsonNode list(String query) throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/review-expiries"+query).with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    @Test public void listsCurrentApprovalsByValidToRangeAndHidesSupersededAndRejectsNonAdmin() throws Exception {
        String first=approve("2025-01-01","2025-12-31",null);
        ObjectNode reject=json.createObjectNode();reject.put("categoryCode","expiry-check");reject.put("categoryPublicationId",publication);
        reject.put("result","REJECT");reject.put("reason","합성 반려");reject.put("policyVersion","decision-test-v1");
        reject.put("expectedPreviousDecisionId",first);
        String rejected=UUID.randomUUID().toString();
        mvc.perform(put("/api/admin/profile-submissions/"+submission+"/decisions/"+rejected)
            .with(authentication(admin)).with(csrf()).contentType("application/json").content(reject.toString()))
            .andExpect(status().isCreated());
        approve("2026-01-01","2026-06-30",rejected);
        JsonNode body=list("?validToFrom=2026-01-01&validToTo=2026-12-31&q=expiry-care");
        assertEquals(1,body.get("total").asInt());assertEquals(1,body.get("items").size());
        JsonNode item=body.get("items").get(0);
        assertEquals(submission,item.get("submissionId").asText());
        assertEquals("expiry-caregiver",item.get("memberId").asText());
        assertEquals("APPROVE",item.get("result").asText());
        assertEquals("2026-01-01",item.get("validFrom").asText());
        assertEquals("2026-06-30",item.get("validTo").asText());
        assertEquals("NONE",item.get("noticeStatus").asText());
        assertTrue(item.has("expiryStatus"));
        assertFalse(item.has("reason"));
        mvc.perform(get("/api/admin/review-expiries?validToFrom=2026-01-01&validToTo=2026-12-31").with(authentication(user)))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/review-expiries?validToFrom=2026-01-01&validToTo=2026-12-31"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/review-expiries").with(authentication(admin))).andExpect(status().isBadRequest());
    }
}
