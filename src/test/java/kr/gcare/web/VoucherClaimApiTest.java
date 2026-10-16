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
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** ICARE-39: multi-usage voucher claims. Fixtures are synthetic. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherClaimApiTest {
    private static final String API="/api/user/voucher-claims";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication user=member("claim-user","Synthetic",MemberRole.USER);
    private final Authentication other=member("claim-other","Synthetic",MemberRole.USER);
    private final Authentication admin=member("claim-admin","Synthetic",MemberRole.ADMIN);

    @Before public void setup() throws Exception {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        document("terms",true);document("voucher-account",false);
        for(Authentication who:Arrays.asList(user,other)){
            consents.changeOwn(who,"terms",1,ConsentState.AGREED,-1L);consents.changeOwn(who,"voucher-account",1,ConsentState.AGREED,-1L);
        }
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("voucher-claim-policy",policy));
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
        eligible("claim-user","support-a");eligible("claim-other","support-a");rule("support-a",1,30000);
    }
    private void document(String code,boolean required){
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            code,1,"Test","Synthetic",required,"USER",true,new Timestamp(0));
    }
    private void eligible(String memberId,String category){
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)",memberId,category,"APPROVED");
    }
    private String rule(String category,int version,long amount){
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_amount_rule(amount_rule_id,category_code,amount_version,amount,created_at) values(?,?,?,?,current_timestamp)",id,category,version,amount);return id;
    }
    private String accountVersion;private int usages;
    private void account(Authentication who,boolean cleanProof) throws Exception {
        Map<String,Object> body=new LinkedHashMap<>();body.put("bankCode","004");body.put("accountNumber","12345678901");body.put("holderName","홍길동");body.put("expectedRevision",-1);
        MvcResult saved=mvc.perform(put("/api/user/voucher-account").with(authentication(who)).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().isOk()).andReturn();
        String owner=((kr.gcare.security.MemberPrincipal)who.getPrincipal()).getMemberId();
        accountVersion=jdbc.queryForObject("select current_version_id from gcare_voucher_account where member_id=?",String.class,owner);
        jdbc.update("insert into gcare_voucher_account_proof(proof_id,version_id,member_id,proof_no,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision) values(?,?,?,?,?,?,?,?,?,?,current_timestamp,0)",
            UUID.randomUUID().toString(),accountVersion,owner,1,new byte[]{1},new byte[]{2},"0","application/pdf",1L,cleanProof?"CLEAN":"QUARANTINED");
        assertNotNull(saved);
    }
    /** A confirmed match whose care ended; review is USED/UNUSED/absent. */
    private String usage(String owner,long endAgoMillis,String usageFlag) {
        String caregiver="synthetic-caregiver-"+(++usages),demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();long end=System.currentTimeMillis()-endAgoMillis;
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,owner,UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,owner,1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,owner,demand,snapshot,caregiver,"CONFIRMED",end-3600000,end,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_match_confirmed_schedule (match_request_id,caregiver_id,care_start_at,care_end_at) values(?,?,?,?)",id,caregiver,end-3600000,end);
        if(usageFlag!=null)jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?)",
            id,owner,caregiver,usageFlag,"USED".equals(usageFlag)?null:"MUTUAL_CANCEL","USED".equals(usageFlag)?5:null,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        return id;
    }
    private String usage(String owner){return usage(owner,86400000L,"USED");}
    private String body(String... ids) throws Exception {return json.writeValueAsString(Collections.singletonMap("matchRequestIds",Arrays.asList(ids)));}
    private MvcResult claim(Authentication who,String key,String body,int expected) throws Exception {
        MockHttpServletRequestBuilder request=post(API).with(authentication(who)).with(csrf()).contentType("application/json").content(body);
        if(key!=null)request.header("Idempotency-Key",key);
        return mvc.perform(request).andExpect(status().is(expected)).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
    }
    private String key(){return UUID.randomUUID().toString();}
    private JsonNode tree(MvcResult result) throws Exception {return json.readTree(result.getResponse().getContentAsString());}
    private void code(MvcResult result,String expected) throws Exception {assertEquals(expected,tree(result).get("code").asText());}
    private JsonNode claimable(Authentication who,String query,int expected) throws Exception {
        return tree(mvc.perform(get(API+"/claimable"+query).with(authentication(who))).andExpect(status().is(expected)).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn());
    }
    private int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}

    @Test public void claimableListsOnlyOwnEndedCompletedUsedUnclaimedUsagesWithAmountPreview() throws Exception {
        String ok=usage("claim-user"),second=usage("claim-user",2*86400000L,"USED");
        usage("claim-user",86400000L,"UNUSED");usage("claim-user",86400000L,null);usage("claim-user",-86400000L,null);usage("claim-other");
        String requested=usage("claim-user");jdbc.update("update gcare_match_request set status='REQUESTED' where match_request_id=?",requested);
        JsonNode view=claimable(user,"",200);
        assertEquals(2,view.get("total").asInt());assertEquals(2,view.get("items").size());
        Set<String> ids=new HashSet<>();for(JsonNode item:view.get("items")){ids.add(item.get("matchRequestId").asText());assertEquals(30000,item.get("amount").asLong());assertEquals("support-a",item.get("categoryCode").asText());}
        assertEquals(new HashSet<>(Arrays.asList(ok,second)),ids);
        assertEquals(second,claimable(user,"?sort=careEndAt,asc",200).get("items").get(0).get("matchRequestId").asText());
        assertEquals(1,claimable(user,"?size=1",200).get("items").size());
        assertEquals(2,claimable(user,"?q=synthetic-care",200).get("total").asInt());assertEquals(0,claimable(user,"?q=nobody",200).get("total").asInt());
        assertEquals("NO_ACCOUNT",view.get("account").get("reason").asText());assertFalse(view.get("account").get("ready").asBoolean());
        assertEquals(30000,view.get("unitAmount").asLong());
    }
    private void activity(String matchRequestId,String flag){
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            matchRequestId,"synthetic-caregiver",flag,"INACTIVE".equals(flag)?"MUTUAL_CANCEL":null,new Timestamp(0),new Timestamp(0),new Timestamp(0));
    }
    @Test public void inactiveActivityReportBlocksClaimButMissingOrActiveReportDoesNot() throws Exception {
        String none=usage("claim-user"),active=usage("claim-user"),inactive=usage("claim-user");account(user,true);
        activity(active,"ACTIVE");activity(inactive,"INACTIVE");
        JsonNode view=claimable(user,"",200);Set<String> ids=new HashSet<>();for(JsonNode item:view.get("items"))ids.add(item.get("matchRequestId").asText());
        assertEquals(new HashSet<>(Arrays.asList(none,active)),ids);assertEquals(2,view.get("total").asInt());
        MvcResult blocked=claim(user,key(),body(none,inactive),409);code(blocked,"VOUCHER_USAGE_NOT_CLAIMABLE");assertEquals(inactive,tree(blocked).get("matchRequestIds").get(0).asText());
        assertEquals(0,count("gcare_voucher_claim"));
        claim(user,key(),body(none,active),201);
    }
    @Test public void inactiveReportedAfterListingIsRecheckedAtSubmission() throws Exception {
        String id=usage("claim-user");account(user,true);assertEquals(1,claimable(user,"",200).get("total").asInt());
        activity(id,"INACTIVE");code(claim(user,key(),body(id),409),"VOUCHER_USAGE_NOT_CLAIMABLE");assertEquals(0,count("gcare_voucher_claim_item"));
    }
    @Test public void withdrawnAccountConsentBlocksSubmissionEvenWithCleanProof() throws Exception {
        String id=usage("claim-user");account(user,true);
        consents.changeOwn(user,"voucher-account",1,ConsentState.WITHDRAWN,0L);
        code(claim(user,key(),body(id),403),"VOUCHER_ACCOUNT_CONSENT_REQUIRED");assertEquals(0,count("gcare_voucher_claim"));
    }
    @Test public void claimableReportsAccountReadiness() throws Exception {
        usage("claim-user");account(user,false);
        assertEquals("PROOF_NOT_CLEAN",claimable(user,"",200).get("account").get("reason").asText());
        jdbc.update("update gcare_voucher_account_proof set scan_status='CLEAN'");
        JsonNode view=claimable(user,"",200);assertTrue(view.get("account").get("ready").asBoolean());assertTrue(view.get("account").get("reason").isNull());
    }
    @Test public void gatesRoleEligibilityAndConsent() throws Exception {
        String id=usage("claim-user");account(user,true);
        mvc.perform(get(API+"/claimable")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN}){
            Authentication who=member("claim-user","Synthetic",role);claimable(who,"",403);claim(who,key(),body(id),403);
        }
        mvc.perform(post(API).with(authentication(user)).contentType("application/json").header("Idempotency-Key",key()).content(body(id))).andExpect(status().isForbidden());
        jdbc.update("update gcare_voucher_eligible_user set eligibility_status='DELETED',deleted_at=current_timestamp where member_id='claim-user'");
        code(claim(user,key(),body(id),403),"VOUCHER_CLAIM_NOT_ELIGIBLE");assertEquals("VOUCHER_CLAIM_NOT_ELIGIBLE",claimable(user,"",403).get("code").asText());
        jdbc.update("update gcare_voucher_eligible_user set eligibility_status='APPROVED',deleted_at=null,valid_to=? where member_id='claim-user'",java.sql.Date.valueOf(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).minusDays(1)));
        code(claim(user,key(),body(id),403),"VOUCHER_CLAIM_NOT_ELIGIBLE");
        jdbc.update("update gcare_voucher_eligible_user set valid_to=null where member_id='claim-user'");
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);claim(user,key(),body(id),403);claimable(user,"",403);
        assertEquals(0,count("gcare_voucher_claim"));
    }
    @Test public void accountAndAmountRuleGateSubmission() throws Exception {
        String id=usage("claim-user");
        code(claim(user,key(),body(id),409),"VOUCHER_ACCOUNT_REQUIRED");
        account(user,false);code(claim(user,key(),body(id),409),"VOUCHER_ACCOUNT_PROOF_REQUIRED");
        jdbc.update("update gcare_voucher_account_proof set scan_status='REJECTED'");code(claim(user,key(),body(id),409),"VOUCHER_ACCOUNT_PROOF_REQUIRED");
        jdbc.update("update gcare_voucher_account_proof set scan_status='CLEAN'");
        jdbc.update("update gcare_voucher_amount_rule set archived_at=current_timestamp");code(claim(user,key(),body(id),409),"VOUCHER_AMOUNT_RULE_MISSING");
        assertEquals(0,count("gcare_voucher_claim"));assertEquals(0,count("gcare_voucher_claim_item"));
    }
    @Test public void submissionSnapshotsHeaderItemsAmountsAccountAndEligibility() throws Exception {
        String first=usage("claim-user"),second=usage("claim-user",2*86400000L,"USED");account(user,true);
        String rule2=rule("support-a",2,45000);
        MvcResult created=claim(user,key(),body(first,second),201);JsonNode claim=tree(created);
        assertEquals("/api/user/voucher-claims/"+claim.get("claimId").asText(),created.getResponse().getHeader("Location"));
        assertEquals("SUBMITTED",claim.get("status").asText());assertEquals(90000,claim.get("totalAmount").asLong());assertEquals(2,claim.get("itemCount").asInt());
        assertEquals("support-a",claim.get("categoryCode").asText());assertEquals(accountVersion,claim.get("accountVersionId").asText());
        assertTrue(claim.get("submittedAt").asLong()>0);assertEquals(2,claim.get("items").size());
        for(JsonNode item:claim.get("items")){assertEquals(45000,item.get("lineAmount").asLong());assertEquals(rule2,item.get("amountRuleId").asText());assertEquals(2,item.get("amountVersion").asInt());assertEquals("support-a",item.get("categoryCode").asText());}
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(2,count("gcare_voucher_claim_item"));
        assertEquals("claim-user",jdbc.queryForObject("select member_id from gcare_voucher_claim",String.class));
        // A later rule version or category change does not alter the stored snapshot.
        rule("support-a",3,99000);jdbc.update("update gcare_voucher_eligible_user set category_code='support-b' where member_id='claim-user'");
        JsonNode detail=tree(mvc.perform(get(API+"/"+claim.get("claimId").asText()).with(authentication(user))).andExpect(status().isOk()).andReturn());
        assertEquals(90000,detail.get("totalAmount").asLong());assertEquals("support-a",detail.get("categoryCode").asText());assertEquals(2,detail.get("items").get(0).get("amountVersion").asInt());
        assertEquals(0,claimable(user,"",200).get("total").asInt());
    }
    @Test public void sameKeyReplaysSameResultAndDifferentBodyConflicts() throws Exception {
        String first=usage("claim-user"),second=usage("claim-user");account(user,true);String key=key();
        JsonNode created=tree(claim(user,key,body(first),201));
        MvcResult replay=claim(user,key,body(first),200);assertEquals(created,tree(replay));
        code(claim(user,key,body(first,second),409),"VOUCHER_CLAIM_KEY_CONFLICT");
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(1,count("gcare_voucher_claim_item"));
        // The same usage with a new key is a duplicate, not a replay.
        code(claim(user,key(),body(first),409),"VOUCHER_USAGE_ALREADY_CLAIMED");
    }
    @Test public void duplicateOrIneligibleUsageRejectsWholeRequestWithoutPartialClaim() throws Exception {
        String claimed=usage("claim-user"),fresh=usage("claim-user");account(user,true);claim(user,key(),body(claimed),201);
        MvcResult duplicate=claim(user,key(),body(claimed,fresh),409);code(duplicate,"VOUCHER_USAGE_ALREADY_CLAIMED");
        assertEquals(claimed,tree(duplicate).get("matchRequestIds").get(0).asText());
        String unused=usage("claim-user",86400000L,"UNUSED"),noReview=usage("claim-user",86400000L,null),future=usage("claim-user",-86400000L,null);
        for(String bad:Arrays.asList(unused,noReview,future)){
            MvcResult result=claim(user,key(),body(fresh,bad),409);code(result,"VOUCHER_USAGE_NOT_CLAIMABLE");assertEquals(bad,tree(result).get("matchRequestIds").get(0).asText());
        }
        String requested=usage("claim-user");jdbc.update("update gcare_match_request set status='CANCELLED' where match_request_id=?",requested);
        code(claim(user,key(),body(requested),409),"VOUCHER_USAGE_NOT_CLAIMABLE");
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(1,count("gcare_voucher_claim_item"));
        // Another member's usage and unknown ids look the same.
        String foreign=usage("claim-other");
        code(claim(user,key(),body(fresh,foreign),404),"MATCH_REQUEST_NOT_FOUND");code(claim(user,key(),body(UUID.randomUUID().toString()),404),"MATCH_REQUEST_NOT_FOUND");
        assertEquals(1,count("gcare_voucher_claim_item"));
    }
    @Test public void requestShapeIsValidated() throws Exception {
        String id=usage("claim-user");account(user,true);
        code(claim(user,null,body(id),400),"INVALID_VOUCHER_CLAIM_REQUEST_KEY");code(claim(user,"not-a-key",body(id),400),"INVALID_VOUCHER_CLAIM_REQUEST_KEY");
        for(String bad:Arrays.asList("{}","{\"matchRequestIds\":[]}","{\"matchRequestIds\":null}","{\"matchRequestIds\":[\"x\"]}","{\"matchRequestIds\":[\""+id+"\",\""+id+"\"]}",
                "{\"matchRequestIds\":[\""+id+"\",null]}","{\"matchRequestIds\":\"abc\"}"))
            code(claim(user,key(),bad,400),"INVALID_VOUCHER_CLAIM_REQUEST");
        claim(user,key(),"{",400);
        List<String> many=new ArrayList<>();for(int i=0;i<51;i++)many.add(UUID.randomUUID().toString());
        code(claim(user,key(),body(many.toArray(new String[0])),400),"INVALID_VOUCHER_CLAIM_REQUEST");
        assertEquals(0,count("gcare_voucher_claim"));
    }
    @Test public void simultaneousClaimsOfSameUsagesCreateExactlyOneClaim() throws Exception {
        String first=usage("claim-user"),second=usage("claim-user");account(user,true);
        ExecutorService executor=Executors.newFixedThreadPool(4);CountDownLatch ready=new CountDownLatch(4),start=new CountDownLatch(1);List<Future<Integer>> calls=new ArrayList<>();
        try{
            for(int i=0;i<4;i++){String body=i%2==0?body(first,second):body(second,first);String key=key();
                calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");
                    return mvc.perform(post(API).with(authentication(user)).with(csrf()).contentType("application/json").header("Idempotency-Key",key).content(body)).andReturn().getResponse().getStatus();}));}
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();
            int created=0,conflict=0;for(Future<Integer> call:calls){int status=call.get(30,TimeUnit.SECONDS);if(status==201)created++;else if(status==409)conflict++;}
            assertEquals(1,created);assertEquals(3,conflict);
        }finally{start.countDown();executor.shutdownNow();}
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(2,count("gcare_voucher_claim_item"));
    }
    @Test public void simultaneousRetriesWithSameKeyReturnTheSameClaim() throws Exception {
        String id=usage("claim-user");account(user,true);String key=key();
        ExecutorService executor=Executors.newFixedThreadPool(3);CountDownLatch ready=new CountDownLatch(3),start=new CountDownLatch(1);List<Future<String>> calls=new ArrayList<>();
        try{
            for(int i=0;i<3;i++)calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");
                MvcResult result=mvc.perform(post(API).with(authentication(user)).with(csrf()).contentType("application/json").header("Idempotency-Key",key).content(body(id))).andReturn();
                return result.getResponse().getStatus()+":"+json.readTree(result.getResponse().getContentAsString()).get("claimId");}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();
            Set<String> claimIds=new HashSet<>();int created=0;
            for(Future<String> call:calls){String[] parts=call.get(30,TimeUnit.SECONDS).split(":");assertTrue(parts[0].equals("201")||parts[0].equals("200"));if(parts[0].equals("201"))created++;claimIds.add(parts[1]);}
            assertEquals(1,created);assertEquals(1,claimIds.size());
        }finally{start.countDown();executor.shutdownNow();}
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(1,count("gcare_voucher_claim_item"));
    }
    @Test public void databaseRejectsSecondActiveClaimLockForSameUsageEvenWithoutService() throws Exception {
        String id=usage("claim-user");account(user,true);JsonNode claim=tree(claim(user,key(),body(id),201));
        String other=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,current_timestamp,?,current_date,?,?,?)",
            other,"claim-user",UUID.randomUUID().toString(),"f","SUBMITTED","support-a",accountVersion,1L,1);
        try{
            jdbc.update("insert into gcare_voucher_claim_usage_lock(match_request_id,claim_id,locked_at) values(?,?,current_timestamp)",id,other);
            fail("a usage can be locked by one active claim only");
        }catch(org.springframework.dao.DataIntegrityViolationException expected){ }
        assertEquals(1,count("gcare_voucher_claim_usage_lock"));assertNotNull(claim);
    }
    @Test public void itemHistoryAllowsTheSameUsageInSeveralClaimsButNotTwiceInOneClaim() throws Exception {
        String id=usage("claim-user");account(user,true);String first=tree(claim(user,key(),body(id),201)).get("claimId").asText();
        cancel(user,first,200);claim(user,key(),body(id),201);
        assertEquals(2,count("gcare_voucher_claim_item"));
        try{
            jdbc.update("insert into gcare_voucher_claim_item(claim_item_id,claim_id,match_request_id,caregiver_id,care_start_at,care_end_at,category_code,amount_rule_id,amount_version,line_amount) values(?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),first,id,"c",1L,2L,"support-a",UUID.randomUUID().toString(),1,1L);
            fail("one claim lists a usage once");
        }catch(org.springframework.dao.DataIntegrityViolationException expected){ }
    }
    private MvcResult cancel(Authentication who,String claimId,int expected) throws Exception {
        return mvc.perform(post(API+"/"+claimId+"/cancel").with(authentication(who)).with(csrf())).andExpect(status().is(expected))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
    }
    @Test public void cancelKeepsHistoryFreesUsagesAndAllowsReclaim() throws Exception {
        String a=usage("claim-user"),b=usage("claim-user");account(user,true);
        JsonNode created=tree(claim(user,key(),body(a,b),201));String claimId=created.get("claimId").asText();
        assertEquals(0,claimable(user,"",200).get("total").asInt());
        JsonNode cancelled=tree(cancel(user,claimId,200));
        assertEquals("CANCELLED",cancelled.get("status").asText());assertTrue(cancelled.get("cancelledAt").asLong()>0);assertEquals(2,cancelled.get("items").size());
        assertEquals(claimId,cancelled.get("claimId").asText());
        assertEquals(1,count("gcare_voucher_claim"));assertEquals(2,count("gcare_voucher_claim_item"));assertEquals(0,count("gcare_voucher_claim_usage_lock"));
        assertEquals(2,claimable(user,"",200).get("total").asInt());
        JsonNode again=tree(claim(user,key(),body(a,b),201));
        assertEquals("SUBMITTED",again.get("status").asText());assertNotEquals(claimId,again.get("claimId").asText());
        assertEquals(2,count("gcare_voucher_claim"));assertEquals(4,count("gcare_voucher_claim_item"));assertEquals(2,count("gcare_voucher_claim_usage_lock"));
        assertEquals("CANCELLED",tree(mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn()).get("status").asText());
        assertEquals(2,tree(mvc.perform(get(API).with(authentication(user))).andExpect(status().isOk()).andReturn()).get("total").asInt());
        code(claim(user,key(),body(a),409),"VOUCHER_USAGE_ALREADY_CLAIMED");
    }
    @Test public void cancelIsIdempotentOwnerScopedAndNeedsCsrf() throws Exception {
        String a=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a),201)).get("claimId").asText();
        mvc.perform(post(API+"/"+claimId+"/cancel").with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(post(API+"/"+claimId+"/cancel").with(csrf())).andExpect(status().isUnauthorized());
        code(cancel(other,claimId,404),"VOUCHER_CLAIM_NOT_FOUND");
        cancel(admin,claimId,403);
        code(cancel(user,UUID.randomUUID().toString(),404),"VOUCHER_CLAIM_NOT_FOUND");
        code(cancel(user,"not-a-uuid",400),"INVALID_VOUCHER_CLAIM_IDENTIFIER");
        assertEquals("SUBMITTED",jdbc.queryForObject("select status from gcare_voucher_claim",String.class));assertEquals(1,count("gcare_voucher_claim_usage_lock"));
        JsonNode first=tree(cancel(user,claimId,200));JsonNode second=tree(cancel(user,claimId,200));assertEquals(first,second);
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);cancel(user,claimId,403);
    }
    @Test public void claimsPastSubmittedCannotBeCancelledAndKeepTheirUsagesLocked() throws Exception {
        String a=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a),201)).get("claimId").asText();
        for(String state:Arrays.asList("APPROVED","REJECTED","PAID")){
            jdbc.update("update gcare_voucher_claim set status=?",state);
            code(cancel(user,claimId,409),"VOUCHER_CLAIM_NOT_CANCELLABLE");
            assertEquals(state,jdbc.queryForObject("select status from gcare_voucher_claim",String.class));assertEquals(1,count("gcare_voucher_claim_usage_lock"));
            assertEquals(0,claimable(user,"",200).get("total").asInt());
        }
    }
    @Test public void simultaneousClaimsAfterCancelCreateExactlyOneNewClaim() throws Exception {
        String a=usage("claim-user"),b=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a,b),201)).get("claimId").asText();cancel(user,claimId,200);
        List<Integer> statuses=race(4,index->mvc.perform(post(API).with(authentication(user)).with(csrf()).contentType("application/json").header("Idempotency-Key",key())
            .content(index%2==0?body(a,b):body(b,a))).andReturn().getResponse().getStatus());
        int created=0;for(int status:statuses){if(status==201)created++;else assertEquals(409,status);}
        assertEquals(1,created);assertEquals(2,count("gcare_voucher_claim"));assertEquals(4,count("gcare_voucher_claim_item"));assertEquals(2,count("gcare_voucher_claim_usage_lock"));
    }
    @Test public void simultaneousCancelsOfTheSameClaimAllSucceedOnce() throws Exception {
        String a=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a),201)).get("claimId").asText();
        List<Integer> statuses=race(4,index->mvc.perform(post(API+"/"+claimId+"/cancel").with(authentication(user)).with(csrf())).andReturn().getResponse().getStatus());
        for(int status:statuses)assertEquals(200,status);
        assertEquals("CANCELLED",jdbc.queryForObject("select status from gcare_voucher_claim",String.class));assertEquals(0,count("gcare_voucher_claim_usage_lock"));
    }
    @Test public void cancelRacingANewSubmissionNeverLeavesTwoActiveClaimsOrAStaleLock() throws Exception {
        account(user,true);
        for(int round=0;round<3;round++){
            String id=usage("claim-user");String claimId=tree(claim(user,key(),body(id),201)).get("claimId").asText();
            List<Integer> statuses=race(2,index->index==0
                ?mvc.perform(post(API+"/"+claimId+"/cancel").with(authentication(user)).with(csrf())).andReturn().getResponse().getStatus()
                :mvc.perform(post(API).with(authentication(user)).with(csrf()).contentType("application/json").header("Idempotency-Key",key()).content(body(id))).andReturn().getResponse().getStatus());
            assertEquals(200,statuses.get(0).intValue());assertTrue("submission wins only after the cancel committed",statuses.get(1)==201||statuses.get(1)==409);
            int active=jdbc.queryForObject("select count(*) from gcare_voucher_claim_item i join gcare_voucher_claim c on c.claim_id=i.claim_id where i.match_request_id=? and c.status<>'CANCELLED'",Integer.class,id);
            int locks=jdbc.queryForObject("select count(*) from gcare_voucher_claim_usage_lock where match_request_id=?",Integer.class,id);
            assertEquals(active,locks);assertEquals(statuses.get(1)==201?1:0,active);
        }
    }
    private interface Call { int run(int index) throws Exception; }
    private List<Integer> race(int threads,Call call) throws Exception {
        ExecutorService executor=Executors.newFixedThreadPool(threads);CountDownLatch ready=new CountDownLatch(threads),start=new CountDownLatch(1);List<Future<Integer>> calls=new ArrayList<>();
        try{
            for(int i=0;i<threads;i++){final int index=i;calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");return call.run(index);}));}
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();
            List<Integer> statuses=new ArrayList<>();for(Future<Integer> future:calls)statuses.add(future.get(30,TimeUnit.SECONDS));return statuses;
        }finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void claimableAndClaimDetailCarryMaskedCaregiverLabelAndCategoryNameNeverTheName() throws Exception {
        String usageId=usage("claim-user");account(user,true);
        String caregiver=jdbc.queryForObject("select caregiver_id from gcare_match_request where match_request_id=?",String.class,usageId);
        jdbc.update("insert into gcare_voucher_category(category_code,name,revision,updated_at) values(?,?,?,current_timestamp)","support-a","합성 일반 지원",0L);
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "vcl-login",caregiver,"김철수","x",true,new Timestamp(1000),new Timestamp(1000));
        try {
            JsonNode view=claimable(user,"",200);JsonNode item=view.get("items").get(0);
            assertEquals("김○○ 돌보미",item.get("displayLabel").asText());assertEquals("합성 일반 지원",item.get("categoryName").asText());
            assertEquals("합성 일반 지원",view.get("categoryName").asText());assertFalse(view.toString().contains("김철수"));
            String claimId=tree(claim(user,key(),body(usageId),201)).get("claimId").asText();
            JsonNode detail=tree(mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn());
            assertEquals("합성 일반 지원",detail.get("categoryName").asText());assertEquals("김○○ 돌보미",detail.get("items").get(0).get("displayLabel").asText());
            assertEquals("합성 일반 지원",detail.get("items").get(0).get("categoryName").asText());assertFalse(detail.toString().contains("김철수"));
        } finally {jdbc.update("delete from gcare_local_account where login_id=?","vcl-login");jdbc.update("delete from gcare_voucher_category where category_code=?","support-a");}
    }
    @Test public void ownClaimListAndDetailAreOwnerScoped() throws Exception {
        String a=usage("claim-user"),b=usage("claim-user");account(user,true);
        String first=tree(claim(user,key(),body(a),201)).get("claimId").asText(),secondId=tree(claim(user,key(),body(b),201)).get("claimId").asText();
        JsonNode list=tree(mvc.perform(get(API).with(authentication(user))).andExpect(status().isOk()).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn());
        assertEquals(2,list.get("total").asInt());assertEquals(2,list.get("items").size());assertFalse(list.get("items").get(0).has("items"));
        assertEquals(secondId,list.get("items").get(0).get("claimId").asText());
        assertEquals(first,tree(mvc.perform(get(API+"?sort=submittedAt,asc").with(authentication(user))).andExpect(status().isOk()).andReturn()).get("items").get(0).get("claimId").asText());
        mvc.perform(get(API+"?sort=bogus").with(authentication(user))).andExpect(status().isBadRequest());
        mvc.perform(get(API+"?size=500").with(authentication(user))).andExpect(status().isBadRequest());
        mvc.perform(get(API+"/"+first).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get(API+"/"+first).with(authentication(admin))).andExpect(status().isForbidden());
        mvc.perform(get(API+"/not-a-uuid").with(authentication(user))).andExpect(status().isBadRequest());
        assertEquals(0,tree(mvc.perform(get(API).with(authentication(other))).andExpect(status().isOk()).andReturn()).get("total").asInt());
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
    }
    @Test public void optionalNoteBecomesLinkedWorkNoteVisibleToClaimantAndAdminOnly() throws Exception {
        String id=usage("claim-user");account(user,true);
        String request="{\"matchRequestIds\":[\""+id+"\"],\"note\":{\"body\":\"청구 메모\",\"visibility\":\"PUBLIC\"}}";String key=key();
        JsonNode claim=tree(claim(user,key,request,201));String claimId=claim.get("claimId").asText();
        for(Authentication who:Arrays.asList(user,admin)){
            JsonNode timeline=tree(mvc.perform(get("/api/work-notes?subjectType=VOUCHER_CLAIM&subjectId="+claimId).with(authentication(who))).andExpect(status().isOk()).andReturn());
            assertEquals(1,timeline.get("total").asInt());assertEquals("청구 메모",timeline.get("items").get(0).get("body").asText());
            assertEquals("VOUCHER_CLAIM_SUBMITTED",timeline.get("items").get(0).get("stage").asText());assertEquals(claimId,timeline.get("items").get(0).get("linkedEventId").asText());
        }
        mvc.perform(get("/api/work-notes?subjectType=VOUCHER_CLAIM&subjectId="+claimId).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get("/api/work-notes?subjectType=VOUCHER_CLAIM&subjectId="+UUID.randomUUID()).with(authentication(user))).andExpect(status().isNotFound());
        assertEquals(claim,tree(claim(user,key,request,200)));
        code(claim(user,key,"{\"matchRequestIds\":[\""+id+"\"],\"note\":{\"body\":\"다른 메모\",\"visibility\":\"PUBLIC\"}}",409),"VOUCHER_CLAIM_KEY_CONFLICT");
        code(claim(user,key,body(id),409),"VOUCHER_CLAIM_KEY_CONFLICT");
        assertEquals(1,count("gcare_work_note"));
        String noNote=usage("claim-user");JsonNode plain=tree(claim(user,key(),body(noNote),201));
        assertEquals(0,tree(mvc.perform(get("/api/work-notes?subjectType=VOUCHER_CLAIM&subjectId="+plain.get("claimId").asText()).with(authentication(user))).andReturn()).get("total").asInt());
    }
    @Test public void invalidNoteRollsBackNothingWasCreated() throws Exception {
        String id=usage("claim-user");account(user,true);
        for(String bad:Arrays.asList("{\"body\":\"\",\"visibility\":\"PUBLIC\"}","{\"body\":\"x\",\"visibility\":\"BAD\"}","{\"visibility\":\"PUBLIC\"}"))
            code(claim(user,key(),"{\"matchRequestIds\":[\""+id+"\"],\"note\":"+bad+"}",400),"INVALID_VOUCHER_CLAIM_NOTE");
        code(claim(user,key(),"{\"matchRequestIds\":[\""+id+"\"],\"note\":{\"body\":\"x\",\"visibility\":\"NOPE\"}}",400),"INVALID_VOUCHER_CLAIM_NOTE");
        assertEquals(0,count("gcare_voucher_claim"));
    }
    @Test public void claimantSeesOwnRejectReasonAndDecisionTimeAfterAdminRejects() throws Exception {
        String a=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a),201)).get("claimId").asText();
        JsonNode before=tree(mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn());
        assertTrue(before.get("rejectReason").isNull());assertTrue(before.get("decidedAt").isNull());
        mvc.perform(post("/api/admin/voucher-claims/"+claimId+"/reject").with(authentication(admin)).with(csrf()).contentType("application/json").content("{\"reason\":\"계좌사본 확인 불가\"}")).andExpect(status().isOk());
        JsonNode after=tree(mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn());
        assertEquals("REJECTED",after.get("status").asText());assertEquals("계좌사본 확인 불가",after.get("rejectReason").asText());assertTrue(after.get("decidedAt").asLong()>0);
        mvc.perform(get(API+"/"+claimId).with(authentication(other))).andExpect(status().isNotFound());
        JsonNode list=tree(mvc.perform(get(API).with(authentication(user))).andExpect(status().isOk()).andReturn());
        assertEquals("REJECTED",list.get("items").get(0).get("status").asText());assertFalse(list.get("items").get(0).has("rejectReason"));
    }
    @Test public void claimantSeesPaidDateAndAmountOfTheEffectivePayoutOnly() throws Exception {
        String a=usage("claim-user");account(user,true);String claimId=tree(claim(user,key(),body(a),201)).get("claimId").asText();
        assertTrue(tree(mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn()).get("payout").isNull());
        String url="/api/admin/voucher-claims/"+claimId;
        mvc.perform(post(url+"/approve").with(authentication(admin)).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isOk());
        String today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString();
        mvc.perform(post(url+"/payouts").with(authentication(admin)).with(csrf()).header("Idempotency-Key",key()).contentType("application/json")
            .content("{\"paidOn\":\""+today+"\",\"amount\":30000,\"transferReference\":\"TR-SECRET-1\"}")).andExpect(status().isCreated());
        mvc.perform(post(url+"/payouts").with(authentication(admin)).with(csrf()).header("Idempotency-Key",key()).contentType("application/json")
            .content("{\"paidOn\":\""+today+"\",\"amount\":28000,\"differenceReason\":\"공제 사유 비공개\"}")).andExpect(status().isCreated());
        MvcResult result=mvc.perform(get(API+"/"+claimId).with(authentication(user))).andExpect(status().isOk()).andReturn();
        JsonNode detail=tree(result);
        assertEquals("PAID",detail.get("status").asText());assertEquals(today,detail.get("payout").get("paidOn").asText());assertEquals(28000,detail.get("payout").get("amount").asLong());
        String text=result.getResponse().getContentAsString();
        assertFalse(text.contains("TR-SECRET-1"));assertFalse(text.contains("공제 사유"));assertFalse(detail.get("payout").has("transferReference"));
        mvc.perform(get(API+"/"+claimId).with(authentication(other))).andExpect(status().isNotFound());
    }
}
