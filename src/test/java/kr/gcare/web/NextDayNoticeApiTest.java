package kr.gcare.web;

import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class NextDayNoticeApiTest {
    private static final String PROCESS="/api/admin/next-day-notices/process",REMIND="/api/admin/next-day-notices/reminders";
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private kr.gcare.service.NextDayNoticeService service;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("nd-admin","Synthetic",MemberRole.ADMIN);
    private String bothMissing,reportDone,reviewDone,reviewOpen,twoDaysAgo,notEnded,approved;

    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        clean();
        LocalDate day=LocalDate.now(SEOUL);
        long yesterdayNoon=day.minusDays(1).atTime(12,0).atZone(SEOUL).toInstant().toEpochMilli();
        bothMissing=match("nd-user-1","nd-cg-1","CONFIRMED",yesterdayNoon);
        reportDone=match("nd-user-2","nd-cg-1","CONFIRMED",yesterdayNoon+1000);
        reviewDone=match("nd-user-3","nd-cg-2","CONFIRMED",yesterdayNoon+2000);
        reviewOpen=match("nd-user-4","nd-cg-2","CONFIRMED",yesterdayNoon+3000);
        twoDaysAgo=match("nd-user-5","nd-cg-2","CONFIRMED",day.minusDays(2).atTime(12,0).atZone(SEOUL).toInstant().toEpochMilli());
        notEnded=match("nd-user-6","nd-cg-2","CONFIRMED",System.currentTimeMillis()+86400000L);
        approved=match("nd-user-7","nd-cg-2","APPROVED",yesterdayNoon);
        report(reportDone);review(reviewDone,true);review(reviewOpen,false);
    }
    @After public void clean(){
        for(String table:new String[]{"gcare_notification_attempt","gcare_notification_dispatch","gcare_notification_event","gcare_satisfaction_review","gcare_activity_report","gcare_match_confirmed_schedule","gcare_match_request","gcare_care_demand_snapshot","gcare_care_demand"})jdbc.update("delete from "+table);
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
    private void report(String id){
        jdbc.update("insert into gcare_activity_report (match_request_id,reporter_member_id,activity_flag,inactive_reason_code,reported_at,created_at,updated_at) values(?,?,?,?,?,?,?)",
            id,"nd-cg","ACTIVE",null,new Timestamp(7000),new Timestamp(7000),new Timestamp(7000));
    }
    private void review(String id,boolean completed){
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,review_text_enc,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"nd-user","nd-cg","USED",null,completed?5:null,new byte[]{9,9,9},completed,new Timestamp(8000),new Timestamp(8000),new Timestamp(8000),new Timestamp(8000));
    }
    private JsonNode run(String url,String body,int status)throws Exception {
        return json.readTree(mvc.perform(post(url).with(authentication(admin)).with(csrf()).contentType("application/json").content(body==null?"":body))
            .andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private Set<String> keys(){return new TreeSet<>(jdbc.queryForList("select business_send_key from gcare_notification_event",String.class));}
    private String recipient(String key){return jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,key);}
    private String manualDay(){return DateTimeFormatter.BASIC_ISO_DATE.format(LocalDate.now(SEOUL));}
    private String ids(String... values)throws Exception {return json.createObjectNode().set("matchRequestIds",json.valueToTree(values)).toString();}

    @Test public void processCreatesOneReminderPerKindForPreviousDayMatchesAndIsIdempotent()throws Exception {
        JsonNode first=run(PROCESS,null,200);
        Set<String> expected=new TreeSet<>(Arrays.asList(
            "ACTIVITY_REPORT_REMINDER:"+bothMissing+":NEXT_DAY","SATISFACTION_REVIEW_REMINDER:"+bothMissing+":NEXT_DAY",
            "SATISFACTION_REVIEW_REMINDER:"+reportDone+":NEXT_DAY",
            "ACTIVITY_REPORT_REMINDER:"+reviewDone+":NEXT_DAY",
            "ACTIVITY_REPORT_REMINDER:"+reviewOpen+":NEXT_DAY","SATISFACTION_REVIEW_REMINDER:"+reviewOpen+":NEXT_DAY"));
        assertEquals(expected,keys());
        assertEquals(6,first.get("created").asInt());
        assertEquals(LocalDate.now(SEOUL).toString(),first.get("date").asText());
        assertEquals("nd-cg-1",recipient("ACTIVITY_REPORT_REMINDER:"+bothMissing+":NEXT_DAY"));
        assertEquals("nd-user-1",recipient("SATISFACTION_REVIEW_REMINDER:"+bothMissing+":NEXT_DAY"));
        assertEquals(2,first.get("notificationPreviews").size());
        assertTrue(first.get("notificationPreviews").get(0).get("title").asText().startsWith("[데모]"));
        Set<String> kinds=new TreeSet<>();for(JsonNode p:first.get("notificationPreviews")) {
            String kind=p.get("values").get("eventKind").asText();kinds.add(kind);
            assertTrue(p.get("title").asText(),p.get("title").asText().contains("ACTIVITY_REPORT_REMINDER".equals(kind)?"실적":"후기"));
        }
        assertEquals(new TreeSet<>(Arrays.asList("ACTIVITY_REPORT_REMINDER","SATISFACTION_REVIEW_REMINDER")),kinds);
        JsonNode again=run(PROCESS,null,200);
        assertEquals(0,again.get("created").asInt());assertEquals(0,again.get("notificationPreviews").size());
        assertEquals(6,again.get("skippedByReason").get("ALREADY_NOTIFIED").asInt());
        assertEquals(2,again.get("skippedByReason").get("ALREADY_REGISTERED").asInt());
        assertEquals(expected,keys());
    }
    @Test public void processReportsNextRunAndScheduledRunUsesTheScheduleDateWithoutAdminCall()throws Exception {
        JsonNode first=run(PROCESS,null,200);
        assertTrue(java.time.OffsetDateTime.parse(first.get("nextRunAt").asText()).toInstant().isAfter(java.time.Instant.now()));
        clean();
        Map<String,Object> result=service.runScheduled(java.time.Instant.now());
        assertEquals(LocalDate.now(SEOUL).toString(),result.get("date"));
        assertEquals(0,keys().size());// data was cleaned: nothing to remind, and the call needs no authentication
    }
    @Test public void processSkipsRegisteredAfterwardsAndHonoursDateParameter()throws Exception {
        String day=LocalDate.now(SEOUL).minusDays(1).toString();
        JsonNode other=run(PROCESS+"?date="+day,null,200);
        assertEquals(2,other.get("created").asInt());
        assertEquals(new TreeSet<>(Arrays.asList("ACTIVITY_REPORT_REMINDER:"+twoDaysAgo+":NEXT_DAY","SATISFACTION_REVIEW_REMINDER:"+twoDaysAgo+":NEXT_DAY")),keys());
        report(bothMissing);
        run(PROCESS,null,200);
        assertFalse(keys().contains("ACTIVITY_REPORT_REMINDER:"+bothMissing+":NEXT_DAY"));
        assertTrue(keys().contains("SATISFACTION_REVIEW_REMINDER:"+bothMissing+":NEXT_DAY"));
    }
    @Test public void processRejectsBadDateNonAdminAndAnonymous()throws Exception {
        run(PROCESS+"?date=2026-13-40",null,400);run(PROCESS+"?date=abc",null,400);
        run(PROCESS+"?date="+LocalDate.now(SEOUL).plusDays(1),null,400);
        mvc.perform(post(PROCESS).with(authentication(member("nd-u","Synthetic",MemberRole.USER))).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(PROCESS).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(PROCESS).with(authentication(admin))).andExpect(status().isForbidden());
        assertTrue(keys().isEmpty());
    }
    @Test public void manualReminderCreatesDailyKeyedEventsAndReportsSkips()throws Exception {
        String missing=UUID.randomUUID().toString();
        JsonNode first=run(REMIND,ids(bothMissing,reportDone,reviewDone,notEnded,approved,missing),200);
        Set<String> expected=new TreeSet<>(Arrays.asList(
            "ACTIVITY_REPORT_REMINDER:"+bothMissing+":MANUAL:"+manualDay(),"SATISFACTION_REVIEW_REMINDER:"+bothMissing+":MANUAL:"+manualDay(),
            "SATISFACTION_REVIEW_REMINDER:"+reportDone+":MANUAL:"+manualDay(),"ACTIVITY_REPORT_REMINDER:"+reviewDone+":MANUAL:"+manualDay()));
        assertEquals(expected,keys());assertEquals(4,first.get("created").asInt());
        assertEquals(2,first.get("skippedByReason").get("ALREADY_REGISTERED").asInt());
        assertEquals(1,first.get("skippedByReason").get("NOT_ENDED").asInt());
        assertEquals(2,first.get("skippedByReason").get("NOT_FOUND_OR_NOT_CONFIRMED").asInt());
        assertEquals(2,first.get("notificationPreviews").size());
        JsonNode again=run(REMIND,ids(bothMissing,reportDone),200);
        assertEquals(0,again.get("created").asInt());assertEquals(3,again.get("skippedByReason").get("ALREADY_NOTIFIED").asInt());
        assertEquals(expected,keys());
    }
    @Test public void manualReminderIsIndependentOfNextDayKeyAndValidatesInput()throws Exception {
        run(PROCESS,null,200);int before=keys().size();
        assertEquals(2,run(REMIND,ids(bothMissing),200).get("created").asInt());assertEquals(before+2,keys().size());
        run(REMIND,"{}",400);run(REMIND,"{\"matchRequestIds\":[]}",400);run(REMIND,"not-json",400);
        String[] many=new String[101];Arrays.fill(many,bothMissing);run(REMIND,ids(many),400);
        mvc.perform(post(REMIND).with(authentication(member("nd-c","Synthetic",MemberRole.CAREGIVER))).with(csrf()).contentType("application/json").content(ids(bothMissing))).andExpect(status().isForbidden());
        mvc.perform(post(REMIND).with(csrf()).contentType("application/json").content(ids(bothMissing))).andExpect(status().isUnauthorized());
    }
}
