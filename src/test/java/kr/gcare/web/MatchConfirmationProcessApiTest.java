package kr.gcare.web;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.service.MatchConfirmationProcessService;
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

/** ICARE-26: confirmation deadline at approval, next-day confirmation reminders and the 3-business-day automatic cancellation. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,MutableClockConfig.class,SecurityConfig.class,WebConfig.class})
public class MatchConfirmationProcessApiTest {
    private static final String PROCESS="/api/admin/match-confirmations/process";
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private MutableClock clock;
    @Autowired private MatchConfirmationProcessService service;
    private MatchFlowFixture flow;private JdbcTemplate jdbc;private MockMvc mvc;
    private final Authentication admin=member("process-admin","Synthetic",MemberRole.ADMIN);
    private int slot;

    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);flow=new MatchFlowFixture(context,jdbc);flow.setUp();mvc=flow.mvc;slot=0;
        clock.set(at("2026-10-15T10:00:00"));
    }
    @After public void cleanup(){
        if(flow!=null)flow.tearDown();
        if(clock!=null)clock.reset();
    }
    private static Instant at(String dateTime){return LocalDateTime.parse(dateTime).atZone(SEOUL).toInstant();}
    /** A request approved by its caregiver at the current test clock, on its own child and schedule. */
    private String approved(String caregiverId)throws Exception {
        int n=++slot;long start=epoch("2026-12-01T10:00:00")+n*10000L;String id=flow.request(flow.snapshotAt(start,start+1000,flow.child()),caregiverId);
        flow.decide(flow.caregiver(caregiverId),id,"approve",200);return id;
    }
    private JsonNode run(int status)throws Exception {
        return flow.body(mvc.perform(post(PROCESS).with(authentication(admin)).with(csrf())).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store")).andReturn());
    }
    private Set<String> keys(String kind){
        return new TreeSet<>(jdbc.queryForList("select business_send_key from gcare_notification_event where event_kind=?",String.class,kind));
    }
    private String stateOf(String id){return jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id);}
    private long deadlineOf(String id)throws Exception {
        return flow.body(mvc.perform(get("/api/admin/match-requests/"+id).with(authentication(admin))).andExpect(status().isOk()).andReturn()).get("request").get("confirmDeadlineAt").asLong();
    }
    private long epoch(String dateTime){return at(dateTime).toEpochMilli();}

    @Test public void approvalStoresTheDeadlineAndEveryListExposesIt()throws Exception {
        String id=approved("cg-deadline");
        long expected=at("2026-10-20T23:59:59").toEpochMilli()+999;
        JsonNode own=null;for(JsonNode item:flow.body(mvc.perform(get("/api/match-requests").with(authentication(flow.user))).andExpect(status().isOk()).andReturn()).get("items"))
            if(id.equals(item.get("matchRequestId").asText()))own=item;
        assertNotNull(own);assertEquals(expected,own.get("confirmDeadlineAt").asLong());assertEquals("APPROVED",own.get("status").asText());
        JsonNode received=flow.body(mvc.perform(get("/api/caregiver/match-requests").with(authentication(flow.caregiver("cg-deadline"))).with(csrf().asHeader())).andExpect(status().isOk()).andReturn());
        assertEquals(expected,received.get("items").get(0).get("confirmDeadlineAt").asLong());
        JsonNode admins=flow.body(mvc.perform(get("/api/admin/match-requests").with(authentication(admin))).andExpect(status().isOk()).andReturn());
        assertEquals(expected,admins.get("items").get(0).get("confirmDeadlineAt").asLong());
        assertEquals(expected,flow.body(mvc.perform(get("/api/admin/match-requests/"+id).with(authentication(admin))).andExpect(status().isOk()).andReturn()).get("request").get("confirmDeadlineAt").asLong());
        // A request that is only REQUESTED has no deadline yet.
        String open=flow.request(flow.snapshotAt(900000L,901000L,flow.child()),"cg-open");
        for(JsonNode item:flow.body(mvc.perform(get("/api/match-requests").with(authentication(flow.user))).andExpect(status().isOk()).andReturn()).get("items"))
            if(open.equals(item.get("matchRequestId").asText()))assertTrue(item.get("confirmDeadlineAt").isNull());
    }

    @Test public void deadlineIsCappedAtTheCareStartAndAnAlreadyStartedCareIsCancelledByTheNextRun()throws Exception {
        // Care starts on 2026-10-17 10:00, before the business-day deadline of 2026-10-20: the care start is the deadline.
        int n=++slot;long soon=epoch("2026-10-17T10:00:00");
        String capped=flow.request(flow.snapshotAt(soon,soon+1000,flow.child()),"cg-capped");flow.decide(flow.caregiver("cg-capped"),capped,"approve",200);
        assertEquals(soon,deadlineOf(capped));
        // Care already started when approved: the deadline is the approval time and the next run cancels it.
        String started=flow.request(flow.snapshotAt(1000L*n,1000L*n+500,flow.child()),"cg-started");flow.decide(flow.caregiver("cg-started"),started,"approve",200);
        assertEquals(epoch("2026-10-15T10:00:00"),deadlineOf(started));
        clock.set(at("2026-10-15T10:00:01"));
        assertEquals(1,run(200).get("cancelled").asInt());
        assertEquals("CANCELLED",stateOf(started));assertEquals("AUTO_CANCEL",jdbc.queryForObject("select cancel_cause from gcare_match_request where match_request_id=?",String.class,started));
        assertEquals("APPROVED",stateOf(capped));
    }

    @Test public void nextDayRemindersGoToTheSidesThatHaveNotConfirmedAndAreCreatedOnce()throws Exception {
        String onlyUserConfirmed=approved("cg-a"),neither=approved("cg-b");
        flow.confirm(flow.user,onlyUserConfirmed,false,200);
        clock.set(at("2026-10-14T10:00:00"));String approvedEarlier=approved("cg-c");
        clock.set(at("2026-10-15T10:00:00"));String requestedOnly=flow.request(flow.snapshotAt(800000L,801000L,flow.child()),"cg-d");
        String done=approved("cg-e");flow.confirm(flow.user,done,false,200);flow.confirm(flow.caregiver("cg-e"),done,true,200);
        clock.set(at("2026-10-16T10:00:00"));
        JsonNode first=run(200);
        Set<String> expected=new TreeSet<>(Arrays.asList(
            "MATCH_CONFIRM_REMINDER:"+onlyUserConfirmed+":CAREGIVER","MATCH_CONFIRM_REMINDER:"+neither+":USER","MATCH_CONFIRM_REMINDER:"+neither+":CAREGIVER"));
        assertEquals(expected,keys("MATCH_CONFIRM_REMINDER"));
        assertEquals(3,first.get("reminded").asInt());assertEquals(0,first.get("cancelled").asInt());
        assertEquals("cg-a",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,"MATCH_CONFIRM_REMINDER:"+onlyUserConfirmed+":CAREGIVER"));
        assertEquals("flow-owner",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,"MATCH_CONFIRM_REMINDER:"+neither+":USER"));
        assertEquals("2026-10-16",first.get("date").asText());
        assertTrue(first.get("notificationPreviews").size()>=1);assertTrue(first.get("notificationPreviews").get(0).get("title").asText().startsWith("[데모]"));
        assertTrue(OffsetDateTime.parse(first.get("nextRunAt").asText()).toInstant().isAfter(clock.instant()));
        JsonNode again=run(200);
        assertEquals(0,again.get("reminded").asInt());assertEquals(expected,keys("MATCH_CONFIRM_REMINDER"));
        for(String untouched:Arrays.asList(approvedEarlier,requestedOnly,done))
            assertEquals(0,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_CONFIRM_REMINDER' and match_request_id=?",untouched));
    }

    @Test public void unconfirmedApprovalsAreAutoCancelledAfterTheThirdBusinessDayAndOnlyThen()throws Exception {
        String late=approved("cg-late");
        clock.set(at("2026-10-16T10:00:00"));String later=approved("cg-later");
        clock.set(at("2026-10-15T11:00:00"));String done=approved("cg-done");flow.confirm(flow.user,done,false,200);flow.confirm(flow.caregiver("cg-done"),done,true,200);
        String requested=flow.request(flow.snapshotAt(700000L,701000L,flow.child()),"cg-requested");
        clock.set(Instant.ofEpochMilli(at("2026-10-20T23:59:59").toEpochMilli()+999));
        assertEquals(0,run(200).get("cancelled").asInt());assertEquals("APPROVED",stateOf(late));
        clock.set(at("2026-10-21T00:00:00"));
        JsonNode result=run(200);
        assertEquals(1,result.get("cancelled").asInt());
        assertEquals("CANCELLED",stateOf(late));assertEquals("AUTO_CANCEL",jdbc.queryForObject("select cancel_cause from gcare_match_request where match_request_id=?",String.class,late));
        assertEquals("APPROVED",stateOf(later));assertEquals("CONFIRMED",stateOf(done));assertEquals("REQUESTED",stateOf(requested));
        Map<String,Object> event=jdbc.queryForMap("select event_id,from_status,actor_member_id,actor_role,evidence_snapshot from gcare_match_event where match_request_id=? and to_status='CANCELLED'",late);
        assertEquals("APPROVED",event.get("FROM_STATUS"));assertEquals("SYSTEM",event.get("ACTOR_MEMBER_ID"));assertEquals("SYSTEM",event.get("ACTOR_ROLE"));
        String eventId=(String)event.get("EVENT_ID");
        assertEquals(new TreeSet<>(Arrays.asList("MATCH_AUTO_CANCELLED:"+eventId+":USER","MATCH_AUTO_CANCELLED:"+eventId+":CAREGIVER")),keys("MATCH_AUTO_CANCELLED"));
        assertEquals("flow-owner",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,"MATCH_AUTO_CANCELLED:"+eventId+":USER"));
        assertEquals("cg-late",jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,"MATCH_AUTO_CANCELLED:"+eventId+":CAREGIVER"));
        assertTrue(result.get("notificationPreviews").size()>=1);
        // The slot is released: the cancelled request no longer counts as an active target of its child and schedule.
        for(JsonNode item:flow.body(mvc.perform(get("/api/match-requests").with(authentication(flow.user))).andExpect(status().isOk()).andReturn()).get("items"))
            if(late.equals(item.get("matchRequestId").asText())){assertEquals(0,item.get("activeCount").asInt());assertEquals(3,item.get("remainingSlots").asInt());assertEquals("AUTO_CANCEL",item.get("cancelCause").asText());}
        // Re-running creates nothing new.
        int events=flow.count("select count(*) from gcare_match_event"),notices=flow.count("select count(*) from gcare_notification_event");
        assertEquals(0,run(200).get("cancelled").asInt());
        assertEquals(events,flow.count("select count(*) from gcare_match_event"));assertEquals(notices,flow.count("select count(*) from gcare_notification_event"));
        // Wednesday's deadline arrives for the request approved on Friday.
        clock.set(at("2026-10-22T00:00:00"));assertEquals(1,run(200).get("cancelled").asInt());assertEquals("CANCELLED",stateOf(later));
    }

    @Test public void aCancelledApprovalFreesTheCaregiverAndTheScheduleForANewRequest()throws Exception {
        String child=flow.child();String snapshot=flow.snapshotAt(5000L,6000L,child);
        String id=flow.request(snapshot,"cg-free");flow.decide(flow.caregiver("cg-free"),id,"approve",200);
        clock.set(at("2026-10-21T00:00:00"));run(200);assertEquals("CANCELLED",stateOf(id));
        flow.request(snapshot,"cg-free");// same caregiver, same schedule: no duplicate/limit conflict any more
    }

    @Test public void aConfirmationRacingTheAutoCancelYieldsExactlyOneOutcome()throws Exception {
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try{
            for(int round=0;round<4;round++){
                clock.set(at("2026-10-15T10:00:00"));String cg="cg-race-"+round;String id=approved(cg);
                flow.confirm(flow.caregiver(cg),id,true,200);
                clock.set(at("2026-10-21T00:00:00"));
                CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);
                Future<Integer> confirm=executor.submit(()->{ready.countDown();go.await(10,TimeUnit.SECONDS);
                    return mvc.perform(post("/api/match-requests/"+id+"/confirm").with(authentication(flow.user)).with(csrf())).andReturn().getResponse().getStatus();});
                Future<Map<String,Object>> process=executor.submit(()->{ready.countDown();go.await(10,TimeUnit.SECONDS);return service.runScheduled(clock.instant());});
                assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();
                int confirmStatus=confirm.get(30,TimeUnit.SECONDS);process.get(30,TimeUnit.SECONDS);
                String finalStatus=stateOf(id);
                int schedule=flow.count("select count(*) from gcare_match_confirmed_schedule where match_request_id=?",id);
                int autoCancelEvents=flow.count("select count(*) from gcare_match_event where match_request_id=? and actor_role='SYSTEM'",id);
                if("CONFIRMED".equals(finalStatus)){
                    assertEquals(200,confirmStatus);assertEquals(1,schedule);assertEquals(0,autoCancelEvents);
                    assertEquals(0,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_AUTO_CANCELLED' and match_request_id=?",id));
                }else{
                    assertEquals("CANCELLED",finalStatus);assertEquals(409,confirmStatus);assertEquals(0,schedule);assertEquals(1,autoCancelEvents);
                    assertEquals(2,flow.count("select count(*) from gcare_notification_event where event_kind='MATCH_AUTO_CANCELLED' and match_request_id=?",id));
                }
            }
        }finally{executor.shutdownNow();}
    }

    @Test public void schedulerEntryPointRunsWithoutAuthenticationAndIsIdempotent()throws Exception {
        String id=approved("cg-sched");
        Map<String,Object> result=service.runScheduled(at("2026-10-21T09:00:00"));
        assertEquals(1,result.get("cancelled"));assertEquals("CANCELLED",stateOf(id));
        assertEquals(0,service.runScheduled(at("2026-10-21T09:00:00")).get("cancelled"));
    }

    @Test public void onlyAdministratorsWithCsrfMayRunTheProcess()throws Exception {
        String id=approved("cg-auth");clock.set(at("2026-10-21T09:00:00"));
        for(MemberRole role:Arrays.asList(MemberRole.USER,MemberRole.CAREGIVER))
            mvc.perform(post(PROCESS).with(authentication(member("not-admin","Synthetic",role))).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(PROCESS).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(PROCESS).with(authentication(admin))).andExpect(status().isForbidden());
        mvc.perform(get(PROCESS).with(authentication(admin))).andExpect(status().isMethodNotAllowed());
        mvc.perform(post(PROCESS+"?now=2026-10-30T00:00:00Z").with(authentication(admin)).with(csrf())).andExpect(status().isOk());
        assertEquals("a client-supplied time is ignored","CANCELLED",stateOf(id));// the injected clock (Oct 21) is already past the deadline
        clock.set(at("2026-10-16T09:00:00"));String fresh=approved("cg-auth2");
        mvc.perform(post(PROCESS+"?now=2027-01-01T00:00:00Z").with(authentication(admin)).with(csrf())).andExpect(status().isOk());
        assertEquals("APPROVED",stateOf(fresh));
    }
}
