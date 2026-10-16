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
public class MatchRequestApiTest {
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
        policy.put("gcare.child.required-fields","NONE");policy.put("gcare.consent.sensitive-item-code","sensitive");policy.put("gcare.consent.address-item-code","sensitive");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("match-test-policy",policy));
        caregivers=new ApprovedCaregiverFixture(context,jdbc);caregivers.clearData();
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @After public void cleanup() {
        if(jdbc==null)return;
        for(String table:Arrays.asList("gcare_work_note","gcare_notification_attempt","gcare_notification_dispatch","gcare_notification_event","gcare_match_confirmed_schedule","gcare_match_event","gcare_match_request_child","gcare_match_request","gcare_demand_child_snapshot","gcare_care_demand_snapshot","gcare_demand_child","gcare_care_demand","gcare_child"))
            if(!jdbc.queryForList("select table_name from information_schema.tables where table_name=?",table.toUpperCase(Locale.ROOT)).isEmpty())jdbc.update("delete from "+table);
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
        if(eligibleTarget(actor,caregiver))caregivers.approve(caregiver);return rawRequest(actor,snapshot,caregiver,expected);
    }
    private boolean eligibleTarget(Authentication actor,String caregiver) {
        return caregiver!=null&&caregiver.matches("[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}")&&!caregiver.equals(((kr.gcare.security.MemberPrincipal)actor.getPrincipal()).getMemberId());
    }
    private MvcResult rawRequest(Authentication actor,String snapshot,String caregiver,int expected) throws Exception {
        Map<String,Object> body=new LinkedHashMap<>();body.put("demandSnapshotId",snapshot);body.put("caregiverId",caregiver);
        return mvc.perform(post("/api/match-requests").with(authentication(actor)).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().is(expected)).andReturn();
    }
    private String create(String snapshot,String caregiver) throws Exception {
        return json.readTree(request(user,snapshot,caregiver,201).getResponse().getContentAsString()).get("matchRequestId").asText();
    }
    private void code(MvcResult result,String expected)throws Exception {JsonNode code=json.readTree(result.getResponse().getContentAsString()).get("code");assertNotNull("error code",code);assertEquals(expected,code.asText());}
    @Test public void threeSucceedFourthRejectedAndReturnsRemainingSlots() throws Exception {
        String snapshot=snapshot(child());
        for(int i=1;i<=3;i++) {JsonNode view=json.readTree(request(user,snapshot,"caregiver-"+i,201).getResponse().getContentAsString());
            assertEquals(3,view.get("max").asInt());assertEquals(i,view.get("activeCount").asInt());assertEquals(3-i,view.get("remainingSlots").asInt());}
        code(request(user,snapshot,"caregiver-4",409),"MATCH_LIMIT_REACHED");
        assertEquals(3,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
        assertEquals(3,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
    }
    @Test public void partialChildOverlapCannotBypassLimitAndIsAtomic() throws Exception {
        String a=child(),b=child(),c=child();String ab=snapshot(a,b),bc=snapshot(b,c);
        for(int i=0;i<3;i++)create(ab,"caregiver-"+i);
        code(request(user,bc,"caregiver-new",409),"MATCH_LIMIT_REACHED");
        create(snapshot(c),"caregiver-new");
        assertEquals(4,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
    }
    @Test public void duplicateAcrossSnapshotsRejectedAndCancellationFreesSlot() throws Exception {
        String a=child(),first=snapshot(a),second=snapshot(a);String id=create(first,"caregiver-a");
        code(request(user,second,"caregiver-a",409),"DUPLICATE_MATCH_REQUEST");
        create(first,"caregiver-b");create(first,"caregiver-c");
        jdbc.update("update gcare_match_request set status='CANCELLED' where match_request_id=?",id);
        create(second,"caregiver-a");
        assertEquals(4,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
    }
    @Test public void approvedCountsConfirmedBlocksAndDifferentScheduleAllowed() throws Exception {
        String a=child(),snapshot=snapshot(a);String id=create(snapshot,"caregiver-a");
        jdbc.update("update gcare_match_request set status='APPROVED' where match_request_id=?",id);
        create(snapshot,"caregiver-b");create(snapshot,"caregiver-c");
        code(request(user,snapshot,"caregiver-d",409),"MATCH_LIMIT_REACHED");
        jdbc.update("update gcare_match_request set status='CONFIRMED' where match_request_id=?",id);
        code(request(user,snapshot,"caregiver-d",409),"MATCH_ALREADY_CONFIRMED");
        create(snapshotAt(1001,2001,a),"caregiver-d");
    }
    @Test public void currentDemandChangesDoNotChangeSnapshotQuota() throws Exception {
        String a=child(),b=child(),snapshot=snapshot(a);for(int i=0;i<3;i++)create(snapshot,"caregiver-"+i);
        jdbc.update("update gcare_care_demand set care_start_at=?,care_end_at=?",new Timestamp(3000),new Timestamp(4000));
        jdbc.update("delete from gcare_demand_child");
        code(request(user,snapshot(a,b),"caregiver-next",409),"MATCH_LIMIT_REACHED");
    }
    private void account(String login,String memberId,String name,String role) {
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            login,memberId,name,"x",true,new Timestamp(1000),new Timestamp(1000));
        jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)",login,role);
    }
    @Test public void listsShowMaskedNamesInsteadOfMemberIds() throws Exception {
        account("lbl-user","match-owner","박민수","USER");account("lbl-cg","label-cg-a","김철수","CAREGIVER");
        String snapshot=snapshot(child());create(snapshot,"label-cg-a");create(snapshot,"label-cg-b");
        try {
            String own=mvc.perform(get("/api/match-requests").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            List<String> labels=new ArrayList<>();for(JsonNode item:json.readTree(own).get("items"))labels.add(item.get("displayLabel").asText());
            assertTrue(labels.toString(),labels.contains("김○○ 돌보미"));
            for(String label:labels)assertTrue(label,label.equals("김○○ 돌보미")||label.matches("돌보미 \\d+"));
            assertFalse(own.contains("김철수"));
            JsonNode inbox=received(caregiver("label-cg-a"),0,20);
            assertEquals("박○○ 이용자",inbox.get("items").get(0).get("displayLabel").asText());
            assertFalse(inbox.toString().contains("박민수"));assertFalse(inbox.toString().contains("match-owner"));
            assertEquals("박○○ 이용자",received(caregiver("label-cg-b"),0,20).get("items").get(0).get("displayLabel").asText());
            jdbc.update("delete from gcare_local_account_role");jdbc.update("delete from gcare_local_account");
            assertEquals("이용자 1",received(caregiver("label-cg-b"),0,20).get("items").get(0).get("displayLabel").asText());
        } finally {jdbc.update("delete from gcare_local_account_role");jdbc.update("delete from gcare_local_account");}
    }
    @Test public void ownListIsPagedAndDoesNotExposePayloads() throws Exception {
        String snapshot=snapshot(child());create(snapshot,"caregiver-a");create(snapshot,"caregiver-b");
        MvcResult r=mvc.perform(get("/api/match-requests").param("size","1").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        JsonNode view=json.readTree(r.getResponse().getContentAsString());assertEquals(2,view.get("total").asInt());assertEquals(1,view.get("items").size());
        assertFalse(r.getResponse().getContentAsString().contains("Payload"));assertFalse(r.getResponse().getContentAsString().contains("address"));
        Authentication other=member("other-match-user","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        r=mvc.perform(get("/api/match-requests").with(authentication(other))).andExpect(status().isOk()).andReturn();
        assertEquals(0,json.readTree(r.getResponse().getContentAsString()).get("total").asInt());
        for(String[] bounds:new String[][]{{"page","-1"},{"page","1000001"},{"size","0"},{"size","101"},{"page","x"}})
            mvc.perform(get("/api/match-requests").with(authentication(user)).param(bounds[0],bounds[1])).andExpect(status().isBadRequest());
    }
    private JsonNode listed(String requestId,int size) throws Exception {
        MvcResult result=mvc.perform(get("/api/match-requests").param("size",String.valueOf(size)).with(authentication(user)))
            .andExpect(status().isOk()).andReturn();
        for(JsonNode item:json.readTree(result.getResponse().getContentAsString()).get("items"))
            if(requestId.equals(item.get("matchRequestId").asText()))return item;
        throw new AssertionError("request absent from page");
    }
    private void slots(JsonNode item,int active,int remaining) {
        assertNotNull("activeCount",item.get("activeCount"));assertNotNull("remainingSlots",item.get("remainingSlots"));
        assertEquals(active,item.get("activeCount").asInt());assertEquals(remaining,item.get("remainingSlots").asInt());assertEquals(3,item.get("max").asInt());
    }
    @Test public void listSlotsAggregateAcrossSnapshotsPartialChildrenAndOutsidePage() throws Exception {
        String a=child(),b=child(),c=child();String ab=snapshot(a,b),bc=snapshot(b,c);
        String first=create(ab,"caregiver-a");slots(listed(first,100),1,2);
        String second=create(bc,"caregiver-b");slots(listed(first,100),2,1);
        String third=create(snapshot(b),"caregiver-c");slots(listed(first,100),3,0);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(0),first);
        slots(listed(third,1),3,0);
        jdbc.update("update gcare_match_request set status='APPROVED' where match_request_id=?",second);
        jdbc.update("update gcare_match_request set status='CANCELLED' where match_request_id=?",third);
        slots(listed(first,100),2,1);slots(listed(third,100),2,1);
        String different=create(snapshotAt(1001,2001,b),"caregiver-a");slots(listed(different,100),1,2);
        String separate=create(snapshot(c),"caregiver-d");slots(listed(separate,100),2,1);
        jdbc.update("update gcare_care_demand set care_start_at=?,care_end_at=?",new Timestamp(3000),new Timestamp(4000));
        jdbc.update("delete from gcare_demand_child");slots(listed(first,100),2,1);
    }
    @Test public void listSlotsRefreshAfterAllCancelledAndConfirmedBlocksRemaining() throws Exception {
        String a=child(),snapshot=snapshot(a);String first=create(snapshot,"caregiver-a"),second=create(snapshot,"caregiver-b");
        jdbc.update("update gcare_match_request set status='CANCELLED'");slots(listed(first,100),0,3);
        jdbc.update("update gcare_match_request set status='REQUESTED' where match_request_id=?",first);
        jdbc.update("update gcare_match_request set status='CONFIRMED' where match_request_id=?",second);
        slots(listed(first,100),1,0);slots(listed(second,100),1,0);
    }
    @Test public void deniesAnonymousNonUserForeignSnapshotSelfInvalidInputAndMissingConsent() throws Exception {
        String snapshot=snapshot(child());
        mvc.perform(get("/api/match-requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/match-requests").with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isUnauthorized());
        for(MemberRole role:Arrays.asList(MemberRole.CAREGIVER,MemberRole.ADMIN)) {
            Authentication actor=member("match-owner","Test",role);
            mvc.perform(get("/api/match-requests").with(authentication(actor))).andExpect(status().isForbidden());
            code(request(actor,snapshot,"caregiver-a",403),"ACCESS_DENIED");
        }
        Authentication other=member("other-match-user","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        code(request(other,snapshot,"caregiver-a",404),"DEMAND_SNAPSHOT_NOT_FOUND");
        request(user,snapshot,"match-owner",400);request(user,snapshot," ",400);request(user,"bad-id","caregiver-a",400);
        mvc.perform(post("/api/match-requests").with(authentication(user)).contentType("application/json").content("{}" )).andExpect(status().isForbidden());
        mvc.perform(post("/api/match-requests").with(authentication(user)).with(csrf()).contentType("application/json").content("{\"memberId\":\"other\"}" )).andExpect(status().isBadRequest());
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        request(user,snapshot,"caregiver-a",403);mvc.perform(get("/api/match-requests").with(authentication(user))).andExpect(status().isForbidden());
    }
    @Test public void failedEventInsertRollsBackRequestAndLinks() throws Exception {
        String snapshot=snapshot(child());
        jdbc.execute("alter table gcare_match_event add constraint test_match_event_failure check (to_status <> 'REQUESTED')");
        try {request(user,snapshot,"caregiver-a",409);
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_request_child",Integer.class).intValue());
        }finally{jdbc.execute("alter table gcare_match_event drop constraint test_match_event_failure");}
    }
    @Test public void malformedSnapshotFailsClosedAndArchivedSourceRetainsQuota() throws Exception {
        String a=child(),snapshot=snapshot(a);create(snapshot,"caregiver-a");
        jdbc.update("update gcare_care_demand set archived_at=?",new Timestamp(5000));
        jdbc.update("update gcare_child set archived_at=?",new Timestamp(5000));
        create(snapshot,"caregiver-b");create(snapshot,"caregiver-c");
        code(request(user,snapshot,"caregiver-d",409),"MATCH_LIMIT_REACHED");
        jdbc.update("update gcare_care_demand_snapshot set condition_payload='{}' where demand_snapshot_id=?",snapshot);
        code(request(user,snapshot,"caregiver-d",503),"MATCH_SNAPSHOT_UNAVAILABLE");
    }
    @Test public void unsupportedAcceptDoesNotWriteAndUnknownSnapshotIsNotFound() throws Exception {
        String snapshot=snapshot(child());
        mvc.perform(post("/api/match-requests").with(authentication(user)).with(csrf()).accept("application/xml")
            .contentType("application/json").content("{\"demandSnapshotId\":\""+snapshot+"\",\"caregiverId\":\"caregiver-a\"}"))
            .andExpect(status().isNotAcceptable());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
        request(user,UUID.randomUUID().toString(),"caregiver-a",404);
    }
    private void notEligible(String snapshot,String caregiver) throws Exception {
        code(rawRequest(user,snapshot,caregiver,409),"MATCH_CAREGIVER_NOT_ELIGIBLE");
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_request where caregiver_id=?",Integer.class,caregiver).intValue());
    }
    @Test public void requestRejectsUnknownUnreviewedRejectedSupplementAndExpiredCaregivers() throws Exception {
        String snapshot=snapshot(child());java.time.LocalDate today=java.time.LocalDate.now();
        notEligible(snapshot,"unknown-caregiver");
        caregivers.resubmit("unreviewed-caregiver");notEligible(snapshot,"unreviewed-caregiver");
        caregivers.approve("rejected-caregiver");caregivers.decide("rejected-caregiver","REJECT",null,null);notEligible(snapshot,"rejected-caregiver");
        caregivers.decide("supplement-caregiver","SUPPLEMENT",null,null);notEligible(snapshot,"supplement-caregiver");
        caregivers.decide("expired-caregiver","APPROVE","2000-01-01",today.minusDays(1).toString());notEligible(snapshot,"expired-caregiver");
        caregivers.decide("future-caregiver","APPROVE",today.plusDays(1).toString(),"2999-12-31");notEligible(snapshot,"future-caregiver");
        caregivers.approve("partial-caregiver");caregivers.decide("partial-caregiver","match-extra","REJECT",null,null);notEligible(snapshot,"partial-caregiver");
        caregivers.decide("today-caregiver","APPROVE",today.toString(),today.toString());
        rawRequest(user,snapshot,"today-caregiver",201);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
    }
    @Test public void reviewedApprovalStaysEffectiveWhileNewerSubmissionAwaitsReview() throws Exception {
        String snapshot=snapshot(child());caregivers.approve("resubmitting-caregiver");caregivers.resubmit("resubmitting-caregiver");
        rawRequest(user,snapshot,"resubmitting-caregiver",201);
        caregivers.decide("resubmitting-caregiver","REJECT",null,null);
        code(rawRequest(user,snapshot(child()),"resubmitting-caregiver",409),"MATCH_CAREGIVER_NOT_ELIGIBLE");
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
    }
    private MvcResult cancel(Authentication actor,String id,int expected) throws Exception {
        return mvc.perform(post("/api/match-requests/"+id+"/cancel").with(authentication(actor)).with(csrf()))
            .andExpect(status().is(expected)).andReturn();
    }
    @Test public void cancelRequestedAppendsEventRecalculatesSlotsAndAllowsSameCaregiverAgain() throws Exception {
        String a=child(),b=child(),snapshot=snapshot(a,b);String id=create(snapshot,"caregiver-a");
        create(snapshot(a),"caregiver-b");create(snapshot(b),"caregiver-c");create(snapshot,"caregiver-d");
        jdbc.update("delete from gcare_demand_child");
        jdbc.update("update gcare_care_demand set care_start_at=?,care_end_at=?",new Timestamp(3000),new Timestamp(4000));
        MvcResult response=cancel(user,id,200);JsonNode view=json.readTree(response.getResponse().getContentAsString());
        assertEquals("CANCELLED",view.get("status").asText());assertEquals(id,view.get("matchRequestId").asText());
        assertEquals(snapshot,view.get("demandSnapshotId").asText());assertEquals("caregiver-a",view.get("caregiverId").asText());
        assertEquals(1000L,view.get("careStartAt").asLong());slots(view,2,1);
        assertEquals("no-store",response.getResponse().getHeader("Cache-Control"));
        assertFalse(response.getResponse().getContentAsString().contains("Payload"));assertFalse(response.getResponse().getContentAsString().contains("address"));
        Map<String,Object> event=jdbc.queryForMap("select from_status,to_status,actor_member_id,actor_role from gcare_match_event where match_request_id=? and to_status='CANCELLED'",id);
        assertEquals("REQUESTED",event.get("FROM_STATUS"));assertEquals("CANCELLED",event.get("TO_STATUS"));
        assertEquals("match-owner",event.get("ACTOR_MEMBER_ID"));assertEquals("USER",event.get("ACTOR_ROLE"));
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
        create(snapshot,"caregiver-a");slots(listed(id,100),3,0);
        code(cancel(user,id,409),"MATCH_NOT_CANCELLABLE");
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
    }
    @Test public void cancellationOnlyAllowsRequested() throws Exception {
        for(String state:Arrays.asList("APPROVED","CONFIRMED","CANCELLED")) {
            String id=create(snapshot(child()),"caregiver-"+state.toLowerCase(Locale.ROOT));
            jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);
            code(cancel(user,id,409),"MATCH_NOT_CANCELLABLE");
            assertEquals(state,jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
        }
    }
    @Test public void cancellationEnforcesOwnerRoleCsrfAndRequiredConsent() throws Exception {
        String id=create(snapshot(child()),"caregiver-a"),path="/api/match-requests/"+id+"/cancel";
        mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(authentication(user))).andExpect(status().isForbidden());
        for(MemberRole role:Arrays.asList(MemberRole.CAREGIVER,MemberRole.ADMIN))
            code(cancel(member("match-owner","Test",role),id,403),"ACCESS_DENIED");
        Authentication other=member("other-match-user","Test",MemberRole.USER);
        code(cancel(other,id,404),"MATCH_REQUEST_NOT_FOUND");code(cancel(other,UUID.randomUUID().toString(),404),"MATCH_REQUEST_NOT_FOUND");
        code(cancel(user,UUID.randomUUID().toString(),404),"MATCH_REQUEST_NOT_FOUND");cancel(user,"bad-id",400);
        mvc.perform(post(path).with(authentication(user)).with(csrf()).accept("application/xml")).andExpect(status().isNotAcceptable());
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);cancel(user,id,403);
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
    }
    @Test public void failedCancelEventInsertRollsBackStatusAndUpdatedAt() throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Timestamp before=jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id);
        jdbc.execute("alter table gcare_match_event add constraint test_match_cancel_failure check (to_status <> 'CANCELLED')");
        try {cancel(user,id,409);assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
            assertEquals(before,jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
        }finally{jdbc.execute("alter table gcare_match_event drop constraint test_match_cancel_failure");}
    }
    @Test public void concurrentCancellationCreatesOneEventAndOneConflict() throws Exception {
        String id=create(snapshot(child()),"caregiver-a");ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();
            for(int i=0;i<2;i++)calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post("/api/match-requests/"+id+"/cancel").with(authentication(user)).with(csrf())).andReturn().getResponse().getStatus();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<Integer> call:calls)statuses.add(call.get(20,TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=? and to_status='CANCELLED'",Integer.class,id).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    private Authentication caregiver(String id) {
        Authentication actor=member(id,"Synthetic",MemberRole.CAREGIVER);
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.AGREED,-1L);return actor;
    }
    private MvcResult decide(Authentication actor,String id,String action,int expected)throws Exception {
        return mvc.perform(post("/api/caregiver/match-requests/"+id+"/"+action).with(authentication(actor)).with(csrf()))
            .andExpect(status().is(expected)).andReturn();
    }
    @Test public void caregiverApprovesOwnRequestAndAppendsSafeActorEvent() throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a");
        MvcResult response=decide(actor,id,"approve",200);JsonNode view=json.readTree(response.getResponse().getContentAsString());
        assertEquals("APPROVED",view.get("status").asText());slots(view,1,2);assertTrue(view.get("cancelCause").isNull());
        assertEquals("no-store",response.getResponse().getHeader("Cache-Control"));
        for(String secret:Arrays.asList("phone","contact","address","Payload","memberId"))assertFalse(response.getResponse().getContentAsString().contains(secret));
        Map<String,Object> event=jdbc.queryForMap("select from_status,actor_member_id,actor_role from gcare_match_event where match_request_id=? and to_status='APPROVED'",id);
        assertEquals("REQUESTED",event.get("FROM_STATUS"));assertEquals("caregiver-a",event.get("ACTOR_MEMBER_ID"));assertEquals("CAREGIVER",event.get("ACTOR_ROLE"));
        assertEquals("APPROVED",listed(id,100).get("status").asText());
    }
    @Test public void caregiverDeclinesWithCauseFreesSlotAndAllowsRerequest() throws Exception {
        String snapshot=snapshot(child());String id=create(snapshot,"caregiver-a");create(snapshot,"caregiver-b");create(snapshot,"caregiver-c");
        MvcResult response=decide(caregiver("caregiver-a"),id,"decline",200);JsonNode view=json.readTree(response.getResponse().getContentAsString());
        assertEquals("CANCELLED",view.get("status").asText());assertEquals("CAREGIVER_DECLINED",view.get("cancelCause").asText());slots(view,2,1);
        assertEquals("CAREGIVER_DECLINED",jdbc.queryForObject("select cancel_cause from gcare_match_request where match_request_id=?",String.class,id));
        assertEquals("CAREGIVER",jdbc.queryForObject("select actor_role from gcare_match_event where match_request_id=? and to_status='CANCELLED'",String.class,id));
        create(snapshot,"caregiver-a");slots(listed(id,100),3,0);
    }
    @Test public void caregiverDecisionRejectsForeignMissingRoleCsrfConsentAndProcessedStates() throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a"),other=caregiver("caregiver-other");
        for(String action:Arrays.asList("approve","decline")) {
            String path="/api/caregiver/match-requests/"+id+"/"+action;
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(post(path).with(authentication(actor))).andExpect(status().isForbidden());
            for(MemberRole role:Arrays.asList(MemberRole.USER,MemberRole.ADMIN))
                code(decide(member("caregiver-a","Synthetic",role),id,action,403),"ACCESS_DENIED");
            code(decide(other,id,action,404),"MATCH_REQUEST_NOT_FOUND");code(decide(actor,UUID.randomUUID().toString(),action,404),"MATCH_REQUEST_NOT_FOUND");
            decide(actor,"bad-id",action,400);
            mvc.perform(post(path).with(authentication(actor)).with(csrf()).accept("application/xml")).andExpect(status().isNotAcceptable());
            for(String state:Arrays.asList("APPROVED","CONFIRMED","CANCELLED")) {
                jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);
                code(decide(actor,id,action,409),action.equals("approve")?"MATCH_NOT_APPROVABLE":"MATCH_NOT_DECLINABLE");
            }
            jdbc.update("update gcare_match_request set status='REQUESTED' where match_request_id=?",id);
        }
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.WITHDRAWN,0L);
        decide(actor,id,"approve",403);decide(actor,id,"decline",403);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=?",Integer.class,id).intValue());
    }
    @Test public void approvalBlocksOverlappingConfirmedScheduleButAllowsApprovedAndAdjacent() throws Exception {
        Authentication actor=caregiver("caregiver-a");String first=create(snapshot(child()),"caregiver-a"),second=create(snapshot(child()),"caregiver-a");
        String exact=create(snapshot(child()),"caregiver-a"),overlap=create(snapshotAt(1001,2001,child()),"caregiver-a"),
            adjacent=create(snapshotAt(2000,3000,child()),"caregiver-a");
        decide(actor,first,"approve",200);decide(actor,second,"approve",200);
        jdbc.update("update gcare_match_request set status='CONFIRMED' where match_request_id=?",first);
        code(decide(actor,exact,"approve",409),"MATCH_SCHEDULE_CONFLICT");
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,exact));
        code(decide(actor,overlap,"approve",409),"MATCH_SCHEDULE_CONFLICT");
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,overlap));
        decide(actor,adjacent,"approve",200);decide(actor,exact,"decline",200);
    }
    @Test public void requestCreationRejectsCaregiverWithOverlappingConfirmedSchedule() throws Exception {
        Authentication actor=caregiver("caregiver-a");String first=create(snapshot(child()),"caregiver-a");
        confirmMatch(user,first,false,200);confirmMatch(actor,first,true,200);
        code(request(user,snapshotAt(1500,2500,child()),"caregiver-a",409),"MATCH_SCHEDULE_CONFLICT");
        create(snapshotAt(1500,2500,child()),"caregiver-b");create(snapshotAt(2000,3000,child()),"caregiver-a");
        assertEquals(3,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
    }
    @Test public void failedCaregiverEventInsertRollsBackStatusCauseAndTimestamp() throws Exception {
        Authentication actor=caregiver("caregiver-a");
        for(String action:Arrays.asList("approve","decline")) {
            String id=create(snapshot(child()),"caregiver-a");Timestamp before=jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id);
            jdbc.execute("alter table gcare_match_event add constraint test_caregiver_event_failure check (actor_role <> 'CAREGIVER')");
            try {decide(actor,id,action,409);assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
                assertNull(jdbc.queryForObject("select cancel_cause from gcare_match_request where match_request_id=?",String.class,id));
                assertEquals(before,jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
            }finally{jdbc.execute("alter table gcare_match_event drop constraint test_caregiver_event_failure");}
        }
    }
    @Test public void concurrentApproveAndDeclineHaveOneTransitionAndOneConflict() throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a");ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();
            for(String action:Arrays.asList("approve","decline"))calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post("/api/caregiver/match-requests/"+id+"/"+action).with(authentication(actor)).with(csrf())).andReturn().getResponse().getStatus();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<Integer> call:calls)statuses.add(call.get(20,TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=? and actor_role='CAREGIVER'",Integer.class,id).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    private JsonNode received(Authentication actor,int page,int size)throws Exception {
        MvcResult result=mvc.perform(get("/api/caregiver/match-requests").with(authentication(actor)).with(csrf().asHeader())
            .param("page",String.valueOf(page)).param("size",String.valueOf(size)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
    @Test public void caregiverListPagesOwnRequestsAcrossUsersWithGlobalSlotsAndSafeFields()throws Exception {
        Authentication actor=caregiver("caregiver-a"),secondUser=member("second-demand-owner","Synthetic",MemberRole.USER);
        consents.changeOwn(secondUser,"terms",1,ConsentState.AGREED,-1L);
        String firstSnapshot=snapshot(child()),first=create(firstSnapshot,"caregiver-a");create(firstSnapshot,"caregiver-peer-b");
        String secondSnapshot=snapshotFor(secondUser,1000,2000,child(secondUser));
        String second=json.readTree(request(secondUser,secondSnapshot,"caregiver-a",201).getResponse().getContentAsString()).get("matchRequestId").asText();
        request(secondUser,secondSnapshot,"caregiver-peer-c",201);request(secondUser,secondSnapshot,"caregiver-peer-d",201);
        create(snapshot(child()),"caregiver-other");
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(1000),first);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(2000),second);
        JsonNode page=received(actor,0,1);assertEquals(2,page.get("total").asInt());assertEquals(1,page.get("items").size());
        JsonNode item=page.get("items").get(0);assertEquals(second,item.get("matchRequestId").asText());slots(item,3,0);
        Set<String> fields=new HashSet<>();item.fieldNames().forEachRemaining(fields::add);
        assertEquals(new HashSet<>(Arrays.asList("matchRequestId","demandSnapshotId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause","userConfirmed","caregiverConfirmed","confirmDeadlineAt","displayLabel","max","activeCount","remainingSlots","reportRegistered")),fields);
        assertFalse(item.get("reportRegistered").asBoolean());
        item=received(actor,1,1).get("items").get(0);assertEquals(first,item.get("matchRequestId").asText());slots(item,2,1);
        assertEquals(0,received(actor,2,1).get("items").size());assertEquals(0,received(caregiver("caregiver-empty"),0,20).get("total").asInt());
        decide(actor,second,"decline",200);item=received(actor,0,1).get("items").get(0);
        assertEquals("CAREGIVER_DECLINED",item.get("cancelCause").asText());slots(item,2,1);
    }
    private JsonNode filtered(Authentication actor,boolean caregiverSide,int expected,String... pairs)throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder get=get(caregiverSide?"/api/caregiver/match-requests":"/api/match-requests").with(authentication(actor));
        if(caregiverSide)get=get.with(csrf().asHeader());
        for(int i=0;i<pairs.length;i+=2)get=get.param(pairs[i],pairs[i+1]);
        MvcResult result=mvc.perform(get).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
    private List<String> ids(JsonNode view) {
        List<String> ids=new ArrayList<>();for(JsonNode item:view.get("items"))ids.add(item.get("matchRequestId").asText());return ids;
    }
    private void invalidFilters(Authentication actor,boolean caregiverSide)throws Exception {
        String[][] bad={{"status","BOGUS"},{"status","REQUESTED,"},{"from","x"},{"to","1.5"},{"from","-1"},{"sort","bogus"},{"sort","createdAt,up"},{"sort","status,asc"},
            {"q","a%b"},{"q","a b"},{"q",new String(new char[101]).replace('\0','a')}};
        for(String[] pair:bad)assertTrue(pair[0]+"="+pair[1],filtered(actor,caregiverSide,400,pair[0],pair[1]).get("code").asText().startsWith("INVALID_MATCH_"));
        assertEquals("INVALID_MATCH_FILTER",filtered(actor,caregiverSide,400,"from","5000","to","5000").get("code").asText());
        assertEquals("INVALID_MATCH_FILTER",filtered(actor,caregiverSide,400,"from","5000","to","4000").get("code").asText());
    }
    @Test public void ownListFiltersByStatusOverlapSearchAndSortWithConsistentTotals()throws Exception {
        String first=snapshotAt(1000L,2000L,child()),second=snapshotAt(1000L,2000L,child()),third=snapshotAt(5000L,6000L,child());
        String r1=create(first,"caregiver-a"),r2=create(second,"caregiver-b"),r3=create(third,"caregiver-c");
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(1000),r1);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(2000),r2);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(3000),r3);
        decide(caregiver("caregiver-b"),r2,"approve",200);confirmMatch(user,r2,false,200);
        mvc.perform(post("/api/match-requests/"+r1+"/cancel").with(authentication(user)).with(csrf())).andExpect(status().isOk());
        assertEquals(Arrays.asList(r3,r2,r1),ids(filtered(user,false,200)));
        assertEquals(Collections.singletonList(r2),ids(filtered(user,false,200,"status","APPROVED")));
        assertEquals(Arrays.asList(r3,r2),ids(filtered(user,false,200,"status","REQUESTED","status","APPROVED")));
        assertEquals(Arrays.asList(r3,r2),ids(filtered(user,false,200,"status","REQUESTED,APPROVED")));
        JsonNode paged=filtered(user,false,200,"status","REQUESTED,APPROVED,CANCELLED","size","1","page","1");
        assertEquals(3,paged.get("total").asInt());assertEquals(Collections.singletonList(r2),ids(paged));
        assertEquals(1,filtered(user,false,200,"status","CANCELLED","size","1").get("total").asInt());
        assertEquals(Arrays.asList(r2,r1),ids(filtered(user,false,200,"from","1500","to","1600")));
        assertEquals(Collections.singletonList(r3),ids(filtered(user,false,200,"from","5999")));
        assertEquals(Arrays.asList(r2,r1),ids(filtered(user,false,200,"to","1001")));
        assertEquals("a care period that merely touches the range is excluded",0,filtered(user,false,200,"from","2000","to","5000").get("total").asInt());
        assertEquals(Collections.singletonList(r2),ids(filtered(user,false,200,"q","CAREGIVER-b")));
        assertEquals(Collections.singletonList(r3),ids(filtered(user,false,200,"q",r3.substring(0,13))));
        assertEquals(3,filtered(user,false,200,"q","caregiver-").get("total").asInt());
        JsonNode combined=filtered(user,false,200,"q","caregiver-","status","REQUESTED","from","4000","to","7000");
        assertEquals(Collections.singletonList(r3),ids(combined));assertEquals(1,combined.get("total").asInt());
        assertEquals(Arrays.asList(r1,r2,r3),ids(filtered(user,false,200,"sort","createdAt,asc")));
        assertEquals(Arrays.asList(r3,r2,r1),ids(filtered(user,false,200,"sort","createdAt,desc")));
        assertEquals(r3,ids(filtered(user,false,200,"sort","careStartAt,desc")).get(0));
        assertEquals(r3,ids(filtered(user,false,200,"sort","careStartAt,asc")).get(2));
        JsonNode item=filtered(user,false,200,"status","APPROVED").get("items").get(0);
        assertTrue(item.get("userConfirmed").asBoolean());assertFalse(item.get("caregiverConfirmed").asBoolean());
        Authentication other=member("other-match-user","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        assertEquals(0,filtered(other,false,200,"q","caregiver-").get("total").asInt());
        invalidFilters(user,false);
    }
    @Test public void caregiverListFiltersByStatusOverlapSearchAndSortWithConsistentTotals()throws Exception {
        Authentication actor=caregiver("caregiver-a");
        String first=snapshotAt(1000L,2000L,child()),second=snapshotAt(1000L,2000L,child()),third=snapshotAt(5000L,6000L,child());
        String r1=create(first,"caregiver-a"),r2=create(second,"caregiver-a"),r3=create(third,"caregiver-a");create(snapshot(child()),"caregiver-other");
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(1000),r1);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(2000),r2);
        jdbc.update("update gcare_match_request set created_at=? where match_request_id=?",new Timestamp(3000),r3);
        decide(actor,r2,"approve",200);confirmMatch(actor,r2,true,200);decide(actor,r1,"decline",200);
        assertEquals(Arrays.asList(r3,r2,r1),ids(filtered(actor,true,200)));
        assertEquals(Collections.singletonList(r2),ids(filtered(actor,true,200,"status","APPROVED")));
        assertEquals(Arrays.asList(r3,r1),ids(filtered(actor,true,200,"status","REQUESTED,CANCELLED")));
        JsonNode paged=filtered(actor,true,200,"status","REQUESTED","status","APPROVED","size","1");
        assertEquals(2,paged.get("total").asInt());assertEquals(1,paged.get("items").size());
        assertEquals(Arrays.asList(r2,r1),ids(filtered(actor,true,200,"from","1500","to","1600")));
        assertEquals(Collections.singletonList(r3),ids(filtered(actor,true,200,"from","5999")));
        assertEquals(0,filtered(actor,true,200,"from","2000","to","5000").get("total").asInt());
        assertEquals(Collections.singletonList(r3),ids(filtered(actor,true,200,"q",r3.toUpperCase().substring(0,13))));
        assertEquals(0,filtered(actor,true,200,"q","caregiver-a").get("total").asInt());
        assertEquals(Arrays.asList(r1,r2,r3),ids(filtered(actor,true,200,"sort","createdAt,asc")));
        assertEquals(r3,ids(filtered(actor,true,200,"sort","careStartAt,desc")).get(0));
        JsonNode item=filtered(actor,true,200,"status","APPROVED").get("items").get(0);
        assertFalse(item.get("userConfirmed").asBoolean());assertTrue(item.get("caregiverConfirmed").asBoolean());
        assertEquals(0,filtered(caregiver("caregiver-empty"),true,200,"status","APPROVED").get("total").asInt());
        invalidFilters(actor,true);
        mvc.perform(get("/api/caregiver/match-requests").with(authentication(actor)).param("status","APPROVED")).andExpect(status().isForbidden());
    }
    @Test public void caregiverListRequiresValidCsrfHeaderEvenForGet()throws Exception {
        Authentication actor=caregiver("caregiver-a");String path="/api/caregiver/match-requests";
        mvc.perform(get(path).with(authentication(actor))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(authentication(actor)).with(csrf().asHeader().useInvalidToken())).andExpect(status().isForbidden());
        received(actor,0,20);
    }
    @Test public void caregiverListEnforcesRoleConsentAndPageBounds()throws Exception {
        Authentication actor=caregiver("caregiver-a");String path="/api/caregiver/match-requests";
        mvc.perform(get(path).with(csrf().asHeader())).andExpect(status().isUnauthorized());
        for(MemberRole role:Arrays.asList(MemberRole.USER,MemberRole.ADMIN))
            mvc.perform(get(path).with(authentication(member("caregiver-a","Synthetic",role))).with(csrf().asHeader()))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("forged").roles("CAREGIVER")).with(csrf().asHeader())).andExpect(status().isForbidden());
        for(String[] bounds:new String[][]{{"page","-1"},{"page","1000001"},{"size","0"},{"size","101"},{"page","x"}})
            mvc.perform(get(path).with(authentication(actor)).with(csrf().asHeader()).param(bounds[0],bounds[1])).andExpect(status().isBadRequest());
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(path).with(authentication(actor)).with(csrf().asHeader())).andExpect(status().isForbidden());
    }
    private MvcResult confirmMatch(Authentication actor,String id,boolean caregiverSide,int expected)throws Exception {
        return mvc.perform(post((caregiverSide?"/api/caregiver":"/api")+"/match-requests/"+id+"/confirm")
            .with(authentication(actor)).with(csrf())).andExpect(status().is(expected)).andReturn();
    }
    @Test public void bothEvidenceOrdersConfirmRequestedAndApprovedWithoutReplayEventsOrSensitiveFields()throws Exception {
        for(int i=0;i<4;i++) {
            String caregiverId="confirmation-caregiver-"+i;Authentication actor=caregiver(caregiverId);
            String id=create(snapshot(child()),caregiverId);boolean caregiverFirst=i%2==1;
            if(i>=2)decide(actor,id,"approve",200);String prior=i>=2?"APPROVED":"REQUESTED";
            MvcResult first=confirmMatch(caregiverFirst?actor:user,id,caregiverFirst,200);JsonNode view=json.readTree(first.getResponse().getContentAsString());
            assertEquals(prior,view.get("status").asText());assertEquals(!caregiverFirst,view.get("userConfirmed").asBoolean());assertEquals(caregiverFirst,view.get("caregiverConfirmed").asBoolean());
            assertFalse(view.get("sensitiveAccessAvailable").asBoolean());assertTrue(view.get("confirmedAt").isNull());
            MvcResult second=confirmMatch(caregiverFirst?user:actor,id,!caregiverFirst,200);view=json.readTree(second.getResponse().getContentAsString());
            assertEquals("CONFIRMED",view.get("status").asText());assertTrue(view.get("userConfirmed").asBoolean());assertTrue(view.get("caregiverConfirmed").asBoolean());
            assertFalse(view.get("userConfirmedAt").isNull());assertFalse(view.get("caregiverConfirmedAt").isNull());assertFalse(view.get("confirmedAt").isNull());
            assertEquals(!caregiverFirst,view.get("sensitiveAccessAvailable").asBoolean());slots(view,0,0);
            assertEquals("no-store",second.getResponse().getHeader("Cache-Control"));
            for(String secret:Arrays.asList("address","allergy","Payload","phone","memberId"))assertFalse(second.getResponse().getContentAsString().contains(secret));
            JsonNode replay=json.readTree(confirmMatch(user,id,false,200).getResponse().getContentAsString());
            assertEquals(view.get("updatedAt"),replay.get("updatedAt"));confirmMatch(actor,id,true,200);
            assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=? and evidence_snapshot is not null and evidence_snapshot not like '%SENSITIVE_%'",Integer.class,id).intValue());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule where match_request_id=?",Integer.class,id).intValue());
            String payload=jdbc.queryForObject("select evidence_snapshot from gcare_match_event where match_request_id=? and to_status='CONFIRMED' and evidence_snapshot not like '%SENSITIVE_%'",String.class,id);
            assertEquals(view.get("demandSnapshotId"),json.readTree(payload).get("demandSnapshotId"));
            assertTrue(json.readTree(payload).get("userConfirmed").asBoolean());assertTrue(json.readTree(payload).get("caregiverConfirmed").asBoolean());
        }
    }
    private MvcResult sensitiveGate(Authentication actor,String id,int expected)throws Exception {
        return mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-access")
            .with(authentication(actor)).with(csrf())).andExpect(status().is(expected)).andReturn();
    }
    @Test public void sensitiveGateAllowsOnlyConfirmedAssignedCaregiverWithoutAuditNoise()throws Exception {
        Authentication actor=caregiver("gate-caregiver"),other=caregiver("other-gate-caregiver");
        String id=create(snapshot(child()),"gate-caregiver");
        assertFalse(json.readTree(sensitiveGate(actor,id,200).getResponse().getContentAsString()).get("sensitiveAccessAvailable").asBoolean());
        String otherMatch=create(snapshotAt(3000,4000,child()),"gate-caregiver");
        confirmMatch(actor,id,true,200);confirmMatch(user,id,false,200);
        assertFalse(json.readTree(sensitiveGate(actor,otherMatch,200).getResponse().getContentAsString()).get("sensitiveAccessAvailable").asBoolean());
        for(String target:Arrays.asList(id,UUID.randomUUID().toString()))
            assertFalse(json.readTree(sensitiveGate(other,target,200).getResponse().getContentAsString()).get("sensitiveAccessAvailable").asBoolean());
        int before=jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class);
        for(int i=0;i<2;i++) {
            MvcResult result=sensitiveGate(actor,id,200);JsonNode view=json.readTree(result.getResponse().getContentAsString());
            assertTrue(view.get("sensitiveAccessAvailable").asBoolean());assertEquals(1,view.size());
            assertEquals("no-store",result.getResponse().getHeader("Cache-Control"));
        }
        // The boolean gate returns no data, so it writes no access audit record.
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
        for(String state:Arrays.asList("CANCELLED","COMPLETED","APPROVED")) {
            jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);
            assertFalse(json.readTree(sensitiveGate(actor,id,200).getResponse().getContentAsString()).get("sensitiveAccessAvailable").asBoolean());
        }
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
    }
    @Test public void sensitiveGateRequiresRoleConsentAndCsrf()throws Exception {
        Authentication actor=caregiver("gate-caregiver");String id=create(snapshot(child()),"gate-caregiver");
        String path="/api/caregiver/match-requests/"+id+"/sensitive-access";
        mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        sensitiveGate(user,id,403);sensitiveGate(member("admin","Test",MemberRole.ADMIN),id,403);
        mvc.perform(post(path).with(authentication(actor))).andExpect(status().isForbidden());
        sensitiveGate(actor,"bad-id",400);
        confirmMatch(user,id,false,200);confirmMatch(actor,id,true,200);
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.WITHDRAWN,0L);sensitiveGate(actor,id,403);
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.AGREED,1L);
    }
    @Test public void finalConfirmationWritesNoSensitiveAccessEventAndReportsGrantTime()throws Exception {
        Authentication actor=caregiver("gate-caregiver");String id=create(snapshot(child()),"gate-caregiver");
        confirmMatch(user,id,false,200);
        JsonNode view=json.readTree(confirmMatch(actor,id,true,200).getResponse().getContentAsString());
        assertTrue(view.get("sensitiveAccessAvailable").asBoolean());
        assertEquals(view.get("confirmedAt"),view.get("sensitiveGrantedAt"));assertFalse(view.get("sensitiveGrantedAt").isNull());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot like '%SENSITIVE%'",Integer.class).intValue());
        JsonNode userView=json.readTree(confirmMatch(user,id,false,200).getResponse().getContentAsString());
        assertTrue(userView.get("sensitiveGrantedAt").isNull());
    }
    private String sensitiveChild()throws Exception {
        if(jdbc.queryForObject("select count(*) from gcare_consent_document where item_code='sensitive'",Integer.class)==0) {
            jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
                "sensitive",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
            consents.changeOwn(user,"sensitive",1,ConsentState.AGREED,-1L);
        }
        MvcResult r=mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"writeStatus\":\"COMPLETE\",\"expectedRevision\":-1,\"relation\":\"CHILD\",\"birthYearMonth\":\"2020-05\",\"allergy\":\"peanut-allergy\",\"medication\":\"daily-med\",\"disabilityDisease\":\"none-known\",\"notes\":\"call-first\"}"))
            .andExpect(status().isCreated()).andReturn();return json.readTree(r.getResponse().getContentAsString()).get("childId").asText();
    }
    private String sensitiveSnapshot(String childId)throws Exception {
        Map<String,Object> body=new LinkedHashMap<>();body.put("writeStatus","COMPLETE");body.put("expectedRevision",-1);body.put("careStartAt",1000);body.put("careEndAt",2000);
        body.put("multiChildCare",false);body.put("childIds",Arrays.asList(childId));body.put("addressDetail","Synthetic Street 12 Apt 3");
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn();
        return jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,json.readTree(r.getResponse().getContentAsString()).get("demandId").asText());
    }
    private MvcResult details(Authentication actor,String id,int expected)throws Exception {
        return mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-details/views").with(authentication(actor)).with(csrf()))
            .andExpect(status().is(expected)).andReturn();
    }
    @Test public void confirmedCaregiverReadsSnapshotSensitiveDetailsAndEachViewIsAudited()throws Exception {
        Authentication actor=caregiver("detail-caregiver");String id=create(sensitiveSnapshot(sensitiveChild()),"detail-caregiver");
        confirmMatch(user,id,false,200);JsonNode confirmed=json.readTree(confirmMatch(actor,id,true,200).getResponse().getContentAsString());
        int before=jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class);
        for(int i=0;i<2;i++) {
            MvcResult result=details(actor,id,200);JsonNode view=json.readTree(result.getResponse().getContentAsString());
            assertEquals("no-store",result.getResponse().getHeader("Cache-Control"));
            assertEquals(id,view.get("matchRequestId").asText());assertEquals(confirmed.get("confirmedAt"),view.get("sensitiveGrantedAt"));
            assertEquals("Synthetic Street 12 Apt 3",view.get("addressDetail").asText());
            assertEquals(1,view.get("children").size());JsonNode child=view.get("children").get(0);
            assertEquals("peanut-allergy",child.get("allergy").asText());assertEquals("daily-med",child.get("medication").asText());
            assertEquals("none-known",child.get("disabilityDisease").asText());assertEquals("call-first",child.get("notes").asText());
            assertFalse(child.has("childId"));assertFalse(view.has("memberId"));
        }
        assertEquals(before+2,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
        for(Map<String,Object> event:jdbc.queryForList("select actor_member_id,actor_role,from_status,to_status,evidence_snapshot from gcare_match_event where evidence_snapshot like '%SENSITIVE_DETAILS_VIEWED%'")) {
            assertEquals("detail-caregiver",event.get("ACTOR_MEMBER_ID"));assertEquals("CAREGIVER",event.get("ACTOR_ROLE"));
            assertEquals("CONFIRMED",event.get("FROM_STATUS"));assertEquals("CONFIRMED",event.get("TO_STATUS"));
            String evidence=(String)event.get("EVIDENCE_SNAPSHOT");assertFalse(evidence.contains("Synthetic Street"));assertFalse(evidence.contains("peanut"));
        }
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot like '%SENSITIVE_DETAILS_VIEWED%'",Integer.class).intValue());
    }
    @Test public void sensitiveDetailsHideExistenceFromEveryoneExceptConfirmedAssignedCaregiver()throws Exception {
        Authentication actor=caregiver("detail-caregiver"),other=caregiver("other-detail-caregiver");
        String id=create(sensitiveSnapshot(sensitiveChild()),"detail-caregiver");
        String missing=details(actor,UUID.randomUUID().toString(),404).getResponse().getContentAsString();
        assertEquals(missing,details(actor,id,404).getResponse().getContentAsString());
        confirmMatch(actor,id,true,200);assertEquals(missing,details(actor,id,404).getResponse().getContentAsString());
        confirmMatch(user,id,false,200);
        assertEquals(missing,details(other,id,404).getResponse().getContentAsString());
        assertEquals(missing,details(actor,"bad-id",404).getResponse().getContentAsString());
        details(user,id,403);details(member("admin","Test",MemberRole.ADMIN),id,403);
        mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-details/views").with(authentication(actor))).andExpect(status().isForbidden());
        mvc.perform(post("/api/caregiver/match-requests/"+id+"/sensitive-details/views").with(csrf())).andExpect(status().isUnauthorized());
        // GET never returns details nor writes an access record.
        mvc.perform(get("/api/caregiver/match-requests/"+id+"/sensitive-details").with(authentication(actor))).andExpect(status().is4xxClientError());
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.WITHDRAWN,0L);details(actor,id,403);
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.AGREED,1L);
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot like '%SENSITIVE_DETAILS_VIEWED%'",Integer.class).intValue());
        // Any state other than CONFIRMED (for example a future cancellation) revokes access through the same predicate.
        for(String state:Arrays.asList("CANCELLED","COMPLETED","APPROVED")) {
            jdbc.update("update gcare_match_request set status=? where match_request_id=?",state,id);
            assertEquals(missing,details(actor,id,404).getResponse().getContentAsString());
        }
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot like '%SENSITIVE_DETAILS_VIEWED%'",Integer.class).intValue());
    }
    @Test public void sensitiveDetailsAuditFailureReturnsNoDataAndTamperedSnapshotIsUnavailable()throws Exception {
        Authentication actor=caregiver("detail-caregiver");String id=create(sensitiveSnapshot(sensitiveChild()),"detail-caregiver");
        confirmMatch(user,id,false,200);confirmMatch(actor,id,true,200);
        int before=jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class);
        jdbc.execute("alter table gcare_match_event add constraint test_detail_audit_failure check (evidence_snapshot is null or evidence_snapshot not like '%SENSITIVE_DETAILS_VIEWED%') nocheck");
        try {
            MvcResult failed=details(actor,id,503);assertFalse(failed.getResponse().getContentAsString().contains("Synthetic Street"));
            assertEquals(before,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
        } finally {jdbc.execute("alter table gcare_match_event drop constraint test_detail_audit_failure");}
        jdbc.update("update gcare_demand_child_snapshot set child_payload=replace(child_payload,'allergyEnc\":\"','allergyEnc\":\"AAAA')");
        code(details(actor,id,503),"SENSITIVE_DATA_UNAVAILABLE");
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
    }
    @Test public void confirmingSameSideTwiceDoesNotAddEvidenceOrTouchTimestamp()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");JsonNode first=json.readTree(confirmMatch(user,id,false,200).getResponse().getContentAsString());
        JsonNode again=json.readTree(confirmMatch(user,id,false,200).getResponse().getContentAsString());
        assertEquals(1,first.get("notificationPreviews").size());assertEquals(0,again.get("notificationPreviews").size());
        ((com.fasterxml.jackson.databind.node.ObjectNode)first).remove("notificationPreviews");((com.fasterxml.jackson.databind.node.ObjectNode)again).remove("notificationPreviews");assertEquals(first,again);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id=? and evidence_snapshot is not null and evidence_snapshot not like '%SENSITIVE_%'",Integer.class,id).intValue());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
    }
    @Test public void confirmationEnforcesRoleOwnerConsentCsrfAndCancelledBoundary()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a"),other=caregiver("caregiver-other");
        for(boolean side:new boolean[]{false,true}) {
            String path=(side?"/api/caregiver":"/api")+"/match-requests/"+id+"/confirm";Authentication own=side?actor:user;
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());mvc.perform(post(path).with(authentication(own))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(authentication(member("admin","Synthetic",MemberRole.ADMIN))).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("forged").roles(side?"CAREGIVER":"USER")).with(csrf())).andExpect(status().isForbidden());
            confirmMatch(side?user:actor,id,side,403);code(confirmMatch(side?other:member("other-user","Synthetic",MemberRole.USER),id,side,404),"MATCH_REQUEST_NOT_FOUND");
            code(confirmMatch(own,UUID.randomUUID().toString(),side,404),"MATCH_REQUEST_NOT_FOUND");confirmMatch(own,"bad-id",side,400);
            mvc.perform(post(path).with(authentication(own)).with(csrf()).accept("application/xml")).andExpect(status().isNotAcceptable());
        }
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.WITHDRAWN,0L);confirmMatch(actor,id,true,403);
        consents.changeOwn(actor,"caregiver-terms",1,ConsentState.AGREED,1L);
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);confirmMatch(user,id,false,403);consents.changeOwn(user,"terms",1,ConsentState.AGREED,1L);
        cancel(user,id,200);code(confirmMatch(user,id,false,409),"MATCH_NOT_CONFIRMABLE");code(confirmMatch(actor,id,true,409),"MATCH_NOT_CONFIRMABLE");
    }
    @Test public void overlappingConfirmedConflictRollsBackSecondProofWhileAdjacentIsAllowed()throws Exception {
        Authentication actor=caregiver("caregiver-a");String first=create(snapshot(child()),"caregiver-a"),second=create(snapshot(child()),"caregiver-a");
        String partial=create(snapshotAt(1001,2001,child()),"caregiver-a"),adjacent=create(snapshotAt(2000,3000,child()),"caregiver-a");
        confirmMatch(user,first,false,200);confirmMatch(actor,first,true,200);confirmMatch(user,second,false,200);
        code(confirmMatch(actor,second,true,409),"MATCH_SCHEDULE_CONFLICT");
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,second));
        assertTrue(jdbc.queryForObject("select user_confirmed from gcare_match_request where match_request_id=?",Boolean.class,second));
        assertFalse(jdbc.queryForObject("select caregiver_confirmed from gcare_match_request where match_request_id=?",Boolean.class,second));
        confirmMatch(actor,partial,true,200);code(confirmMatch(user,partial,false,409),"MATCH_SCHEDULE_CONFLICT");
        assertFalse(jdbc.queryForObject("select user_confirmed from gcare_match_request where match_request_id=?",Boolean.class,partial));
        confirmMatch(actor,adjacent,true,200);confirmMatch(user,adjacent,false,200);
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
    }
    @Test public void concurrentPartiallyOverlappingConfirmationsHaveOneWinner()throws Exception {
        Authentication actor=caregiver("caregiver-a");
        String first=create(snapshotAt(1000,2000,child()),"caregiver-a"),second=create(snapshotAt(1500,2500,child()),"caregiver-a");
        confirmMatch(user,first,false,200);confirmMatch(user,second,false,200);
        ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<MvcResult>> calls=new ArrayList<>();
            for(String id:Arrays.asList(first,second))calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post("/api/caregiver/match-requests/"+id+"/confirm").with(authentication(actor)).with(csrf())).andReturn();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<MvcResult> call:calls){MvcResult result=call.get(20,TimeUnit.SECONDS);int status=result.getResponse().getStatus();statuses.add(status);if(status==409)code(result,"MATCH_SCHEDULE_CONFLICT");}
            Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_request where status='CONFIRMED'",Integer.class).intValue());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void confirmationUsesSavedConditionsAfterCurrentDemandChanges()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a");
        jdbc.update("update gcare_care_demand set care_start_at=?,care_end_at=?",new Timestamp(3000),new Timestamp(4000));jdbc.update("delete from gcare_demand_child");
        confirmMatch(user,id,false,200);confirmMatch(actor,id,true,200);
        assertEquals(1000L,jdbc.queryForObject("select care_start_at from gcare_match_confirmed_schedule where match_request_id=?",Long.class,id).longValue());
    }
    @Test public void failedConfirmationEventRollsBackFinalProofStateAndScheduleClaim()throws Exception {
        String id=create(snapshot(child()),"caregiver-a");Authentication actor=caregiver("caregiver-a");confirmMatch(user,id,false,200);
        Timestamp before=jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id);
        jdbc.execute("alter table gcare_match_event add constraint test_confirm_event_failure check (evidence_snapshot is null or actor_role <> 'CAREGIVER')");
        try {confirmMatch(actor,id,true,409);
            assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
            assertFalse(jdbc.queryForObject("select caregiver_confirmed from gcare_match_request where match_request_id=?",Boolean.class,id));
            assertNull(jdbc.queryForObject("select caregiver_confirmed_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
            assertEquals(before,jdbc.queryForObject("select updated_at from gcare_match_request where match_request_id=?",Timestamp.class,id));
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
        }finally{jdbc.execute("alter table gcare_match_event drop constraint test_confirm_event_failure");}
        confirmMatch(actor,id,true,200);
    }
    @Test public void concurrentConfirmationsForDifferentChildrenHaveOneExactScheduleWinner()throws Exception {
        Authentication actor=caregiver("caregiver-a");String first=create(snapshot(child()),"caregiver-a"),second=create(snapshot(child()),"caregiver-a");
        confirmMatch(user,first,false,200);confirmMatch(user,second,false,200);
        ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<MvcResult>> calls=new ArrayList<>();
            for(String id:Arrays.asList(first,second))calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post("/api/caregiver/match-requests/"+id+"/confirm").with(authentication(actor)).with(csrf())).andReturn();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<MvcResult> call:calls){MvcResult result=call.get(20,TimeUnit.SECONDS);int status=result.getResponse().getStatus();statuses.add(status);if(status==409)code(result,"MATCH_SCHEDULE_CONFLICT");}
            Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_request where status='CONFIRMED'",Integer.class).intValue());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
            assertEquals(3,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot is not null and evidence_snapshot not like '%SENSITIVE_%'",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void finalConfirmationRejectsWhenSameChildScheduleAlreadyConfirmedWithAnotherCaregiver()throws Exception {
        Authentication first=caregiver("caregiver-a"),second=caregiver("caregiver-b"),third=caregiver("caregiver-c");
        String a=child(),b=child(),snapshot=snapshot(a);
        String winner=create(snapshot,"caregiver-a"),loser=create(snapshot,"caregiver-b"),partial=create(snapshot(a,b),"caregiver-c");
        String later=create(snapshotAt(1001,2001,a),"caregiver-b");
        confirmMatch(user,winner,false,200);confirmMatch(first,winner,true,200);
        confirmMatch(user,loser,false,200);
        code(confirmMatch(second,loser,true,409),"MATCH_ALREADY_CONFIRMED");
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,loser));
        assertFalse(jdbc.queryForObject("select caregiver_confirmed from gcare_match_request where match_request_id=?",Boolean.class,loser));
        confirmMatch(third,partial,true,200);code(confirmMatch(user,partial,false,409),"MATCH_ALREADY_CONFIRMED");
        assertFalse(jdbc.queryForObject("select user_confirmed from gcare_match_request where match_request_id=?",Boolean.class,partial));
        confirmMatch(user,later,false,200);confirmMatch(second,later,true,200);
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_request where status='CONFIRMED'",Integer.class).intValue());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event where match_request_id in (?,?) and to_status='CONFIRMED'",Integer.class,loser,partial).intValue());
    }
    @Test public void concurrentFinalConfirmationsOfSameChildByDifferentCaregiversHaveOneWinner()throws Exception {
        Authentication first=caregiver("caregiver-a"),second=caregiver("caregiver-b");String snapshot=snapshot(child());
        String one=create(snapshot,"caregiver-a"),two=create(snapshot,"caregiver-b");
        confirmMatch(user,one,false,200);confirmMatch(user,two,false,200);
        ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<MvcResult>> calls=new ArrayList<>();
            for(Object[] call:new Object[][]{{one,first},{two,second}})calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post("/api/caregiver/match-requests/"+call[0]+"/confirm").with(authentication((Authentication)call[1])).with(csrf())).andReturn();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<MvcResult> call:calls){MvcResult result=call.get(20,TimeUnit.SECONDS);int status=result.getResponse().getStatus();statuses.add(status);if(status==409)code(result,"MATCH_ALREADY_CONFIRMED");}
            Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_request where status='CONFIRMED'",Integer.class).intValue());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_confirmed_schedule",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void simultaneousBothSidesOnOneRequestPreserveBothEvidenceWithOneFinalEvent()throws Exception {
        Authentication actor=caregiver("caregiver-a");String id=create(snapshot(child()),"caregiver-a");
        ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();
            for(boolean side:new boolean[]{false,true})calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return mvc.perform(post((side?"/api/caregiver":"/api")+"/match-requests/"+id+"/confirm").with(authentication(side?actor:user)).with(csrf())).andReturn().getResponse().getStatus();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();for(Future<Integer> call:calls)assertEquals(200,call.get(20,TimeUnit.SECONDS).intValue());
            assertEquals("CONFIRMED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
            assertEquals(2,jdbc.queryForObject("select count(*) from gcare_match_event where evidence_snapshot is not null and evidence_snapshot not like '%SENSITIVE_%'",Integer.class).intValue());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_match_event where to_status='CONFIRMED' and evidence_snapshot not like '%SENSITIVE_%'",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }
    @Test public void concurrentRequestsForLastSlotAcrossSnapshotsStayWithinThree() throws Exception {
        String a=child(),first=snapshot(a),second=snapshot(a);create(first,"caregiver-a");create(first,"caregiver-b");
        caregivers.approve("race-0");caregivers.approve("race-1");
        ExecutorService executor=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try {List<Future<Integer>> calls=new ArrayList<>();
            for(int i=0;i<2;i++){final String s=i==0?first:second,caregiver="race-"+i;
                calls.add(executor.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                    Map<String,String> body=new HashMap<>();body.put("demandSnapshotId",s);body.put("caregiverId",caregiver);
                    return mvc.perform(post("/api/match-requests").with(authentication(user)).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(body))).andReturn().getResponse().getStatus();}));}
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
            for(Future<Integer> call:calls)statuses.add(call.get(20,TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(201,409),statuses);
            assertEquals(3,jdbc.queryForObject("select count(*) from gcare_match_request where status='REQUESTED'",Integer.class).intValue());
        }finally{start.countDown();executor.shutdownNow();}
    }

    // ---- ICARE-58 checkpoint 2 (work notes on transitions) and ICARE-42 (demo notification previews) ----
    private com.fasterxml.jackson.databind.node.ObjectNode noteBody(String visibility,String text) {
        com.fasterxml.jackson.databind.node.ObjectNode n=json.createObjectNode();n.put("visibility",visibility);n.put("body",text);return n;
    }
    private MvcResult postJson(Authentication actor,String path,Object content,int expected) throws Exception {
        return mvc.perform(post(path).with(authentication(actor)).with(csrf()).contentType("application/json").content(json.writeValueAsString(content)))
            .andExpect(status().is(expected)).andReturn();
    }
    private com.fasterxml.jackson.databind.node.ObjectNode withNote(com.fasterxml.jackson.databind.node.ObjectNode note) {
        com.fasterxml.jackson.databind.node.ObjectNode n=json.createObjectNode();if(note!=null)n.set("note",note);return n;
    }
    private JsonNode view(MvcResult r) throws Exception {return json.readTree(r.getResponse().getContentAsString());}
    /** The single match event of the request matching the SQL condition (fails when none or several match). */
    private String eventId(String requestId,String condition) {
        return jdbc.queryForObject("select event_id from gcare_match_event where match_request_id=? and "+condition,String.class,requestId);
    }
    private static final String CONFIRM_EVIDENCE="evidence_snapshot is not null and evidence_snapshot not like '%SENSITIVE_%'";
    private JsonNode timeline(Authentication actor,String requestId,int expected) throws Exception {
        return view(mvc.perform(get("/api/work-notes").with(authentication(actor)).param("subjectType","MATCH_REQUEST").param("subjectId",requestId))
            .andExpect(status().is(expected)).andReturn());
    }
    private void cleanupNotes() {
        jdbc.update("delete from gcare_work_note");jdbc.update("delete from gcare_notification_attempt");
        jdbc.update("delete from gcare_notification_dispatch");jdbc.update("delete from gcare_notification_event");
    }
    private com.fasterxml.jackson.databind.node.ObjectNode standalone(String id,String visibility,String text) {
        com.fasterxml.jackson.databind.node.ObjectNode n=noteBody(visibility,text);n.put("subjectType","MATCH_REQUEST");n.put("subjectId",id);return n;
    }
    private String stage(String requestId,String stage) {
        return jdbc.queryForObject("select linked_event_id from gcare_work_note where subject_id=? and stage=?",String.class,requestId,stage);
    }
    @Test public void transitionsLinkOptionalNotesToTheirMatchEventAndStayBackwardCompatible() throws Exception {
        cleanupNotes();Authentication cg=caregiver("note-caregiver");Authentication other=caregiver("note-other");
        caregivers.approve("note-caregiver");
        Map<String,Object> create=new LinkedHashMap<>();create.put("demandSnapshotId",snapshot(child()));create.put("caregiverId","note-caregiver");create.put("note",noteBody("PUBLIC","신청합니다"));
        String id=view(postJson(user,"/api/match-requests",create,201)).get("matchRequestId").asText();
        assertEquals(eventId(id,"from_status is null"),stage(id,"MATCH_REQUESTED"));
        postJson(cg,"/api/caregiver/match-requests/"+id+"/approve",withNote(noteBody("INTERNAL","내부 승인 메모")),200);
        assertEquals(eventId(id,"to_status='APPROVED'"),stage(id,"MATCH_APPROVED"));
        postJson(user,"/api/match-requests/"+id+"/confirm",withNote(noteBody("PUBLIC","이용자 확정")),200);
        assertEquals(eventId(id,"actor_role='USER' and "+CONFIRM_EVIDENCE),stage(id,"MATCH_CONFIRMED_USER"));
        postJson(cg,"/api/caregiver/match-requests/"+id+"/confirm",withNote(noteBody("PUBLIC","돌보미 확정")),200);
        assertEquals(eventId(id,"actor_role='CAREGIVER' and "+CONFIRM_EVIDENCE),stage(id,"MATCH_CONFIRMED_CAREGIVER"));
        assertEquals(4,jdbc.queryForObject("select count(*) from gcare_work_note where subject_id=?",Integer.class,id).intValue());
        // Parties see PUBLIC notes and only their own INTERNAL notes; strangers cannot tell the request exists.
        assertEquals(3,timeline(user,id,200).get("total").asInt());
        assertEquals(4,timeline(cg,id,200).get("total").asInt());
        Authentication strangerUser=member("note-stranger-user","Synthetic",MemberRole.USER);consents.changeOwn(strangerUser,"terms",1,ConsentState.AGREED,-1L);
        timeline(other,id,404);timeline(strangerUser,id,404);
        mvc.perform(post("/api/work-notes").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content(json.writeValueAsString(standalone(id,"PUBLIC","이용자 추가 메모")))).andExpect(status().isCreated());
        mvc.perform(post("/api/work-notes").with(authentication(other)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content(json.writeValueAsString(standalone(id,"PUBLIC","x")))).andExpect(status().isNotFound());
    }
    @Test public void cancelAndDeclineAcceptNotesAndInvalidNotesAreRejectedWithoutWriting() throws Exception {
        cleanupNotes();Authentication cg=caregiver("note-caregiver-b");
        String id=create(snapshot(child()),"note-caregiver-b");
        postJson(user,"/api/match-requests/"+id+"/cancel",withNote(noteBody("PUBLIC"," ")),400);
        postJson(user,"/api/match-requests/"+id+"/cancel",withNote(noteBody("SECRET","x")),400);
        assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
        postJson(user,"/api/match-requests/"+id+"/cancel",withNote(noteBody("PUBLIC","사정이 생겼습니다")),200);
        assertEquals(eventId(id,"to_status='CANCELLED'"),stage(id,"MATCH_CANCELLED"));
        String second=create(snapshot(child()),"note-caregiver-b");
        postJson(cg,"/api/caregiver/match-requests/"+second+"/decline",withNote(noteBody("PUBLIC","일정이 맞지 않습니다")),200);
        assertEquals(eventId(second,"to_status='CANCELLED'"),stage(second,"MATCH_DECLINED"));
    }
    @Test public void confirmReplayWithADifferentNoteConflictsAndTheSameOrNoNoteIsIdempotent() throws Exception {
        cleanupNotes();String id=create(snapshot(child()),"note-caregiver-c");
        postJson(user,"/api/match-requests/"+id+"/confirm",withNote(noteBody("PUBLIC","확정합니다")),200);
        postJson(user,"/api/match-requests/"+id+"/confirm",withNote(noteBody("PUBLIC","확정합니다")),200);
        postJson(user,"/api/match-requests/"+id+"/confirm",withNote(noteBody("PUBLIC","다른 내용")),409);
        confirmMatch(user,id,false,200);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_work_note where subject_id=?",Integer.class,id).intValue());
    }
    @Test public void failedNotePersistenceRollsBackTheTransitionAndItsNotificationEvents() throws Exception {
        caregivers.approve("note-caregiver-d");cleanupNotes();Authentication cg=caregiver("note-caregiver-d");String snapshot=snapshot(child());
        jdbc.execute("alter table gcare_work_note add constraint synthetic_fail_note check (stage='NOTE')");
        try {
            Map<String,Object> create=new LinkedHashMap<>();create.put("demandSnapshotId",snapshot);create.put("caregiverId","note-caregiver-d");create.put("note",noteBody("PUBLIC","실패해야 합니다"));
            postJson(user,"/api/match-requests",create,409);
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_request",Integer.class).intValue());
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_match_event",Integer.class).intValue());
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class).intValue());
            jdbc.execute("alter table gcare_work_note drop constraint synthetic_fail_note");
            String id=create(snapshot(child()),"note-caregiver-d");int events=jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class);
            jdbc.execute("alter table gcare_work_note add constraint synthetic_fail_note check (stage='NOTE')");
            postJson(cg,"/api/caregiver/match-requests/"+id+"/approve",withNote(noteBody("PUBLIC","실패")),409);
            assertEquals("REQUESTED",jdbc.queryForObject("select status from gcare_match_request where match_request_id=?",String.class,id));
            assertEquals(events,jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class).intValue());
        } finally {
            try{jdbc.execute("alter table gcare_work_note drop constraint synthetic_fail_note");}catch(RuntimeException ignored){ }
        }
    }
    @Test public void noPreviewsAreReturnedWhenTheSenderIsNotTheDemoBuildButEventsAreStillRecorded() throws Exception {
        cleanupNotes();
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("sender-off",Collections.<String,Object>singletonMap("gcare.notification.sender","disabled")));
        try {
            JsonNode created=view(request(user,snapshot(child()),"note-caregiver-f",201));
            assertEquals(0,created.get("notificationPreviews").size());
            assertEquals(1,jdbc.queryForObject("select count(*) from gcare_notification_event where event_kind='MATCH_REQUESTED'",Integer.class).intValue());
        } finally {((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("sender-off");}
    }
    @Test public void workNotePagesOpenOnlyForTheTwoPartiesAndEmbedTheTimeline() throws Exception {
        Authentication cg=caregiver("note-caregiver-g");String id=create(snapshot(child()),"note-caregiver-g");
        mvc.perform(get("/user/match-requests/"+id+"/work-notes").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(org.hamcrest.Matchers.containsString("data-work-notes")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-subject-type=\"MATCH_REQUEST\""))).andExpect(content().string(org.hamcrest.Matchers.containsString("data-subject-id=\""+id+"\"")));
        mvc.perform(get("/caregiver/match-requests/"+id+"/work-notes").with(authentication(cg))).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-subject-type=\"MATCH_REQUEST\"")));
        mvc.perform(get("/caregiver/match-requests/"+id+"/work-notes").with(authentication(caregiver("note-caregiver-h")))).andExpect(status().isNotFound());
        mvc.perform(get("/user/match-requests/"+id+"/work-notes").with(authentication(member("another-owner","Synthetic",MemberRole.USER)))).andExpect(status().isNotFound());
        mvc.perform(get("/user/match-requests/not-a-uuid/work-notes").with(authentication(user))).andExpect(status().isNotFound());
        mvc.perform(get("/user/match-requests").with(authentication(user))).andExpect(status().isOk());
    }
    private String recipient(String key) {
        return jdbc.queryForObject("select recipient_member_id from gcare_notification_event where business_send_key=?",String.class,key);
    }
    @Test public void transitionsCreateOutboxEventsForTheCounterpartAndReturnSafeDemoPreviews() throws Exception {
        cleanupNotes();Authentication cg=caregiver("note-caregiver-e");
        JsonNode created=view(request(user,snapshot(child()),"note-caregiver-e",201));String id=created.get("matchRequestId").asText();
        assertEquals(1,created.get("notificationPreviews").size());JsonNode preview=created.get("notificationPreviews").get(0);
        assertTrue(preview.get("demo").asBoolean());assertTrue(preview.get("message").asText().contains("데모 버전입니다"));assertTrue(preview.get("title").asText().startsWith("[데모]"));
        String text=preview.toString();for(String secret:Arrays.asList("recipientMemberId","memberId","dispatchId","note-caregiver-e","match-owner","phone","contact","address"))assertFalse(secret,text.contains(secret));
        assertEquals("note-caregiver-e",recipient("MATCH_REQUESTED:"+eventId(id,"from_status is null")));
        assertEquals(1,view(decide(cg,id,"approve",200)).get("notificationPreviews").size());
        assertEquals("match-owner",recipient("MATCH_APPROVED:"+eventId(id,"to_status='APPROVED'")));
        assertEquals(1,view(confirmMatch(user,id,false,200)).get("notificationPreviews").size());
        assertEquals("note-caregiver-e",recipient("MATCH_CONFIRMED:"+eventId(id,"actor_role='USER' and "+CONFIRM_EVIDENCE)));
        assertEquals(0,view(confirmMatch(user,id,false,200)).get("notificationPreviews").size());
        confirmMatch(cg,id,true,200);String finalEvent=eventId(id,"actor_role='CAREGIVER' and "+CONFIRM_EVIDENCE);
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_notification_event where business_send_key like ?",Integer.class,"MATCH_CONFIRMED:"+finalEvent+"%").intValue());
        String second=create(snapshotAt(5000L,6000L,child()),"note-caregiver-e");decide(cg,second,"decline",200);
        assertEquals("match-owner",recipient("MATCH_DECLINED:"+eventId(second,"to_status='CANCELLED'")));
        assertEquals(jdbc.queryForObject("select count(*) from gcare_notification_event",Integer.class),jdbc.queryForObject("select count(distinct business_send_key) from gcare_notification_event",Integer.class));
    }
}
