package kr.gcare.web;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.AdminVoucherClaimService;
import kr.gcare.service.ConsentService;
import kr.gcare.support.FileTransferResponses;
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
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** ICARE-40: administrator voucher claim list, detail and CSV export. Fixtures are synthetic. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class AdminVoucherClaimApiTest {
    private static final String API="/api/admin/voucher-claims";
    private static final String NUMBER="12345678901";
    private static final long DAY=86400000L;
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication owner=member("vc-owner","Synthetic",MemberRole.USER);
    private final Authentication admin=member("vc-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication other=member("vc-other","Synthetic",MemberRole.USER);
    private String version,otherVersion,proofId;

    @Before public void setup() throws Exception {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        for(String[] d:new String[][]{{"terms","true"},{"voucher-account","false"}})
            jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
                d[0],1,"Test","Synthetic",Boolean.valueOf(d[1]),"USER",true,new Timestamp(0));
        for(Authentication who:Arrays.asList(owner,other)){consents.changeOwn(who,"terms",1,ConsentState.AGREED,-1L);consents.changeOwn(who,"voucher-account",1,ConsentState.AGREED,-1L);}
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("admin-claim-policy",policy));
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","vc-owner","support-a","APPROVED");
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","vc-other","support-a","APPROVED");
        Map<String,Object> body=new LinkedHashMap<>();body.put("bankCode","004");body.put("accountNumber",NUMBER);body.put("holderName","홍길동");body.put("expectedRevision",-1);
        for(Authentication who:Arrays.asList(owner,other))
            mvc.perform(put("/api/user/voucher-account").with(authentication(who)).with(csrf()).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk());
        version=jdbc.queryForObject("select current_version_id from gcare_voucher_account where member_id=?",String.class,"vc-owner");
        otherVersion=jdbc.queryForObject("select current_version_id from gcare_voucher_account where member_id=?",String.class,"vc-other");
        proofId=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_account_proof(proof_id,version_id,member_id,proof_no,filename_enc,content_enc,content_checksum,media_type,byte_size,scan_status,created_at,revision) values(?,?,?,?,?,?,?,?,?,?,current_timestamp,0)",
            proofId,version,"vc-owner",1,new byte[]{1},new byte[]{2},"0","application/pdf",1L,"CLEAN");
    }
    private String claim(String member,String category,long submittedAgo,long... amounts) {
        String id=UUID.randomUUID().toString();long total=0;for(long a:amounts)total+=a;
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,?,?,current_date,?,?,?)",
            id,member,UUID.randomUUID().toString(),"f","SUBMITTED",new Timestamp(System.currentTimeMillis()-submittedAgo),category,"vc-other".equals(member)?otherVersion:version,total,amounts.length);
        for(int i=0;i<amounts.length;i++)
            jdbc.update("insert into gcare_voucher_claim_item(claim_item_id,claim_id,match_request_id,caregiver_id,care_start_at,care_end_at,category_code,amount_rule_id,amount_version,line_amount) values(?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),id,UUID.randomUUID().toString(),"synthetic-caregiver-"+i,1000L+i,2000L+i,category,UUID.randomUUID().toString(),1,amounts[i]);
        return id;
    }
    private JsonNode fetch(String url,int expected) throws Exception {
        MvcResult r=mvc.perform(get(url).with(authentication(admin))).andExpect(status().is(expected)).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    @Test public void listFiltersSortsPagesAndSummarizesWithConsistentTotal() throws Exception {
        String recent=claim("vc-owner","support-a",DAY,30000,30000),old=claim("vc-owner","support-b",10*DAY,50000);claim("vc-other","support-a",2*DAY,10000);
        JsonNode all=fetch(API,200);
        assertEquals(3,all.get("total").asInt());assertEquals(3,all.get("items").size());
        assertEquals(3,all.get("summary").get("claimCount").asInt());assertEquals(4,all.get("summary").get("itemCount").asInt());assertEquals(120000,all.get("summary").get("amountSum").asLong());
        assertEquals(recent,all.get("items").get(0).get("claimId").asText());
        assertEquals(old,fetch(API+"?sort=submittedAt,asc",200).get("items").get(0).get("claimId").asText());
        assertEquals(60000,fetch(API+"?sort=totalAmount,desc",200).get("items").get(0).get("totalAmount").asLong());
        JsonNode member=fetch(API+"?memberId=vc-owner",200);assertEquals(2,member.get("total").asInt());assertEquals(110000,member.get("summary").get("amountSum").asLong());
        assertEquals(0,fetch(API+"?memberId=vc-ow",200).get("total").asInt());
        assertEquals(1,fetch(API+"?categoryCode=support-b",200).get("total").asInt());
        assertEquals(3,fetch(API+"?status=SUBMITTED",200).get("total").asInt());
        long from=System.currentTimeMillis()-3*DAY,to=System.currentTimeMillis()+1000;
        assertEquals(2,fetch(API+"?submittedFrom="+from+"&submittedTo="+to,200).get("total").asInt());
        assertEquals(1,fetch(API+"?q="+old.substring(0,8).toUpperCase(),200).get("total").asInt());
        JsonNode paged=fetch(API+"?size=1&page=2",200);assertEquals(1,paged.get("items").size());assertEquals(3,paged.get("total").asInt());assertEquals(120000,paged.get("summary").get("amountSum").asLong());
        assertFalse(all.toString().contains(NUMBER));
    }
    private void account(String memberId,String name,String role){
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "login-"+memberId,memberId,name,"x",true,new Timestamp(1000),new Timestamp(1000));
        jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)","login-"+memberId,role);
    }
    private void dropAccounts(String... ids){for(String id:ids){jdbc.update("delete from gcare_local_account_role where login_id=?","login-"+id);jdbc.update("delete from gcare_local_account where login_id=?","login-"+id);}}
    @Test public void listAndDetailCarryMemberAndCaregiverDisplayNames() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000,20000);
        account("vc-owner","홍길동","USER");account("synthetic-caregiver-0","김돌봄","CAREGIVER");
        try {
            assertEquals("홍길동",fetch(API,200).get("items").get(0).get("memberName").asText());
            JsonNode d=fetch(API+"/"+id,200);
            assertEquals("홍길동",d.get("memberName").asText());
            assertEquals("김돌봄",d.get("items").get(0).get("caregiverName").asText());assertTrue(d.get("items").get(1).get("caregiverName").isNull());
        } finally {dropAccounts("vc-owner","synthetic-caregiver-0");}
    }
    @Test public void listRejectsInvalidFilters() throws Exception {
        for(String q:new String[]{"?status=BOGUS","?page=-1","?size=0","?size=101","?sort=memberId,asc","?sort=submittedAt","?submittedFrom=9&submittedTo=1","?submittedFrom=abc","?memberId="+new String(new char[300]).replace('\0','a')})
            assertEquals(q,"INVALID_ADMIN_VOUCHER_CLAIM_SEARCH",fetch(API+q,400).get("code").asText());
    }
    @Test public void detailCarriesCategoryNameBesideTheCode() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000);
        jdbc.update("insert into gcare_voucher_category(category_code,name,revision,updated_at) values(?,?,?,current_timestamp)","support-a","합성 일반 지원",0L);
        try {
            JsonNode d=fetch(API+"/"+id,200);
            assertEquals("support-a",d.get("categoryCode").asText());assertEquals("합성 일반 지원",d.get("categoryName").asText());
            assertEquals("합성 일반 지원",d.get("items").get(0).get("categoryName").asText());
            assertEquals("합성 일반 지원",fetch(API,200).get("items").get(0).get("categoryName").asText());
        } finally {jdbc.update("delete from gcare_voucher_category where category_code=?","support-a");}
    }
    @Test public void detailShowsSnapshotsMaskedAccountProofLinkAndNoteLink() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000,20000);
        JsonNode d=fetch(API+"/"+id,200);
        assertEquals(id,d.get("claimId").asText());assertEquals("vc-owner",d.get("memberId").asText());assertEquals("SUBMITTED",d.get("status").asText());assertEquals(50000,d.get("totalAmount").asLong());
        assertEquals(2,d.get("items").size());assertEquals("synthetic-caregiver-0",d.get("items").get(0).get("caregiverId").asText());assertEquals(30000,d.get("items").get(0).get("lineAmount").asLong());
        assertEquals(1000,d.get("items").get(0).get("careStartAt").asLong());assertEquals(1,d.get("items").get(0).get("amountVersion").asInt());
        JsonNode account=d.get("account");assertEquals("004",account.get("bankCode").asText());assertEquals("*******8901",account.get("maskedAccountNumber").asText());assertEquals("홍*동",account.get("maskedHolderName").asText());
        assertEquals(1,account.get("proofs").size());JsonNode proof=account.get("proofs").get(0);assertTrue(proof.get("downloadable").asBoolean());
        assertEquals("/api/admin/voucher-accounts/vc-owner/proofs/"+proofId+"/content",proof.get("downloadUrl").asText());
        assertEquals("VOUCHER_CLAIM",d.get("workNotes").get("subjectType").asText());assertEquals(id,d.get("workNotes").get("subjectId").asText());
        assertFalse(d.toString().contains(NUMBER));assertFalse(d.toString().contains("홍길동"));
        jdbc.update("update gcare_voucher_account_proof set scan_status='QUARANTINED'");
        assertFalse(fetch(API+"/"+id,200).get("account").get("proofs").get(0).get("downloadable").asBoolean());
        assertEquals("VOUCHER_CLAIM_NOT_FOUND",fetch(API+"/"+UUID.randomUUID(),404).get("code").asText());
        assertEquals("INVALID_ADMIN_VOUCHER_CLAIM_ID",fetch(API+"/not-a-uuid",400).get("code").asText());
    }
    @Test public void exportUsesListFiltersEscapesFormulasAndOmitsFullAccount() throws Exception {
        String mine=claim("vc-owner","support-a",DAY,30000,20000);claim("vc-other","support-b",DAY,10000);
        jdbc.update("update gcare_voucher_claim_item set caregiver_id='=HYPERLINK(\"x\")' where claim_id=? and line_amount=30000",mine);
        MvcResult result=mvc.perform(get(API+"/export.csv?memberId=vc-owner").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")))
            .andExpect(content().contentTypeCompatibleWith("text/csv")).andReturn();
        String disposition=result.getResponse().getHeader("Content-Disposition");
        assertTrue(disposition,disposition.startsWith("attachment;"));assertFalse(disposition.contains("vc-owner"));assertTrue(disposition.contains(".csv"));
        byte[] bytes=result.getResponse().getContentAsByteArray();
        assertEquals(0xEF,bytes[0]&0xff);assertEquals(0xBB,bytes[1]&0xff);assertEquals(0xBF,bytes[2]&0xff);
        List<List<String>> rows=FileTransferResponses.parseExcelCsv(bytes,false);
        assertEquals(3,rows.size());
        List<String> header=rows.get(0);int caregiver=header.indexOf("caregiverId"),amount=header.indexOf("lineAmount"),account=header.indexOf("maskedAccountNumber"),member=header.indexOf("memberId");
        assertTrue(caregiver>=0&&amount>=0&&account>=0&&member>=0);
        Set<String> caregivers=new HashSet<>();for(int i=1;i<3;i++){caregivers.add(rows.get(i).get(caregiver));assertEquals("vc-owner",rows.get(i).get(member));assertEquals("*******8901",rows.get(i).get(account));}
        assertTrue(caregivers.contains("'=HYPERLINK(\"x\")"));
        String text=new String(bytes,StandardCharsets.UTF_8);
        assertFalse(text.contains(NUMBER));assertFalse(text.contains("홍길동"));assertFalse(text.contains("vc-other"));
        byte[] everything=mvc.perform(get(API+"/export.csv").with(authentication(admin))).andReturn().getResponse().getContentAsByteArray();
        assertEquals(4,FileTransferResponses.parseExcelCsv(everything,false).size());
    }
    @Test public void exportRejectsInvalidFilterAndTooManyRows() throws Exception {
        claim("vc-owner","support-a",DAY,1,2,3);
        mvc.perform(get(API+"/export.csv?status=BOGUS").with(authentication(admin))).andExpect(status().isBadRequest());
        Map<String,Object> limit=new HashMap<>();limit.put("gcare.voucher-claim.export-max-rows","2");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("export-limit",limit));
        mvc.perform(get(API+"/export.csv").with(authentication(admin))).andExpect(status().isPayloadTooLarge());
        mvc.perform(get(API+"/export.csv?memberId=nobody").with(authentication(admin))).andExpect(status().isOk());
    }
    @Test public void onlyAdminsMayReadClaimsListDetailOrExport() throws Exception {
        String id=claim("vc-owner","support-a",DAY,100);
        for(String url:new String[]{API,API+"/"+id,API+"/export.csv"}){
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
                mvc.perform(get(url).with(authentication(member("vc-owner","Synthetic",role)))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        }
    }

    // ---- processing (approve / reject / bulk approve)

    private JsonNode act(Authentication who,String url,String body,int expected) throws Exception {
        MvcResult r=mvc.perform(post(url).with(authentication(who)).with(csrf()).contentType("application/json").content(body)).andExpect(status().is(expected))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }
    private int count(String sql,Object... args){return jdbc.queryForObject(sql,Integer.class,args);}
    private void setStatus(String id,String status){jdbc.update("update gcare_voucher_claim set status=? where claim_id=?",status,id);}

    @Test public void approveMovesSubmittedToApprovedAndRecordsAuditNotificationAndIsIdempotent() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000);
        JsonNode first=act(admin,API+"/"+id+"/approve","{}",200);
        assertEquals("APPROVED",first.get("status").asText());assertTrue(first.get("changed").asBoolean());assertEquals(1,first.get("notificationPreviews").size());
        assertEquals("APPROVED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_type='VOUCHER_CLAIM' and entity_id=? and action='APPROVE' and before_status='SUBMITTED' and after_status='APPROVED' and admin_member_id='vc-admin'",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key=? and event_kind='VOUCHER_CLAIM_APPROVED' and recipient_member_id='vc-owner'","VOUCHER_CLAIM_APPROVED:"+id));
        JsonNode again=act(admin,API+"/"+id+"/approve","{}",200);
        assertEquals("APPROVED",again.get("status").asText());assertFalse(again.get("changed").asBoolean());assertEquals(0,again.get("notificationPreviews").size());
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key like ?","VOUCHER_CLAIM_%:"+id));
        assertEquals("APPROVED",fetch(API+"/"+id,200).get("status").asText());
    }
    @Test public void approveStoresOptionalLinkedAdminNoteOnce() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000);
        String body="{\"note\":{\"body\":\"서류 확인 완료\",\"visibility\":\"INTERNAL\"}}";
        act(admin,API+"/"+id+"/approve",body,200);act(admin,API+"/"+id+"/approve",body,200);
        assertEquals(1,count("select count(*) from gcare_work_note where subject_id=? and stage='VOUCHER_CLAIM_APPROVED' and author_role='ADMIN'",id));
        assertEquals("INVALID_VOUCHER_CLAIM_NOTE",act(admin,API+"/"+claim("vc-owner","support-a",DAY,1)+"/approve","{\"note\":{\"body\":\"\",\"visibility\":\"PUBLIC\"}}",400).get("code").asText());
    }
    @Test public void rejectNeedsReasonStoresItEncryptedAndKeepsUsagesLocked() throws Exception {
        String id=claim("vc-owner","support-a",DAY,30000);
        jdbc.update("insert into gcare_voucher_claim_usage_lock(match_request_id,claim_id,locked_at) select match_request_id,claim_id,current_timestamp from gcare_voucher_claim_item where claim_id=?",id);
        for(String bad:new String[]{"{}","{\"reason\":\"  \"}","{\"reason\":\""+new String(new char[501]).replace('\0','가')+"\"}"})
            assertEquals(bad,"INVALID_VOUCHER_CLAIM_REJECTION",act(admin,API+"/"+id+"/reject",bad,400).get("code").asText());
        assertEquals("SUBMITTED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
        JsonNode done=act(admin,API+"/"+id+"/reject","{\"reason\":\"계좌사본 불일치\"}",200);
        assertEquals("REJECTED",done.get("status").asText());assertTrue(done.get("changed").asBoolean());
        byte[] stored=jdbc.queryForObject("select reject_reason_enc from gcare_voucher_claim where claim_id=?",byte[].class,id);
        assertFalse(new String(stored,StandardCharsets.UTF_8).contains("계좌사본"));
        assertEquals("계좌사본 불일치",fetch(API+"/"+id,200).get("rejectReason").asText());
        assertEquals(1,count("select count(*) from gcare_voucher_claim_usage_lock where claim_id=?",id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and action='REJECT' and after_status='REJECTED'",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key=?","VOUCHER_CLAIM_REJECTED:"+id));
        assertFalse(act(admin,API+"/"+id+"/reject","{\"reason\":\"계좌사본 불일치\"}",200).get("changed").asBoolean());
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key like ?","VOUCHER_CLAIM_%:"+id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
    }
    @Test public void staleOrDisallowedTransitionsAreConflicts() throws Exception {
        String rejected=claim("vc-owner","support-a",DAY,1),approved=claim("vc-owner","support-a",DAY,1),cancelled=claim("vc-owner","support-a",DAY,1);
        act(admin,API+"/"+rejected+"/reject","{\"reason\":\"x\"}",200);act(admin,API+"/"+approved+"/approve","{}",200);setStatus(cancelled,"CANCELLED");
        assertEquals("VOUCHER_CLAIM_STATE_CONFLICT",act(admin,API+"/"+rejected+"/approve","{}",409).get("code").asText());
        assertEquals("VOUCHER_CLAIM_STATE_CONFLICT",act(admin,API+"/"+approved+"/reject","{\"reason\":\"x\"}",409).get("code").asText());
        assertEquals("VOUCHER_CLAIM_STATE_CONFLICT",act(admin,API+"/"+cancelled+"/approve","{}",409).get("code").asText());
        assertEquals("VOUCHER_CLAIM_NOT_FOUND",act(admin,API+"/"+UUID.randomUUID()+"/approve","{}",404).get("code").asText());
        assertEquals("INVALID_ADMIN_VOUCHER_CLAIM_ID",act(admin,API+"/nope/approve","{}",400).get("code").asText());
        assertEquals(2,count("select count(*) from gcare_admin_audit"));
    }
    @Test public void concurrentApproveAndRejectDecideOnce() throws Exception {
        String id=claim("vc-owner","support-a",DAY,1);
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch go=new CountDownLatch(1);
        Future<Integer> a=pool.submit(()->{go.await();return mvc.perform(post(API+"/"+id+"/approve").with(authentication(admin)).with(csrf()).contentType("application/json").content("{}")).andReturn().getResponse().getStatus();});
        Future<Integer> r=pool.submit(()->{go.await();return mvc.perform(post(API+"/"+id+"/reject").with(authentication(admin)).with(csrf()).contentType("application/json").content("{\"reason\":\"x\"}")).andReturn().getResponse().getStatus();});
        go.countDown();List<Integer> codes=Arrays.asList(a.get(20,TimeUnit.SECONDS),r.get(20,TimeUnit.SECONDS));pool.shutdown();
        Collections.sort(codes);assertEquals(Arrays.asList(200,409),codes);
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key like ?","VOUCHER_CLAIM_%:"+id));
    }
    @Test public void bulkApproveReportsEveryIdAndIsRepeatable() throws Exception {
        String a=claim("vc-owner","support-a",DAY,1),b=claim("vc-owner","support-a",DAY,1),done=claim("vc-owner","support-a",DAY,1),cancelled=claim("vc-owner","support-a",DAY,1),missing=UUID.randomUUID().toString();
        act(admin,API+"/"+done+"/approve","{}",200);setStatus(cancelled,"CANCELLED");
        String body=json.writeValueAsString(Collections.singletonMap("claimIds",Arrays.asList(a,b,done,cancelled,missing)));
        JsonNode result=act(admin,API+"/approvals",body,200);
        Map<String,String> outcome=new HashMap<>();for(JsonNode row:result.get("results"))outcome.put(row.get("claimId").asText(),row.get("result").asText());
        assertEquals("APPROVED",outcome.get(a));assertEquals("APPROVED",outcome.get(b));assertEquals("ALREADY_APPROVED",outcome.get(done));assertEquals("CONFLICT",outcome.get(cancelled));assertEquals("NOT_FOUND",outcome.get(missing));
        assertEquals(2,result.get("approved").asInt());assertEquals(3,count("select count(*) from gcare_voucher_claim where status='APPROVED'"));
        assertEquals(3,count("select count(*) from gcare_admin_audit where action='APPROVE'"));assertEquals(3,count("select count(*) from gcare_notification_event where event_kind='VOUCHER_CLAIM_APPROVED'"));
        assertEquals(0,act(admin,API+"/approvals",body,200).get("approved").asInt());
        assertEquals(3,count("select count(*) from gcare_admin_audit where action='APPROVE'"));
    }
    @Test public void bulkApproveValidatesIdList() throws Exception {
        List<String> many=new ArrayList<>();for(int i=0;i<101;i++)many.add(UUID.randomUUID().toString());
        String dup=UUID.randomUUID().toString();
        for(Object ids:new Object[]{many,Collections.emptyList(),Arrays.asList(dup,dup),Collections.singletonList("nope")})
            assertEquals("INVALID_VOUCHER_CLAIM_BULK",act(admin,API+"/approvals",json.writeValueAsString(Collections.singletonMap("claimIds",ids)),400).get("code").asText());
        assertEquals(100,act(admin,API+"/approvals",json.writeValueAsString(Collections.singletonMap("claimIds",many.subList(0,100))),200).get("results").size());
    }
    @Test public void onlyAdminsMayProcessClaims() throws Exception {
        String id=claim("vc-owner","support-a",DAY,100);
        for(String url:new String[]{API+"/"+id+"/approve",API+"/"+id+"/reject",API+"/approvals"}){
            mvc.perform(post(url).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
                mvc.perform(post(url).with(authentication(member("vc-owner","Synthetic",role))).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
            mvc.perform(post(url).with(authentication(admin)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
            mvc.perform(post(url).with(user("forged").roles("ADMIN")).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        }
        assertEquals("SUBMITTED",jdbc.queryForObject("select status from gcare_voucher_claim where claim_id=?",String.class,id));
    }
    @Test public void summaryExcludesCancelledAmountsAndReportsByStatus() throws Exception {
        String live=claim("vc-owner","support-a",DAY,30000,10000),gone=claim("vc-owner","support-a",DAY,70000);setStatus(gone,"CANCELLED");
        JsonNode all=fetch(API,200);JsonNode summary=all.get("summary");
        assertEquals(2,all.get("total").asInt());assertEquals(2,summary.get("claimCount").asInt());assertEquals(2,summary.get("itemCount").asInt());assertEquals(40000,summary.get("amountSum").asLong());
        assertEquals(1,summary.get("byStatus").get("CANCELLED").get("claimCount").asInt());assertEquals(70000,summary.get("byStatus").get("CANCELLED").get("amountSum").asLong());
        assertEquals(40000,summary.get("byStatus").get("SUBMITTED").get("amountSum").asLong());
        assertEquals(0,fetch(API+"?status=CANCELLED",200).get("summary").get("amountSum").asLong());
        assertEquals(live,fetch(API+"?status=SUBMITTED",200).get("items").get(0).get("claimId").asText());
    }
    @Test public void exportAddsStatusPaidDateAndEffectivePaidAmountAndKeepsCancelledClaimsVisible() throws Exception {
        String paid=claim("vc-owner","support-a",DAY,30000,20000),open=claim("vc-owner","support-a",DAY,10000),gone=claim("vc-owner","support-a",DAY,5000);
        act(admin,API+"/"+paid+"/approve","{}",200);setStatus(gone,"CANCELLED");
        String today=java.time.LocalDate.now(AdminVoucherClaimService.ZONE).toString();
        mvc.perform(post(API+"/"+paid+"/payouts").with(authentication(admin)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"paidOn\":\""+today+"\",\"amount\":50000}")).andExpect(status().isCreated());
        mvc.perform(post(API+"/"+paid+"/payouts").with(authentication(admin)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"paidOn\":\""+today+"\",\"amount\":45000,\"differenceReason\":\"공제\"}")).andExpect(status().isCreated());
        List<List<String>> rows=FileTransferResponses.parseExcelCsv(mvc.perform(get(API+"/export.csv").with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(),false);
        List<String> header=rows.get(0);
        int claimId=header.indexOf("claimId"),state=header.indexOf("claimStatus"),paidOn=header.indexOf("paidOn"),paidAmount=header.indexOf("paidAmount");
        assertTrue(paidOn>=0&&paidAmount>=0);assertEquals(header.size()-2,paidOn);
        assertEquals(5,rows.size());
        int paidRows=0,cancelledRows=0;
        for(List<String> row:rows.subList(1,rows.size())) {
            if(row.get(claimId).equals(paid)){paidRows++;assertEquals("PAID",row.get(state));assertEquals(today,row.get(paidOn));assertEquals("45000",row.get(paidAmount));}
            else if(row.get(claimId).equals(gone)){cancelledRows++;assertEquals("CANCELLED",row.get(state));}
            else{assertEquals("",row.get(paidOn));assertEquals("",row.get(paidAmount));}
        }
        assertEquals(2,paidRows);assertEquals(1,cancelledRows);
    }
}
