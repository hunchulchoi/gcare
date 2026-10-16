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
import kr.gcare.support.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class AdminMatchRequestApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc; private JdbcTemplate jdbc; private ApprovedCaregiverFixture caregivers;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication user=member("match-owner","Test",MemberRole.USER);
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);cleanup();
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.demand.required-fields","NONE");
        policy.put("gcare.child.required-fields","NONE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("match-test-policy",policy));
        caregivers=new ApprovedCaregiverFixture(context,jdbc);caregivers.clearData();
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @After public void cleanup() {
        if(jdbc==null)return;
        for(String table:Arrays.asList("gcare_work_note","gcare_notification_attempt","gcare_notification_dispatch","gcare_notification_event","gcare_match_confirmed_schedule","gcare_match_event","gcare_match_request_child","gcare_match_request","gcare_demand_child_snapshot","gcare_care_demand_snapshot","gcare_demand_child","gcare_care_demand","gcare_child"))
            if(!jdbc.queryForList("select table_name from information_schema.tables where table_name=?",table.toUpperCase(Locale.ROOT)).isEmpty())jdbc.update("delete from "+table);
        if(!jdbc.queryForList("select table_name from information_schema.tables where table_name=?","GCARE_ADMIN_AUDIT").isEmpty())jdbc.update("delete from gcare_admin_audit where entity_type='MATCH_REQUEST'");
        if(context!=null)((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("match-test-policy");
        if(caregivers!=null){caregivers.cleanup();caregivers=null;}
    }
    private String child() throws Exception {return child(user);}
    private String child(Authentication actor) throws Exception {
        MvcResult r=mvc.perform(post("/api/children").with(authentication(actor)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"writeStatus\":\"COMPLETE\",\"expectedRevision\":-1}"))
            .andExpect(status().isCreated()).andReturn();return json.readTree(r.getResponse().getContentAsString()).get("childId").asText();
    }
    private String snapshot(String... children) throws Exception {return snapshotAt(1000L,2000L,children);}
    private String snapshotAt(long start,long end,String... children) throws Exception {return snapshotFor(user,start,end,children);}
    private String snapshotFor(Authentication actor,long start,long end,String... children) throws Exception {
        Map<String,Object> body=new LinkedHashMap<>();body.put("writeStatus","COMPLETE");body.put("expectedRevision",-1);
        body.put("careStartAt",start);body.put("careEndAt",end);body.put("multiChildCare",children.length>1);body.put("childIds",Arrays.asList(children));
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(actor)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn();
        String id=json.readTree(r.getResponse().getContentAsString()).get("demandId").asText();
        return jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
    }
    private MvcResult request(Authentication actor,String snapshot,String caregiver,int expected) throws Exception {
        caregivers.approve(caregiver);
        Map<String,Object> body=new LinkedHashMap<>();body.put("demandSnapshotId",snapshot);body.put("caregiverId",caregiver);
        return mvc.perform(post("/api/match-requests").with(authentication(actor)).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().is(expected)).andReturn();
    }
    private String create(String snapshot,String caregiver) throws Exception {
        return json.readTree(request(user,snapshot,caregiver,201).getResponse().getContentAsString()).get("matchRequestId").asText();
    }
    private final Authentication admin=member("match-admin","Admin",MemberRole.ADMIN);
    private final String root="/api/admin/match-requests";
    private JsonNode list(String... params)throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request=get(root).with(authentication(admin));
        for(int i=0;i<params.length;i+=2)request.param(params[i],params[i+1]);
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    @Test public void adminSeesAllOwnersWithSafeProjectionAndStablePages()throws Exception {
        String first=create(snapshot(child()),"caregiver-a");
        Authentication other=member("second-owner","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        String second=json.readTree(request(other,snapshotFor(other,3000,4000,child(other)),"caregiver-b",201).getResponse().getContentAsString()).get("matchRequestId").asText();
        jdbc.update("update gcare_match_request set created_at=?",new Timestamp(1000));
        JsonNode page=list("size","1");assertEquals(2,page.get("total").asInt());assertEquals(1,page.get("items").size());
        List<String> expected=new ArrayList<>(Arrays.asList(first,second));Collections.sort(expected,Collections.reverseOrder());
        assertEquals(expected.get(0),page.get("items").get(0).get("matchRequestId").asText());
        assertEquals(expected.get(1),list("size","1","page","1").get("items").get(0).get("matchRequestId").asText());
        assertEquals(0,list("page","2","size","1").get("items").size());
        Set<String> fields=new HashSet<>(Arrays.asList("matchRequestId","demandSnapshotId","memberId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause","confirmDeadlineAt","memberName","caregiverName"));
        for(JsonNode item:list().get("items")) {Set<String> actual=new HashSet<>();item.fieldNames().forEachRemaining(actual::add);assertEquals(fields,actual);}
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
    }
    @Test public void filtersApplyBeforePagingAndCountsUseSameConditions()throws Exception {
        String a=create(snapshotAt(1000,2000,child()),"caregiver-a"),b=create(snapshotAt(2000,3000,child()),"caregiver-b"),c=create(snapshotAt(3000,4000,child()),"caregiver-c");
        jdbc.update("update gcare_match_request set status='APPROVED' where match_request_id=?",b);
        assertEquals(b,list("status","APPROVED","fromAt","1999","toAt","3000").get("items").get(0).get("matchRequestId").asText());
        assertEquals(1,list("fromAt","2000","toAt","3000").get("total").asInt());
        assertEquals(0,list("status","CANCELLED").get("total").asInt());
        assertEquals(a,list("sort","careStartAt,asc","size","1").get("items").get(0).get("matchRequestId").asText());
        assertEquals(c,list("sort","careStartAt,desc","size","1").get("items").get(0).get("matchRequestId").asText());
        assertEquals(2,list("fromAt","1500","toAt","3000","size","1").get("total").asInt());
    }
    private void account(String memberId,String name,String role){
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "login-"+memberId,memberId,name,"x",true,new Timestamp(1000),new Timestamp(1000));
        jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)","login-"+memberId,role);
    }
    @Test public void rowsCarryDisplayNamesAndQuerySearchesMemberAndCaregiverNames()throws Exception {
        String a=create(snapshotAt(1000,2000,child()),"caregiver-a"),b=create(snapshotAt(3000,4000,child()),"caregiver-b");
        try{
            account("match-owner","홍길동","USER");account("caregiver-a","김돌봄","CAREGIVER");
            JsonNode all=list();assertTrue(all.get("nameSearchAvailable").asBoolean());
            for(JsonNode item:all.get("items")){assertEquals("홍길동",item.get("memberName").asText());
                if(item.get("matchRequestId").asText().equals(a))assertEquals("김돌봄",item.get("caregiverName").asText());else assertTrue(item.get("caregiverName").isNull());}
            assertEquals(1,list("q","김돌").get("total").asInt());assertEquals(a,list("q","김돌").get("items").get(0).get("matchRequestId").asText());
            assertEquals(2,list("q","홍길").get("total").asInt());assertEquals(0,list("q","없는이름").get("total").asInt());
            assertEquals(b,list("q","caregiver-b").get("items").get(0).get("matchRequestId").asText());
            assertEquals(0,list("q","%").get("total").asInt());
        }finally{jdbc.update("delete from gcare_local_account_role where login_id in ('login-match-owner','login-caregiver-a')");jdbc.update("delete from gcare_local_account where login_id in ('login-match-owner','login-caregiver-a')");}
    }
    @Test public void nameFilterParametersStayRejected()throws Exception {
        for(String key:Arrays.asList("name","displayName"))for(String value:Arrays.asList("","Synthetic"))
            mvc.perform(get(root).with(authentication(admin)).param(key,value))
                .andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.containsString("INVALID_ADMIN_MATCH_FILTER")));
    }
    @Test public void roleAndParameterBoundariesAreEnforced()throws Exception {
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        for(MemberRole role:Arrays.asList(MemberRole.USER,MemberRole.CAREGIVER))
            mvc.perform(get(root).with(authentication(member("other","Test",role)))).andExpect(status().isForbidden());
        mvc.perform(get(root).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        for(String[] pair:new String[][]{{"page","-1"},{"page","1000001"},{"size","0"},{"size","101"},{"size","bad"},{"status","COMPLETED"},{"sort","createdAt,drop"},{"sort","memberId,asc"},{"fromAt",String.valueOf(Long.MIN_VALUE)},{"toAt",String.valueOf(Long.MAX_VALUE)}})
            mvc.perform(get(root).with(authentication(admin)).param(pair[0],pair[1])).andExpect(status().isBadRequest());
        mvc.perform(get(root).with(authentication(admin)).param("fromAt","3000").param("toAt","2000")).andExpect(status().isBadRequest());
        mvc.perform(get(root).with(authentication(admin)).accept("application/xml")).andExpect(status().isNotAcceptable());
        mvc.perform(post(root).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
    }

    // ---- ICARE-28 admin cancellation correction and audit view ----
    private MvcResult cancel(String id,String body,int expected)throws Exception {
        return mvc.perform(post(root+"/"+id+"/cancel").with(authentication(admin)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
    }
    private JsonNode body(MvcResult result)throws Exception {return json.readTree(result.getResponse().getContentAsString());}
    private int count(String sql,Object... args){return jdbc.queryForObject(sql,Integer.class,args).intValue();}
    @Test public void adminCancelsRequestedAndApprovedWithEventAuditNoticesAndReleasedSlot()throws Exception {
        String snapshot=snapshot(child());String id=create(snapshot,"caregiver-a");
        JsonNode done=body(cancel(id,"{\"reason\":\"중복 신청 정정\"}",200));
        assertEquals("CANCELLED",done.get("status").asText());assertEquals("ADMIN_CORRECTION",done.get("cancelCause").asText());assertTrue(done.get("changed").asBoolean());
        assertEquals(2,done.get("notificationPreviews").size());
        assertEquals("CANCELLED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        assertEquals(1,count("select count(*) from gcare_match_event where match_request_id=? and actor_member_id='match-admin' and actor_role='ADMIN' and from_status='REQUESTED' and to_status='CANCELLED'",id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_type='MATCH_REQUEST' and entity_id=? and action='ADMIN_CANCEL' and before_status='REQUESTED' and after_status='CANCELLED' and admin_member_id='match-admin' and after_revision=1 and reason_enc is not null",id));
        byte[] stored=jdbc.queryForObject("select reason_enc from gcare_admin_audit where entity_id=?",byte[].class,id);
        assertFalse(new String(stored,java.nio.charset.StandardCharsets.ISO_8859_1).contains("중복"));
        String event=jdbc.queryForObject("select event_id from gcare_match_event where match_request_id=? and actor_role='ADMIN'",String.class,id);
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key=? and recipient_member_id='match-owner' and event_kind='MATCH_ADMIN_CANCELLED'","MATCH_ADMIN_CANCELLED:"+event+":USER"));
        assertEquals(1,count("select count(*) from gcare_notification_event where business_send_key=? and recipient_member_id='caregiver-a'","MATCH_ADMIN_CANCELLED:"+event+":CAREGIVER"));
        // The slot is free again: the same caregiver can be requested for the same schedule.
        request(user,snapshot,"caregiver-a",201);
        String approved=create(snapshotAt(5000,6000,child()),"caregiver-b");
        jdbc.update("update gcare_match_request set status='APPROVED' where match_request_id=?",approved);
        cancel(approved,"{\"reason\":\"관리자 정정\"}",200);
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and before_status='APPROVED'",approved));
        mvc.perform(post("/api/match-requests/"+id+"/cancel").with(authentication(user)).with(csrf())).andExpect(status().isConflict());
    }
    @Test public void repeatedAdminCancelIsIdempotentAndCreatesNothingNew()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");cancel(id,"{\"reason\":\"정정\"}",200);
        JsonNode again=body(cancel(id,"{\"reason\":\"정정\"}",200));
        assertFalse(again.get("changed").asBoolean());assertEquals(0,again.get("notificationPreviews").size());
        assertEquals(1,count("select count(*) from gcare_match_event where match_request_id=? and actor_role='ADMIN'",id));
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=?",id));
        assertEquals(2,count("select count(*) from gcare_notification_event where match_request_id=? and event_kind='MATCH_ADMIN_CANCELLED'",id));
    }
    @Test public void adminCancelRejectsOtherCancellationsAndStaleStatusButAcceptsConfirmed()throws Exception {
        String confirmed=create(snapshotAt(1000,2000,child()),"caregiver-a");
        jdbc.update("update gcare_match_request set status='CONFIRMED' where match_request_id=?",confirmed);
        // ICARE-27: a CONFIRMED request (even without a schedule row) is cancelled by the administrator.
        JsonNode done=body(cancel(confirmed,"{\"reason\":\"정정\",\"expectedStatus\":\"CONFIRMED\"}",200));
        assertEquals("CANCELLED",done.get("status").asText());assertEquals("ADMIN_CORRECTION",done.get("cancelCause").asText());
        assertEquals(1,count("select count(*) from gcare_admin_audit where entity_id=? and before_status='CONFIRMED' and after_status='CANCELLED'",confirmed));
        String byUser=create(snapshotAt(3000,4000,child()),"caregiver-b");
        mvc.perform(post("/api/match-requests/"+byUser+"/cancel").with(authentication(user)).with(csrf())).andExpect(status().isOk());
        assertTrue(cancel(byUser,"{\"reason\":\"정정\"}",409).getResponse().getContentAsString().contains("MATCH_NOT_ADMIN_CANCELLABLE"));
        String stale=create(snapshotAt(5000,6000,child()),"caregiver-c");
        assertTrue(cancel(stale,"{\"reason\":\"정정\",\"expectedStatus\":\"APPROVED\"}",409).getResponse().getContentAsString().contains("MATCH_STATE_CONFLICT"));
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,stale));
        assertEquals(0,count("select count(*) from gcare_admin_audit where entity_id in (?,?)",byUser,stale));
        cancel(UUID.randomUUID().toString(),"{\"reason\":\"정정\"}",404);
    }
    @Test public void adminCancelValidatesInputAndRoles()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");
        cancel(id,"{}",400);cancel(id,"{\"reason\":\"   \"}",400);cancel(id,"{\"reason\":\""+new String(new char[501]).replace('\0','가')+"\"}",400);
        cancel(id,"{\"reason\":\"x\",\"expectedStatus\":\"BOGUS\"}",400);cancel("not-an-id","{\"reason\":\"정정\"}",400);
        mvc.perform(post(root+"/"+id+"/cancel").with(authentication(admin)).contentType("application/json").content("{\"reason\":\"정정\"}")).andExpect(status().isForbidden());
        mvc.perform(post(root+"/"+id+"/cancel").with(csrf()).contentType("application/json").content("{\"reason\":\"정정\"}")).andExpect(status().isUnauthorized());
        for(MemberRole role:Arrays.asList(MemberRole.USER,MemberRole.CAREGIVER))
            mvc.perform(post(root+"/"+id+"/cancel").with(authentication(member("other","Test",role))).with(csrf()).contentType("application/json").content("{\"reason\":\"정정\"}")).andExpect(status().isForbidden());
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
    }
    @Test public void adminCancelLinksOptionalWorkNote()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");
        cancel(id,"{\"reason\":\"정정\",\"note\":{\"visibility\":\"INTERNAL\",\"body\":\"전화 확인\"}}",200);
        assertEquals(1,count("select count(*) from gcare_work_note where subject_type='MATCH_REQUEST' and subject_id=? and stage='MATCH_ADMIN_CANCELLED' and author_role='ADMIN'",id));
    }
    @Test public void detailShowsTimelineWithoutSensitiveValuesAndDecryptedAuditReason()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");
        jdbc.update("insert into gcare_match_event (event_id,match_request_id,from_status,to_status,actor_member_id,actor_role,evidence_snapshot,occurred_at) values(?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),id,"REQUESTED","REQUESTED","caregiver-a","CAREGIVER","{\"userConfirmed\":true,\"addressDetail\":\"secret street\"}",new Timestamp(2000));
        jdbc.update("insert into gcare_match_event (event_id,match_request_id,from_status,to_status,actor_member_id,actor_role,evidence_snapshot,occurred_at) values(?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),id,"CONFIRMED","CONFIRMED","caregiver-a","CAREGIVER","{\"type\":\"SENSITIVE_DETAILS_VIEWED\",\"childPayload\":\"secret child\"}",new Timestamp(3000));
        cancel(id,"{\"reason\":\"중복 신청 정정\"}",200);
        MvcResult result=mvc.perform(get(root+"/"+id).with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        String text=result.getResponse().getContentAsString();JsonNode detail=json.readTree(text);
        assertEquals(id,detail.get("request").get("matchRequestId").asText());assertEquals(4,detail.get("events").size());
        assertFalse(text.contains("secret"));assertFalse(text.contains("evidenceSnapshot"));
        Set<String> types=new HashSet<>();for(JsonNode e:detail.get("events"))types.add(e.get("evidenceType").isNull()?"-":e.get("evidenceType").asText());
        assertTrue(types.containsAll(Arrays.asList("-","CONFIRMATION_EVIDENCE","SENSITIVE_DETAILS_VIEWED")));
        assertEquals(1,detail.get("audits").size());JsonNode audit=detail.get("audits").get(0);
        assertEquals("중복 신청 정정",audit.get("reason").asText());assertEquals("ADMIN_CANCEL",audit.get("action").asText());assertEquals("REQUESTED",audit.get("beforeStatus").asText());assertEquals("CANCELLED",audit.get("afterStatus").asText());
        mvc.perform(get(root+"/"+UUID.randomUUID()).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get(root+"/bad").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get(root+"/"+id).with(authentication(member("other","Test",MemberRole.USER)))).andExpect(status().isForbidden());
        mvc.perform(get(root+"/"+id)).andExpect(status().isUnauthorized());
    }
}
