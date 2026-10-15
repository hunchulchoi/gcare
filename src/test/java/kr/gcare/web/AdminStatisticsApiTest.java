package kr.gcare.web;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** ICARE-44/45: operational statistics. Fixture dates are Asia/Seoul; March 2026 is the period under test. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class AdminStatisticsApiTest {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private static final String SUMMARY="/api/admin/statistics/summary",DISTRIBUTION="/api/admin/statistics/distribution",CSV="/api/admin/statistics/export.csv";
    private static final String MARCH="?from=2026-03-01&to=2026-03-31";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("stat-admin","Synthetic",MemberRole.ADMIN);
    private String r1,r2;private int snapshotNo;

    private static long at(String local){return LocalDateTime.parse(local).atZone(SEOUL).toInstant().toEpochMilli();}
    /** Hibernate binds timestamps as UTC wall clock (hibernate.jdbc.time_zone), so raw JDBC fixtures must write the UTC wall clock. */
    private static Timestamp utc(long ms){return new Timestamp(ms-TimeZone.getDefault().getOffset(ms));}
    private String demand(String region,String type){
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at,region_code,care_type) values(?,?,?,?,?,?,?,?,?)",
            id,"stat-user",UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0),region,type);
        return id;
    }
    private String request(String demand,String status,String cause,String created,String careStart){
        String snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,"stat-user",++snapshotNo,0,"synthetic unread payload",new Timestamp(0),new byte[]{1});
        long start=at(careStart);
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,cancel_cause,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"stat-user",demand,snapshot,"stat-cg-"+UUID.randomUUID(),status,cause,start,start+3600000,"CONFIRMED".equals(status),"CONFIRMED".equals(status),utc(at(created)),utc(at(created)));
        if("APPROVED".equals(status)||"CONFIRMED".equals(status)||"AUTO_CANCEL".equals(cause))transition(id,"REQUESTED","APPROVED");
        if("CONFIRMED".equals(status))transition(id,"APPROVED","CONFIRMED");
        if("AUTO_CANCEL".equals(cause))transition(id,"APPROVED","CANCELLED");
        return id;
    }
    /** Records a MatchEvent transition of the request, as the real state changes do. */
    private void transition(String requestId,String from,String to){
        jdbc.update("insert into gcare_match_event (event_id,match_request_id,from_status,to_status,actor_member_id,actor_role,occurred_at) values(?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),requestId,from,to,"stat-actor","SYSTEM",new Timestamp(0));
    }
    private void claim(String status,String requestId,long amount){
        String claim=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,?,?,current_date,?,?,?)",
            claim,"stat-user",UUID.randomUUID().toString(),"f",status,new Timestamp(at("2026-04-02T10:00:00")),"support-a",UUID.randomUUID().toString(),amount,1);
        jdbc.update("insert into gcare_voucher_claim_item(claim_item_id,claim_id,match_request_id,caregiver_id,care_start_at,care_end_at,category_code,amount_rule_id,amount_version,line_amount) values(?,?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),claim,requestId,"stat-cg",1000L,2000L,"support-a",UUID.randomUUID().toString(),1,amount);
        String first=UUID.randomUUID().toString();
        payout(claim,first,1,amount,null);
        payout(claim,UUID.randomUUID().toString(),2,amount-5000,first);
    }
    private void payout(String claim,String id,int sequence,long amount,String supersedes){
        jdbc.update("insert into gcare_voucher_payout(payout_id,claim_id,sequence_no,paid_on,amount,request_key,request_fingerprint,actor_member_id,supersedes_payout_id,created_at) values(?,?,?,?,?,?,?,?,?,?)",
            id,claim,sequence,java.sql.Date.valueOf("2026-04-05"),amount,UUID.randomUUID().toString(),"f","stat-admin",supersedes,new Timestamp(at("2026-04-05T10:00:00")));
    }
    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        // D1: one demand with three requests; one starts one second before a bucket edge.
        String d1=demand("R1","T1");
        r1=request(d1,"CONFIRMED",null,"2026-03-10T09:00:00","2026-03-20T10:00:00");
        r2=request(d1,"APPROVED",null,"2026-03-10T09:00:01","2026-03-20T11:59:59");
        request(d1,"CANCELLED","AUTO_CANCEL","2026-03-10T09:00:02","2026-03-20T01:59:59");
        request(demand("R1","T2"),"REQUESTED",null,"2026-03-01T00:00:00","2026-03-21T02:00:00");
        request(demand("R2","T1"),"CANCELLED","CAREGIVER_DECLINED","2026-03-15T12:00:00","2026-03-21T23:59:59");
        request(demand("R2","T1"),"REQUESTED",null,"2026-03-31T23:59:59","2026-03-22T00:00:00");
        request(demand("R2","T1"),"CONFIRMED",null,"2026-04-01T00:00:00","2026-04-10T10:00:00"); // created after March
        request(demand("R2","T1"),"CONFIRMED",null,"2026-02-28T23:59:59","2026-03-10T10:00:00"); // created before March
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            r1,"stat-cg","ACTIVE",null,new Timestamp(7000),new Timestamp(7000),new Timestamp(7000));
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,review_text_enc,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            r1,"stat-user","stat-cg","USED",null,4,new byte[]{9},true,new Timestamp(8000),new Timestamp(8000),new Timestamp(8000),new Timestamp(8000));
        claim("SUBMITTED",r1,30000);
        claim("CANCELLED",r2,99999);
    }
    private JsonNode body(String path)throws Exception {
        return json.readTree(mvc.perform(get(path).with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    private JsonNode metrics(String query)throws Exception{return body(SUMMARY+query).get("metrics");}
    private Map<String,JsonNode> byKey(JsonNode distribution){
        Map<String,JsonNode> map=new LinkedHashMap<>();
        for(JsonNode item:distribution.get("items"))map.put(item.get("key").isNull()?null:item.get("key").asText(),item);
        return map;
    }

    @Test public void oneDemandWithThreeRequestsCountsAsOneDemandAndThreeRequests()throws Exception {
        JsonNode m=metrics(MARCH+"&regionCode=R1&careType=T1");
        assertEquals(1,m.get("demandCount").asInt());assertEquals(3,m.get("requestCount").asInt());
        assertEquals(1,m.get("confirmedDemandCount").asInt());assertEquals(1.0,m.get("confirmationRate").asDouble(),0.0001);
    }
    @Test public void summaryMetricsFollowTheInterimDefinitions()throws Exception {
        JsonNode m=metrics(MARCH);
        assertEquals(4,m.get("demandCount").asInt());assertEquals(6,m.get("requestCount").asInt());
        assertEquals(3,m.get("approvedRequestCount").asInt());assertEquals(0.5,m.get("approvalRate").asDouble(),0.0001);
        assertEquals(1,m.get("confirmedDemandCount").asInt());assertEquals(0.25,m.get("confirmationRate").asDouble(),0.0001);
        assertEquals(1,m.get("autoCancelCount").asInt());
        assertEquals(1,m.get("confirmedRequestCount").asInt());
        assertEquals(1,m.get("activityReportCount").asInt());assertEquals(1.0,m.get("activityReportRate").asDouble(),0.0001);
        assertEquals(1,m.get("reviewCount").asInt());assertEquals(1.0,m.get("reviewRate").asDouble(),0.0001);
        assertEquals(4.0,m.get("averageSatisfaction").asDouble(),0.0001);
        assertEquals(1,m.get("voucherClaimCount").asInt());assertEquals(30000,m.get("voucherClaimAmount").asLong());
        assertEquals(25000,m.get("voucherPaidAmount").asLong());
        JsonNode filter=body(SUMMARY+MARCH+"&regionCode=R1").get("filter");
        assertEquals("2026-03-01",filter.get("from").asText());assertEquals("R1",filter.get("regionCode").asText());assertTrue(filter.get("careType").isNull());
    }
    @Test public void approvalAndConfirmationAreCountedFromHistoryEvenAfterALaterCancellation()throws Exception {
        String d=demand("R3","T1");
        String approvedThenCancelled=request(d,"CANCELLED","USER_CANCELLED","2026-03-12T09:00:00","2026-03-25T10:00:00");
        transition(approvedThenCancelled,"REQUESTED","APPROVED");transition(approvedThenCancelled,"APPROVED","CANCELLED");
        String confirmedThenCancelled=request(demand("R3","T1"),"CANCELLED","USER_CANCELLED","2026-03-12T09:00:01","2026-03-26T10:00:00");
        transition(confirmedThenCancelled,"REQUESTED","APPROVED");transition(confirmedThenCancelled,"APPROVED","CONFIRMED");transition(confirmedThenCancelled,"CONFIRMED","CANCELLED");
        request(d,"CANCELLED","CAREGIVER_DECLINED","2026-03-12T09:00:02","2026-03-27T10:00:00");
        JsonNode m=metrics(MARCH+"&regionCode=R3");
        assertEquals(2,m.get("demandCount").asInt());assertEquals(3,m.get("requestCount").asInt());
        assertEquals(2,m.get("approvedRequestCount").asInt());assertEquals(2.0/3,m.get("approvalRate").asDouble(),0.0001);
        assertEquals(1,m.get("confirmedDemandCount").asInt());assertEquals(0.5,m.get("confirmationRate").asDouble(),0.0001);
        assertEquals(0,m.get("autoCancelCount").asInt());
    }
    @Test public void periodUsesSeoulDayEdgesOfTheRequestCreatedAt()throws Exception {
        assertEquals(6,metrics("?from=2026-03-01&to=2026-03-31").get("requestCount").asInt());
        assertEquals(1,metrics("?from=2026-04-01&to=2026-04-01").get("requestCount").asInt());
        assertEquals(1,metrics("?from=2026-02-28&to=2026-02-28").get("requestCount").asInt());
        assertEquals(8,metrics("").get("requestCount").asInt());
    }
    @Test public void zeroDenominatorsGiveNullRatiosNotZero()throws Exception {
        JsonNode m=metrics(MARCH+"&regionCode=NONE");
        assertEquals(0,m.get("demandCount").asInt());assertEquals(0,m.get("requestCount").asInt());
        for(String ratio:new String[]{"approvalRate","confirmationRate","activityReportRate","reviewRate","averageSatisfaction"})assertTrue(ratio,m.get(ratio).isNull());
        assertEquals(0,m.get("voucherClaimAmount").asLong());
        m=metrics(MARCH+"&regionCode=R2"); // requests exist, nothing approved or confirmed
        assertEquals(0.0,m.get("approvalRate").asDouble(),0.0001);assertEquals(0.0,m.get("confirmationRate").asDouble(),0.0001);
        assertTrue(m.get("activityReportRate").isNull());assertTrue(m.get("reviewRate").isNull());
    }
    @Test public void cancelledClaimsAreExcludedFromClaimCountAmountAndPayout()throws Exception {
        JsonNode m=metrics(MARCH);
        assertEquals(1,m.get("voucherClaimCount").asInt());assertEquals(30000,m.get("voucherClaimAmount").asLong());assertEquals(25000,m.get("voucherPaidAmount").asLong());
    }
    @Test public void regionAndCareTypeDistributionsSeparateDemandsFromRequests()throws Exception {
        Map<String,JsonNode> region=byKey(body(DISTRIBUTION+MARCH+"&dimension=region"));
        assertEquals(2,region.get("R1").get("demandCount").asInt());assertEquals(4,region.get("R1").get("requestCount").asInt());
        assertEquals(2,region.get("R2").get("demandCount").asInt());assertEquals(2,region.get("R2").get("requestCount").asInt());
        Map<String,JsonNode> type=byKey(body(DISTRIBUTION+MARCH+"&dimension=careType&regionCode=R1"));
        assertEquals(1,type.get("T1").get("demandCount").asInt());assertEquals(3,type.get("T1").get("requestCount").asInt());
        assertEquals(1,type.get("T2").get("demandCount").asInt());assertEquals(1,type.get("T2").get("requestCount").asInt());
    }
    @Test public void timeBucketsAreTwoHourSeoulBucketsWithBoundaries()throws Exception {
        JsonNode result=body(DISTRIBUTION+MARCH+"&dimension=timeBucket");
        assertEquals(12,result.get("items").size());
        Map<String,JsonNode> buckets=byKey(result);
        assertEquals(Arrays.asList("00:00-02:00","02:00-04:00","04:00-06:00","06:00-08:00","08:00-10:00","10:00-12:00","12:00-14:00","14:00-16:00","16:00-18:00","18:00-20:00","20:00-22:00","22:00-24:00"),new ArrayList<>(buckets.keySet()));
        // 01:59:59 stays in the first bucket, 02:00:00 starts the second, 10:00:00 and 11:59:59 share one, 23:59:59 is the last second of the last bucket.
        assertEquals(2,buckets.get("00:00-02:00").get("requestCount").asInt());
        assertEquals(1,buckets.get("02:00-04:00").get("requestCount").asInt());
        assertEquals(1,buckets.get("10:00-12:00").get("demandCount").asInt());assertEquals(2,buckets.get("10:00-12:00").get("requestCount").asInt());
        assertEquals(1,buckets.get("22:00-24:00").get("requestCount").asInt());
        assertEquals(0,buckets.get("12:00-14:00").get("requestCount").asInt());
    }
    @Test public void unspecifiedRegionIsKeptAsNullKey()throws Exception {
        request(demand(null,null),"REQUESTED",null,"2026-03-05T10:00:00","2026-03-25T10:00:00");
        Map<String,JsonNode> region=byKey(body(DISTRIBUTION+MARCH+"&dimension=region"));
        assertEquals(1,region.get(null).get("demandCount").asInt());
    }
    @Test public void csvSharesTheScreenFiltersAndNumbersAndIsFormulaSafe()throws Exception {
        request(demand("=EVIL","T1"),"REQUESTED",null,"2026-03-05T10:00:00","2026-03-25T10:00:00");
        byte[] bytes=mvc.perform(get(CSV+MARCH).with(authentication(admin))).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv"))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn().getResponse().getContentAsByteArray();
        assertEquals(0xEF,bytes[0]&0xff);assertEquals(0xBB,bytes[1]&0xff);assertEquals(0xBF,bytes[2]&0xff);
        List<List<String>> rows=FileTransferResponses.parseExcelCsv(bytes,false);
        assertEquals(Arrays.asList("구분","항목","값","수요 수","요청 수","코드"),rows.get(0));
        Map<String,String> summary=new HashMap<>(),summaryLabels=new HashMap<>();int regionRows=0,bucketRows=0;boolean formula=false,labelledRegion=false;
        for(List<String> row:rows.subList(1,rows.size())) {
            if("지표".equals(row.get(0))){summary.put(row.get(5),row.get(2));summaryLabels.put(row.get(5),row.get(1));}
            if("지역별".equals(row.get(0))){regionRows++;if("R1".equals(row.get(5))&&"R1".equals(row.get(1)))labelledRegion=true;}
            if("시간대별".equals(row.get(0)))bucketRows++;
            for(String cell:row)assertFalse(cell,cell.startsWith("="));
            if("'=EVIL".equals(row.get(1))&&"'=EVIL".equals(row.get(5)))formula=true;
        }
        assertEquals("7",summary.get("requestCount"));assertEquals("5",summary.get("demandCount"));assertEquals("4.0",summary.get("averageSatisfaction"));
        assertEquals("요청 수",summaryLabels.get("requestCount"));assertEquals("평균 만족도",summaryLabels.get("averageSatisfaction"));
        assertEquals(3,regionRows);assertEquals(12,bucketRows);assertTrue(formula);assertTrue("codes outside the label catalog stay readable as stored",labelledRegion);
        List<List<String>> empty=FileTransferResponses.parseExcelCsv(mvc.perform(get(CSV+MARCH+"&regionCode=NONE").with(authentication(admin))).andReturn().getResponse().getContentAsByteArray(),false);
        boolean sawRate=false;
        for(List<String> row:empty)if("지표".equals(row.get(0))&&row.get(5).endsWith("Rate")){sawRate=true;assertEquals("",row.get(2));}
        assertTrue(sawRate);
    }
    @Test public void invalidFiltersAreRejected()throws Exception {
        for(String url:new String[]{SUMMARY+"?from=2026-03-31&to=2026-03-01",SUMMARY+"?from=bogus",SUMMARY+"?to=2026-13-01",DISTRIBUTION+"?dimension=bogus",DISTRIBUTION,CSV+"?from=bogus",
                SUMMARY+"?regionCode="+new String(new char[65]).replace('\0','x')})
            mvc.perform(get(url).with(authentication(admin))).andExpect(status().isBadRequest());
    }
    @Test public void onlyAdminsMayReadStatistics()throws Exception {
        for(String url:new String[]{SUMMARY,DISTRIBUTION+"?dimension=region",CSV}) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
                mvc.perform(get(url).with(authentication(member("stat-user","Synthetic",role)))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        }
    }
    @Test public void timeBucketRefusesInsteadOfTruncatingOverTheRowCap()throws Exception {
        Map<String,Object> limit=new HashMap<>();limit.put("gcare.statistics.max-bucket-rows","2");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("stat-limit",limit));
        mvc.perform(get(DISTRIBUTION+MARCH+"&dimension=timeBucket").with(authentication(admin))).andExpect(status().isPayloadTooLarge());
        mvc.perform(get(DISTRIBUTION+MARCH+"&dimension=region").with(authentication(admin))).andExpect(status().isOk());
    }
}
