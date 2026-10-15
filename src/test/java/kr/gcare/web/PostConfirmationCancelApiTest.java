package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.*;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** ICARE-27: cancellation of a CONFIRMED match by either party before the care starts, and by an administrator at any time. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class PostConfirmationCancelApiTest {
    private static final String REASON="가족 사정으로 돌봄이 어렵습니다";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MatchFlowFixture flow;private JdbcTemplate jdbc;private MockMvc mvc;
    private final Authentication admin=member("cancel-admin","Synthetic",MemberRole.ADMIN);
    private final long future=System.currentTimeMillis()+30L*86400000L;

    @Before public void setup(){jdbc=new JdbcTemplate(dataSource);flow=new MatchFlowFixture(context,jdbc);flow.setUp();mvc=flow.mvc;}
    @After public void cleanup(){if(flow!=null)flow.tearDown();}

    private String confirmedFuture(String caregiver)throws Exception {return flow.confirmed(flow.snapshotAt(future,future+3600000L,flow.child()),caregiver);}
    private String confirmedPast(String caregiver)throws Exception {return flow.confirmed(flow.snapshotAt(1000L,2000L,flow.child()),caregiver);}
    private String partyBody(String reason){return "{\"reason\":\""+reason+"\"}";}
    private MvcResult userCancel(String id,String body,int expected)throws Exception {
        return mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(authentication(flow.user)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
    }
    private MvcResult caregiverCancel(Authentication actor,String id,String body,int expected)throws Exception {
        return mvc.perform(post("/api/caregiver/match-requests/"+id+"/confirmed-cancel").with(authentication(actor)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn();
    }
    private MvcResult adminCancel(String id,String body,int expected)throws Exception {
        return mvc.perform(post("/api/admin/match-requests/"+id+"/cancel").with(authentication(admin)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(expected)).andReturn();
    }
    private void code(MvcResult result,String expected)throws Exception {assertEquals(expected,flow.body(result).get("code").asText());}
    private String stateOf(String id){return jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id);}
    private int schedules(String id){return flow.count("select count(*) from gcare_match_confirmed_schedule where match_request_id=?",id);}
    private void claimUsage(String id){
        jdbc.execute((java.sql.Connection connection)->{
            try(java.sql.Statement statement=connection.createStatement()){
                statement.execute("SET REFERENTIAL_INTEGRITY FALSE");
                statement.execute("insert into gcare_voucher_claim_usage_lock (match_request_id,claim_id,locked_at) values ('"+id+"','"+UUID.randomUUID()+"','2026-01-01 00:00:00')");
                statement.execute("SET REFERENTIAL_INTEGRITY TRUE");
            }
            return null;
        });
    }
    private boolean gate(Authentication actor,String id)throws Exception {
        return flow.body(mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-access").with(authentication(actor)).with(csrf())).andExpect(status().isOk()).andReturn()).get("sensitiveAccessAvailable").asBoolean();
    }

    @Test public void userCancelsAConfirmedMatchBeforeStartAndEveryEffectIsApplied()throws Exception {
        Authentication cg=flow.caregiver("cg-user-cancel");String child=flow.child();String snapshot=flow.snapshotAt(future,future+3600000L,child);
        String id=flow.confirmed(snapshot,"cg-user-cancel");
        // While confirmed, the caregiver is booked and may read the sensitive details gate; another request for the same time is refused.
        assertTrue(gate(cg,id));assertEquals(1,schedules(id));
        String other=flow.snapshotAt(future,future+3600000L,flow.child());
        Map<String,Object> body=new LinkedHashMap<>();body.put("demandSnapshotId",other);body.put("caregiverId","cg-user-cancel");
        code(mvc.perform(post("/api/match-requests").with(authentication(flow.user)).with(csrf()).contentType("application/json").content(flow.json.writeValueAsString(body))).andExpect(status().isConflict()).andReturn(),"MATCH_SCHEDULE_CONFLICT");

        MvcResult done=userCancel(id,partyBody(REASON),200);JsonNode view=flow.body(done);
        assertEquals("CANCELLED",view.get("status").asText());assertEquals("USER_CONFIRMED_CANCEL",view.get("cancelCause").asText());assertEquals(id,view.get("matchRequestId").asText());
        assertFalse(done.getResponse().getContentAsString().contains(REASON));
        assertEquals("CANCELLED",stateOf(id));assertEquals(0,schedules(id));
        Map<String,Object> event=jdbc.queryForMap("select event_id,actor_member_id,actor_role,from_status from gcare_match_event where match_request_id=? and to_status='CANCELLED'",id);
        assertEquals("flow-owner",event.get("ACTOR_MEMBER_ID"));assertEquals("USER",event.get("ACTOR_ROLE"));assertEquals("CONFIRMED",event.get("FROM_STATUS"));
        String key="MATCH_CONFIRMED_CANCELLED:"+event.get("EVENT_ID");
        assertEquals("cg-user-cancel",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,key));
        assertEquals(1,view.get("notificationPreviews").size());
        assertEquals(1,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_CONFIRMED_CANCELLED'"));
        byte[] stored=jdbc.queryForObject("select cancel_reason_enc from gcare_match_request where match_request_id=?",byte[].class,id);
        assertNotNull(stored);assertFalse(new String(stored,java.nio.charset.StandardCharsets.ISO_8859_1).contains("가족"));
        // Sensitive access is revoked by the state change itself.
        assertFalse(gate(cg,id));
        mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-details/views").with(authentication(cg)).with(csrf())).andExpect(status().isNotFound());
        // Replays change nothing.
        code(userCancel(id,partyBody(REASON),409),"MATCH_NOT_CONFIRMED_CANCELLABLE");
        assertEquals(1,flow.count("select count(*) from gcare_match_event where match_request_id=? and to_status='CANCELLED'",id));
        assertEquals(1,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_CONFIRMED_CANCELLED'"));
        // The released time can be requested and confirmed again by the same caregiver (the overlap guard no longer sees the cancelled slot).
        String again=flow.request(other,"cg-user-cancel");
        flow.decide(cg,again,"approve",200);flow.confirm(flow.user,again,false,200);flow.confirm(cg,again,true,200);
        assertEquals("CONFIRMED",stateOf(again));assertEquals(1,schedules(again));
        // The administrator sees the reason that the party gave.
        JsonNode detail=flow.body(mvc.perform(get("/api/admin/match-requests/"+id).with(authentication(admin))).andExpect(status().isOk()).andReturn());
        assertEquals(REASON,detail.get("request").get("cancelReason").asText());
    }

    @Test public void caregiverCancelsWithAnOptionalLinkedNoteAndTheUserIsNotified()throws Exception {
        Authentication cg=flow.caregiver("cg-cancel");String id=confirmedFuture("cg-cancel");
        String body="{\"reason\":\""+REASON+"\",\"note\":{\"visibility\":\"PUBLIC\",\"body\":\"일정 조정이 필요합니다\"}}";
        JsonNode view=flow.body(caregiverCancel(cg,id,body,200));
        assertEquals("CANCELLED",view.get("status").asText());assertEquals("CAREGIVER_CONFIRMED_CANCEL",view.get("cancelCause").asText());
        assertEquals(0,schedules(id));
        String event=jdbc.queryForObject("select event_id from gcare_match_event where match_request_id=? and to_status='CANCELLED'",String.class,id);
        assertEquals("CAREGIVER",jdbc.queryForObject("select actor_role from gcare_match_event where event_id=?",String.class,event));
        assertEquals("flow-owner",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,"MATCH_CONFIRMED_CANCELLED:"+event));
        assertEquals(1,flow.count("select count(*) from gcare_work_note where subject_type='MATCH_REQUEST' and subject_id=? and stage='MATCH_CONFIRMED_CANCELLED' and author_role='CAREGIVER' and linked_event_id=?",id,event));
        assertFalse(gate(cg,id));
    }

    @Test public void partyCancellationIsRefusedAfterStartWhenClaimedOrWhenNotConfirmed()throws Exception {
        Authentication cg=flow.caregiver("cg-late");
        String late=confirmedPast("cg-late");
        code(userCancel(late,partyBody(REASON),409),"MATCH_CANCEL_AFTER_START");
        code(caregiverCancel(cg,late,partyBody(REASON),409),"MATCH_CANCEL_AFTER_START");
        assertEquals("CONFIRMED",stateOf(late));assertEquals(1,schedules(late));
        String claimed=confirmedFuture("cg-late");
        claimUsage(claimed);
        code(userCancel(claimed,partyBody(REASON),409),"MATCH_VOUCHER_CLAIMED");
        code(caregiverCancel(cg,claimed,partyBody(REASON),409),"MATCH_VOUCHER_CLAIMED");
        assertEquals("CONFIRMED",stateOf(claimed));assertEquals(1,schedules(claimed));
        assertEquals(0,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_CONFIRMED_CANCELLED'"));
        String requested=flow.request(flow.snapshotAt(future+9000000L,future+9003600L,flow.child()),"cg-late");
        code(userCancel(requested,partyBody(REASON),409),"MATCH_NOT_CONFIRMED_CANCELLABLE");
        flow.decide(cg,requested,"approve",200);
        code(userCancel(requested,partyBody(REASON),409),"MATCH_NOT_CONFIRMED_CANCELLABLE");
        code(caregiverCancel(cg,requested,partyBody(REASON),409),"MATCH_NOT_CONFIRMED_CANCELLABLE");
    }

    @Test public void partyCancellationValidatesInputAndBoundaries()throws Exception {
        Authentication cg=flow.caregiver("cg-valid");String id=confirmedFuture("cg-valid");
        for(String body:Arrays.asList("{}","{\"reason\":\"   \"}","{\"reason\":\""+new String(new char[501]).replace('\0','가')+"\"}","not-json"))
            code(userCancel(id,body,400),body.equals("not-json")?"INVALID_MATCH_REQUEST":"INVALID_MATCH_CANCEL");
        code(userCancel(id,"{\"reason\":\"사유\",\"note\":{\"visibility\":\"BOGUS\",\"body\":\"x\"}}",400),"INVALID_MATCH_NOTE");
        mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(authentication(flow.user)).with(csrf())).andExpect(status().isUnsupportedMediaType());
        assertEquals("CONFIRMED",stateOf(id));
        // Foreign parties cannot even learn that the request exists.
        Authentication stranger=member("stranger-user","Synthetic",MemberRole.USER);
        mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(authentication(stranger)).with(csrf()).contentType("application/json").content(partyBody(REASON))).andExpect(status().is(org.hamcrest.Matchers.anyOf(org.hamcrest.Matchers.is(403),org.hamcrest.Matchers.is(404))));
        caregiverCancel(flow.caregiver("cg-stranger"),id,partyBody(REASON),404);
        // Roles and CSRF.
        mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(authentication(cg)).with(csrf()).contentType("application/json").content(partyBody(REASON))).andExpect(status().isForbidden());
        mvc.perform(post("/api/caregiver/match-requests/"+id+"/confirmed-cancel").with(authentication(flow.user)).with(csrf()).contentType("application/json").content(partyBody(REASON))).andExpect(status().isForbidden());
        mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(authentication(flow.user)).contentType("application/json").content(partyBody(REASON))).andExpect(status().isForbidden());
        mvc.perform(post("/api/match-requests/"+id+"/confirmed-cancel").with(csrf()).contentType("application/json").content(partyBody(REASON))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/match-requests/not-an-id/confirmed-cancel").with(authentication(flow.user)).with(csrf()).contentType("application/json").content(partyBody(REASON))).andExpect(status().isBadRequest());
        assertEquals("CONFIRMED",stateOf(id));assertEquals(1,schedules(id));
    }

    @Test public void administratorCancelsConfirmedMatchesBeforeAndAfterStartWithAuditAndNotices()throws Exception {
        Authentication cg=flow.caregiver("cg-admin");
        String before=confirmedFuture("cg-admin"),after=confirmedPast("cg-admin");
        for(String id:Arrays.asList(before,after)){
            assertTrue(gate(cg,id));
            JsonNode done=flow.body(adminCancel(id,"{\"reason\":\"운영 정정\",\"expectedStatus\":\"CONFIRMED\"}",200));
            assertEquals("CANCELLED",done.get("status").asText());assertEquals("ADMIN_CORRECTION",done.get("cancelCause").asText());assertTrue(done.get("changed").asBoolean());
            assertEquals(0,schedules(id));assertFalse(gate(cg,id));
            assertEquals(1,flow.count("select count(*) from gcare_admin_audit where entity_type='MATCH_REQUEST' and entity_id=? and action='ADMIN_CANCEL' and before_status='CONFIRMED' and after_status='CANCELLED'",id));
            String event=jdbc.queryForObject("select event_id from gcare_match_event where match_request_id=? and actor_role='ADMIN'",String.class,id);
            assertEquals("CONFIRMED",jdbc.queryForObject("select from_status from gcare_match_event where event_id=?",String.class,event));
            assertEquals(2,flow.count("select count(*) from gcare_notification_event where business_send_key like ?","MATCH_ADMIN_CANCELLED:"+event+":%"));
            assertFalse(flow.body(adminCancel(id,"{\"reason\":\"운영 정정\"}",200)).get("changed").asBoolean());
            assertEquals(1,flow.count("select count(*) from gcare_match_event where match_request_id=? and actor_role='ADMIN'",id));
        }
    }

    @Test public void administratorCannotCancelAClaimedUsage()throws Exception {
        String id=confirmedPast("cg-claimed");claimUsage(id);
        code(adminCancel(id,"{\"reason\":\"운영 정정\"}",409),"MATCH_VOUCHER_CLAIMED");
        assertEquals("CONFIRMED",stateOf(id));assertEquals(1,schedules(id));
        assertEquals(0,flow.count("select count(*) from gcare_admin_audit where entity_id=?",id));
    }
}
