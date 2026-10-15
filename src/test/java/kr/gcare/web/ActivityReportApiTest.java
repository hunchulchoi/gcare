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
public class ActivityReportApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication caregiver=member("activity-caregiver","Synthetic",MemberRole.CAREGIVER);
    private final String active="{\"activityFlag\":\"ACTIVE\"}";
    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "activity-terms",1,"Synthetic","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(caregiver,"activity-terms",1,ConsentState.AGREED,-1L);
    }
    private String source(long end) {
        String demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,"synthetic-user",UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,"synthetic-user",1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"synthetic-user",demand,snapshot,"activity-caregiver","CONFIRMED",end-1000,end,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_match_confirmed_schedule (match_request_id,caregiver_id,care_start_at,care_end_at) values(?,?,?,?)",id,"activity-caregiver",end-1000,end);
        return id;
    }
    private String path(String id){return "/api/caregiver/match-requests/"+id+"/activity-report";}
    private MvcResult save(String id,String body,int expected)throws Exception {
        return mvc.perform(post(path(id)).with(authentication(caregiver)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
    }
    private MvcResult read(Authentication actor,String id,int expected)throws Exception {
        return mvc.perform(get(path(id)).with(authentication(actor))).andExpect(status().is(expected))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andReturn();
    }
    private void code(MvcResult result,String expected)throws Exception {JsonNode view=json.readTree(result.getResponse().getContentAsString());assertNotNull(view);assertNotNull(view.get("code"));assertEquals(expected,view.get("code").asText());}
    @Test public void activeReportIsCreatedAndReadWithoutChangingMatchOrExposingSource()throws Exception {
        String id=source(2000);long before=System.currentTimeMillis();MvcResult result=save(id,active,201);long after=System.currentTimeMillis();
        assertEquals(path(id),result.getResponse().getHeader("Location"));JsonNode view=json.readTree(result.getResponse().getContentAsString());
        assertEquals(id,view.get("matchRequestId").asText());assertEquals("activity-caregiver",view.get("reporterMemberId").asText());assertEquals("ACTIVE",view.get("activityFlag").asText());assertTrue(view.get("inactiveReasonCode").isNull());
        assertTrue(view.get("reportedAt").asLong()>=before);assertTrue(after>=view.get("reportedAt").asLong());assertTrue(view.get("editable").asBoolean());assertEquals(1,view.get("revision").asInt());assertFalse(view.get("reasonCodesFinal").asBoolean());
        assertEquals(view,json.readTree(read(caregiver,id,200).getResponse().getContentAsString()));
        Set<String> fields=new HashSet<>();view.fieldNames().forEachRemaining(fields::add);
        assertEquals(new HashSet<>(Arrays.asList("matchRequestId","reporterMemberId","activityFlag","inactiveReasonCode","reportedAt","createdAt","updatedAt","editable","editableUntil","revision","reasonCodesFinal")),fields);
        JsonNode listed=null;for(JsonNode item:json.readTree(mvc.perform(get("/api/caregiver/match-requests").with(authentication(caregiver)).with(csrf().asHeader())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("items"))
            if(id.equals(item.get("matchRequestId").asText()))listed=item;
        assertNotNull(listed);assertTrue(listed.get("reportRegistered").asBoolean());
        assertEquals("CONFIRMED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        assertEquals(new Timestamp(0),jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
    }
    @Test public void inactiveReportsAcceptOnlyDocumentedCandidateCodesWithoutFaultOrCompletionDecision()throws Exception {
        int number=0;for(String reason:Arrays.asList("USER_NO_SHOW","USER_REFUSAL","USER_PRE_CANCEL","CAREGIVER_EMERGENCY","CAREGIVER_ABSENT","WEATHER_DISASTER","HEALTH_EPIDEMIC")) {
            String id=source(2000+1000*number++);JsonNode view=json.readTree(save(id,"{\"activityFlag\":\"INACTIVE\",\"inactiveReasonCode\":\""+reason+"\"}",201).getResponse().getContentAsString());
            assertEquals(reason,view.get("inactiveReasonCode").asText());assertFalse(view.get("reasonCodesFinal").asBoolean());
            assertEquals("CONFIRMED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        }
    }
    @Test public void sourceStateBothEvidenceOccupancyAndScheduleEndAreRequiredForWriteAndRead()throws Exception {
        String id=source(2000);
        for(String state:Arrays.asList("REQUESTED","APPROVED","CANCELLED")) {
            jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);
            code(save(id,active,409),"MATCH_NOT_CONFIRMED");code(read(caregiver,id,409),"MATCH_NOT_CONFIRMED");
        }
        jdbc.update("update gcare_match_request set status='CONFIRMED',caregiver_confirmed=false where match_request_id=?",id);
        code(save(id,active,409),"MATCH_NOT_CONFIRMED");
        jdbc.update("update gcare_match_request set caregiver_confirmed=true where match_request_id=?",id);jdbc.update("delete from gcare_match_confirmed_schedule where match_request_id=?",id);
        code(save(id,active,409),"MATCH_NOT_CONFIRMED");
        String future=source(System.currentTimeMillis()+86400000);code(save(future,active,400),"CARE_SCHEDULE_NOT_ENDED");code(read(caregiver,future,400),"CARE_SCHEDULE_NOT_ENDED");
        code(read(caregiver,source(5000),404),"ACTIVITY_REPORT_NOT_FOUND");
    }
    @Test public void ownershipRoleConsentCsrfAndIdentifierBoundariesAreEnforced()throws Exception {
        String id=source(2000);save(id,active,201);
        mvc.perform(get(path(id))).andExpect(status().isUnauthorized());mvc.perform(post(path(id)).with(csrf()).contentType("application/json").content(active)).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.ADMIN}) {
            Authentication actor=member("activity-caregiver","Synthetic",role);read(actor,id,403);
            mvc.perform(post(path(id)).with(authentication(actor)).with(csrf()).contentType("application/json").content(active)).andExpect(status().isForbidden());
        }
        mvc.perform(get(path(id)).with(user("forged").roles("CAREGIVER"))).andExpect(status().isForbidden());
        Authentication other=member("other-caregiver","Synthetic",MemberRole.CAREGIVER);consents.changeOwn(other,"activity-terms",1,ConsentState.AGREED,-1L);
        for(String target:Arrays.asList(id,UUID.randomUUID().toString())) {
            code(read(other,target,404),"MATCH_REQUEST_NOT_FOUND");
            MvcResult r=mvc.perform(post(path(target)).with(authentication(other)).with(csrf()).contentType("application/json").content(active)).andExpect(status().isNotFound()).andReturn();code(r,"MATCH_REQUEST_NOT_FOUND");
        }
        mvc.perform(post(path(id)).with(authentication(caregiver)).contentType("application/json").content(active)).andExpect(status().isForbidden());
        code(save("bad-id",active,400),"INVALID_MATCH_IDENTIFIER");code(read(caregiver,"bad-id",400),"INVALID_MATCH_IDENTIFIER");
        consents.changeOwn(caregiver,"activity-terms",1,ConsentState.WITHDRAWN,0L);save(id,active,403);read(caregiver,id,403);
    }
    @Test public void unsupportedOrInvalidInputsAreRejectedWithoutCreatingRows()throws Exception {
        String id=source(2000);
        code(save(id,"{\"activityFlag\":\"INACTIVE\"}",400),"INACTIVE_REASON_REQUIRED");
        for(String body:Arrays.asList("{}","null","{","{\"activityFlag\":\"OTHER\"}","{\"activityFlag\":\"ACTIVE\",\"inactiveReasonCode\":\"USER_NO_SHOW\"}","{\"activityFlag\":\"INACTIVE\",\"inactiveReasonCode\":\"MADE_UP\"}","{\"activityFlag\":\"ACTIVE\",\"activitySummary\":\"synthetic\"}","{\"activityFlag\":\"ACTIVE\",\"reportedAt\":0}","{\"activityFlag\":\"ACTIVE\",\"reporterMemberId\":\"other\"}"))save(id,body,400);
        mvc.perform(post(path(id)).with(authentication(caregiver)).with(csrf()).contentType("text/plain").content(active)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(get(path(id)).with(authentication(caregiver)).accept("application/xml")).andExpect(status().isNotAcceptable());
        mvc.perform(patch(path(id)).with(authentication(caregiver)).with(csrf()).contentType("application/json").content(active)).andExpect(status().isMethodNotAllowed());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_activity_report",Integer.class).intValue());
    }
    @Test public void repeatedSubmissionsCannotOverwriteFirstReportAndPkIsUnique()throws Exception {
        String id=source(2000);JsonNode first=json.readTree(save(id,active,201).getResponse().getContentAsString());
        code(save(id,active,409),"ACTIVITY_REPORT_ALREADY_EXISTS");code(save(id,"{\"activityFlag\":\"INACTIVE\",\"inactiveReasonCode\":\"USER_NO_SHOW\"}",409),"ACTIVITY_REPORT_ALREADY_EXISTS");
        assertEquals(first,json.readTree(read(caregiver,id,200).getResponse().getContentAsString()));assertEquals(1,jdbc.queryForObject("select count(*) from gcare_activity_report",Integer.class).intValue());
        try {jdbc.update("insert into gcare_activity_report select * from gcare_activity_report");fail("PK must reject duplicates");}catch(org.springframework.dao.DataIntegrityViolationException expected) { }
    }
    @Test public void simultaneousPostsPersistOneReport()throws Exception {
        String id=source(2000);ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();for(int i=0;i<2;i++)calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("timeout");
            return mvc.perform(post(path(id)).with(authentication(caregiver)).with(csrf()).contentType("application/json").content(active)).andReturn().getResponse().getStatus();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> results=new ArrayList<>();for(Future<Integer> call:calls)results.add(call.get(20,TimeUnit.SECONDS));Collections.sort(results);
            assertEquals(Arrays.asList(201,409),results);assertEquals(1,jdbc.queryForObject("select count(*) from gcare_activity_report",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
}
