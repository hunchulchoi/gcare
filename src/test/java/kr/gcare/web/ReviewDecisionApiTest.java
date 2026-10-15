package kr.gcare.web;

import java.util.*;
import java.sql.Timestamp;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.persistence.consent.ConsentState;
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
public class ReviewDecisionApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private CaregiverProfileService profiles;
    @Autowired private ReviewCategoryService categories;
    @Autowired private ReviewDecisionService decisions;
    @Autowired private CaregiverReviewService ownReviews;
    @Autowired private NotificationEventService notificationReader;
    @Autowired private kr.gcare.security.SensitiveFieldCipher cipher;
    private MockMvc mvc;private JdbcTemplate jdbc;
    private Map<String,Object> policy;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("decision-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication caregiver=member("decision-applicant","Synthetic",MemberRole.CAREGIVER);
    private String submission,publication,root;
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        policy=new HashMap<>();policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","submission-test-v1");
        policy.put("gcare.review.criteria-publication-policy-version","criteria-test-v1");
        policy.put("gcare.review.decision-policy-version","decision-test-v1");
        policy.put("gcare.review.decision-authority","ROLE_ADMIN");
        policy.put("gcare.review.approval-validity-mode","EXPLICIT_RANGE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("decision-test-policy",policy));
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "decision-terms",1,"Synthetic","Test only",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(caregiver,"decision-terms",1,ConsentState.AGREED,-1L);
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=-1L;input.selfIntroduction="submitted-private";
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        submission=(String)profiles.submit(caregiver,UUID.randomUUID().toString(),submitted).get("submissionId");
        publication=category("profile-check","PROFILE");root="/api/admin/profile-submissions/"+submission+"/decisions";
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String category(String code,String kind) {
        ReviewCategoryInput definition=new ReviewCategoryInput();definition.expectedRevision=-1L;definition.name="합성 심사 기준";definition.targetKind=kind;
        categories.save(admin,code,definition);ReviewCategoryPublicationInput input=new ReviewCategoryPublicationInput();input.expectedRevision=0L;input.policyVersion="criteria-test-v1";
        return (String)categories.publish(admin,code,input).value.get("publicationId");
    }
    private ObjectNode input(String result,String previous) {
        ObjectNode n=json.createObjectNode();n.put("categoryCode","profile-check");n.put("categoryPublicationId",publication);
        n.put("result",result);n.put("reason","합성 사유 <literal>");n.put("policyVersion","decision-test-v1");
        if(previous==null)n.putNull("expectedPreviousDecisionId");else n.put("expectedPreviousDecisionId",previous);
        if("APPROVE".equals(result)){n.put("validFrom","2026-10-01");n.put("validTo","2027-09-30");}
        return n;
    }
    private JsonNode write(String id,ObjectNode input,int status) throws Exception {
        return json.readTree(mvc.perform(put(root+"/"+id).with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input.toString())).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    private JsonNode list(String suffix) throws Exception {
        return json.readTree(mvc.perform(get(root+suffix).with(authentication(admin))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }
    @Test public void appendsImmutableDecisionsReplaysAndKeepsExactSourcesAndEncryptedReasons() throws Exception {
        String first=UUID.randomUUID().toString();ObjectNode approve=input("APPROVE",null);
        JsonNode saved=write(first,approve,201);assertEquals("decision-admin",saved.get("reviewerMemberId").asText());
        assertEquals(publication,saved.get("categoryPublicationId").asText());assertEquals(submission,saved.get("submissionId").asText());
        assertEquals("합성 사유 <literal>",saved.get("reason").asText());assertEquals(1,saved.get("decisionNo").asInt());
        assertEquals(1,saved.get("notificationPreviews").size());assertTrue(saved.get("notificationPreviews").get(0).get("demo").asBoolean());
        assertFalse(saved.get("notificationPreviews").toString().contains("decision-applicant"));
        saved=withoutPreviews(saved);
        assertEquals(saved,withoutPreviews(write(first,approve,200)));
        policy.put("gcare.review.decision-policy-version","decision-test-v2");
        assertEquals(saved,withoutPreviews(write(first,approve,200)));policy.put("gcare.review.decision-policy-version","decision-test-v1");
        write(first,input("REJECT",null),409);write(UUID.randomUUID().toString(),input("SUPPLEMENT",null),409);
        JsonNode second=write(UUID.randomUUID().toString(),input("SUPPLEMENT",first),201);assertEquals(2,second.get("decisionNo").asInt());
        jdbc.update("update gcare_review_category set name='edited current definition' where category_code='profile-check'");
        JsonNode history=list("?size=1&sort=decisionNo,asc");assertEquals(2,history.get("total").asInt());
        assertEquals(first,history.get("items").get(0).get("decisionId").asText());
        assertFalse(history.toString().contains("합성 사유"));assertFalse(history.toString().contains("submitted-private"));
        assertEquals(1,list("?result=SUPPLEMENT&q=decision-admin").get("total").asInt());assertEquals(0,list("?q=%25").get("total").asInt());
        assertEquals(2,list("?categoryPublicationId="+publication+"&size=1&sort=decisionNo,desc").get("total").asInt());
        assertEquals(0,list("?categoryPublicationId="+UUID.randomUUID()).get("total").asInt());
        assertEquals(0,list("?credentialId="+UUID.randomUUID()).get("total").asInt());
        assertEquals(1,list("?size=1&page=1").get("items").size());
        mvc.perform(get(root+"/"+first).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("합성 심사 기준"))).andExpect(content().string(not(containsString("edited current definition"))));
        byte[] reason=jdbc.queryForObject("select reason_enc from gcare_review_decision where decision_id=?",byte[].class,first);
        assertFalse(new String(reason,java.nio.charset.StandardCharsets.UTF_8).contains("합성 사유"));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_profile_revision",Integer.class).intValue());
    }
    @Test public void rejectsRolesCsrfUnknownFieldsMediaAndUnconfirmedPoliciesWithoutWriting() throws Exception {
        String id=UUID.randomUUID().toString();ObjectNode input=input("REJECT",null);
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(put(root+"/"+id).with(authentication(admin)).contentType("application/json").content(input.toString())).andExpect(status().isForbidden());
        mvc.perform(put(root+"/"+id).with(authentication(admin)).with(csrf()).accept("application/xml").contentType("application/json").content(input.toString())).andExpect(status().isNotAcceptable());
        input.put("reviewerMemberId","forged");write(id,input,400);input.remove("reviewerMemberId");
        for(String key:Arrays.asList("gcare.review.decision-policy-version","gcare.review.decision-authority","gcare.review.approval-validity-mode")) {
            Object value=policy.remove(key);write(id,input,503);policy.put(key,value);
        }
        policy.put("gcare.review.decision-policy-version","new-policy");write(id,input,409);
        try {decisions.history(caregiver,submission,0,20,"","","","decidedAt,desc","","");fail("Service must reject non-admin");}
        catch(ReviewDecisionFailure f){assertEquals(403,f.getStatus());}
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
    }
    @Test public void validatesDatesTargetsReferencesAndHistoryFilters() throws Exception {
        for(String date:Arrays.asList("2026-02-30","2026-1-01","0000-01-01","2028-10-01")) {
            ObjectNode n=input("APPROVE",null);n.put("validFrom",date);write(UUID.randomUUID().toString(),n,400);
        }
        ObjectNode n=input("APPROVE",null);n.remove("validTo");write(UUID.randomUUID().toString(),n,400);
        n=input("REJECT",null);n.put("validFrom","2026-10-01");write(UUID.randomUUID().toString(),n,400);
        n=input("REJECT",null);n.put("reason"," ");write(UUID.randomUUID().toString(),n,400);
        n=input("REJECT",null);n.put("categoryPublicationId",UUID.randomUUID().toString());write(UUID.randomUUID().toString(),n,404);
        n=input("REJECT",null);n.put("categoryCode","different");write(UUID.randomUUID().toString(),n,404);
        n=input("REJECT",null);n.put("credentialId",UUID.randomUUID().toString());write(UUID.randomUUID().toString(),n,400);
        String other=category("other-check","OTHER");n=input("REJECT",null);n.put("categoryCode","other-check");n.put("categoryPublicationId",other);write(UUID.randomUUID().toString(),n,503);
        jdbc.update("update gcare_review_category_pub set target_kind='UNKNOWN' where publication_id=?",other);
        write(UUID.randomUUID().toString(),n,503);
        policy.put("gcare.review.approval-validity-mode","NO_EXPIRY");n=input("APPROVE",null);write(UUID.randomUUID().toString(),n,400);
        n.remove("validFrom");n.remove("validTo");write(UUID.randomUUID().toString(),n,201);
        for(String query:Arrays.asList("?size=101","?page=-1","?result=UNKNOWN","?sort=reason,asc","?categoryCode=bad.code","?categoryPublicationId=bad","?credentialId=bad"))
            mvc.perform(get(root+query).with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get(root+"/bad.json").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get(root+"/"+UUID.randomUUID()).with(authentication(admin))).andExpect(status().isNotFound());
    }
    private String file(String owner,String scan,boolean linked) {
        String id=UUID.randomUUID().toString();
        long version=jdbc.queryForObject("select count(*) from gcare_credential_doc where member_id=?",Long.class,owner)+1;
        jdbc.update("insert into gcare_credential_doc (credential_id,member_id,document_type,document_version,request_key,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,owner,"TEST",version,UUID.randomUUID().toString(),cipher.encrypt("test.pdf",id,owner,"credentialFilename"),new byte[]{1},"synthetic","application/pdf",1,scan,new Timestamp(0),0);
        if(linked)jdbc.update("insert into gcare_profile_submission_credential (submission_id,credential_id) values(?,?)",submission,id);return id;
    }
    @Test public void bindsCredentialVersionToSubmissionAndNeverApprovesQuarantinedArchivedOrForeignEvidence() throws Exception {
        String criteria=category("file-check","CREDENTIAL"),file=file("decision-applicant","QUARANTINED",true);
        ObjectNode n=input("APPROVE",null);n.put("categoryCode","file-check");n.put("categoryPublicationId",criteria);
        write(UUID.randomUUID().toString(),n,400);n.put("credentialId",UUID.randomUUID().toString());write(UUID.randomUUID().toString(),n,404);
        String unlinked=file("decision-applicant","CLEAN",false);n.put("credentialId",unlinked);write(UUID.randomUUID().toString(),n,404);
        n.put("credentialId",file);write(UUID.randomUUID().toString(),n,423);
        write(UUID.randomUUID().toString(),input("APPROVE",null),423);
        n.put("result","REJECT");n.remove("validFrom");n.remove("validTo");String rejection=UUID.randomUUID().toString();write(rejection,n,201);
        jdbc.update("update gcare_credential_doc set scan_status='CLEAN' where credential_id=?",file);
        n.put("result","APPROVE");n.put("validFrom","2026-10-01");n.put("validTo","2027-09-30");n.put("expectedPreviousDecisionId",rejection);
        JsonNode approved=write(UUID.randomUUID().toString(),n,201);assertEquals(file,approved.get("credentialId").asText());
        jdbc.update("update gcare_credential_doc set archived_at=? where credential_id=?",new Timestamp(1),file);
        n.put("expectedPreviousDecisionId",approved.get("decisionId").asText());write(UUID.randomUUID().toString(),n,423);
        CaregiverProfileInput other=new CaregiverProfileInput();other.expectedRevision=-1L;
        Authentication foreignActor=member("foreign-applicant","Synthetic",MemberRole.CAREGIVER);
        consents.changeOwn(foreignActor,"decision-terms",1,ConsentState.AGREED,-1L);profiles.replace(foreignActor,other);
        String foreign=file("foreign-applicant","CLEAN",true);
        n=input("REJECT",null);n.put("categoryCode","file-check");n.put("categoryPublicationId",criteria);n.put("credentialId",foreign);
        write(UUID.randomUUID().toString(),n,503);
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
    }
    @Test public void concurrentIdenticalRequestsProduceOneDecisionAndStaleNewRequestsDoNotOverwrite() throws Exception {
        String id=UUID.randomUUID().toString();final String body=input("REJECT",null).toString();
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch start=new CountDownLatch(1);
        try {
            Callable<Integer> request=()->{start.await();return mvc.perform(put(root+"/"+id).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(body)).andReturn().getResponse().getStatus();};
            Future<Integer> a=pool.submit(request),b=pool.submit(request);start.countDown();
            List<Integer> results=Arrays.asList(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));Collections.sort(results);assertEquals(Arrays.asList(200,201),results);
            assertEquals(1,list("").get("total").asInt());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class).intValue());
            final String next=input("SUPPLEMENT",id).toString();CountDownLatch secondStart=new CountDownLatch(1);
            Callable<Integer> changed=()->{secondStart.await();return mvc.perform(put(root+"/"+UUID.randomUUID()).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(next)).andReturn().getResponse().getStatus();};
            a=pool.submit(changed);b=pool.submit(changed);secondStart.countDown();
            results=Arrays.asList(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));Collections.sort(results);assertEquals(Arrays.asList(201,409),results);
            assertEquals(2,list("").get("total").asInt());
            assertEquals(2,jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class).intValue());
        } finally {pool.shutdownNow();}
    }
    @Test public void rollsBackFailedAppendAndCorruptReasonDoesNotBreakMetadataHistoryOrAllowReplay() throws Exception {
        String first=UUID.randomUUID().toString();ObjectNode n=input("REJECT",null);write(first,n,201);
        jdbc.execute("alter table gcare_review_decision add constraint synthetic_fail_append check (decision_no<2)");
        write(UUID.randomUUID().toString(),input("SUPPLEMENT",first),409);assertEquals(1,list("").get("total").asInt());
        jdbc.update("update gcare_review_decision set reason_enc=? where decision_id=?",new byte[]{1,2,3},first);
        assertEquals(1,list("").get("total").asInt());
        mvc.perform(get(root+"/"+first).with(authentication(admin))).andExpect(status().isServiceUnavailable());
        write(first,n,503);assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
        mvc.perform(delete(root+"/"+first).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
    }
    @Test public void exposesOnlyExplicitPolicyReadinessAndKeepsDecisionIdsWithinSubmission() throws Exception {
        JsonNode ready=list("/policy");assertTrue(ready.get("decisionAvailable").asBoolean());assertEquals("EXPLICIT_RANGE",ready.get("approvalValidityMode").asText());
        String missing="/api/admin/profile-submissions/"+UUID.randomUUID()+"/decisions";
        mvc.perform(get(missing).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get(missing+"/policy").with(authentication(admin))).andExpect(status().isNotFound());
        policy.remove("gcare.review.decision-authority");assertFalse(list("/policy").get("decisionAvailable").asBoolean());
        policy.put("gcare.review.decision-authority","ROLE_ADMIN");
        String id=UUID.randomUUID().toString();ObjectNode n=input("REJECT",null);write(id,n,201);
        CaregiverProfileInput next=new CaregiverProfileInput();next.expectedRevision=0L;next.selfIntroduction="new working value";
        long revision=((Number)profiles.replace(caregiver,next).get("revision")).longValue();
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        String other=(String)profiles.submit(caregiver,UUID.randomUUID().toString(),submitted).get("submissionId");
        root="/api/admin/profile-submissions/"+other+"/decisions";
        mvc.perform(get(root+"/"+id).with(authentication(admin))).andExpect(status().isNotFound());write(id,n,409);
        assertEquals(0,list("").get("total").asInt());assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
    }
    @Test public void reviewPageUsesCdnAndTypedRoleWithValidatedSource() throws Exception {
        mvc.perform(get("/admin/profile-submissions/"+submission+"/review").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(containsString("data-review-decision-editor")))
            .andExpect(content().string(containsString("data-review-decision-history")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get("/admin/profile-submissions/"+submission+"/review").with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/profile-submissions/bad/review").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/profile-submissions/"+UUID.randomUUID()+"/review").with(authentication(admin))).andExpect(status().isNotFound());
    }
    private String ownRoot(){return "/api/caregiver/profile/submissions/"+submission+"/review-results";}
    private JsonNode ownResults(String suffix) throws Exception {
        return json.readTree(mvc.perform(get(ownRoot()+suffix).with(authentication(caregiver))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    @Test public void ownResultsUseLatestItemDecisionsBeforeFilteringAndDoNotDiscloseInternalFields() throws Exception {
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        String first=UUID.randomUUID().toString();write(first,input("APPROVE",null),201);
        String second=UUID.randomUUID().toString();write(second,input("SUPPLEMENT",first),201);
        JsonNode current=ownResults("");assertEquals(1,current.get("total").asInt());assertEquals("CURRENT",current.get("view").asText());
        assertEquals(second,current.get("items").get(0).get("decisionId").asText());assertEquals("SUPPLEMENT",current.get("items").get(0).get("result").asText());
        assertEquals(0,ownResults("?result=APPROVE").get("total").asInt());
        assertEquals(1,ownResults("?view=HISTORY&result=APPROVE").get("total").asInt());
        assertEquals(2,ownResults("?view=HISTORY&size=1&sort=decisionNo,asc").get("total").asInt());
        assertEquals(second,ownResults("?view=HISTORY&size=1&page=1&sort=decisionNo,asc").get("items").get(0).get("decisionId").asText());
        assertEquals(0,ownResults("?q=decision-admin").get("total").asInt());assertEquals(0,ownResults("?q=%25").get("total").asInt());
        assertEquals(1,ownResults("?q=합성&categoryCode=profile-check").get("total").asInt());
        JsonNode old=ownResults("/"+first),latest=ownResults("/"+second);assertFalse(old.get("current").asBoolean());assertTrue(latest.get("current").asBoolean());
        for(JsonNode value:Arrays.asList(current,old,latest)) {
            assertFalse(value.toString().contains("합성 사유"));assertFalse(value.toString().contains("submitted-private"));
            assertFalse(value.toString().contains("reviewerMemberId"));assertFalse(value.toString().contains("previousDecisionId"));
            assertFalse(value.toString().contains("decision-test-v1"));assertFalse(value.toString().contains("reason_enc"));
        }
    }
    @Test public void ownResultsRequireTypedOwnerConsentAndExplicitDisclosurePolicy() throws Exception {
        String id=UUID.randomUUID().toString();write(id,input("REJECT",null),201);
        JsonNode unready=ownResults("/policy");assertFalse(unready.get("resultsAvailable").asBoolean());
        mvc.perform(get(ownRoot()).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        assertTrue(ownResults("/policy").get("resultsAvailable").asBoolean());
        mvc.perform(get(ownRoot())).andExpect(status().isUnauthorized());
        mvc.perform(get(ownRoot()).with(authentication(admin))).andExpect(status().isForbidden());
        try {ownReviews.list(admin,submission,0,20,"","","","decidedAt,desc","CURRENT");fail("Owner service must not allow administrator bypass");}
        catch(ReviewDecisionFailure f){assertEquals(403,f.getStatus());}
        Authentication foreign=member("foreign-result-owner","Synthetic",MemberRole.CAREGIVER);
        consents.changeOwn(foreign,"decision-terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get(ownRoot()).with(authentication(foreign))).andExpect(status().isNotFound());
        mvc.perform(get(ownRoot()+"/"+id).with(authentication(foreign))).andExpect(status().isNotFound());
        consents.changeOwn(caregiver,"decision-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(ownRoot()).with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(get(ownRoot()+"/"+id).with(authentication(caregiver))).andExpect(status().isForbidden());
    }
    @Test public void ownResultsValidateViewSearchIdsAndAreReadOnly() throws Exception {
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        for(String query:Arrays.asList("?view=APPROVED","?size=101","?page=-1","?sort=reviewerMemberId,asc","?categoryCode=bad.code"))
            mvc.perform(get(ownRoot()+query).with(authentication(caregiver))).andExpect(status().isBadRequest());
        mvc.perform(get(ownRoot()+"/bad.json").with(authentication(caregiver))).andExpect(status().isBadRequest());
        mvc.perform(get(ownRoot()+"/"+UUID.randomUUID()).with(authentication(caregiver))).andExpect(status().isNotFound());
        mvc.perform(get("/api/caregiver/profile/submissions/"+UUID.randomUUID()+"/review-results").with(authentication(caregiver))).andExpect(status().isNotFound());
        for(String method:Arrays.asList("POST","PUT","DELETE"))mvc.perform(request(org.springframework.http.HttpMethod.valueOf(method),ownRoot())
            .with(authentication(caregiver)).with(csrf())).andExpect(status().isMethodNotAllowed());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
    }
    @Test public void ownMetadataDoesNotDecryptPrivatePayloadsAndRejectsInvalidEvidenceReferences() throws Exception {
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");String id=UUID.randomUUID().toString();write(id,input("REJECT",null),201);
        jdbc.update("update gcare_review_decision set reason_enc=? where decision_id=?",new byte[]{1,2,3},id);
        jdbc.update("update gcare_profile_revision set payload_enc=? where submission_id=?",new byte[]{1,2,3},submission);
        assertEquals(1,ownResults("").get("total").asInt());assertEquals("REJECT",ownResults("/"+id).get("result").asText());
        String unexpected=file("decision-applicant","QUARANTINED",false);
        jdbc.update("update gcare_review_decision set credential_id=? where decision_id=?",unexpected,id);
        mvc.perform(get(ownRoot()).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
        mvc.perform(get(ownRoot()+"/"+id).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
    }
    @Test public void ownCredentialResultIsBoundToOwnerAndSubmittedVersionEvenWhenReferencesAreCorrupted() throws Exception {
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        String pub=category("own-file-check","CREDENTIAL"),file=file("decision-applicant","QUARANTINED",true),id=UUID.randomUUID().toString();
        ObjectNode n=input("REJECT",null);n.put("categoryCode","own-file-check");n.put("categoryPublicationId",pub);n.put("credentialId",file);write(id,n,201);
        JsonNode result=ownResults("/"+id);assertEquals(file,result.get("credentialId").asText());assertEquals("TEST",result.get("documentType").asText());assertEquals(1,result.get("documentVersion").asInt());
        jdbc.update("update gcare_review_decision set credential_id=null where decision_id=?",id);
        mvc.perform(get(ownRoot()).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
        jdbc.update("update gcare_review_decision set credential_id=? where decision_id=?",file,id);
        jdbc.update("delete from gcare_profile_submission_credential where submission_id=? and credential_id=?",submission,file);
        mvc.perform(get(ownRoot()+"/"+id).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
        Authentication foreign=member("foreign-evidence-owner","Synthetic",MemberRole.CAREGIVER);
        consents.changeOwn(foreign,"decision-terms",1,ConsentState.AGREED,-1L);CaregiverProfileInput draft=new CaregiverProfileInput();draft.expectedRevision=-1L;profiles.replace(foreign,draft);
        String foreignFile=file("foreign-evidence-owner","QUARANTINED",true);jdbc.update("update gcare_review_decision set credential_id=? where decision_id=?",foreignFile,id);
        mvc.perform(get(ownRoot()).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
    }
    @Test public void ownResultPageHasOwnerConsentPolicyAndCdnBoundaries() throws Exception {
        String page="/caregiver/profile/submissions/"+submission+"/review-results";
        mvc.perform(get(page).with(authentication(caregiver))).andExpect(status().isServiceUnavailable());
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        mvc.perform(get(page).with(authentication(caregiver))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-caregiver-review-results"))).andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get(page).with(authentication(admin))).andExpect(status().isForbidden());
        mvc.perform(get("/caregiver/profile/submissions/"+UUID.randomUUID()+"/review-results").with(authentication(caregiver))).andExpect(status().isNotFound());
        consents.changeOwn(caregiver,"decision-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(page).with(authentication(caregiver))).andExpect(status().isForbidden());
    }
    private JsonNode notificationEvents(String suffix) throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/notification-events"+suffix).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    @Test public void recordsOneNotificationEventPerCommittedDecisionAndExposesOnlyAdministrativeMetadata() throws Exception {
        String id=UUID.randomUUID().toString();ObjectNode n=input("REJECT",null);write(id,n,201);write(id,n,200);
        JsonNode page=notificationEvents("");assertEquals(1,page.get("total").asInt());JsonNode event=page.get("items").get(0);
        assertEquals("REVIEW_ITEM_DECIDED:"+id,event.get("businessSendKey").asText());assertEquals(id,event.get("businessEventId").asText());
        assertEquals(submission,event.get("submissionId").asText());assertEquals("decision-applicant",event.get("recipientMemberId").asText());
        assertEquals("REVIEW_ITEM_DECIDED",event.get("eventKind").asText());
        assertFalse(page.toString().contains("합성 사유"));assertFalse(page.toString().contains("submitted-private"));assertFalse(page.toString().contains("reason"));
        notificationEvents("/"+event.get("eventId").asText());
        write(UUID.randomUUID().toString(),input("SUPPLEMENT",id),201);assertEquals(2,notificationEvents("?size=1").get("total").asInt());
        assertEquals(1,notificationEvents("?size=1&page=1").get("items").size());assertEquals(2,notificationEvents("?q=decision-applicant").get("total").asInt());
        assertEquals(0,notificationEvents("?q=%25").get("total").asInt());
        assertEquals(2,notificationEvents("?eventKind=REVIEW_ITEM_DECIDED&recipientMemberId=decision-applicant").get("total").asInt());
        assertEquals(0,notificationEvents("?recipientMemberId=other-applicant").get("total").asInt());
        mvc.perform(get("/api/admin/notification-events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/notification-events").with(authentication(caregiver))).andExpect(status().isForbidden());
        try {notificationReader.list(caregiver,0,20,"","createdAt,desc","","");fail("Notification metadata service must enforce ADMIN");}
        catch(ReviewDecisionFailure f){assertEquals(403,f.getStatus());}
        for(String query:Arrays.asList("?size=101","?page=-1","?sort=reason,asc","?eventKind=UNKNOWN"))mvc.perform(get("/api/admin/notification-events"+query).with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/notification-events/bad.json").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/notification-events/"+UUID.randomUUID()).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/notification-events").with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/admin/notification-events").with(authentication(admin)).accept("application/xml")).andExpect(status().isNotAcceptable());
    }
    @Test public void failedNotificationEventRollsBackDecisionAndSuccessfulRetryKeepsTheOriginalChain() throws Exception {
        String first=UUID.randomUUID().toString();write(first,input("REJECT",null),201);notificationEvents("");
        jdbc.execute("alter table gcare_notification_event add constraint synthetic_fail_event check (review_decision_id='"+first+"')");
        String second=UUID.randomUUID().toString();write(second,input("SUPPLEMENT",first),409);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_decision",Integer.class).intValue());
        assertEquals(1,notificationEvents("").get("total").asInt());
        jdbc.execute("alter table gcare_notification_event drop constraint synthetic_fail_event");
        assertEquals(2,write(second,input("SUPPLEMENT",first),201).get("decisionNo").asInt());assertEquals(2,notificationEvents("").get("total").asInt());
    }
    /** Replays create no notification, so they carry an empty preview list; compare the business fields only. */
    private JsonNode withoutPreviews(JsonNode value){return ((ObjectNode)value.deepCopy()).without("notificationPreviews");}
    @Test public void replayOfLegacyDecisionDoesNotInventAnUnrecordedNotificationEvent() throws Exception {
        String id=UUID.randomUUID().toString();ObjectNode n=input("REJECT",null);JsonNode original=write(id,n,201);
        jdbc.update("delete from gcare_notification_attempt");jdbc.update("delete from gcare_notification_dispatch");jdbc.update("delete from gcare_notification_event where review_decision_id=?",id);
        assertEquals(withoutPreviews(original),withoutPreviews(write(id,n,200)));assertEquals(0,notificationEvents("").get("total").asInt());
        write(UUID.randomUUID().toString(),input("SUPPLEMENT",id),201);assertEquals(1,notificationEvents("").get("total").asInt());
    }
    @Test public void notificationEventPageIsReadOnlyAdministrativeCdnViewAndLinkedFromWorkspace() throws Exception {
        mvc.perform(get("/admin/notification-events").with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-notification-events"))).andExpect(content().string(containsString("실제 발송 성공을 의미하지 않습니다")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3"))).andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get("/admin/notification-events").with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(authentication(admin))).andExpect(status().isOk()).andExpect(content().string(containsString("href=\"/admin/notification-events\"")));
    }
}
