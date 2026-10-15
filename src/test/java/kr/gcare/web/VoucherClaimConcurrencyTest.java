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
import kr.gcare.support.MatchFlowFixture;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ICARE-39: a voucher claim submission serializes with the actions that could invalidate a claimed usage. Each race starts both requests from a latch
 * over real transactions; the claim locks the claimant's match request rows before it re-checks claimability, and each competitor locks the same row
 * before it checks the usage lock. The only legal outcomes are "claim first" or "other action first", never both. Fixtures are synthetic.
 */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherClaimConcurrencyTest {
    /** Per round, how long after the start gate the competitor and the claim begin, so the races cover both orders and interleavings. */
    private static final int[] COMPETITOR_DELAY_MS={0,0,3,8,15,30,0,0,0,0};
    private static final int[] CLAIM_DELAY_MS={0,0,0,0,0,0,10,25,40,80};
    private static final int ROUNDS=COMPETITOR_DELAY_MS.length;
    private volatile int delay,claimDelay;
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MatchFlowFixture flow;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("race-admin","Synthetic",MemberRole.ADMIN);
    private int sequence;

    @Before public void setup() throws Exception {
        jdbc=new JdbcTemplate(dataSource);flow=new MatchFlowFixture(context,jdbc);flow.setUp();
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "voucher-account",1,"Test","Synthetic",false,"USER",true,new Timestamp(0));
        consents.changeOwn(flow.user,"voucher-account",1,ConsentState.AGREED,-1L);
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("voucher-race-policy",policy));
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","flow-owner","support-a","APPROVED");
        jdbc.update("insert into gcare_voucher_amount_rule(amount_rule_id,category_code,amount_version,amount,created_at) values(?,?,?,?,current_timestamp)",UUID.randomUUID().toString(),"support-a",1,30000L);
        Map<String,Object> account=new LinkedHashMap<>();account.put("bankCode","004");account.put("accountNumber","12345678901");account.put("holderName","홍길동");account.put("expectedRevision",-1);
        flow.mvc.perform(put("/api/user/voucher-account").with(authentication(flow.user)).with(csrf()).contentType("application/json").content(json.writeValueAsString(account))).andExpect(status().isOk());
        String version=jdbc.queryForObject("select current_version_id from gcare_voucher_account where member_id=?",String.class,"flow-owner");
        jdbc.update("insert into gcare_voucher_account_proof(proof_id,version_id,member_id,proof_no,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision) values(?,?,?,?,?,?,?,?,?,?,current_timestamp,0)",
            UUID.randomUUID().toString(),version,"flow-owner",1,new byte[]{1},new byte[]{2},"0","application/pdf",1L,"CLEAN");
    }
    @After public void cleanup(){
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("voucher-race-policy");
        for(String table:Arrays.asList("gcare_voucher_claim_usage_lock","gcare_voucher_claim_item","gcare_satisfaction_review_revision","gcare_satisfaction_review","gcare_activity_report_revision","gcare_activity_report"))jdbc.update("delete from "+table);
        if(flow!=null)flow.tearDown();
    }

    /** A CONFIRMED, ended match of a fresh caregiver with a USED satisfaction review (and optionally an ACTIVE activity report) created now, so both are still editable. */
    private String usage(String caregiver,boolean activityReport) throws Exception {
        String id=flow.confirmed(flow.snapshotAt(1000L,2000L,flow.child()),caregiver);Timestamp now=new Timestamp(System.currentTimeMillis());
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?)",
            id,"flow-owner",caregiver,"USED",null,5,true,now,now,now,now);
        if(activityReport)jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            id,caregiver,"ACTIVE",null,now,now,now);
        return id;
    }
    private interface Call { int run() throws Exception; }
    private List<Integer> race(Call... calls) throws Exception {
        int threads=calls.length;ExecutorService executor=Executors.newFixedThreadPool(threads);CountDownLatch ready=new CountDownLatch(threads),start=new CountDownLatch(1);List<Future<Integer>> futures=new ArrayList<>();
        try{
            for(Call call:calls)futures.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");return call.run();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();
            List<Integer> statuses=new ArrayList<>();for(Future<Integer> future:futures)statuses.add(future.get(30,TimeUnit.SECONDS));return statuses;
        }finally{start.countDown();executor.shutdownNow();}
    }
    private int submit(String id) throws Exception {
        Thread.sleep(claimDelay);
        return flow.mvc.perform(post("/api/user/voucher-claims").with(authentication(flow.user)).with(csrf()).contentType("application/json").header("Idempotency-Key",UUID.randomUUID().toString())
            .content(json.writeValueAsString(Collections.singletonMap("matchRequestIds",Collections.singletonList(id))))).andReturn().getResponse().getStatus();
    }
    private int send(MockHttpServletRequestBuilder builder,Authentication who,String body,String expectedConflict) throws Exception {
        Thread.sleep(delay);
        org.springframework.mock.web.MockHttpServletResponse response=flow.mvc.perform(builder.with(authentication(who)).with(csrf()).contentType("application/json").content(body)).andReturn().getResponse();
        if(response.getStatus()==409)assertEquals(expectedConflict,json.readTree(response.getContentAsString()).get("code").asText());
        return response.getStatus();
    }
    private int claimItems(String id){return flow.count("select count(*) from gcare_voucher_claim_item where match_request_id=?",id);}
    private int usageLocks(String id){return flow.count("select count(*) from gcare_voucher_claim_usage_lock where match_request_id=?",id);}

    @Test public void adminConfirmedCancelAndClaimSubmissionNeverBothSucceed() throws Exception {
        // A party's own cancel is limited to the time before the care starts and a claim needs an ended care, so the two cannot overlap; the administrator may cancel at any time.
        int claimWins=0,cancelWins=0;
        for(int round=0;round<ROUNDS;round++){
            String id=usage("race-cg-"+(++sequence),false);delay=COMPETITOR_DELAY_MS[round];claimDelay=CLAIM_DELAY_MS[round];
            List<Integer> statuses=race(()->submit(id),
                ()->send(post("/api/admin/match-requests/"+id+"/cancel"),admin,"{\"reason\":\"운영 정정\",\"expectedStatus\":\"CONFIRMED\"}","MATCH_VOUCHER_CLAIMED"));
            String status=jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id);
            if(statuses.get(0)==201){
                claimWins++;assertEquals(Integer.valueOf(409),statuses.get(1));assertEquals("CONFIRMED",status);assertEquals(1,usageLocks(id));assertEquals(1,claimItems(id));
            }else{
                cancelWins++;assertEquals(Integer.valueOf(409),statuses.get(0));assertEquals(Integer.valueOf(200),statuses.get(1));
                assertEquals("CANCELLED",status);assertEquals(0,usageLocks(id));assertEquals(0,claimItems(id));
            }
        }
        System.out.println("ICARE-39 admin cancel race: claim first "+claimWins+", cancel first "+cancelWins);
    }
    @Test public void satisfactionReviewEditAndClaimSubmissionNeverBothApply() throws Exception {
        int claimWins=0,editWins=0;
        for(int round=0;round<ROUNDS;round++){
            String id=usage("race-cg-"+(++sequence),false);delay=COMPETITOR_DELAY_MS[round];claimDelay=CLAIM_DELAY_MS[round];
            List<Integer> statuses=race(()->submit(id),
                ()->send(put("/api/user/match-requests/"+id+"/satisfaction-review"),flow.user,"{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\"MUTUAL_CANCEL\",\"expectedRevision\":1}","REPORT_EDIT_LOCKED"));
            String flag=jdbc.queryForObject("select usage_flag from gcare_satisfaction_review where match_request_id=?",String.class,id);
            int revisions=flow.count("select count(*) from gcare_satisfaction_review_revision where match_request_id=?",id);
            if(statuses.get(0)==201){
                claimWins++;assertEquals(Integer.valueOf(409),statuses.get(1));assertEquals("USED",flag);assertEquals(0,revisions);assertEquals(1,usageLocks(id));
            }else{
                editWins++;assertEquals(Integer.valueOf(409),statuses.get(0));assertEquals(Integer.valueOf(200),statuses.get(1));assertEquals("UNUSED",flag);assertEquals(1,revisions);assertEquals(0,claimItems(id));
            }
        }
        System.out.println("ICARE-39 review edit race: claim first "+claimWins+", edit first "+editWins);
    }
    @Test public void activityReportEditToInactiveAndClaimSubmissionNeverBothApply() throws Exception {
        int claimWins=0,editWins=0;
        for(int round=0;round<ROUNDS;round++){
            String caregiver="race-cg-"+(++sequence),id=usage(caregiver,true);Authentication actor=flow.caregiver(caregiver);delay=COMPETITOR_DELAY_MS[round];claimDelay=CLAIM_DELAY_MS[round];
            List<Integer> statuses=race(()->submit(id),
                ()->send(put("/api/caregiver/match-requests/"+id+"/activity-report"),actor,"{\"activityFlag\":\"INACTIVE\",\"inactiveReasonCode\":\"USER_NO_SHOW\",\"expectedRevision\":1}","REPORT_EDIT_LOCKED"));
            String flag=jdbc.queryForObject("select activity_flag from gcare_activity_report where match_request_id=?",String.class,id);
            if(statuses.get(0)==201){
                claimWins++;assertEquals(Integer.valueOf(409),statuses.get(1));assertEquals("ACTIVE",flag);assertEquals(1,usageLocks(id));
            }else{
                editWins++;assertEquals(Integer.valueOf(409),statuses.get(0));assertEquals(Integer.valueOf(200),statuses.get(1));assertEquals("INACTIVE",flag);assertEquals(0,claimItems(id));
            }
            assertEquals("no claim may hold a usage whose report is INACTIVE",0,flow.count("select count(*) from gcare_voucher_claim_item i join gcare_activity_report a on a.match_request_id=i.match_request_id where a.activity_flag='INACTIVE'"));
        }
        System.out.println("ICARE-39 activity edit race: claim first "+claimWins+", edit first "+editWins);
    }
}
