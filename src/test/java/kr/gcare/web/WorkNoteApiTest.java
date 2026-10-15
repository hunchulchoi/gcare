package kr.gcare.web;

import java.util.*;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** ICARE-58 checkpoint 1: append-only work notes on caregiver profile submissions and review decisions. */
@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class WorkNoteApiTest {
    private static final String NOTES="/api/work-notes";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private CaregiverProfileService profiles;
    @Autowired private ReviewCategoryService categories;
    private MockMvc mvc;private JdbcTemplate jdbc;private Map<String,Object> policy;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("note-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication caregiver=member("note-caregiver","Synthetic",MemberRole.CAREGIVER);
    private final Authentication stranger=member("note-stranger","Synthetic",MemberRole.CAREGIVER);
    private final Authentication user=member("note-user","Synthetic",MemberRole.USER);
    private String submission,publication;
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        policy=new HashMap<>();policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","submission-test-v1");
        policy.put("gcare.review.criteria-publication-policy-version","criteria-test-v1");policy.put("gcare.review.decision-policy-version","decision-test-v1");
        policy.put("gcare.review.decision-authority","ROLE_ADMIN");policy.put("gcare.review.approval-validity-mode","EXPLICIT_RANGE");
        policy.put("gcare.review.owner-results-policy-version","owner-metadata-test-v1");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("note-test-policy",policy));
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "note-terms",1,"Synthetic","Test only",true,"CAREGIVER",true,new Timestamp(0));
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "note-user-terms",1,"Synthetic","Test only",true,"USER",true,new Timestamp(0));
        for(Authentication who:Arrays.asList(caregiver,stranger,user))agreeAll(who);
        submission=submit(caregiver,null);
        ReviewCategoryInput definition=new ReviewCategoryInput();definition.expectedRevision=-1L;definition.name="합성 심사 기준";definition.targetKind="PROFILE";
        categories.save(admin,"profile-check",definition);ReviewCategoryPublicationInput input=new ReviewCategoryPublicationInput();input.expectedRevision=0L;input.policyVersion="criteria-test-v1";
        publication=(String)categories.publish(admin,"profile-check",input).value.get("publicationId");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    /** Agrees to every currently required document so that data left in a reused cached context cannot block the fixture. */
    private void agreeAll(Authentication who) {
        for(Map<String,Object> c:consents.ownConsents(who))if(Boolean.TRUE.equals(c.get("required"))&&!Boolean.TRUE.equals(c.get("satisfied")))
            consents.changeOwn(who,(String)c.get("itemCode"),(Integer)c.get("documentVersion"),ConsentState.AGREED,(Long)c.get("revision"));
    }
    private String submit(Authentication who,ProfileSubmissionInput extra) {
        CaregiverProfileInput input=new CaregiverProfileInput();
        Map<String,Object> own=profiles.own(who);input.expectedRevision=((Number)own.get("revision")).longValue();input.selfIntroduction="v"+UUID.randomUUID();
        long revision=((Number)profiles.replace(who,input).get("revision")).longValue();
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        return (String)profiles.submit(who,UUID.randomUUID().toString(),submitted).get("submissionId");
    }
    private ObjectNode note(String type,String id,String visibility,String body) {
        ObjectNode n=json.createObjectNode();n.put("subjectType",type);n.put("subjectId",id);n.put("visibility",visibility);n.put("body",body);return n;
    }
    private MockHttpServletRequestBuilder post(Authentication who,String key,ObjectNode body) {
        return MockMvcRequestBuilders.post(NOTES).with(authentication(who)).with(csrf()).header("Idempotency-Key",key).contentType("application/json").content(body.toString());
    }
    private JsonNode write(Authentication who,String key,ObjectNode body,int status) throws Exception {
        String text=mvc.perform(post(who,key,body)).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString();return json.readTree(text);
    }
    private JsonNode timeline(Authentication who,String type,String id,int status) throws Exception {
        return json.readTree(mvc.perform(get(NOTES+"?subjectType="+type+"&subjectId="+id).with(authentication(who))).andExpect(status().is(status))
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private int count(){return jdbc.queryForObject("select count(*) from gcare_work_note",Integer.class);}
    private ObjectNode decision(String result,ObjectNode noteValue) {
        ObjectNode n=json.createObjectNode();n.put("categoryCode","profile-check");n.put("categoryPublicationId",publication);
        n.put("result",result);n.put("reason","합성 사유");n.put("policyVersion","decision-test-v1");n.putNull("expectedPreviousDecisionId");
        if(noteValue!=null)n.set("note",noteValue);return n;
    }
    private ObjectNode draft(String visibility,String body){ObjectNode n=json.createObjectNode();n.put("visibility",visibility);n.put("body",body);return n;}
    private JsonNode decide(String id,ObjectNode body,int status) throws Exception {
        return json.readTree(mvc.perform(put("/api/admin/profile-submissions/"+submission+"/decisions/"+id).with(authentication(admin)).with(csrf())
            .contentType("application/json").content(body.toString())).andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }

    @Test public void appendOnlyTimelineFiltersInternalNotesForPartiesAndHidesSubjectFromStrangers() throws Exception {
        JsonNode first=write(caregiver,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"PUBLIC","돌보미 공개 <b>메모</b>"),201);
        assertEquals("NOTE",first.get("stage").asText());assertEquals("CAREGIVER",first.get("authorRole").asText());assertTrue(first.get("mine").asBoolean());
        assertFalse(first.has("authorMemberId"));
        write(caregiver,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"INTERNAL","돌보미 내부 메모"),201);
        write(admin,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"PUBLIC","관리자 공개 메모"),201);
        write(admin,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"INTERNAL","관리자 내부 메모"),201);
        JsonNode own=timeline(caregiver,"PROFILE_SUBMISSION",submission,200);assertEquals(3,own.get("total").asInt());
        assertFalse(own.toString().contains("관리자 내부 메모"));assertTrue(own.toString().contains("돌보미 내부 메모"));
        assertFalse(own.toString().contains("note-admin"));assertEquals("돌보미 공개 <b>메모</b>",own.get("items").get(0).get("body").asText());
        JsonNode all=timeline(admin,"PROFILE_SUBMISSION",submission,200);assertEquals(4,all.get("total").asInt());
        assertEquals("note-caregiver",all.get("items").get(0).get("authorMemberId").asText());assertFalse(all.get("items").get(0).get("mine").asBoolean());
        timeline(stranger,"PROFILE_SUBMISSION",submission,404);timeline(user,"PROFILE_SUBMISSION",submission,404);
        write(stranger,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"PUBLIC","x"),404);
        write(user,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"INTERNAL","x"),404);
        timeline(admin,"PROFILE_SUBMISSION",UUID.randomUUID().toString(),404);
        String id=first.get("noteId").asText();
        JsonNode[] internalAdmin={null};
        for(JsonNode item:all.get("items"))if("관리자 내부 메모".equals(item.get("body").asText()))internalAdmin[0]=item;
        String hidden=internalAdmin[0].get("noteId").asText();
        mvc.perform(get(NOTES+"/"+id).with(authentication(caregiver))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(NOTES+"/"+hidden).with(authentication(caregiver))).andExpect(status().isNotFound());
        mvc.perform(get(NOTES+"/"+hidden).with(authentication(admin))).andExpect(status().isOk());
        mvc.perform(get(NOTES+"/"+id).with(authentication(stranger))).andExpect(status().isNotFound());
        mvc.perform(get(NOTES+"/bad.json").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(put(NOTES+"/"+id).with(authentication(admin)).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete(NOTES+"/"+id).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete(NOTES).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
        assertEquals(4,count());
        for(byte[] stored:jdbc.queryForList("select body_enc from gcare_work_note",byte[].class))
            assertFalse(new String(stored,StandardCharsets.UTF_8).contains("메모"));
    }
    @Test public void retriedPostWithSameKeyReturnsOriginalAndChangedContentConflicts() throws Exception {
        String key=UUID.randomUUID().toString();ObjectNode body=note("PROFILE_SUBMISSION",submission,"PUBLIC","재시도 메모");
        JsonNode created=write(caregiver,key,body,201);assertEquals(created,write(caregiver,key,body,200));
        write(caregiver,key,note("PROFILE_SUBMISSION",submission,"PUBLIC","다른 내용"),409);
        write(admin,key,body,201);assertEquals(2,count());
    }
    @Test public void rejectsCsrfConsentInvalidSubjectsAndBodiesWithoutWriting() throws Exception {
        ObjectNode valid=note("PROFILE_SUBMISSION",submission,"PUBLIC","정상");
        mvc.perform(get(NOTES+"?subjectType=PROFILE_SUBMISSION&subjectId="+submission)).andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.post(NOTES).with(authentication(caregiver)).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(valid.toString())).andExpect(status().isForbidden());
        mvc.perform(MockMvcRequestBuilders.post(NOTES).with(authentication(caregiver)).with(csrf()).contentType("application/json").content(valid.toString())).andExpect(status().isBadRequest());
        for(String body:Arrays.asList(" ","\u0000x","x".concat(new String(new char[2000]).replace('\0','y')),"a\u0007b"))
            write(caregiver,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"PUBLIC",body),400);
        mvc.perform(post(caregiver,UUID.randomUUID().toString(),valid).content("{\"subjectType\":\"PROFILE_SUBMISSION\",\"subjectId\":\""+submission+"\",\"visibility\":\"PUBLIC\",\"body\":\"\\ud800\"}"))
            .andExpect(status().isBadRequest());
        write(caregiver,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION",submission,"SECRET","x"),400);
        write(caregiver,UUID.randomUUID().toString(),note("ADMIN_CORRECTION",submission,"PUBLIC","x"),400);
        write(caregiver,UUID.randomUUID().toString(),note("PROFILE_SUBMISSION","bad","PUBLIC","x"),400);
        ObjectNode forged=valid.deepCopy();forged.put("authorMemberId","note-admin");write(caregiver,UUID.randomUUID().toString(),forged,400);
        ObjectNode staged=valid.deepCopy();staged.put("stage","REVIEW_APPROVE");write(caregiver,UUID.randomUUID().toString(),staged,400);
        ObjectNode linked=valid.deepCopy();linked.put("linkedEventId",UUID.randomUUID().toString());write(caregiver,UUID.randomUUID().toString(),linked,400);
        for(String query:Arrays.asList("?subjectType=PROFILE_SUBMISSION&subjectId="+submission+"&size=101","?subjectType=PROFILE_SUBMISSION&subjectId="+submission+"&page=-1","?subjectType=X&subjectId="+submission))
            mvc.perform(get(NOTES+query).with(authentication(admin))).andExpect(status().isBadRequest());
        consents.changeOwn(caregiver,"note-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(post(caregiver,UUID.randomUUID().toString(),valid)).andExpect(status().isForbidden()).andExpect(content().string(containsString("REQUIRED_CONSENT_MISSING")));
        mvc.perform(get(NOTES+"?subjectType=PROFILE_SUBMISSION&subjectId="+submission).with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(post(caregiver,UUID.randomUUID().toString(),valid).accept("application/xml")).andExpect(status().isNotAcceptable());
        assertEquals(0,count());
    }
    @Test public void decisionNoteIsLinkedInSameTransactionAndReplayMustMatch() throws Exception {
        String plain=UUID.randomUUID().toString();decide(plain,decision("REJECT",null),201);assertEquals(0,count());
        ObjectNode bad=decision("SUPPLEMENT",draft("PUBLIC"," "));bad.put("expectedPreviousDecisionId",plain);decide(UUID.randomUUID().toString(),bad,400);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_decision where submission_id=?",Integer.class,submission).intValue());
        String id=UUID.randomUUID().toString();ObjectNode body=decision("SUPPLEMENT",draft("INTERNAL","관리자 판단 메모"));body.put("expectedPreviousDecisionId",plain);
        decide(id,body,201);decide(id,body,200);assertEquals(1,count());
        ObjectNode changed=body.deepCopy();changed.set("note",draft("PUBLIC","관리자 판단 메모"));decide(id,changed,409);
        ObjectNode removed=body.deepCopy();removed.remove("note");decide(id,removed,409);
        JsonNode all=timeline(admin,"PROFILE_SUBMISSION",submission,200);assertEquals(1,all.get("total").asInt());JsonNode item=all.get("items").get(0);
        assertEquals("REVIEW_DECISION",item.get("subjectType").asText());assertEquals(id,item.get("subjectId").asText());
        assertEquals("REVIEW_SUPPLEMENT",item.get("stage").asText());assertEquals(id,item.get("linkedEventId").asText());assertEquals("ADMIN",item.get("authorRole").asText());
        assertEquals(0,timeline(caregiver,"PROFILE_SUBMISSION",submission,200).get("total").asInt());
        write(admin,UUID.randomUUID().toString(),note("REVIEW_DECISION",id,"PUBLIC","결정 공개 메모"),201);
        assertEquals(1,timeline(caregiver,"REVIEW_DECISION",id,200).get("total").asInt());timeline(stranger,"REVIEW_DECISION",id,404);
        assertEquals(2,timeline(admin,"REVIEW_DECISION",id,200).get("total").asInt());
    }
    @Test public void failedNotePersistenceRollsBackDecisionAndSubmission() throws Exception {
        jdbc.execute("alter table gcare_work_note add constraint synthetic_fail_note check (stage='NOTE')");
        long eventsBefore=jdbc.queryForObject("select count(*) from gcare_notification_event",Long.class);
        decide(UUID.randomUUID().toString(),decision("REJECT",draft("PUBLIC","실패할 메모")),409);
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_decision where submission_id=?",Integer.class,submission).intValue());
        assertEquals(eventsBefore,jdbc.queryForObject("select count(*) from gcare_notification_event",Long.class).longValue());
        long revisionBefore=jdbc.queryForObject("select count(*) from gcare_profile_revision",Long.class);
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=((Number)profiles.own(caregiver).get("revision")).longValue();input.selfIntroduction="next";
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();
        ObjectNode body=json.createObjectNode();body.put("expectedRevision",revision);body.set("note",draft("PUBLIC","제출 메모"));
        mvc.perform(MockMvcRequestBuilders.post("/api/caregiver/profile/submissions").with(authentication(caregiver)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body.toString())).andExpect(status().isConflict());
        assertEquals(revisionBefore,jdbc.queryForObject("select count(*) from gcare_profile_revision",Long.class).longValue());assertEquals(0,count());
    }
    @Test public void submissionNoteIsLinkedAndReplayRequiresSameNote() throws Exception {
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=((Number)profiles.own(caregiver).get("revision")).longValue();input.selfIntroduction="next";
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();
        ObjectNode body=json.createObjectNode();body.put("expectedRevision",revision);body.set("note",draft("PUBLIC"," "));String key=UUID.randomUUID().toString();
        mvc.perform(MockMvcRequestBuilders.post("/api/caregiver/profile/submissions").with(authentication(caregiver)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body.toString())).andExpect(status().isBadRequest());
        body.set("note",draft("PUBLIC","보완 서류 제출합니다"));
        String created=mvc.perform(MockMvcRequestBuilders.post("/api/caregiver/profile/submissions").with(authentication(caregiver)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body.toString())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id=json.readTree(created).get("submissionId").asText();
        mvc.perform(MockMvcRequestBuilders.post("/api/caregiver/profile/submissions").with(authentication(caregiver)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body.toString())).andExpect(status().isCreated());
        body.set("note",draft("INTERNAL","보완 서류 제출합니다"));
        mvc.perform(MockMvcRequestBuilders.post("/api/caregiver/profile/submissions").with(authentication(caregiver)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body.toString())).andExpect(status().isConflict());
        JsonNode own=timeline(caregiver,"PROFILE_SUBMISSION",id,200);assertEquals(1,own.get("total").asInt());
        assertEquals("PROFILE_SUBMITTED",own.get("items").get(0).get("stage").asText());assertEquals(id,own.get("items").get(0).get("linkedEventId").asText());
        assertEquals(1,timeline(admin,"PROFILE_SUBMISSION",id,200).get("total").asInt());assertEquals(0,timeline(admin,"PROFILE_SUBMISSION",submission,200).get("total").asInt());
    }
    @Test public void reviewAndOwnResultPagesEmbedTheWorkNoteTimeline() throws Exception {
        mvc.perform(get("/admin/profile-submissions/"+submission+"/review").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-work-notes"))).andExpect(content().string(containsString("data-subject-type=\"PROFILE_SUBMISSION\"")))
            .andExpect(content().string(containsString("data-subject-id=\""+submission+"\""))).andExpect(content().string(containsString("관리자 전용(내부)")));
        mvc.perform(get("/caregiver/profile/submissions/"+submission+"/review-results").with(authentication(caregiver))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-work-notes"))).andExpect(content().string(containsString("당사자·관리자 공개")))
            .andExpect(content().string(containsString("상세주소")));
    }
}
