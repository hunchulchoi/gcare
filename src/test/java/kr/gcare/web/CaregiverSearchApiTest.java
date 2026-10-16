package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
public class CaregiverSearchApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private ProfileVisibilityService visibility;
    private MockMvc mvc;private JdbcTemplate jdbc;private ApprovedCaregiverFixture caregivers;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication user=member("search-user","Test",MemberRole.USER);
    private final Authentication admin=member("search-admin","Test",MemberRole.ADMIN);
    private long ruleRevision=-1;
    private static final long H=3600_000L,START=10_000*H,END=START+4*H;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);clean();
        jdbc.update("delete from gcare_profile_visibility_event");jdbc.update("delete from gcare_profile_visibility_rule");
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.profile.visibility-policy-version","vis-v1");
        policy.put("gcare.profile.visibility-allowed-fields","qualifications,careTypes,regionCodes,selfIntroduction,desiredHourlyRate,availableAgeBands,gender");
        policy.put("gcare.demand.required-fields","NONE");policy.put("gcare.child.required-fields","NONE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("search-policy",policy));
        caregivers=new ApprovedCaregiverFixture(context,jdbc);caregivers.clearData();
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
        rule("regionCodes","careTypes","qualifications","desiredHourlyRate","selfIntroduction","availableAgeBands");
    }
    @After public void cleanup() {
        if(caregivers!=null)caregivers.cleanup();
        if(jdbc!=null){clean();jdbc.update("delete from gcare_profile_visibility_event");jdbc.update("delete from gcare_profile_visibility_rule");
            jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");}
        if(context!=null)((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("search-policy");
    }
    private void clean() {
        for(String table:Arrays.asList("gcare_favorite_caregiver","gcare_satisfaction_review","gcare_calendar_slot_snapshot","gcare_calendar_slot","gcare_match_confirmed_schedule","gcare_match_event","gcare_match_request_child","gcare_match_request","gcare_demand_child_snapshot","gcare_care_demand_snapshot","gcare_demand_child","gcare_care_demand","gcare_child"))
            if(!jdbc.queryForList("select table_name from information_schema.tables where table_name=?",table.toUpperCase(Locale.ROOT)).isEmpty())jdbc.update("delete from "+table);
    }
    private void rule(String... fields) {
        ProfileVisibilityInput input=new ProfileVisibilityInput();input.expectedRevision=ruleRevision;input.policyVersion="vis-v1";input.visibleFields=Arrays.asList(fields);
        ruleRevision=((Number)visibility.save(admin,input).value.get("revision")).longValue();
    }
    private void caregiver(String id,String region,String type,String rate,String intro) {
        caregivers.customizeProfile(i->{i.regionCodes=Arrays.asList(region);i.careTypes=Arrays.asList(type);i.desiredHourlyRate=rate==null?null:new java.math.BigDecimal(rate);
            i.selfIntroduction=intro;i.qualifications=Arrays.asList("nurse");i.availableAgeBands=Arrays.asList("INFANT");i.activityTime="secret-time";});
        caregivers.approve(id);
    }
    private void slot(String member,String kind,long start,long end) {
        jdbc.update("insert into gcare_calendar_slot (slot_id,member_id,kind,start_at,end_at,revision,updated_at) values(?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),member,kind,start,end,0L,new Timestamp(System.currentTimeMillis()));
    }
    private JsonNode search(Authentication actor,String query,int expected) throws Exception {
        MockHttpServletRequestBuilder b=get("/api/caregivers"+(query.isEmpty()?"":"?"+query));if(actor!=null)b=b.with(authentication(actor));
        MvcResult r=mvc.perform(b).andExpect(status().is(expected)).andReturn();
        if(expected==401)return null;
        assertEquals("no-store",r.getResponse().getHeader("Cache-Control"));
        return json.readTree(r.getResponse().getContentAsString());
    }
    private List<String> ids(JsonNode result) {List<String> ids=new ArrayList<>();for(JsonNode item:result.get("items"))ids.add(item.get("caregiverId").asText());return ids;}
    private Set<String> idSet(JsonNode result){return new TreeSet<>(ids(result));}
    private String snapshot(Authentication owner,long start,long end) throws Exception {
        String child=id(mvc.perform(post("/api/children").with(authentication(owner)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"writeStatus\":\"COMPLETE\",\"expectedRevision\":-1}")).andReturn(),"childId");
        Map<String,Object> body=new LinkedHashMap<>();body.put("writeStatus","COMPLETE");body.put("expectedRevision",-1);body.put("careStartAt",start);body.put("careEndAt",end);
        body.put("multiChildCare",false);body.put("childIds",Collections.singletonList(child));
        String demand=id(mvc.perform(post("/api/care-demands").with(authentication(owner)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(json.writeValueAsString(body))).andReturn(),"demandId");
        return jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,demand);
    }
    private String id(MvcResult r,String field) throws Exception {assertEquals(201,r.getResponse().getStatus());return json.readTree(r.getResponse().getContentAsString()).get(field).asText();}
    private String request(Authentication owner,String snapshot,String caregiver) throws Exception {
        return id(mvc.perform(post("/api/match-requests").with(authentication(owner)).with(csrf()).contentType("application/json")
            .content("{\"demandSnapshotId\":\""+snapshot+"\",\"caregiverId\":\""+caregiver+"\"}")).andReturn(),"matchRequestId");
    }

    private void review(String caregiver,String usage,Integer score,boolean completed) {
        String demand=UUID.randomUUID().toString(),snapshot=UUID.randomUUID().toString(),id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at) values(?,?,?,?,?,?,?)",
            demand,"search-user",UUID.randomUUID().toString(),"COMPLETE",0,new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_care_demand_snapshot (demand_snapshot_id,demand_id,member_id,snapshot_no,source_revision,condition_payload,captured_at,address_detail_enc) values(?,?,?,?,?,?,?,?)",
            snapshot,demand,"search-user",1,0,"synthetic unread payload",new Timestamp(0),new byte[]{1,2,3});
        jdbc.update("insert into gcare_match_request (match_request_id,member_id,demand_id,demand_snapshot_id,caregiver_id,status,care_start_at,care_end_at,user_confirmed,caregiver_confirmed,user_confirmed_at,caregiver_confirmed_at,confirmed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"search-user",demand,snapshot,caregiver,"CONFIRMED",1000,2000,true,true,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
        jdbc.update("insert into gcare_satisfaction_review (match_request_id,reviewer_member_id,caregiver_id,usage_flag,unused_reason_code,score,review_text_enc,completed,reviewed_at,completed_at,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
            id,"search-user",caregiver,usage,"USED".equals(usage)?null:"MUTUAL_CANCEL",score,new byte[]{9,9,9},completed,new Timestamp(0),new Timestamp(0),new Timestamp(0),new Timestamp(0));
    }
    private void ratings() {
        caregiver("cs-r4","R1","INFANT","1","x");caregiver("cs-r2","R1","INFANT","1","x");caregiver("cs-r0","R1","INFANT","1","x");caregiver("cs-r5","R1","INFANT","1","x");
        for(int score:new int[]{5,4,4,4})review("cs-r4","USED",score,true);
        review("cs-r4","USED",1,false);review("cs-r4","UNUSED",null,true);
        review("cs-r2","USED",5,true);review("cs-r2","USED",5,true);
        for(int score:new int[]{5,5,4})review("cs-r5","USED",score,true);
    }
    private JsonNode item(JsonNode result,String id){for(JsonNode item:result.get("items"))if(id.equals(item.get("caregiverId").asText()))return item;fail("missing "+id);return null;}

    @Test public void itemsCarryMaskedDisplayLabelsAndNeverTheName() throws Exception {
        caregiver("cs-lbl-a","R1","INFANT","1","x");caregiver("cs-lbl-b","R1","INFANT","1","x");
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "cs-lbl-login","cs-lbl-a","김철수","x",true,new Timestamp(1000),new Timestamp(1000));
        try {
            JsonNode result=search(user,"sort=publishedAt,desc",200);
            assertEquals("김○○ 돌보미",item(result,"cs-lbl-a").get("displayLabel").asText());
            assertTrue(item(result,"cs-lbl-b").get("displayLabel").asText().matches("돌보미 \\d+"));
            assertFalse(result.toString().contains("김철수"));
        } finally {jdbc.update("delete from gcare_local_account_role");jdbc.update("delete from gcare_local_account");}
    }
    @Test public void searchItemsShowRoundedAverageOnlyFromThreeCompletedUsedReviews() throws Exception {
        ratings();JsonNode result=search(user,"",200);
        JsonNode four=item(result,"cs-r4").get("satisfaction");
        assertEquals(4.3,four.get("average").asDouble(),0.0001);assertEquals(4,four.get("count").asInt());assertFalse(four.get("insufficient").asBoolean());
        JsonNode five=item(result,"cs-r5").get("satisfaction");
        assertEquals(4.7,five.get("average").asDouble(),0.0001);assertEquals(3,five.get("count").asInt());assertFalse(five.get("insufficient").asBoolean());
        JsonNode two=item(result,"cs-r2").get("satisfaction");
        assertTrue(two.get("average").isNull());assertEquals(2,two.get("count").asInt());assertTrue(two.get("insufficient").asBoolean());
        JsonNode none=item(result,"cs-r0").get("satisfaction");
        assertTrue(none.get("average").isNull());assertEquals(0,none.get("count").asInt());assertTrue(none.get("insufficient").asBoolean());
        assertFalse(result.toString().contains("reviewText"));
    }
    @Test public void ratingSortPutsCaregiversWithoutAverageLastInBothDirections() throws Exception {
        ratings();
        JsonNode desc=search(user,"sort=rating,desc",200);
        assertEquals(Arrays.asList("cs-r5","cs-r4","cs-r0","cs-r2"),ids(desc));
        assertEquals("rating",desc.get("sortBasis").get("field").asText());assertTrue(desc.get("sortableFields").toString().contains("rating"));
        assertEquals(Arrays.asList("cs-r4","cs-r5","cs-r0","cs-r2"),ids(search(user,"sort=rating,asc",200)));
        JsonNode paged=search(user,"sort=rating,desc&page=1&size=2",200);assertEquals(Arrays.asList("cs-r0","cs-r2"),ids(paged));
        assertTrue(item(paged,"cs-r2").get("satisfaction").get("insufficient").asBoolean());
    }
    @Test public void publicProfileAndFavoritesShowTheSameSummary() throws Exception {
        ratings();
        MvcResult profile=mvc.perform(get("/api/caregivers/cs-r4/public-profile").with(authentication(user))).andExpect(status().isOk()).andReturn();
        JsonNode view=json.readTree(profile.getResponse().getContentAsString());
        assertEquals(4.3,view.get("satisfaction").get("average").asDouble(),0.0001);assertEquals(4,view.get("satisfaction").get("count").asInt());assertFalse(view.get("satisfaction").get("insufficient").asBoolean());
        JsonNode lacking=json.readTree(mvc.perform(get("/api/caregivers/cs-r2/public-profile").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(lacking.get("satisfaction").get("average").isNull());assertEquals(2,lacking.get("satisfaction").get("count").asInt());assertTrue(lacking.get("satisfaction").get("insufficient").asBoolean());
        assertFalse(profile.getResponse().getContentAsString().contains("reviewText"));
        for(String id:new String[]{"cs-r4","cs-r2"})mvc.perform(put("/api/user/favorite-caregivers/"+id).with(authentication(user)).with(csrf())).andExpect(status().isOk());
        JsonNode favorites=json.readTree(mvc.perform(get("/api/user/favorite-caregivers").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(4,item(favorites,"cs-r4").get("satisfaction").get("count").asInt());assertEquals(4.3,item(favorites,"cs-r4").get("satisfaction").get("average").asDouble(),0.0001);
        assertTrue(item(favorites,"cs-r2").get("satisfaction").get("insufficient").asBoolean());
    }
    @Test public void onlyCurrentlyApprovedCaregiversWithPublicProfileAreListedWithPublicFieldsOnly() throws Exception {
        caregiver("cs-a","R1","INFANT","12000","hello");caregiver("cs-b","R1","INFANT","9000","hi");
        caregivers.resubmit("cs-pending");
        caregiver("cs-supp","R1","INFANT","1","x");caregivers.decide("cs-supp","SUPPLEMENT",null,null);
        caregiver("cs-exp","R1","INFANT","1","x");caregivers.decide("cs-exp","APPROVE","2000-01-01","2000-12-31");
        JsonNode result=search(user,"",200);
        assertEquals(new TreeSet<>(Arrays.asList("cs-a","cs-b")),idSet(result));
        assertEquals(2,result.get("total").asInt());
        JsonNode first=result.get("items").get(0);
        assertEquals("2999-12-31",first.get("approval").get("validUntil").asText());
        assertTrue(first.get("fields").has("regionCodes"));
        String body=result.toString();assertFalse(body.contains("secret-time"));assertFalse(first.get("fields").has("gender"));assertFalse(body.contains("activityTime"));
        assertEquals("publishedAt",result.get("sortBasis").get("field").asText());assertEquals("desc",result.get("sortBasis").get("direction").asText());
        assertEquals("caregiverId asc",result.get("sortBasis").get("tieBreaker").asText());
    }
    @Test public void rolesAreEnforcedAndOwnIdentifierIsNotListed() throws Exception {
        caregiver("search-user","R1","INFANT","1","x");caregiver("cs-r","R1","INFANT","1","x");
        search(null,"",401);search(member("cs-r","Test",MemberRole.CAREGIVER),"",403);search(admin,"",403);
        assertEquals(Collections.singletonList("cs-r"),ids(search(user,"",200)));
    }
    @Test public void filtersApplyOnlyToVisiblePublicFields() throws Exception {
        caregiver("cs-1","R1","INFANT","9000","quiet nurse");caregiver("cs-2","R2","ELDER","15000","energetic");caregiver("cs-3","R1","ELDER","20000","calm");
        assertEquals(new TreeSet<>(Arrays.asList("cs-1","cs-3")),idSet(search(user,"regionCode=R1",200)));
        assertEquals(Collections.singletonList("cs-2"),ids(search(user,"regionCode=R2&careType=ELDER",200)));
        assertEquals(new TreeSet<>(Arrays.asList("cs-1","cs-2")),idSet(search(user,"maxHourlyRate=15000",200)));
        assertEquals(Collections.singletonList("cs-2"),ids(search(user,"q=ENERGETIC",200)));
        assertEquals(Collections.singletonList("cs-3"),ids(search(user,"q=cs-3",200)));
        assertEquals(3,search(user,"qualification=nurse&ageBand=INFANT",200).get("total").asInt());
        rule("regionCodes");
        assertEquals("filter on a field outside the visibility rule cannot match",0,search(user,"careType=INFANT",200).get("total").asInt());
        assertEquals(2,search(user,"regionCode=R1",200).get("total").asInt());
        assertFalse(search(user,"",200).get("filterableFields").toString().contains("careType"));
    }
    @Test public void blockedConfirmedAndDeclaredAvailabilityShapeThePeriodSearch() throws Exception {
        for(String id:new String[]{"cs-free","cs-blocked","cs-confirmed","cs-declared","cs-partial","cs-edge"})caregiver(id,"R1","INFANT","1","x");
        slot("cs-blocked","BLOCKED",START+H,START+2*H);
        slot("cs-edge","BLOCKED",END,END+H);
        slot("cs-declared","AVAILABLE",START-H,START+2*H);slot("cs-declared","AVAILABLE",START+2*H,END+H);
        slot("cs-partial","AVAILABLE",START,START+2*H);
        Authentication other=member("search-other","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        String id=request(other,snapshot(other,START+H,START+2*H),"cs-confirmed");
        jdbc.update("update gcare_match_request set status='CONFIRMED' where match_request_id=?",id);
        String period="careStartAt="+START+"&careEndAt="+END;
        JsonNode result=search(user,period,200);
        assertEquals(new TreeSet<>(Arrays.asList("cs-free","cs-declared","cs-partial","cs-edge")),idSet(result));
        Map<String,String> availability=new HashMap<>();for(JsonNode item:result.get("items"))availability.put(item.get("caregiverId").asText(),item.get("availability").asText());
        assertEquals("DECLARED",availability.get("cs-declared"));assertEquals("NOT_DECLARED",availability.get("cs-free"));assertEquals("NOT_DECLARED",availability.get("cs-partial"));
        assertEquals(Collections.singletonList("cs-declared"),ids(search(user,period+"&declaredAvailable=true",200)));
        JsonNode sorted=search(user,period+"&sort=availability,desc",200);
        assertEquals("cs-declared",ids(sorted).get(0));assertEquals("availability",sorted.get("sortBasis").get("field").asText());
        assertEquals(Arrays.asList("cs-edge","cs-free","cs-partial"),ids(sorted).subList(1,4));
        assertEquals("without a period availability is not evaluated",6,search(user,"",200).get("total").asInt());
        assertEquals("NOT_REQUESTED",search(user,"",200).get("items").get(0).get("availability").asText());
    }
    @Test public void sortingIsDeterministicWithExplicitBasisAndTieBreaker() throws Exception {
        caregiver("cs-z","R1","INFANT","9000","x");caregiver("cs-m","R1","INFANT","9000","x");caregiver("cs-a","R1","INFANT","5000","x");caregiver("cs-n","R1","INFANT",null,"x");
        JsonNode rate=search(user,"sort=hourlyRate,asc",200);
        assertEquals(Arrays.asList("cs-a","cs-m","cs-z","cs-n"),ids(rate));
        assertEquals("hourlyRate",rate.get("sortBasis").get("field").asText());
        assertEquals(Arrays.asList("cs-m","cs-z","cs-a","cs-n"),ids(search(user,"sort=hourlyRate,desc",200)));
        jdbc.update("update gcare_profile_public set published_at=?",new Timestamp(1000));
        assertEquals("equal publishedAt falls back to caregiverId asc",Arrays.asList("cs-a","cs-m","cs-n","cs-z"),ids(search(user,"sort=publishedAt,desc",200)));
        JsonNode page=search(user,"sort=publishedAt,desc&page=1&size=2",200);
        assertEquals(Arrays.asList("cs-n","cs-z"),ids(page));assertEquals(4,page.get("total").asInt());assertEquals(1,page.get("page").asInt());
    }
    @Test public void sortOnHiddenRateFieldIsRejected() throws Exception {
        caregiver("cs-h","R1","INFANT","1","x");rule("regionCodes");
        search(user,"sort=hourlyRate,asc",400);
    }
    @Test public void invalidParametersAreRejected() throws Exception {
        for(String bad:new String[]{"sort=name,asc","sort=publishedAt","page=-1","size=0","size=101","careStartAt=1","careStartAt=5&careEndAt=5","careStartAt=x&careEndAt=9",
                "maxHourlyRate=abc","regionCode="+new String(new char[70]).replace('\0','a'),"declaredAvailable=maybe","demandSnapshotId=nope","declaredAvailable=true","sort=availability,desc"})
            search(user,bad,400);
    }
    @Test public void demandSnapshotAddsOwnedRemainingSlotsAndPeriod() throws Exception {
        String snapshot=snapshot(user,START,END);
        for(String id:new String[]{"cs-s1","cs-s2","cs-s3"})caregiver(id,"R1","INFANT","1","x");
        JsonNode before=search(user,"demandSnapshotId="+snapshot,200);
        assertEquals(3,before.get("demandSlots").get("remainingSlots").asInt());assertEquals(0,before.get("demandSlots").get("activeCount").asInt());
        assertEquals(START,before.get("period").get("careStartAt").asLong());
        request(user,snapshot,"cs-s1");
        JsonNode after=search(user,"demandSnapshotId="+snapshot,200);
        assertEquals(2,after.get("demandSlots").get("remainingSlots").asInt());
        for(JsonNode item:after.get("items"))assertEquals("cs-s1".equals(item.get("caregiverId").asText()),item.get("alreadyRequested").asBoolean());
        Authentication other=member("search-other","Test",MemberRole.USER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        search(other,"demandSnapshotId="+snapshot,404);
        assertFalse("no slot info without a snapshot",search(user,"",200).has("demandSlots"));
    }
}
