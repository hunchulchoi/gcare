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
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class CareDemandApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private kr.gcare.security.SensitiveFieldCipher cipher;
    private MockMvc mvc; private JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private final Authentication user = member("demand-owner", "Test", MemberRole.USER);
    private Map<String,Object> policy;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_demand_child");jdbc.update("delete from gcare_care_demand");jdbc.update("delete from gcare_child");
        jdbc.execute("alter table gcare_consent_history drop constraint if exists test_history_revision");
        jdbc.update("delete from gcare_consent_history"); jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        policy=new HashMap<>();policy.put("gcare.consent.address-item-code","terms");
        policy.put("gcare.demand.required-fields","addressDetail,regionCode,careType");
        policy.put("gcare.demand.deletion-mode","ARCHIVE");
        policy.put("gcare.child.required-fields","gender,relation,birthYearMonth");policy.put("gcare.child.deletion-mode","ARCHIVE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("demand-test-policy",policy));
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private String payload(long revision) {
        return "{\"addressDetail\":\"synthetic-address\",\"regionCode\":\"test-region\",\"preferredPool\":\"test-pool\","
            +"\"contactableTime\":\"test-time\",\"careType\":\"test-type\",\"careStartAt\":1893456000000,\"careEndAt\":1893459600000,"
            +"\"multiChildCare\":false,\"cctvPresent\":false,\"childIds\":[],\"writeStatus\":\"DRAFT\",\"expectedRevision\":"+revision+"}";
    }
    private JsonNode create(String key) throws Exception {
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",key).contentType("application/json").content(payload(-1)))
            .andExpect(status().isCreated()).andReturn();return json.readTree(r.getResponse().getContentAsString());
    }
    @Test public void savesEncryptedAddressAndIdempotentDraft() throws Exception {
        String key=UUID.randomUUID().toString();JsonNode a=create(key);JsonNode b=create(key);
        assertEquals(a.get("demandId"),b.get("demandId"));
        byte[] packet=jdbc.queryForObject("select address_detail_enc from gcare_care_demand where demand_id=?",byte[].class,a.get("demandId").asText());
        assertFalse(new String(packet,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-address"));
        mvc.perform(get("/api/care-demands/"+a.get("demandId").asText()).with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-address")));
        mvc.perform(get("/api/care-demands").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("synthetic-address"))));
    }
    @Test public void unsupportedResponseFormatDoesNotCreateDemand() throws Exception {
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).accept("application/xml")
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(payload(-1)))
            .andExpect(status().isNotAcceptable());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_care_demand",Integer.class).intValue());
    }
    @Test public void deniesOtherOwnerAndInvalidSchedule() throws Exception {
        String id=create(UUID.randomUUID().toString()).get("demandId").asText();
        mvc.perform(get("/api/care-demands/"+id).with(authentication(member("other", "Test",MemberRole.USER))))
            .andExpect(status().isNotFound());
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(0).replace("1893459600000","1893456000000"))).andExpect(status().isBadRequest());
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(7))).andExpect(status().isConflict());
    }
    @Test public void missingAddressAndCompletionPoliciesFailClosed() throws Exception {
        policy.put("gcare.consent.address-item-code","");
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(payload(-1))).andExpect(status().isServiceUnavailable());
        policy.put("gcare.consent.address-item-code","terms");
        String id=create(UUID.randomUUID().toString()).get("demandId").asText();
        policy.put("gcare.demand.required-fields","");
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(payload(0).replace("DRAFT","COMPLETE"))).andExpect(status().isServiceUnavailable());
    }
    @Test public void archiveAndCsrfAreConditional() throws Exception {
        String id=create(UUID.randomUUID().toString()).get("demandId").asText();
        mvc.perform(delete("/api/care-demands/"+id).with(authentication(user)).header("If-Match","\"0\""))
            .andExpect(status().isForbidden());
        mvc.perform(delete("/api/care-demands/"+id).with(authentication(user)).with(csrf()).header("If-Match","\"8\""))
            .andExpect(status().isPreconditionFailed());
        mvc.perform(delete("/api/care-demands/"+id).with(authentication(user)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/care-demands/"+id).with(authentication(user))).andExpect(status().isNotFound());
    }
    private String createChild(Authentication actor) throws Exception {
        String body="{\"gender\":\"test\",\"relation\":\"test\",\"birthYearMonth\":\"2020-05\",\"writeStatus\":\"COMPLETE\",\"expectedRevision\":-1}";
        MvcResult r=mvc.perform(post("/api/children").with(authentication(actor)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("childId").asText();
    }
    @Test public void ownChildLinkCompletesAndBlocksReferencedChildArchive() throws Exception {
        String child=createChild(user);
        String body=payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]");
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn();
        String id=json.readTree(r.getResponse().getContentAsString()).get("demandId").asText();
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(body.replace("DRAFT","COMPLETE").replace("\"expectedRevision\":-1","\"expectedRevision\":0")))
            .andExpect(status().isOk()).andExpect(content().string(containsString(child)));
        mvc.perform(delete("/api/children/"+child).with(authentication(user)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isConflict());
    }
    @Test public void foreignAndRepeatedChildLinksAreRejected() throws Exception {
        Authentication other=member("foreign-child-owner","Test",MemberRole.USER);
        consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);String foreign=createChild(other);
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+foreign+"\"]")))
            .andExpect(status().isBadRequest());
        String own=createChild(user);
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+own+"\",\""+own+"\"]")))
            .andExpect(status().isBadRequest());
    }
    @Test public void twoChildCompletionRequiresMatchingMultiChildFlag() throws Exception {
        String a=createChild(user),b=createChild(user);
        String body=payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+a+"\",\""+b+"\"]").replace("DRAFT","COMPLETE");
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body.replace("\"multiChildCare\":false","\"multiChildCare\":true")))
            .andExpect(status().isCreated()).andReturn();
        JsonNode result=json.readTree(r.getResponse().getContentAsString());assertEquals(2,result.get("childIds").size());
    }
    @After public void clearSnapshots() {
        if (!jdbc.queryForList("select table_name from information_schema.tables where table_name='GCARE_CARE_DEMAND_SNAPSHOT'").isEmpty()) {
            jdbc.update("delete from gcare_demand_child_snapshot");
            jdbc.update("delete from gcare_care_demand_snapshot");
        }
    }
    @Test public void completeCapturesImmutableConditionsAndChildrenWithoutRetryDuplicates() throws Exception {
        String child=createChild(user), other=createChild(user), key=UUID.randomUUID().toString();
        policy.put("gcare.consent.sensitive-item-code","terms");
        byte[] allergy=cipher.encrypt("synthetic-allergy",child,"demand-owner","allergy");
        jdbc.update("update gcare_child set allergy_enc=? where child_id=?",allergy,child);
        String body=payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE");
        MvcResult created=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn();
        String id=json.readTree(created.getResponse().getContentAsString()).get("demandId").asText();
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot where demand_id=?",Integer.class,id).intValue());
        String snapshot=jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
        String conditions=jdbc.queryForObject("select condition_payload from gcare_care_demand_snapshot where demand_snapshot_id=?",String.class,snapshot);
        String childCopy=jdbc.queryForObject("select child_payload from gcare_demand_child_snapshot where demand_snapshot_id=? and child_id=?",String.class,snapshot,child);
        assertEquals("test-region",json.readTree(conditions).get("regionCode").asText());
        assertEquals(1893456000000L,json.readTree(conditions).get("careStartAt").asLong());
        assertEquals("2020-05",json.readTree(childCopy).get("birthYearMonth").asText());
        assertFalse(childCopy.contains("synthetic-allergy"));
        assertEquals("synthetic-allergy",cipher.decrypt(json.readTree(childCopy).get("allergyEnc").binaryValue(),child,"demand-owner","allergy"));
        assertFalse(conditions.contains("synthetic-address"));
        byte[] address=jdbc.queryForObject("select address_detail_enc from gcare_care_demand_snapshot where demand_snapshot_id=?",byte[].class,snapshot);
        assertFalse(new String(address,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-address"));
        assertEquals("synthetic-address",cipher.decrypt(address,snapshot,"demand-owner","addressDetail"));
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(body.replace("\"expectedRevision\":-1","\"expectedRevision\":0"))).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot",Integer.class).intValue());
        String changed=body.replace(child,other).replace("test-region","changed-region").replace("synthetic-address","changed-address")
            .replace("\"expectedRevision\":-1","\"expectedRevision\":0");
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(changed)).andExpect(status().isOk());
        assertEquals(Arrays.asList(1,2),jdbc.queryForList("select snapshot_no from gcare_care_demand_snapshot where demand_id=? order by snapshot_no",Integer.class,id));
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(changed.replace("COMPLETE","DRAFT").replace("\"expectedRevision\":0","\"expectedRevision\":1"))).andExpect(status().isOk());
        mvc.perform(put("/api/children/"+child).with(authentication(user)).with(csrf()).contentType("application/json")
            .content("{\"gender\":\"changed\",\"relation\":\"changed\",\"birthYearMonth\":\"2021-06\",\"writeStatus\":\"COMPLETE\",\"expectedRevision\":0}"))
            .andExpect(status().isOk());
        mvc.perform(delete("/api/care-demands/"+id).with(authentication(user)).with(csrf()).header("If-Match","\"2\""))
            .andExpect(status().isNoContent());
        assertEquals(conditions,jdbc.queryForObject("select condition_payload from gcare_care_demand_snapshot where demand_snapshot_id=?",String.class,snapshot));
        assertEquals(childCopy,jdbc.queryForObject("select child_payload from gcare_demand_child_snapshot where demand_snapshot_id=?",String.class,snapshot));
        assertArrayEquals(address,jdbc.queryForObject("select address_detail_enc from gcare_care_demand_snapshot where demand_snapshot_id=?",byte[].class,snapshot));
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot",Integer.class).intValue());
    }
    @Test public void draftDoesNotCaptureAndCompletionTransitionDoes() throws Exception {
        String child=createChild(user),id=create(UUID.randomUUID().toString()).get("demandId").asText();
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot",Integer.class).intValue());
        String body=payload(0).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE");
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
            .content(body)).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select snapshot_no from gcare_care_demand_snapshot where demand_id=?",Integer.class,id).intValue());
    }
    @Test public void failedSnapshotInsertRollsBackCurrentDemandAndAllCopies() throws Exception {
        String child=createChild(user),id=create(UUID.randomUUID().toString()).get("demandId").asText();
        String body=payload(0).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE");
        jdbc.execute("alter table gcare_demand_child_snapshot add constraint test_snapshot_failure check (child_id <> '"+child+"')");
        try {
            mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json")
                .content(body)).andExpect(status().isConflict());
            assertEquals("DRAFT",jdbc.queryForObject("select write_status from gcare_care_demand where demand_id=?",String.class,id));
            assertEquals(0L,jdbc.queryForObject("select revision from gcare_care_demand where demand_id=?",Long.class,id).longValue());
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot",Integer.class).intValue());
            assertEquals(0,jdbc.queryForObject("select count(*) from gcare_demand_child_snapshot",Integer.class).intValue());
        } finally {jdbc.execute("alter table gcare_demand_child_snapshot drop constraint test_snapshot_failure");}
    }
    private String createCompletedDemand() throws Exception {
        String child=createChild(user);
        String body=payload(-1).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE");
        MvcResult r=mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("demandId").asText();
    }
    @Test public void snapshotHistoryPagesAndReadsArchivedDemandWithoutSensitiveFields() throws Exception {
        String id=createCompletedDemand();
        String first=jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
        String child=jdbc.queryForObject("select child_id from gcare_demand_child_snapshot where demand_snapshot_id=?",String.class,first);
        String next=payload(0).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE").replace("test-region","next-region");
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json").content(next)).andExpect(status().isOk());
        mvc.perform(delete("/api/care-demands/"+id).with(authentication(user)).with(csrf()).header("If-Match","\"1\""))
            .andExpect(status().isNoContent());
        String path="/api/care-demands/"+id+"/snapshots";
        MvcResult page=mvc.perform(get(path).param("size","1").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn();
        JsonNode list=json.readTree(page.getResponse().getContentAsString());
        assertEquals(2,list.get("total").asInt());assertEquals(0,list.get("page").asInt());assertEquals(1,list.get("size").asInt());
        assertEquals(2,list.get("items").get(0).get("snapshotNo").asInt());assertEquals(1,list.get("items").get(0).get("childCount").asInt());
        MvcResult second=mvc.perform(get(path).param("page","1").param("size","1").with(authentication(user))).andExpect(status().isOk()).andReturn();
        assertEquals(1,json.readTree(second.getResponse().getContentAsString()).get("items").get(0).get("snapshotNo").asInt());
        MvcResult empty=mvc.perform(get(path).param("page","2").param("size","1").with(authentication(user))).andExpect(status().isOk()).andReturn();
        assertEquals(0,json.readTree(empty.getResponse().getContentAsString()).get("items").size());
        MvcResult detail=mvc.perform(get(path+"/"+first).with(authentication(user))).andExpect(status().isOk()).andReturn();
        JsonNode view=json.readTree(detail.getResponse().getContentAsString());
        assertEquals("test-region",view.get("regionCode").asText());assertEquals(1893456000000L,view.get("careStartAt").asLong());
        assertEquals("2020-05",view.get("children").get(0).get("birthYearMonth").asText());
        for(String body:Arrays.asList(page.getResponse().getContentAsString(),detail.getResponse().getContentAsString())) {
            assertFalse(body.contains("address"));assertFalse(body.contains("Enc"));assertFalse(body.contains("allergy"));
            assertFalse(body.contains("conditionPayload"));assertFalse(body.contains("childPayload"));assertFalse(body.contains("memberId"));
        }
    }
    @Test public void snapshotReadsEnforceOwnerRoleConsentAndParentBinding() throws Exception {
        String id=createCompletedDemand(),otherId=createCompletedDemand();
        String snapshot=jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
        String path="/api/care-demands/"+id+"/snapshots";
        for(String url:Arrays.asList(path,path+"/"+snapshot)) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).with(authentication(member("demand-owner","Test",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(authentication(member("other","Test",MemberRole.USER)))).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/care-demands/"+otherId+"/snapshots/"+snapshot).with(authentication(user))).andExpect(status().isNotFound());
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(path).with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(get(path+"/"+snapshot).with(authentication(user))).andExpect(status().isForbidden());
    }
    private JsonNode snapshotList(String path,String... params) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request=get(path).with(authentication(user));
        for(int i=0;i<params.length;i+=2)request.param(params[i],params[i+1]);
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test public void snapshotListSearchesFiltersAndSortsOnServerWithoutChangingSnapshots() throws Exception {
        String id=createCompletedDemand();
        String first=jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
        String child=jdbc.queryForObject("select child_id from gcare_demand_child_snapshot where demand_snapshot_id=?",String.class,first);
        String next=payload(0).replace("\"childIds\":[]","\"childIds\":[\""+child+"\"]").replace("DRAFT","COMPLETE").replace("test-region","next-region");
        mvc.perform(put("/api/care-demands/"+id).with(authentication(user)).with(csrf()).contentType("application/json").content(next)).andExpect(status().isOk());
        jdbc.update("update gcare_care_demand_snapshot set captured_at=? where demand_snapshot_id=?",new Timestamp(1000000000000L),first);
        String path="/api/care-demands/"+id+"/snapshots";
        assertEquals(2,snapshotList(path).get("items").get(0).get("snapshotNo").asInt());
        assertEquals(1,snapshotList(path,"sort","snapshotNo,asc").get("items").get(0).get("snapshotNo").asInt());
        assertEquals(1,snapshotList(path,"sort","capturedAt,asc").get("items").get(0).get("snapshotNo").asInt());
        assertEquals(2,snapshotList(path,"sort","capturedAt,desc").get("items").get(0).get("snapshotNo").asInt());
        JsonNode searched=snapshotList(path,"q","1");
        assertEquals(1,searched.get("total").asInt());assertEquals(1,searched.get("items").get(0).get("snapshotNo").asInt());
        JsonNode recent=snapshotList(path,"capturedFrom","1500000000000");
        assertEquals(1,recent.get("total").asInt());assertEquals(2,recent.get("items").get(0).get("snapshotNo").asInt());
        long captured=snapshotList(path,"sort","snapshotNo,asc").get("items").get(0).get("capturedAt").asLong();
        JsonNode old=snapshotList(path,"capturedFrom",String.valueOf(captured),"capturedTo",String.valueOf(captured+1));
        assertEquals(1,old.get("total").asInt());assertEquals(first,old.get("items").get(0).get("demandSnapshotId").asText());
        assertEquals(0,snapshotList(path,"q","9").get("total").asInt());
        for(String[] params:new String[][]{{"sort","careType,asc"},{"sort","snapshotNo"},{"sort","snapshotNo,up"},{"q","abc"},{"q","12345678901234567890"},
                {"capturedFrom","-1"},{"capturedTo","x"},{"capturedFrom","20","capturedTo","10"}}) {
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request=get(path).with(authentication(user));
            for(int i=0;i<params.length;i+=2)request.param(params[i],params[i+1]);
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_care_demand_snapshot where demand_id=?",Integer.class,id).intValue());
    }
    @Test public void snapshotPageRendersPersistedRowsAndContextPathModuleRoot() throws Exception {
        String id=createCompletedDemand();
        mvc.perform(get("/gcare/user/care-demands/"+id+"/snapshots").contextPath("/gcare").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("data-demand-snapshots")))
            .andExpect(content().string(containsString("data-api-url=\"/gcare/api/care-demands/"+id+"/snapshots\"")))
            .andExpect(content().string(containsString("<td>#1</td>")))
            .andExpect(content().string(not(containsString("synthetic-address"))));
    }
    @Test public void snapshotPageBoundsAndEmptyDraftHistory() throws Exception {
        String path="/api/care-demands/"+create(UUID.randomUUID().toString()).get("demandId").asText()+"/snapshots";
        MvcResult empty=mvc.perform(get(path).with(authentication(user))).andExpect(status().isOk()).andReturn();
        assertEquals(0,json.readTree(empty.getResponse().getContentAsString()).get("total").asInt());
        for(String[] params:new String[][]{{"page","-1"},{"page","1000001"},{"size","0"},{"size","101"},{"page","x"}})
            mvc.perform(get(path).param(params[0],params[1]).with(authentication(user))).andExpect(status().isBadRequest());
    }
    @Test public void snapshotReadsIgnoreUnknownPayloadFieldsAndNeverRequireDecryptionKeys() throws Exception {
        String id=createCompletedDemand();
        String snapshot=jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?",String.class,id);
        com.fasterxml.jackson.databind.node.ObjectNode conditions=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(
            jdbc.queryForObject("select condition_payload from gcare_care_demand_snapshot where demand_snapshot_id=?",String.class,snapshot));
        conditions.put("addressDetail","secret-address-marker");conditions.put("memberId","secret-owner-marker");
        jdbc.update("update gcare_care_demand_snapshot set condition_payload=? where demand_snapshot_id=?",json.writeValueAsString(conditions),snapshot);
        com.fasterxml.jackson.databind.node.ObjectNode child=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(
            jdbc.queryForObject("select child_payload from gcare_demand_child_snapshot where demand_snapshot_id=?",String.class,snapshot));
        child.put("allergyEnc","secret-envelope-marker");child.put("notes","secret-notes-marker");
        jdbc.update("update gcare_demand_child_snapshot set child_payload=? where demand_snapshot_id=?",json.writeValueAsString(child),snapshot);
        policy.put("gcare.crypto.active-key-id","");policy.put("gcare.consent.address-item-code","");
        for(String url:Arrays.asList("/api/care-demands/"+id+"/snapshots","/api/care-demands/"+id+"/snapshots/"+snapshot)) {
            MvcResult result=mvc.perform(get(url).with(authentication(user))).andExpect(status().isOk()).andReturn();
            assertFalse(result.getResponse().getContentAsString().contains("secret-"));
        }
    }
    @Test public void demandCardsShowCareTypeLabelAndDateRangeInsteadOfRunningNumbersOrRawCodes() throws Exception {
        mvc.perform(get("/user/care-demands").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("class=\"empty-state\"")))
            .andExpect(content().string(containsString("등록된 수요가 없습니다.")));
        mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content(payload(-1).replace("test-type","AFTER_SCHOOL").replace("test-region","SEOUL-GN")))
            .andExpect(status().isCreated());
        mvc.perform(get("/user/care-demands").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("방과후 돌봄 · 1월 1일 09:00–10:00")))
            .andExpect(content().string(containsString("서울 강남구")))
            .andExpect(content().string(containsString("방과후 돌봄 1월 1일 ")))
            .andExpect(content().string(not(containsString("돌봄 수요 1"))))
            .andExpect(content().string(not(containsString("AFTER_SCHOOL"))))
            .andExpect(content().string(not(containsString("SEOUL-GN"))))
            .andExpect(content().string(not(containsString("class=\"empty-state\""))));
    }
    @Test public void demandPageAndPolicyExposeSafeFormMetadata() throws Exception {
        mvc.perform(get("/user/care-demands").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-demand-manager")))
            .andExpect(content().string(containsString("aria-labelledby=\"demand-modal-title\"")))
            .andExpect(content().string(containsString("aria-modal=\"true\"")));
        mvc.perform(get("/api/care-demands/form-policy").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"completeAvailable\":true")));
        policy.put("gcare.demand.required-fields","");
        mvc.perform(get("/api/care-demands/form-policy").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"completeAvailable\":false")));
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/user/care-demands").with(authentication(user))).andExpect(status().isForbidden())
            .andExpect(content().string(not(containsString("data-demand-manager"))));
    }
}
