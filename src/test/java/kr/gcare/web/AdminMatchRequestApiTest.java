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
        for(String table:Arrays.asList("gcare_match_confirmed_schedule","gcare_match_event","gcare_match_request_child","gcare_match_request","gcare_demand_child_snapshot","gcare_care_demand_snapshot","gcare_demand_child","gcare_care_demand","gcare_child"))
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
        Set<String> fields=new HashSet<>(Arrays.asList("matchRequestId","demandSnapshotId","memberId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause"));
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
    @Test public void nameFilterFailsExplicitlyUntilVerifiedMemberDirectoryExists()throws Exception {
        JsonNode result=list();assertTrue(result.has("nameSearchAvailable"));assertFalse(result.get("nameSearchAvailable").asBoolean());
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
}
