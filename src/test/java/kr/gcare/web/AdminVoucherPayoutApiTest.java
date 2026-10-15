package kr.gcare.web;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.service.AdminVoucherClaimService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** ICARE-41: payout records of approved claims (first payout, append-only corrections, difference reason). Fixtures are synthetic. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class AdminVoucherPayoutApiTest {
    private static final String API="/api/admin/voucher-claims";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("po-admin","Synthetic",MemberRole.ADMIN);
    private final String today=LocalDate.now(AdminVoucherClaimService.ZONE).toString();

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String claim(String status,long total) {
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,?,?,current_date,?,?,?)",
            id,"po-owner",UUID.randomUUID().toString(),"f",status,new Timestamp(System.currentTimeMillis()-1000),"support-a",UUID.randomUUID().toString(),total,1);
        return id;
    }
    private String key(){return UUID.randomUUID().toString();}
    private String body(String paidOn,long amount,String reference,String difference) throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();value.put("paidOn",paidOn);value.put("amount",amount);
        if(reference!=null)value.put("transferReference",reference);if(difference!=null)value.put("differenceReason",difference);
        return json.writeValueAsString(value);
    }
    private MockHttpServletRequestBuilder pay(String claimId,String key,String body) {
        MockHttpServletRequestBuilder request=post(API+"/"+claimId+"/payouts").with(authentication(admin)).with(csrf()).contentType("application/json").content(body);
        return key==null?request:request.header("Idempotency-Key",key);
    }
    private JsonNode send(String claimId,String key,String body,int expected) throws Exception {
        MvcResult r=mvc.perform(pay(claimId,key,body)).andExpect(status().is(expected)).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }
    private JsonNode detail(String claimId) throws Exception {
        return json.readTree(mvc.perform(get(API+"/"+claimId).with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private int count(String sql,Object... args){return jdbc.queryForObject(sql,Integer.class,args);}

    @Test public void firstPayoutMakesTheClaimPaidAndRecordsAuditNotificationAndHistory() throws Exception {
        String id=claim("APPROVED",50000);
        JsonNode created=send(id,key(),body(today,50000,"TR-2026-001",null),201);
        assertEquals("PAID",created.get("status").asText());assertTrue(created.get("changed").asBoolean());assertEquals(1,created.get("notificationPreviews").size());
        assertEquals(1,created.get("payout").get("sequenceNo").asInt());assertEquals(50000,created.get("payout").get("amount").asLong());assertTrue(created.get("payout").get("effective").asBoolean());
        assertEquals("PAID",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_type='VOUCHER_CLAIM' and entity_id=? and action='PAY' and before_status='APPROVED' and after_status='PAID' and admin_member_id='po-admin'",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key=? and event_kind='VOUCHER_CLAIM_PAID' and recipient_member_id='po-owner'","VOUCHER_CLAIM_PAID:"+id));
        JsonNode d=detail(id);
        assertEquals("PAID",d.get("status").asText());assertEquals(1,d.get("payouts").size());
        JsonNode row=d.get("payouts").get(0);assertEquals(today,row.get("paidOn").asText());assertEquals("TR-2026-001",row.get("transferReference").asText());assertEquals("po-admin",row.get("actorMemberId").asText());assertTrue(row.get("supersedesPayoutId").isNull());
        assertEquals(0,d.get("payout").get("difference").asLong());
    }
    @Test public void repeatedKeyReturnsTheSamePayoutAndDifferentContentConflicts() throws Exception {
        String id=claim("APPROVED",50000);String key=key();String body=body(today,50000,"TR-1",null);
        String first=send(id,key,body,201).get("payout").get("payoutId").asText();
        JsonNode again=send(id,key,body,200);
        assertEquals(first,again.get("payout").get("payoutId").asText());assertFalse(again.get("changed").asBoolean());assertEquals(0,again.get("notificationPreviews").size());
        assertEquals("VOUCHER_PAYOUT_KEY_CONFLICT",send(id,key,body(today,40000,"TR-1","부분 지급"),409).get("code").asText());
        assertEquals(1,count("select count(*) from gcare_voucher_payout where claim_id=?",id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key like ?","VOUCHER_CLAIM_%:"+id));
    }
    @Test public void differenceFromClaimTotalNeedsAnEncryptedReason() throws Exception {
        String id=claim("APPROVED",50000);
        assertEquals("VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED",send(id,key(),body(today,45000,null,null),400).get("code").asText());
        assertEquals("VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED",send(id,key(),body(today,45000,null,"   "),400).get("code").asText());
        assertEquals("APPROVED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        send(id,key(),body(today,45000,null,"자기부담 5,000원 공제"),201);
        byte[] stored=jdbc.queryForObject("select difference_reason_enc from gcare_voucher_payout where claim_id=?",byte[].class,id);
        assertFalse(new String(stored,StandardCharsets.UTF_8).contains("자기부담"));
        JsonNode d=detail(id);assertEquals("자기부담 5,000원 공제",d.get("payouts").get(0).get("differenceReason").asText());assertEquals(5000,d.get("payout").get("difference").asLong());
        String equal=claim("APPROVED",30000);send(equal,key(),body(today,30000,null,"불필요한 사유"),201);
        assertTrue(detail(equal).get("payouts").get(0).get("differenceReason").isNull());
    }
    @Test public void correctionAddsASupersedingRowKeepsPaidAndNeverEditsTheOriginal() throws Exception {
        String id=claim("APPROVED",50000);
        String firstId=send(id,key(),body(today,50000,"TR-1",null),201).get("payout").get("payoutId").asText();
        String note=",\"note\":{\"body\":\"이체 금액 정정\",\"visibility\":\"INTERNAL\"}";
        String correction=body(today,48000,"TR-2","환수 2,000원").replaceFirst("}$",note+"}");
        JsonNode second=send(id,key(),correction,201);
        assertEquals("PAID",second.get("status").asText());assertEquals(2,second.get("payout").get("sequenceNo").asInt());assertEquals(firstId,second.get("payout").get("supersedesPayoutId").asText());assertEquals(0,second.get("notificationPreviews").size());
        assertEquals(50000,jdbc.queryForObject("select amount from gcare_voucher_payout where payout_id=?",Long.class,firstId).longValue());
        assertEquals("PAID",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and action='CORRECT_PAYOUT' and before_status='PAID' and after_status='PAID'",id));
        assertEquals(2,count("select count(*) from gcare_admin_audit where entity_id=?",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key like ?","VOUCHER_CLAIM_%:"+id));
        assertEquals(1,count("select count(*) from gcare_work_note where subject_id=? and stage='PAYOUT_CORRECTED' and author_role='ADMIN'",id));
        JsonNode d=detail(id);assertEquals(2,d.get("payouts").size());
        assertEquals(1,d.get("payouts").get(0).get("sequenceNo").asInt());assertFalse(d.get("payouts").get(0).get("effective").asBoolean());
        assertEquals(2,d.get("payouts").get(1).get("sequenceNo").asInt());assertTrue(d.get("payouts").get(1).get("effective").asBoolean());
        assertEquals(48000,d.get("payout").get("amount").asLong());assertEquals(2000,d.get("payout").get("difference").asLong());
    }
    @Test public void onlyApprovedOrPaidClaimsAcceptPayouts() throws Exception {
        for(String state:new String[]{"SUBMITTED","REJECTED","CANCELLED"}) {
            String id=claim(state,1000);
            assertEquals(state,"VOUCHER_CLAIM_STATE_CONFLICT",send(id,key(),body(today,1000,null,null),409).get("code").asText());
            assertEquals(0,count("select count(*) from gcare_voucher_payout where claim_id=?",id));assertEquals(state,jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        }
        assertEquals("VOUCHER_CLAIM_NOT_FOUND",send(UUID.randomUUID().toString(),key(),body(today,1,null,null),404).get("code").asText());
        assertEquals("INVALID_ADMIN_VOUCHER_CLAIM_ID",send("nope",key(),body(today,1,null,null),400).get("code").asText());
        assertEquals(0,count("select count(*) from gcare_admin_audit"));
    }
    @Test public void requestIsValidated() throws Exception {
        String id=claim("APPROVED",1000);
        assertEquals("INVALID_VOUCHER_PAYOUT_REQUEST_KEY",send(id,null,body(today,1000,null,null),400).get("code").asText());
        assertEquals("INVALID_VOUCHER_PAYOUT_REQUEST_KEY",send(id,"not-a-uuid",body(today,1000,null,null),400).get("code").asText());
        String tomorrow=LocalDate.now(AdminVoucherClaimService.ZONE).plusDays(1).toString();
        for(String bad:new String[]{body("2026-13-40",1000,null,null),body(tomorrow,1000,null,null),body(today,0,null,null),body(today,-5,null,null),body(today,1000,new String(new char[65]).replace('\0','A'),null),
                body(today,1000,"<script>",null),body(today,500,null,new String(new char[501]).replace('\0','가')),"{}","{\"paidOn\":\"" + today + "\",\"amount\":\"abc\"}"})
            assertEquals(bad,"INVALID_VOUCHER_PAYOUT",send(id,key(),bad,400).get("code").asText());
        assertEquals("APPROVED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        assertEquals(0,count("select count(*) from gcare_voucher_payout"));
    }
    @Test public void simultaneousRetriesWithOneKeyCreateOnePayout() throws Exception {
        String id=claim("APPROVED",1000);String key=key();String body=body(today,1000,null,null);
        ExecutorService pool=Executors.newFixedThreadPool(3);CountDownLatch go=new CountDownLatch(1);List<Future<Integer>> results=new ArrayList<>();
        for(int i=0;i<3;i++)results.add(pool.submit(()->{go.await();return mvc.perform(pay(id,key,body)).andReturn().getResponse().getStatus();}));
        go.countDown();List<Integer> codes=new ArrayList<>();for(Future<Integer> f:results)codes.add(f.get(20,TimeUnit.SECONDS));pool.shutdown();
        Collections.sort(codes);assertEquals(Arrays.asList(200,200,201),codes);
        assertEquals(1,count("select count(*) from gcare_voucher_payout where claim_id=?",id));assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
    }
    @Test public void simultaneousPayoutsWithDifferentKeysGetOneSequenceEachAndOnePaidNotice() throws Exception {
        String id=claim("APPROVED",1000);
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch go=new CountDownLatch(1);List<Future<Integer>> results=new ArrayList<>();
        for(int i=0;i<2;i++)results.add(pool.submit(()->{go.await();return mvc.perform(pay(id,key(),body(today,1000,null,null))).andReturn().getResponse().getStatus();}));
        go.countDown();for(Future<Integer> f:results)assertEquals(201,f.get(20,TimeUnit.SECONDS).intValue());pool.shutdown();
        assertEquals(Arrays.asList(1,2),jdbc.queryForList("select sequence_no from gcare_voucher_payout where claim_id=? order by sequence_no",Integer.class,id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and action='PAY'",id));assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and action='CORRECT_PAYOUT'",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where event_kind='VOUCHER_CLAIM_PAID'"));
    }
    @Test public void onlyAdminsMayRecordPayouts() throws Exception {
        String id=claim("APPROVED",1000);String body=body(today,1000,null,null);
        mvc.perform(post(API+"/"+id+"/payouts").with(csrf()).header("Idempotency-Key",key()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(post(API+"/"+id+"/payouts").with(authentication(member("po-owner","Synthetic",role))).with(csrf()).header("Idempotency-Key",key()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(API+"/"+id+"/payouts").with(authentication(admin)).header("Idempotency-Key",key()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(API+"/"+id+"/payouts").with(user("forged").roles("ADMIN")).with(csrf()).header("Idempotency-Key",key()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        assertEquals(0,count("select count(*) from gcare_voucher_payout"));assertEquals("APPROVED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
    }
}
