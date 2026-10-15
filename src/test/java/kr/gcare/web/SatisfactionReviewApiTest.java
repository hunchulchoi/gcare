package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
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
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class SatisfactionReviewApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication reviewer=member("review-user","Synthetic",MemberRole.USER);
    private final String used="{\"usageFlag\":\"USED\",\"score\":5}";
    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "review-terms",1,"Synthetic","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(reviewer,"review-terms",1,ConsentState.AGREED,-1L);
    }
    private String source(long end) {
        String demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,"review-user",UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,"review-user",1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"review-user",demand,snapshot,"synthetic-caregiver","CONFIRMED",end-1000,end,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_match_confirmed_schedule (match_request_id,caregiver_id,care_start_at,care_end_at) values(?,?,?,?)",id,"synthetic-caregiver",end-1000,end);
        return id;
    }
    private String path(String id){return "/api/user/match-requests/"+id+"/satisfaction-review";}
    private MvcResult save(String id,String body,int expected)throws Exception {
        return mvc.perform(post(path(id)).with(authentication(reviewer)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
    }
    private MvcResult read(Authentication actor,String id,int expected)throws Exception {
        return mvc.perform(get(path(id)).with(authentication(actor))).andExpect(status().is(expected))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
    }
    private void code(MvcResult result,String expected)throws Exception {JsonNode view=json.readTree(result.getResponse().getContentAsString());assertNotNull(view);assertNotNull(view.get("code"));assertEquals(expected,view.get("code").asText());}
    @Test public void usedReviewEncryptsTextAndDoesNotCompleteMatchOrGrantVoucherEligibility()throws Exception {
        String id=source(2000);String text="Synthetic <script>literal</script> 후기\n민감 입력 테스트";
        Map<String,Object> body=new HashMap<>();body.put("usageFlag","USED");body.put("score",5);body.put("reviewText",text);
        long before=System.currentTimeMillis();MvcResult result=save(id,json.writeValueAsString(body),201);long after=System.currentTimeMillis();
        assertEquals(path(id),result.getResponse().getHeader("Location"));JsonNode view=json.readTree(result.getResponse().getContentAsString());
        assertEquals("review-user",view.get("reviewerMemberId").asText());assertEquals("synthetic-caregiver",view.get("caregiverId").asText());assertEquals(text,view.get("reviewText").asText());assertEquals(5,view.get("score").asInt());
        assertTrue(view.get("completed").asBoolean());assertFalse(view.get("voucherClaimEligible").asBoolean());assertTrue(view.get("voucherPolicyConnected").asBoolean());assertFalse(view.get("policyFinal").asBoolean());assertTrue(view.get("editable").asBoolean());assertEquals(1,view.get("revision").asInt());
        assertTrue(view.get("reviewedAt").asLong()>=before);assertTrue(after>=view.get("reviewedAt").asLong());assertEquals(view.get("reviewedAt"),view.get("completedAt"));
        assertEquals(view,json.readTree(read(reviewer,id,200).getResponse().getContentAsString()));
        Set<String> fields=new HashSet<>();view.fieldNames().forEachRemaining(fields::add);
        assertEquals(new HashSet<>(Arrays.asList("matchRequestId","reviewerMemberId","caregiverId","usageFlag","unusedReasonCode","score","reviewText","completed","reviewedAt","completedAt","createdAt","updatedAt","editable","editableUntil","revision","policyFinal","voucherClaimEligible","voucherPolicyConnected")),fields);
        JsonNode listed=null;for(JsonNode item:json.readTree(mvc.perform(get("/api/match-requests").with(authentication(reviewer))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("items"))
            if(id.equals(item.get("matchRequestId").asText()))listed=item;
        assertNotNull(listed);assertTrue(listed.get("reviewRegistered").asBoolean());
        byte[] encrypted=jdbc.queryForObject("select review_text_enc from gcare_satisfaction_review where match_request_id=?",byte[].class,id);assertNotNull(encrypted);assertFalse(new String(encrypted,java.nio.charset.StandardCharsets.UTF_8).contains(text));
        assertEquals("CONFIRMED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));assertEquals(new Timestamp(0),jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());assertEquals(0,jdbc.queryForObject("select count(*) from gcare_activity_report",Integer.class).intValue());
    }
    @Test public void unusedCandidateReasonsAndActivityReportRemainIndependentFacts()throws Exception {
        int number=0;for(String reason:Arrays.asList("CAREGIVER_NO_SHOW","CAREGIVER_TARDY_REFUSAL","USER_EMERGENCY","CHILD_ILLNESS","MUTUAL_CANCEL")) {
            String id=source(2000+1000*number++);
            jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,reported_at,created_at,updated_at) values(?,?,?,?,?,?)",id,"synthetic-caregiver","ACTIVE",new Timestamp(0),new Timestamp(0),new Timestamp(0));
            JsonNode view=json.readTree(save(id,"{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\""+reason+"\"}",201).getResponse().getContentAsString());
            assertEquals(reason,view.get("unusedReasonCode").asText());assertTrue(view.get("score").isNull());assertTrue(view.get("reviewText").isNull());assertFalse(view.get("voucherClaimEligible").asBoolean());assertFalse(view.get("policyFinal").asBoolean());
            assertEquals("ACTIVE",jdbc.queryForObject("select activity_flag from gcare_activity_report where match_request_id=?",String.class,id));assertEquals("CONFIRMED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        }
    }
    @Test public void stateBothEvidenceScheduleAndEndTimeGateWriteAndRead()throws Exception {
        String id=source(2000);
        for(String state:Arrays.asList("REQUESTED","APPROVED","CANCELLED")) {jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);code(save(id,used,409),"MATCH_NOT_CONFIRMED");code(read(reviewer,id,409),"MATCH_NOT_CONFIRMED");}
        jdbc.update("update gcare_match_request set status='CONFIRMED',user_confirmed=false where match_request_id=?",id);code(save(id,used,409),"MATCH_NOT_CONFIRMED");
        jdbc.update("update gcare_match_request set user_confirmed=true where match_request_id=?",id);jdbc.update("delete from gcare_match_confirmed_schedule where match_request_id=?",id);code(save(id,used,409),"MATCH_NOT_CONFIRMED");
        String future=source(System.currentTimeMillis()+86400000);code(save(future,used,400),"CARE_SCHEDULE_NOT_ENDED");code(read(reviewer,future,400),"CARE_SCHEDULE_NOT_ENDED");code(read(reviewer,source(5000),404),"SATISFACTION_REVIEW_NOT_FOUND");
    }
    @Test public void ownerRoleConsentCsrfAndIdentifiersAreEnforced()throws Exception {
        String id=source(2000);save(id,used,201);
        mvc.perform(get(path(id))).andExpect(status().isUnauthorized());mvc.perform(post(path(id)).with(csrf()).contentType("application/json").content(used)).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN}) {Authentication actor=member("review-user","Synthetic",role);read(actor,id,403);mvc.perform(post(path(id)).with(authentication(actor)).with(csrf()).contentType("application/json").content(used)).andExpect(status().isForbidden());}
        mvc.perform(get(path(id)).with(user("forged").roles("USER"))).andExpect(status().isForbidden());
        Authentication other=member("other-user","Synthetic",MemberRole.USER);consents.changeOwn(other,"review-terms",1,ConsentState.AGREED,-1L);
        for(String target:Arrays.asList(id,UUID.randomUUID().toString())) {code(read(other,target,404),"MATCH_REQUEST_NOT_FOUND");MvcResult result=mvc.perform(post(path(target)).with(authentication(other)).with(csrf()).contentType("application/json").content(used)).andExpect(status().isNotFound()).andReturn();code(result,"MATCH_REQUEST_NOT_FOUND");}
        mvc.perform(post(path(id)).with(authentication(reviewer)).contentType("application/json").content(used)).andExpect(status().isForbidden());code(save("bad-id",used,400),"INVALID_MATCH_IDENTIFIER");code(read(reviewer,"bad-id",400),"INVALID_MATCH_IDENTIFIER");
        consents.changeOwn(reviewer,"review-terms",1,ConsentState.WITHDRAWN,0L);save(id,used,403);read(reviewer,id,403);
    }
    @Test public void scoreTextReasonAndServerControlledFieldsAreValidated()throws Exception {
        String id=source(2000);code(save(id,"{\"usageFlag\":\"USED\"}",400),"INVALID_SCORE");code(save(id,"{\"usageFlag\":\"UNUSED\"}",400),"UNUSED_REASON_REQUIRED");
        for(String body:Arrays.asList("{}","null","{","{\"usageFlag\":\"UNKNOWN\"}","{\"usageFlag\":\"USED\",\"score\":0}","{\"usageFlag\":\"USED\",\"score\":6}","{\"usageFlag\":\"USED\",\"score\":1.5}","{\"usageFlag\":\"UNUSED\",\"score\":5,\"unusedReasonCode\":\"MUTUAL_CANCEL\"}","{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\"MADE_UP\"}","{\"usageFlag\":\"USED\",\"score\":5,\"unusedReasonCode\":\"MUTUAL_CANCEL\"}","{\"usageFlag\":\"USED\",\"score\":5,\"completed\":true}","{\"usageFlag\":\"USED\",\"score\":5,\"reviewerMemberId\":\"other\"}","{\"usageFlag\":\"USED\",\"score\":5,\"voucherClaimEligible\":true}"))save(id,body,400);
        for(String text:Arrays.asList(String.join("",Collections.nCopies(2001,"x")),"bad\u0001text")) {Map<String,Object> body=new HashMap<>();body.put("usageFlag","USED");body.put("score",5);body.put("reviewText",text);save(id,json.writeValueAsString(body),400);}
        // Send an ASCII JSON escape so MockMvc does not replace an unpaired surrogate during UTF-8 encoding.
        save(id,"{\"usageFlag\":\"USED\",\"score\":5,\"reviewText\":\"\\ud800\"}",400);
        mvc.perform(post(path(id)).with(authentication(reviewer)).with(csrf()).contentType("text/plain").content(used)).andExpect(status().isUnsupportedMediaType());mvc.perform(get(path(id)).with(authentication(reviewer)).accept("application/xml")).andExpect(status().isNotAcceptable());mvc.perform(patch(path(id)).with(authentication(reviewer)).with(csrf()).contentType("application/json").content(used)).andExpect(status().isMethodNotAllowed());assertEquals(0,jdbc.queryForObject("select count(*) from gcare_satisfaction_review",Integer.class).intValue());
        save(id,used,201);
    }
    @Test public void duplicateCannotOverwriteFirstAndPkIsUnique()throws Exception {
        String id=source(2000);JsonNode first=json.readTree(save(id,used,201).getResponse().getContentAsString());code(save(id,used,409),"SATISFACTION_REVIEW_ALREADY_EXISTS");code(save(id,"{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\"MUTUAL_CANCEL\"}",409),"SATISFACTION_REVIEW_ALREADY_EXISTS");assertEquals(first,json.readTree(read(reviewer,id,200).getResponse().getContentAsString()));
        try {jdbc.update("insert into gcare_satisfaction_review select * from gcare_satisfaction_review");fail("PK must reject duplicates");}catch(org.springframework.dao.DataIntegrityViolationException expected) { }
    }
    @Test public void voucherClaimEligibleFollowsTheClaimableRule()throws Exception {
        String id=source(2000);JsonNode created=json.readTree(save(id,used,201).getResponse().getContentAsString());
        assertFalse("not an approved voucher user",created.get("voucherClaimEligible").asBoolean());
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","review-user","support-a","APPROVED");
        assertTrue(json.readTree(read(reviewer,id,200).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
        String unused=source(3000);assertFalse(json.readTree(save(unused,"{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\"MUTUAL_CANCEL\"}",201).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
        String direct=source(4000);assertTrue(json.readTree(save(direct,used,201).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,current_timestamp,?,current_date,?,?,?)",
            "11111111-1111-4111-8111-111111111111","review-user",UUID.randomUUID().toString(),"f","SUBMITTED","support-a","v",1L,1);
        jdbc.update("insert into gcare_voucher_claim_item(claim_item_id,claim_id,match_request_id,caregiver_id,care_start_at,care_end_at,category_code,amount_rule_id,amount_version,line_amount) values(?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),"11111111-1111-4111-8111-111111111111",id,"synthetic-caregiver",1L,2L,"support-a",UUID.randomUUID().toString(),1,1L);
        jdbc.update("insert into gcare_voucher_claim_usage_lock(match_request_id,claim_id,locked_at) values(?,?,current_timestamp)",id,"11111111-1111-4111-8111-111111111111");
        assertFalse("already claimed",json.readTree(read(reviewer,id,200).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
        assertTrue(json.readTree(read(reviewer,direct,200).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            direct,"synthetic-caregiver","INACTIVE","MUTUAL_CANCEL",new Timestamp(0),new Timestamp(0),new Timestamp(0));
        assertFalse("caregiver reported inactive",json.readTree(read(reviewer,direct,200).getResponse().getContentAsString()).get("voucherClaimEligible").asBoolean());
    }
    @Test public void simultaneousPostsCreateOneReview()throws Exception {
        String id=source(2000);ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();for(int i=0;i<2;i++)calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");return mvc.perform(post(path(id)).with(authentication(reviewer)).with(csrf()).contentType("application/json").content(used)).andReturn().getResponse().getStatus();}));assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> results=new ArrayList<>();for(Future<Integer> call:calls)results.add(call.get(20,TimeUnit.SECONDS));Collections.sort(results);assertEquals(Arrays.asList(201,409),results);assertEquals(1,jdbc.queryForObject("select count(*) from gcare_satisfaction_review",Integer.class).intValue());}
        finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void ciphertextSwapAndMissingKeyFailClosedWithoutLeakingTextOrSavingPartialRows()throws Exception {
        String first=source(2000),second=source(3000);String body="{\"usageFlag\":\"USED\",\"score\":5,\"reviewText\":\"Synthetic private text\"}";save(first,body,201);save(second,body,201);
        byte[] encrypted=jdbc.queryForObject("select review_text_enc from gcare_satisfaction_review where match_request_id=?",byte[].class,first);jdbc.update("update gcare_satisfaction_review set review_text_enc=? where match_request_id=?",encrypted,second);code(read(reviewer,second,503),"SATISFACTION_REVIEW_PROTECTION_UNAVAILABLE");
        org.springframework.core.env.ConfigurableEnvironment environment=(org.springframework.core.env.ConfigurableEnvironment)context.getEnvironment();Map<String,Object> policy=new HashMap<>();policy.put("gcare.crypto.active-key-id","unconfigured");environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("missing-review-key",policy));
        try{code(save(source(4000),body,503),"SATISFACTION_REVIEW_PROTECTION_UNAVAILABLE");assertEquals(2,jdbc.queryForObject("select count(*) from gcare_satisfaction_review",Integer.class).intValue());}finally{environment.getPropertySources().remove("missing-review-key");}
    }
}
