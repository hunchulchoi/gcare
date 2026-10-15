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
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class CalendarSlotApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication owner=member("calendar-owner","Test",MemberRole.CAREGIVER);
    private final String root="/api/caregiver/calendar-slots";
    private final long start=1893456000000L,end=start+3600000;
    @Before public void setup(){
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)","calendar-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(owner,"calendar-terms",1,ConsentState.AGREED,-1L);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String input(long revision,String kind,long a,long b){return "{\"kind\":\""+kind+"\",\"startAt\":"+a+",\"endAt\":"+b+",\"reason\":\"합성 <literal> 사유\",\"expectedRevision\":"+revision+"}";}
    private JsonNode save(String id,String body,int status)throws Exception{
        return json.readTree(mvc.perform(put(root+"/"+id).with(authentication(owner)).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    @Test public void createUpdateReplayArchivePreservesEncryptedHistory()throws Exception{
        String id=UUID.randomUUID().toString();JsonNode first=save(id,input(-1,"BLOCKED",start,end),201);
        assertEquals(0,first.get("revision").asLong());assertTrue("stored slots are applied by caregiver search",first.get("effectiveForMatching").asBoolean());
        save(id,input(-1,"BLOCKED",start,end),200);
        JsonNode next=save(id,input(0,"BLOCKED",start+1000,end),200);assertEquals(1,next.get("revision").asLong());
        save(id,input(0,"BLOCKED",start+1000,end),200);
        mvc.perform(get(root).with(authentication(owner)).param("fromAt",String.valueOf(start)).param("toAt",String.valueOf(end)))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString("합성 <literal> 사유"))));
        byte[] body=jdbc.queryForObject("select reason_enc from gcare_calendar_slot where slot_id=?",byte[].class,id);
        assertFalse(new String(body,java.nio.charset.StandardCharsets.UTF_8).contains("합성"));
        mvc.perform(delete(root+"/"+id).with(authentication(owner)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isPreconditionFailed());
        mvc.perform(delete(root+"/"+id).with(authentication(owner)).with(csrf()).header("If-Match","\"1\""))
            .andExpect(status().isNoContent());
        mvc.perform(delete(root+"/"+id).with(authentication(owner)).with(csrf()).header("If-Match","\"1\""))
            .andExpect(status().isNoContent());
        save(id,input(2,"BLOCKED",start,end),409);
        JsonNode history=json.readTree(mvc.perform(get(root+"/"+id+"/history").with(authentication(owner)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(3,history.get("total").asInt());assertEquals("ARCHIVED",history.get("items").get(0).get("action").asText());
        String snapshot=history.get("items").get(2).get("snapshotId").asText();
        JsonNode old=json.readTree(mvc.perform(get(root+"/"+id+"/history/"+snapshot).with(authentication(owner)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(start,old.get("startAt").asLong());assertEquals("합성 <literal> 사유",old.get("reason").asText());
        assertEquals(3,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
    }
    @Test public void roleOwnershipConsentCsrfAndInputBoundaries()throws Exception{
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        mvc.perform(get(root+"/"+id).with(authentication(member("other","Test",MemberRole.CAREGIVER)))).andExpect(status().isNotFound());
        mvc.perform(get(root+"/"+id).with(authentication(member("admin","Test",MemberRole.ADMIN)))).andExpect(status().isForbidden());
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(put(root+"/"+UUID.randomUUID()).with(authentication(owner)).contentType("application/json").content(input(-1,"BLOCKED",start,end))).andExpect(status().isForbidden());
        for(String body:Arrays.asList(input(-1,"CONFIRMED",start,end),input(-1,"BLOCKED",end,start),input(-1,"BLOCKED",start,start),input(-1,"BLOCKED",Long.MIN_VALUE,end),input(-1,"AVAILABLE",start,end)))save(UUID.randomUUID().toString(),body,400);
        save(UUID.randomUUID().toString(),input(-1,"BLOCKED",start,end).replace(String.valueOf(start),"1.5"),400);
        mvc.perform(put(root+"/"+UUID.randomUUID()).with(authentication(owner)).with(csrf()).accept("application/xml").contentType("application/json").content(input(-1,"BLOCKED",start,end))).andExpect(status().isNotAcceptable());
        save("bad.uuid",input(-1,"BLOCKED",start,end),400);
        save(UUID.randomUUID().toString(),input(-1,"BLOCKED",start,end).replace("\"expectedRevision\"","\"memberId\":\"other\",\"expectedRevision\""),400);
        consents.changeOwn(owner,"calendar-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(root+"/"+id).with(authentication(owner))).andExpect(status().isForbidden());
    }
    @Test public void windowKindPaginationAndHistoryFailureRollback()throws Exception{
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        save(UUID.randomUUID().toString(),input(-1,"BLOCKED",end+1000,end+2000),201);
        String available=UUID.randomUUID().toString();save(available,input(-1,"AVAILABLE",start,end).replace("\"합성 <literal> 사유\"","null"),201);
        assertEquals(1,json.readTree(mvc.perform(get(root).with(authentication(owner)).param("q",id)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("total").asInt());
        JsonNode list=json.readTree(mvc.perform(get(root).with(authentication(owner)).param("fromAt",String.valueOf(start+1)).param("toAt",String.valueOf(end-1)).param("kind","BLOCKED").param("size","1"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(1,list.get("total").asInt());assertEquals(id,list.get("items").get(0).get("slotId").asText());
        mvc.perform(get(root).with(authentication(owner)).param("fromAt",String.valueOf(end)).param("toAt",String.valueOf(start))).andExpect(status().isBadRequest());
        jdbc.execute("alter table gcare_calendar_history add constraint test_calendar_history_revision check (source_revision=0)");
        save(id,input(0,"BLOCKED",start+1,end),409);
        JsonNode source=json.readTree(mvc.perform(get(root+"/"+id).with(authentication(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(0,source.get("revision").asLong());assertEquals(start,source.get("startAt").asLong());
        mvc.perform(delete(root+"/"+id).with(authentication(owner)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isConflict());
        assertEquals("STORED",json.readTree(mvc.perform(get(root+"/"+id).with(authentication(owner))).andReturn().getResponse().getContentAsString()).get("status").asText());
        mvc.perform(get(root+"/"+available+"/history/"+jdbc.queryForObject("select snapshot_id from gcare_calendar_history where slot_id=?",String.class,id)).with(authentication(owner))).andExpect(status().isNotFound());
    }
    @Test public void caregiverCalendarPageRequiresCurrentConsentAndKeepsOtherRolesOut()throws Exception{
        mvc.perform(get("/caregiver/calendar").with(authentication(owner))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(containsString("data-calendar-manager")));
        mvc.perform(get("/caregiver/calendar").with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isForbidden());
        consents.changeOwn(owner,"calendar-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/caregiver/calendar").with(authentication(owner))).andExpect(status().isForbidden())
            .andExpect(content().string(not(containsString("data-calendar-manager"))));
    }
    @Test public void competingUpdatesKeepOneRevisionAndTwoSnapshots()throws Exception{
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<Integer>> results=new ArrayList<>();
            for(int index=0;index<2;index++){final long offset=index+1;results.add(pool.submit(()->{gate.await();return mvc.perform(put(root+"/"+id).with(authentication(owner)).with(csrf()).contentType("application/json").content(input(0,"BLOCKED",start+offset,end))).andReturn().getResponse().getStatus();}));}
            gate.countDown();List<Integer> statuses=new ArrayList<>();for(java.util.concurrent.Future<Integer> result:results)statuses.add(result.get(10,java.util.concurrent.TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(2,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
            assertEquals(1,jdbc.queryForObject("select revision from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());
        } finally {pool.shutdownNow();}
    }
    @Test public void corruptReasonCannotLeakThroughDetailWhileMetadataAndOldSnapshotRemainReadable()throws Exception{
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        jdbc.update("update gcare_calendar_slot set reason_enc=? where slot_id=?",new byte[]{1,2,3},id);
        mvc.perform(get(root).with(authentication(owner))).andExpect(status().isOk());
        mvc.perform(get(root+"/"+id).with(authentication(owner))).andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("합성"))));
        String snapshot=jdbc.queryForObject("select snapshot_id from gcare_calendar_history where slot_id=?",String.class,id);
        mvc.perform(get(root+"/"+id+"/history/"+snapshot).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().string(containsString("합성 <literal> 사유")));
    }
    @Test public void administratorCanFilterAllStoredSchedulesWithoutPrivateReasonsOrCaregiverWritePayload()throws Exception{
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        Authentication other=member("calendar-other","Test",MemberRole.CAREGIVER);
        consents.changeOwn(other,"calendar-terms",1,ConsentState.AGREED,-1L);
        String otherId=UUID.randomUUID().toString();
        mvc.perform(put(root+"/"+otherId).with(authentication(other)).with(csrf()).contentType("application/json").content(input(-1,"BLOCKED",start+1,end)))
            .andExpect(status().isCreated());
        Authentication admin=member("calendar-admin","Test",MemberRole.ADMIN);String uri="/api/admin/calendar-slots";
        JsonNode all=json.readTree(mvc.perform(get(uri).with(authentication(admin)).param("size","1").param("sort","memberId,asc"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
        assertEquals(2,all.get("total").asInt());assertEquals(1,all.get("items").size());assertEquals("calendar-other",all.get("items").get(0).get("memberId").asText());assertFalse(all.get("items").get(0).has("reason"));
        assertEquals(1,json.readTree(mvc.perform(get(uri).with(authentication(admin)).param("memberId","calendar-owner").param("q",id.substring(0,8)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("total").asInt());
        jdbc.update("update gcare_calendar_slot set reason_enc=? where slot_id=?",new byte[]{1,2,3},id);
        mvc.perform(get(uri+"/"+id).with(authentication(admin))).andExpect(status().isOk()).andExpect(content().string(not(containsString("reason"))));
        mvc.perform(get(uri).with(authentication(owner))).andExpect(status().isForbidden());
        try {context.getBean(kr.gcare.service.CalendarSlotService.class).adminDetail(owner,id);fail("Service must enforce ADMIN before scalar lookup");}
        catch(kr.gcare.service.CalendarSlotFailure failure){assertEquals(403,failure.getStatus());}
        mvc.perform(get(uri)).andExpect(status().isUnauthorized());
        mvc.perform(get(uri+"/bad.uuid").with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get(uri).with(authentication(admin)).param("kind","CONFIRMED")).andExpect(status().isBadRequest());
        mvc.perform(get(uri).with(authentication(admin)).param("sort","reason,asc")).andExpect(status().isBadRequest());
        mvc.perform(get(uri).with(authentication(admin)).param("memberId","calendar-owner%"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(put(uri+"/"+id).with(authentication(admin)).with(csrf()).contentType("application/json").content(input(0,"BLOCKED",start,end)))
            .andExpect(status().isBadRequest());
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
    }
    @Test public void administratorCalendarPageProvidesBlockedCorrectionControlsAndTypedRoleBoundary()throws Exception{
        mvc.perform(get("/admin/calendar").with(authentication(member("admin","Test",MemberRole.ADMIN))))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-admin-calendar")))
            .andExpect(content().string(containsString("name=\"memberId\"")))
            .andExpect(content().string(containsString("data-calendar-form")))
            .andExpect(content().string(containsString("data-calendar-save")))
            .andExpect(content().string(containsString("name=\"changeReason\"")))
            .andExpect(content().string(not(containsString("name=\"reason\""))))
            .andExpect(content().string(not(containsString("id=\"slot-kind\""))));
        mvc.perform(get("/admin/calendar").with(authentication(owner))).andExpect(status().isForbidden());
    }
    @Test public void ownAndAdministratorWindowsUseTheSameHalfOpenIntersectionAsCalendarDays()throws Exception{
        Set<String> expected=new HashSet<>();
        long[][] ranges={{start-1000,start},{start,start+1000},{end,end+1000},{start-1,start+1},{end-1,end+1},{start-1,end+1}};
        for(int index=0;index<ranges.length;index++){
            String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",ranges[index][0],ranges[index][1]),201);
            if(index!=0&&index!=2)expected.add(id);
        }
        Authentication admin=member("calendar-admin","Test",MemberRole.ADMIN);
        for(String uri:Arrays.asList(root,"/api/admin/calendar-slots")){
            Authentication actor=uri.equals(root)?owner:admin;
            JsonNode result=json.readTree(mvc.perform(get(uri).with(authentication(actor)).param("fromAt",String.valueOf(start)).param("toAt",String.valueOf(end)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertEquals(4,result.get("total").asInt());Set<String> actual=new HashSet<>();for(JsonNode item:result.get("items"))actual.add(item.get("slotId").asText());assertEquals(expected,actual);
            JsonNode fromOnly=json.readTree(mvc.perform(get(uri).with(authentication(actor)).param("fromAt",String.valueOf(start)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(5,fromOnly.get("total").asInt());
            JsonNode toOnly=json.readTree(mvc.perform(get(uri).with(authentication(actor)).param("toAt",String.valueOf(end)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(5,toOnly.get("total").asInt());
        }
        assertEquals(6,jdbc.queryForObject("select count(*) from gcare_calendar_slot",Integer.class).intValue());
        assertEquals(6,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
    }
    @Test public void periodCountsPreserveFiltersAndPrivateBoundariesWithoutLoadingReasons()throws Exception{
        long middle=start+1800000;String available=UUID.randomUUID().toString();
        save(available,input(-1,"AVAILABLE",start,end).replace("\"합성 <literal> 사유\"","null"),201);
        save(UUID.randomUUID().toString(),input(-1,"BLOCKED",start,middle),201);
        save(UUID.randomUUID().toString(),input(-1,"BLOCKED",middle,end),201);
        String archived=UUID.randomUUID().toString();save(archived,input(-1,"BLOCKED",start,middle),201);
        mvc.perform(delete(root+"/"+archived).with(authentication(owner)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        JsonNode archivedView=json.readTree(mvc.perform(get(root+"/"+archived).with(authentication(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("ARCHIVED",archivedView.get("status").asText());assertFalse("archived slots are not applied",archivedView.get("effectiveForMatching").asBoolean());
        jdbc.update("update gcare_calendar_slot set reason_enc=? where kind='BLOCKED'",new byte[]{1,2,3});
        String boundaries=start+","+middle+","+end;Authentication admin=member("admin","Test",MemberRole.ADMIN);
        for(String uri:Arrays.asList(root,"/api/admin/calendar-slots")){
            Authentication actor=uri.equals(root)?owner:admin;
            JsonNode counts=json.readTree(mvc.perform(get(uri+"/counts").with(authentication(actor)).param("boundaries",boundaries).param("status","ALL"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
            assertEquals(4,counts.get("total").asInt());assertEquals(2,counts.get("periods").size());
            assertEquals(1,counts.get("periods").get(0).get("available").asInt());assertEquals(2,counts.get("periods").get(0).get("blocked").asInt());assertEquals(1,counts.get("periods").get(0).get("archived").asInt());
            assertEquals(1,counts.get("periods").get(1).get("blocked").asInt());assertEquals(0,counts.get("periods").get(1).get("archived").asInt());
            assertFalse(counts.toString().contains("reason"));assertFalse(counts.toString().contains("slotId"));
            mvc.perform(get(uri+"/counts").with(authentication(actor)).param("boundaries",start+","+start)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/admin/calendar-slots/counts").with(authentication(owner)).param("boundaries",boundaries)).andExpect(status().isForbidden());
        assertEquals(0,json.readTree(mvc.perform(get("/api/admin/calendar-slots/counts").with(authentication(admin)).param("boundaries",boundaries).param("memberId","other"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("total").asInt());
        StringBuilder oversized=new StringBuilder();for(int index=0;index<33;index++){if(index>0)oversized.append(',');oversized.append(start+index);}
        mvc.perform(get(root+"/counts").with(authentication(owner)).param("boundaries",oversized.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(root+"/counts").with(authentication(owner)).param("boundaries","1.5,2")).andExpect(status().isBadRequest());
        JsonNode filtered=json.readTree(mvc.perform(get(root+"/counts").with(authentication(owner)).param("boundaries",boundaries).param("kind","BLOCKED"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(2,filtered.get("total").asInt());assertEquals(0,filtered.get("periods").get(0).get("available").asInt());
        consents.changeOwn(owner,"calendar-terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(root+"/counts").with(authentication(owner)).param("boundaries",boundaries)).andExpect(status().isForbidden());
    }
    private final Authentication administrator=member("calendar-admin","Test",MemberRole.ADMIN);
    private final String adminRoot="/api/admin/calendar-slots";
    private String correction(long revision,long from,long to,String reason)throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();value.put("expectedRevision",revision);value.put("startAt",from);value.put("endAt",to);value.put("changeReason",reason);return json.writeValueAsString(value);
    }
    private JsonNode correct(String id,long revision,long from,long to,String reason,int expected)throws Exception {
        return json.readTree(mvc.perform(put(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).contentType("application/json").content(correction(revision,from,to,reason)))
            .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private JsonNode audit(String id)throws Exception {
        return json.readTree(mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(administrator))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test public void adminBlockedTimeCorrectionArchivesAtomicallyAndKeepsPrivateReason()throws Exception {
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        byte[] original=jdbc.queryForObject("select reason_enc from gcare_calendar_slot where slot_id=?",byte[].class,id);
        JsonNode updated=correct(id,0,start+2000,end,"합성 정정 <literal>",200);
        assertEquals(1,updated.get("revision").asLong());assertEquals("ADMIN",updated.get("source").asText());assertFalse(updated.has("reason"));
        assertArrayEquals(original,jdbc.queryForObject("select reason_enc from gcare_calendar_slot where slot_id=?",byte[].class,id));
        correct(id,0,start+2000,end,"합성 정정 <literal>",200);assertEquals(1,audit(id).get("total").asInt());
        correct(id,0,start+2000,end,"충돌 사유",409);
        JsonNode first=audit(id).get("items").get(0);assertEquals("calendar-admin",first.get("adminMemberId").asText());assertEquals(0,first.get("beforeRevision").asLong());assertEquals(1,first.get("afterRevision").asLong());assertEquals(start,first.get("beforeStartAt").asLong());assertFalse(first.has("changeReason"));
        String auditId=first.get("auditId").asText();
        mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(administrator)).param("q","calendar-admin").param("size","1").param("sort","revision,asc")).andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":1")));
        mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(administrator)).param("q","%")).andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(administrator)).param("action","ARCHIVED")).andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get(adminRoot+"/"+id+"/audit/"+auditId).with(authentication(administrator))).andExpect(status().isOk()).andExpect(content().string(containsString("합성 정정 <literal>")));
        assertFalse(new String(jdbc.queryForObject("select reason_enc from gcare_admin_audit where audit_id=?",byte[].class,auditId),java.nio.charset.StandardCharsets.UTF_8).contains("합성"));
        mvc.perform(get(root+"/"+id).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().string(containsString("합성 <literal> 사유"))).andExpect(content().string(containsString("\"source\":\"ADMIN\"")));
        String body="{\"changeReason\":\"합성 보관\"}";
        mvc.perform(delete(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).header("If-Match","\"0\"").contentType("application/json").content(body)).andExpect(status().isPreconditionFailed());
        for(int repeat=0;repeat<2;repeat++)mvc.perform(delete(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).header("If-Match","\"1\"").contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertEquals(2,audit(id).get("total").asInt());assertEquals(3,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
        correct(id,2,start,end,"재사용",409);
        mvc.perform(get(adminRoot+"/"+UUID.randomUUID()+"/audit/"+auditId).with(authentication(administrator))).andExpect(status().isNotFound());
    }
    @Test public void adminCorrectionInputRoleAndResourceBoundariesPreserveData()throws Exception {
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        for(Authentication actor:Arrays.asList(owner,member("user","Test",MemberRole.USER))) {
            mvc.perform(put(adminRoot+"/"+id).with(authentication(actor)).with(csrf()).contentType("application/json").content(correction(0,start+1,end,"정정"))).andExpect(status().isForbidden());
            mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(actor))).andExpect(status().isForbidden());
        }
        mvc.perform(put(adminRoot+"/"+id).with(authentication(administrator)).contentType("application/json").content(correction(0,start+1,end,"정정"))).andExpect(status().isForbidden());
        mvc.perform(put(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).accept("application/xml").contentType("application/json").content(correction(0,start+1,end,"정정"))).andExpect(status().isNotAcceptable());
        for(String reason:Arrays.asList(""," ","control"+(char)1," trailing"))correct(id,0,start+1,end,reason,400);
        correct(id,0,end,start,"정정",400);correct(id,-1,start+1,end,"정정",400);
        correct(UUID.randomUUID().toString(),0,start,end,"정정",404);
        String available=UUID.randomUUID().toString();save(available,"{\"kind\":\"AVAILABLE\",\"startAt\":"+start+",\"endAt\":"+end+",\"expectedRevision\":-1}",201);
        correct(available,0,start+1,end,"정정",409);
        mvc.perform(put(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).contentType("application/json").content(correction(0,start+1,end,"정정").replace("{","{\"memberId\":\"forged\","))).andExpect(status().isBadRequest());
        mvc.perform(get(adminRoot+"/"+id+"/audit").with(authentication(administrator)).param("sort","reason,asc")).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_admin_audit",Integer.class).intValue());
        assertEquals(0,jdbc.queryForObject("select revision from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());
    }
    @Test public void auditFailureRollsBackAdminSourceSnapshotAndArchive()throws Exception {
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        jdbc.execute("alter table gcare_admin_audit add constraint test_admin_audit_revision check (after_revision=0)");
        correct(id,0,start+1,end,"정정 실패",409);
        mvc.perform(delete(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).header("If-Match","\"0\"").contentType("application/json").content("{\"changeReason\":\"보관 실패\"}")).andExpect(status().isConflict());
        assertEquals(start,jdbc.queryForObject("select start_at from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());
        assertEquals(0,jdbc.queryForObject("select revision from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());assertEquals(0,audit(id).get("total").asInt());
        jdbc.execute("alter table gcare_admin_audit drop constraint test_admin_audit_revision");
        jdbc.execute("alter table gcare_calendar_history add constraint test_admin_snapshot_revision check (source_revision=0)");
        correct(id,0,start+2,end,"사본 실패",409);
        assertEquals(0,jdbc.queryForObject("select revision from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());assertEquals(0,audit(id).get("total").asInt());
    }

    @Test public void concurrentOwnerAndAdministratorCorrectionKeepsSingleChange()throws Exception {
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Future<Integer> adminWrite=pool.submit(()->{gate.await();return mvc.perform(put(adminRoot+"/"+id).with(authentication(administrator)).with(csrf()).contentType("application/json").content(correction(0,start+1000,end,"동시 정정"))).andReturn().getResponse().getStatus();});
            java.util.concurrent.Future<Integer> ownerWrite=pool.submit(()->{gate.await();return mvc.perform(put(root+"/"+id).with(authentication(owner)).with(csrf()).contentType("application/json").content(input(0,"BLOCKED",start+2000,end))).andReturn().getResponse().getStatus();});
            gate.countDown();int administratorStatus=adminWrite.get(10,java.util.concurrent.TimeUnit.SECONDS),ownerStatus=ownerWrite.get(10,java.util.concurrent.TimeUnit.SECONDS);List<Integer> statuses=new ArrayList<>(Arrays.asList(administratorStatus,ownerStatus));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
            assertEquals(1,jdbc.queryForObject("select revision from gcare_calendar_slot where slot_id=?",Long.class,id).longValue());assertEquals(2,jdbc.queryForObject("select count(*) from gcare_calendar_history",Integer.class).intValue());
            assertEquals(administratorStatus==200?1:0,audit(id).get("total").asInt());assertEquals(administratorStatus==200?"ADMIN":"CAREGIVER",jdbc.queryForObject("select change_source from gcare_calendar_slot where slot_id=?",String.class,id));
        } finally {pool.shutdownNow();}
        kr.gcare.service.AdminCalendarCorrectionInput request=new kr.gcare.service.AdminCalendarCorrectionInput();request.startAt=start;request.endAt=end;request.expectedRevision=1L;request.changeReason="직접 권한 확인";
        try{context.getBean(kr.gcare.service.CalendarSlotService.class).adminCorrect(owner,id,request);fail("Service must reject CAREGIVER");}catch(kr.gcare.service.CalendarSlotFailure failure){assertEquals(403,failure.getStatus());}
    }

    @Test public void administratorAuditPageBindsExistingSlotAndBlocksOtherRoles()throws Exception {
        String id=UUID.randomUUID().toString();save(id,input(-1,"BLOCKED",start,end),201);
        mvc.perform(get("/admin/calendar/"+id+"/audit").with(authentication(administrator))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-calendar-audit"))).andExpect(content().string(containsString("/api/admin/calendar-slots/"+id+"/audit")));
        mvc.perform(get("/admin/calendar/"+id+"/audit").with(authentication(owner))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/calendar/"+UUID.randomUUID()+"/audit").with(authentication(administrator))).andExpect(status().isNotFound()).andExpect(content().string(not(containsString("data-calendar-audit"))));
        mvc.perform(get("/admin/calendar/bad.uuid/audit").with(authentication(administrator))).andExpect(status().isBadRequest());
    }

}
