package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class AdminActivityReviewApiTest {
    private static final String URL="/api/admin/activity-reviews";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("ar-admin","Synthetic",MemberRole.ADMIN);
    private String bothMissing,reportOnly,reviewOnly,both;

    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        for(String table:new String[]{"gcare_satisfaction_review","gcare_activity_report","gcare_match_confirmed_schedule","gcare_match_request","gcare_care_demand_snapshot","gcare_care_demand"})jdbc.update("delete from "+table);
        bothMissing=match("ar-user-1","ar-cg-1","CONFIRMED",1000);
        reportOnly=match("ar-user-2","ar-cg-1","CONFIRMED",2000);
        reviewOnly=match("ar-user-3","ar-cg-2","CONFIRMED",3000);
        both=match("ar-user-4","ar-cg-2","CONFIRMED",4000);
        match("ar-user-5","ar-cg-2","CONFIRMED",System.currentTimeMillis()+86400000L);
        match("ar-user-6","ar-cg-2","APPROVED",5000);
        report(reportOnly,"ACTIVE",null);report(both,"INACTIVE","USER_NO_SHOW");
        review(reviewOnly,"USED",null,5);review(both,"UNUSED","CAREGIVER_NO_SHOW",null);
    }
    private String match(String user,String caregiver,String status,long end) {
        String demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,user,UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,user,1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,user,demand,snapshot,caregiver,status,end-500,end,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        return id;
    }
    private void report(String id,String flag,String reason){
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            id,"ar-cg",flag,reason,new Timestamp(7000),new Timestamp(7000),new Timestamp(7000));
    }
    private void review(String id,String usage,String reason,Integer score){
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,review_text_enc,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"ar-user","ar-cg",usage,reason,score,new byte[]{9,9,9},true,new Timestamp(8000),new Timestamp(8000),new Timestamp(8000),new Timestamp(8000));
    }
    private JsonNode list(String query)throws Exception {
        MvcResult result=mvc.perform(get(URL+query).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
    private Set<String> ids(JsonNode view){Set<String> ids=new HashSet<>();for(JsonNode item:view.get("items"))ids.add(item.get("matchRequestId").asText());return ids;}
    private Set<String> set(String... ids){return new HashSet<>(Arrays.asList(ids));}
    private void bad(String query,String code)throws Exception {
        MvcResult result=mvc.perform(get(URL+query).with(authentication(admin))).andExpect(status().isBadRequest()).andReturn();
        assertEquals(code,json.readTree(result.getResponse().getContentAsString()).get("code").asText());
    }

    @Test public void listsOnlyEndedConfirmedMatchesWithJoinedStatusAndNoReviewBody()throws Exception {
        JsonNode view=list("");
        assertEquals(set(bothMissing,reportOnly,reviewOnly,both),ids(view));
        assertEquals(4,view.get("total").asInt());assertEquals(0,view.get("page").asInt());assertEquals(20,view.get("size").asInt());
        assertFalse(view.get("nameSearchAvailable").asBoolean());
        assertEquals(both,view.get("items").get(0).get("matchRequestId").asText());
        for(JsonNode item:view.get("items")){
            String id=item.get("matchRequestId").asText();
            assertTrue(item.has("memberId")&&item.has("caregiverId")&&item.has("careStartAt")&&item.has("careEndAt"));
            assertFalse(item.has("name"));assertFalse(item.toString().contains("reviewText"));assertFalse(item.toString().contains("review_text"));
            assertFalse(item.toString().toLowerCase().contains("address"));
            JsonNode activity=item.get("activityReport"),review=item.get("satisfactionReview");
            if(id.equals(bothMissing)){assertFalse(activity.get("registered").asBoolean());assertFalse(review.get("registered").asBoolean());assertEquals("BOTH_PENDING",item.get("reportingStatus").asText());}
            if(id.equals(reportOnly)){assertTrue(activity.get("registered").asBoolean());assertEquals("ACTIVE",activity.get("activityFlag").asText());assertFalse(review.get("registered").asBoolean());assertEquals("USER_PENDING",item.get("reportingStatus").asText());}
            if(id.equals(reviewOnly)){assertFalse(activity.get("registered").asBoolean());assertEquals("USED",review.get("usageFlag").asText());assertEquals(5,review.get("score").asInt());assertEquals("CAREGIVER_PENDING",item.get("reportingStatus").asText());}
            if(id.equals(both)){assertEquals("USER_NO_SHOW",activity.get("inactiveReasonCode").asText());assertEquals("CAREGIVER_NO_SHOW",review.get("unusedReasonCode").asText());assertEquals("MATCH_UNUSED",item.get("reportingStatus").asText());}
        }
    }
    private void account(String memberId,String name,String role){
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "login-"+memberId,memberId,name,"x",true,new Timestamp(1000),new Timestamp(1000));
        jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)","login-"+memberId,role);
    }
    private void dropAccounts(String... ids){for(String id:ids){jdbc.update("delete from gcare_local_account_role where login_id=?","login-"+id);jdbc.update("delete from gcare_local_account where login_id=?","login-"+id);}}
    @Test public void rowsCarryDisplayNamesOrNullWhenUnknown() throws Exception {
        account("ar-user-4","홍길동","USER");account("ar-cg-2","김돌봄","CAREGIVER");
        try {
            for(JsonNode item:list("").get("items")) {
                if(item.get("matchRequestId").asText().equals(both)){assertEquals("홍길동",item.get("memberName").asText());assertEquals("김돌봄",item.get("caregiverName").asText());}
                else if(item.get("memberId").asText().equals("ar-user-1")){assertTrue(item.get("memberName").isNull());assertTrue(item.get("caregiverName").isNull());}
            }
        } finally {dropAccounts("ar-user-4","ar-cg-2");}
    }
    @Test public void filtersByRegistrationStatus()throws Exception {
        assertEquals(set(bothMissing,reviewOnly),ids(list("?activityReport=MISSING")));
        assertEquals(set(reportOnly,both),ids(list("?activityReport=REGISTERED")));
        assertEquals(set(bothMissing,reportOnly),ids(list("?review=MISSING")));
        assertEquals(set(reviewOnly,both),ids(list("?review=REGISTERED")));
        JsonNode combined=list("?activityReport=MISSING&review=MISSING");
        assertEquals(set(bothMissing),ids(combined));assertEquals(1,combined.get("total").asInt());
    }
    @Test public void filtersByCareEndPeriodAndIdentifierPrefix()throws Exception {
        assertEquals(set(reportOnly,reviewOnly),ids(list("?careEndFrom=2000&careEndTo=4000")));
        assertEquals(set(both),ids(list("?careEndFrom=4000")));
        assertEquals(set(bothMissing,reportOnly),ids(list("?q=ar-cg-1")));
        assertEquals(set(reviewOnly),ids(list("?q=ar-user-3")));
        assertEquals(set(bothMissing,reportOnly,reviewOnly,both),ids(list("?q=ar-")));
        assertEquals(0,list("?q=%25").get("total").asInt());
        assertEquals(0,list("?q=ar-_ser").get("total").asInt());
    }
    @Test public void sortsAndPagesWithConsistentTotal()throws Exception {
        JsonNode asc=list("?sort=careEndAt,asc&size=3");
        assertEquals(4,asc.get("total").asInt());assertEquals(3,asc.get("items").size());
        assertEquals(bothMissing,asc.get("items").get(0).get("matchRequestId").asText());
        JsonNode second=list("?sort=careEndAt,asc&size=3&page=1");
        assertEquals(1,second.get("items").size());assertEquals(both,second.get("items").get(0).get("matchRequestId").asText());assertEquals(4,second.get("total").asInt());
        JsonNode filtered=list("?review=MISSING&size=1");
        assertEquals(1,filtered.get("items").size());assertEquals(2,filtered.get("total").asInt());
    }
    @Test public void flagsAndFiltersStatementMismatchWithoutChangingStatus()throws Exception {
        String activeUnused=match("ar-user-7","ar-cg-3","CONFIRMED",6000),inactiveUsed=match("ar-user-8","ar-cg-3","CONFIRMED",7000),activeUsed=match("ar-user-9","ar-cg-3","CONFIRMED",8000);
        report(activeUnused,"ACTIVE",null);review(activeUnused,"UNUSED","CAREGIVER_NO_SHOW",null);
        report(inactiveUsed,"INACTIVE","USER_NO_SHOW");review(inactiveUsed,"USED",null,4);
        report(activeUsed,"ACTIVE",null);review(activeUsed,"USED",null,5);
        JsonNode all=list("?size=100");Set<String> flagged=new HashSet<>();
        for(JsonNode item:all.get("items")){assertTrue(item.get("mismatch").isBoolean());if(item.get("mismatch").asBoolean())flagged.add(item.get("matchRequestId").asText());}
        assertEquals(set(activeUnused,inactiveUsed),flagged);
        JsonNode filtered=list("?mismatch=true&size=100");assertEquals(set(activeUnused,inactiveUsed),ids(filtered));assertEquals(2,filtered.get("total").asInt());
        assertEquals(all.get("total").asInt(),list("?mismatch=false&size=100").get("total").asInt());
        assertEquals(set(activeUnused),ids(list("?mismatch=true&review=REGISTERED&q=ar-user-7&size=100")));
        for(JsonNode item:filtered.get("items"))assertTrue(item.get("reportingStatus").asText().startsWith("DISPUTED"));
        bad("?mismatch=yes","INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH");
    }
    @Test public void rejectsInvalidInputAndNameSearch()throws Exception {
        String code="INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH";
        bad("?activityReport=ALL",code);bad("?review=x",code);
        bad("?sort=reviewText,asc",code);bad("?sort=careEndAt,up",code);
        bad("?page=-1",code);bad("?size=0",code);bad("?size=101",code);
        bad("?careEndFrom=5&careEndTo=5",code);bad("?careEndFrom=abc",code);
        bad("?q="+new String(new char[256]).replace('\0','a'),code);
        bad("?name=kim","INVALID_ADMIN_ACTIVITY_REVIEW_FILTER");
    }
    @Test public void onlyAdminMayReadAndReadIsSideEffectFree()throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get(URL).with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get(URL).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        long before=jdbc.queryForObject("select count(*) from gcare_activity_report",Long.class);list("");
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_activity_report",Long.class).longValue());
    }
}
