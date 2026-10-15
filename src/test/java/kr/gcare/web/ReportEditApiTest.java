package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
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

/** ICARE-31 / ICARE-32: owner edits of activity reports and satisfaction reviews (interim policy, docs/policy-consultation.md section 7). */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class ReportEditApiTest {
    private static final long DAY=86400000L;
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication caregiver=member("edit-caregiver","Synthetic",MemberRole.CAREGIVER);
    private final Authentication user=member("edit-user","Synthetic",MemberRole.USER);
    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        for(String audience:Arrays.asList("CAREGIVER","USER")) {
            jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
                "edit-"+audience,1,"Synthetic","Synthetic",true,audience,true,new Timestamp(0));
        }
        consents.changeOwn(caregiver,"edit-CAREGIVER",1,ConsentState.AGREED,-1L);consents.changeOwn(user,"edit-USER",1,ConsentState.AGREED,-1L);
    }
    private String source() {
        String demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();long end=2000;
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,"edit-user",UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,"edit-user",1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"edit-user",demand,snapshot,"edit-caregiver","CONFIRMED",end-1000,end,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_match_confirmed_schedule (match_request_id,caregiver_id,care_start_at,care_end_at) values(?,?,?,?)",id,"edit-caregiver",end-1000,end);
        return id;
    }
    private String activityPath(String id){return "/api/caregiver/match-requests/"+id+"/activity-report";}
    private String reviewPath(String id){return "/api/user/match-requests/"+id+"/satisfaction-review";}
    private JsonNode send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,Authentication actor,String body,int expected)throws Exception {
        MvcResult result=mvc.perform(builder.with(authentication(actor)).with(csrf()).contentType("application/json").content(body)).andReturn();
        assertEquals(result.getResponse().getContentAsString(),expected,result.getResponse().getStatus());
        assertTrue(result.getResponse().getHeader("Cache-Control").contains("no-store"));
        return json.readTree(result.getResponse().getContentAsString());
    }
    private JsonNode fetch(String path,Authentication actor)throws Exception {
        MvcResult result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).with(authentication(actor))).andReturn();assertEquals(200,result.getResponse().getStatus());return json.readTree(result.getResponse().getContentAsString());
    }
    private void age(String table,String id,long days){jdbc.update("update "+table+" set created_at=? where match_request_id=?",new Timestamp(System.currentTimeMillis()-days*DAY),id);}
    private void claim(String id) {
        String claim=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_voucher_claim(claim_id,member_id,request_key,request_fingerprint,status,submitted_at,category_code,eligible_checked_on,account_version_id,total_amount,item_count) values(?,?,?,?,?,current_timestamp,?,current_date,?,?,?)",
            claim,"edit-user",UUID.randomUUID().toString(),"f","SUBMITTED","support-a","v",1L,1);
        jdbc.update("insert into gcare_voucher_claim_usage_lock(match_request_id,claim_id,locked_at) values(?,?,current_timestamp)",id,claim);
    }

    @Test public void activityReportCanBeEditedByOwnerAndKeepsHistory()throws Exception {
        String id=source();long before=System.currentTimeMillis();
        JsonNode created=send(post(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\"}",201);
        assertEquals(1,created.get("revision").asInt());assertTrue(created.get("editable").asBoolean());
        assertTrue(created.get("editableUntil").asLong()>=before+7*DAY-1000);assertTrue(created.get("editableUntil").asLong()<=System.currentTimeMillis()+7*DAY);
        JsonNode edited=send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"INACTIVE\",\"inactiveReasonCode\":\"USER_NO_SHOW\",\"expectedRevision\":1}",200);
        assertEquals(2,edited.get("revision").asInt());assertEquals("INACTIVE",edited.get("activityFlag").asText());assertEquals("USER_NO_SHOW",edited.get("inactiveReasonCode").asText());
        assertEquals(created.get("reportedAt"),edited.get("reportedAt"));assertEquals(created.get("editableUntil"),edited.get("editableUntil"));assertTrue(edited.get("editable").asBoolean());
        assertEquals(edited,fetch(activityPath(id),caregiver));
        Map<String,Object> history=jdbc.queryForMap("select revision_no,activity_flag,inactive_reason_code,editor_member_id from gcare_activity_report_revision where match_request_id=?",id);
        assertEquals(1,((Number)history.get("revision_no")).intValue());assertEquals("ACTIVE",history.get("activity_flag"));assertNull(history.get("inactive_reason_code"));assertEquals("edit-caregiver",history.get("editor_member_id"));
        JsonNode third=send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":2}",200);assertEquals(3,third.get("revision").asInt());
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_activity_report_revision",Integer.class).intValue());
    }
    @Test public void activityEditRejectsStaleClosedLockedForeignAndInvalid()throws Exception {
        String id=source();send(post(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\"}",201);
        assertEquals("REPORT_REVISION_STALE",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":5}",409).get("code").asText());
        assertEquals("INVALID_ACTIVITY_REPORT_INPUT",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\"}",400).get("code").asText());
        assertEquals("INACTIVE_REASON_REQUIRED",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"INACTIVE\",\"expectedRevision\":1}",400).get("code").asText());
        send(put(activityPath(id)),user,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}",403);
        Authentication other=member("other-caregiver","Synthetic",MemberRole.CAREGIVER);consents.changeOwn(other,"edit-CAREGIVER",1,ConsentState.AGREED,-1L);
        send(put(activityPath(id)),other,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}",404);
        mvc.perform(put(activityPath(id)).with(authentication(caregiver)).contentType("application/json").content("{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_activity_report_revision",Integer.class).intValue());
        age("gcare_activity_report",id,8);
        assertEquals("REPORT_EDIT_CLOSED",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}",409).get("code").asText());
        JsonNode view=fetch(activityPath(id),caregiver);assertFalse(view.get("editable").asBoolean());assertTrue(view.get("editableUntil").asLong()<System.currentTimeMillis());
        age("gcare_activity_report",id,1);claim(id);
        assertEquals("REPORT_EDIT_LOCKED",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}",409).get("code").asText());
        assertFalse(fetch(activityPath(id),caregiver).get("editable").asBoolean());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_activity_report_revision",Integer.class).intValue());
    }
    @Test public void missingActivityReportCannotBeEdited()throws Exception {
        String id=source();assertEquals("ACTIVITY_REPORT_NOT_FOUND",send(put(activityPath(id)),caregiver,"{\"activityFlag\":\"ACTIVE\",\"expectedRevision\":1}",404).get("code").asText());
    }

    @Test public void satisfactionReviewCanBeEditedAndPreviousEncryptedTextIsKept()throws Exception {
        String id=source();String first="처음 후기 SYNTHETIC-FIRST",second="수정 후기 SYNTHETIC-SECOND";
        JsonNode created=send(post(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":3,\"reviewText\":\""+first+"\"}",201);
        assertEquals(1,created.get("revision").asInt());assertTrue(created.get("editable").asBoolean());assertTrue(created.get("editableUntil").asLong()>System.currentTimeMillis()+6*DAY);
        byte[] firstCipher=jdbc.queryForObject("select review_text_enc from gcare_satisfaction_review where match_request_id=?",byte[].class,id);
        JsonNode edited=send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":5,\"reviewText\":\""+second+"\",\"expectedRevision\":1}",200);
        assertEquals(2,edited.get("revision").asInt());assertEquals(5,edited.get("score").asInt());assertEquals(second,edited.get("reviewText").asText());assertEquals(created.get("reviewedAt"),edited.get("reviewedAt"));
        assertEquals(edited,fetch(reviewPath(id),user));
        Map<String,Object> history=jdbc.queryForMap("select revision_no,usage_flag,score,review_text_enc,editor_member_id from gcare_satisfaction_review_revision where match_request_id=?",id);
        assertEquals(1,((Number)history.get("revision_no")).intValue());assertEquals(3,((Number)history.get("score")).intValue());assertEquals("edit-user",history.get("editor_member_id"));
        assertArrayEquals(firstCipher,(byte[])history.get("review_text_enc"));
        assertFalse(new String((byte[])history.get("review_text_enc"),java.nio.charset.StandardCharsets.UTF_8).contains("SYNTHETIC-FIRST"));
        byte[] current=jdbc.queryForObject("select review_text_enc from gcare_satisfaction_review where match_request_id=?",byte[].class,id);
        assertFalse(Arrays.equals(firstCipher,current));assertFalse(new String(current,java.nio.charset.StandardCharsets.UTF_8).contains("SYNTHETIC-SECOND"));
        JsonNode unused=send(put(reviewPath(id)),user,"{\"usageFlag\":\"UNUSED\",\"unusedReasonCode\":\"MUTUAL_CANCEL\",\"expectedRevision\":2}",200);
        assertEquals("UNUSED",unused.get("usageFlag").asText());assertTrue(unused.get("score").isNull());assertTrue(unused.get("reviewText").isNull());assertEquals(3,unused.get("revision").asInt());
    }
    @Test public void satisfactionEditRejectsStaleClosedLockedForeignAndInvalid()throws Exception {
        String id=source();send(post(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":4}",201);
        assertEquals("REPORT_REVISION_STALE",send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":4,\"expectedRevision\":0}",409).get("code").asText());
        assertEquals("INVALID_SATISFACTION_REVIEW_INPUT",send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":4}",400).get("code").asText());
        assertEquals("INVALID_SCORE",send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":9,\"expectedRevision\":1}",400).get("code").asText());
        send(put(reviewPath(id)),caregiver,"{\"usageFlag\":\"USED\",\"score\":4,\"expectedRevision\":1}",403);
        Authentication other=member("other-user","Synthetic",MemberRole.USER);consents.changeOwn(other,"edit-USER",1,ConsentState.AGREED,-1L);
        send(put(reviewPath(id)),other,"{\"usageFlag\":\"USED\",\"score\":4,\"expectedRevision\":1}",404);
        age("gcare_satisfaction_review",id,8);
        assertEquals("REPORT_EDIT_CLOSED",send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":4,\"expectedRevision\":1}",409).get("code").asText());
        assertFalse(fetch(reviewPath(id),user).get("editable").asBoolean());
        age("gcare_satisfaction_review",id,1);claim(id);
        assertEquals("REPORT_EDIT_LOCKED",send(put(reviewPath(id)),user,"{\"usageFlag\":\"USED\",\"score\":4,\"expectedRevision\":1}",409).get("code").asText());
        assertFalse(fetch(reviewPath(id),user).get("editable").asBoolean());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_satisfaction_review_revision",Integer.class).intValue());
    }
}
