package kr.gcare.web;

import java.sql.Timestamp;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class AdminMemberDirectoryApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("directory-admin","Synthetic",MemberRole.ADMIN);
    private final String caregivers="/api/admin/caregivers",users="/api/admin/care-users";
    @Before public void setup(){jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    private void profile(String owner,long updated){
        jdbc.update("insert into gcare_profile_working (member_id,profile_id,payload_enc,revision,evidence_revision,updated_at) values(?,?,?,?,?,?)",
            owner,UUID.randomUUID().toString(),new byte[]{1,2,3},0,0,new Timestamp(updated));
    }
    private void submission(String owner,int number,long submitted){
        jdbc.update("insert into gcare_profile_revision (submission_id,member_id,submission_no,source_revision,request_key,payload_enc,policy_version,required_fields,submitted_at) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),owner,number,number,UUID.randomUUID().toString(),new byte[]{4,5,6},"synthetic","NONE",new Timestamp(submitted));
    }
    private void demand(String owner,boolean archived,long updated){
        jdbc.update("insert into gcare_care_demand (demand_id,member_id,create_request_key,write_status,revision,created_at,updated_at,archived_at,address_detail_enc) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),owner,UUID.randomUUID().toString(),"DRAFT",0,new Timestamp(1000),new Timestamp(updated),archived?new Timestamp(updated):null,new byte[]{7,8,9});
    }
    private void child(String owner,boolean archived){
        jdbc.update("insert into gcare_child (child_id,member_id,create_request_key,write_status,revision,created_at,updated_at,archived_at,allergy_enc) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(),owner,UUID.randomUUID().toString(),"DRAFT",0,new Timestamp(1000),new Timestamp(2000),archived?new Timestamp(2000):null,new byte[]{10,11,12});
    }
    private JsonNode list(String path,String... params)throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request=get(path).with(authentication(admin));
        for(int i=0;i<params.length;i+=2)request.param(params[i],params[i+1]);
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    private void fields(JsonNode item,String... expected){Set<String> actual=new HashSet<>();item.fieldNames().forEachRemaining(actual::add);assertEquals(new HashSet<>(Arrays.asList(expected)),actual);}
    @Test public void caregiverRowsUseWorkingMetadataAndSubmissionCountsWithoutDecrypting()throws Exception {
        profile("cg-a",2000);profile("cg-b",3000);submission("cg-a",1,1000);submission("cg-a",2,2000);
        JsonNode result=list(caregivers,"size","1");assertEquals(2,result.get("total").asInt());assertTrue(result.get("nameSearchAvailable").asBoolean());assertTrue(result.get("memberDirectoryAvailable").asBoolean());
        assertEquals("ACCOUNTS_AND_PROFILE_WORKING",result.get("source").asText());JsonNode row=result.get("items").get(0);
        fields(row,"memberId","displayName","enabled","profileId","revision","updatedAt","submissionCount","latestSubmittedAt");
        assertEquals("cg-a",row.get("memberId").asText());assertEquals(2,row.get("submissionCount").asInt());assertFalse(row.get("latestSubmittedAt").isNull());
        row=list(caregivers,"page","1","size","1").get("items").get(0);assertEquals("cg-b",row.get("memberId").asText());assertEquals(0,row.get("submissionCount").asInt());assertTrue(row.get("latestSubmittedAt").isNull());
        assertEquals(0,list(caregivers,"page","2","size","1").get("items").size());
    }
    @Test public void careUsersAreDistinctDemandOwnersWithIndependentChildCounts()throws Exception {
        demand("user-a",false,2000);demand("user-a",true,3000);demand("user-b",true,4000);
        child("user-a",false);child("user-a",false);child("user-a",true);child("child-only",false);
        JsonNode result=list(users);assertEquals(2,result.get("total").asInt());assertEquals("ACCOUNTS_AND_CARE_DEMANDS",result.get("source").asText());
        JsonNode row=result.get("items").get(0);fields(row,"memberId","displayName","enabled","demandCount","activeDemandCount","updatedAt","childCount","activeChildCount");
        assertEquals("user-a",row.get("memberId").asText());assertEquals(2,row.get("demandCount").asInt());assertEquals(1,row.get("activeDemandCount").asInt());
        assertEquals(3,row.get("childCount").asInt());assertEquals(2,row.get("activeChildCount").asInt());
        row=result.get("items").get(1);assertEquals("user-b",row.get("memberId").asText());assertEquals(0,row.get("activeDemandCount").asInt());assertEquals(0,row.get("childCount").asInt());
    }
    @Test public void identifierSearchEscapesWildcardsAndSortingPrecedesPaging()throws Exception {
        for(String owner:Arrays.asList("a_%!","ab","cg-z")){profile(owner,2000);demand(owner,false,2000);}
        for(String path:Arrays.asList(caregivers,users)) {
            assertEquals(1,list(path,"q","a_%").get("total").asInt());assertEquals(0,list(path,"q","_%!").get("total").asInt());assertEquals(1,list(path,"q","CG-Z").get("total").asInt());
            assertEquals("cg-z",list(path,"sort","memberId,desc","size","1").get("items").get(0).get("memberId").asText());
            assertEquals("a_%!",list(path,"sort","updatedAt,desc","size","1").get("items").get(0).get("memberId").asText());
            assertEquals(3,list(path,"size","1").get("total").asInt());assertEquals(0,list(path,"q","not-found").get("items").size());
        }
    }
    @Test public void rolesUnsupportedNameAndInvalidSearchAreRejected()throws Exception {
        for(String path:Arrays.asList(caregivers,users)) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
                mvc.perform(get(path).with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
            for(String name:Arrays.asList("name","displayName"))for(String value:Arrays.asList("","Synthetic"))
                mvc.perform(get(path).with(authentication(admin)).param(name,value)).andExpect(status().isBadRequest()).andExpect(content().string(containsString("INVALID_ADMIN_DIRECTORY_FILTER")));
            for(String[] pair:new String[][]{{"page","-1"},{"page","1000001"},{"size","0"},{"size","101"},{"size","bad"},{"sort","memberId,drop"},{"sort","payload,asc"},{"q",String.join("",Collections.nCopies(65,"x"))},{"q","bad\nvalue"}})
                mvc.perform(get(path).with(authentication(admin)).param(pair[0],pair[1])).andExpect(status().isBadRequest());
            mvc.perform(get(path).with(authentication(admin)).accept("application/xml")).andExpect(status().isNotAcceptable());
            mvc.perform(post(path).with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
        }
    }

    private void account(String login,String memberId,String name,boolean enabled,String... roles){
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            login,memberId,name,"x",enabled,new Timestamp(1000),new Timestamp(1000));
        for(String role:roles)jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)",login,role);
    }
    private JsonNode detail(String path,String memberId)throws Exception {
        return json.readTree(mvc.perform(get(path+"/{id}",memberId).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    @Test public void registeredAccountsAppearBeforeAnyProfileOrDemandWithNamesAndEnabledState()throws Exception {
        account("l1","cg-new","김돌봄",true,"CAREGIVER");account("l2","cg-off","박정지",false,"CAREGIVER");account("l3","usr-new","이용자",true,"USER");
        account("l4","both","양쪽",true,"CAREGIVER","USER");profile("cg-new",2000);profile("author-only",3000);demand("author-only",false,3000);
        JsonNode result=list(caregivers);assertEquals(4,result.get("total").asInt());
        Map<String,JsonNode> rows=new HashMap<>();for(JsonNode row:result.get("items"))rows.put(row.get("memberId").asText(),row);
        assertEquals(new HashSet<>(Arrays.asList("cg-new","cg-off","both","author-only")),rows.keySet());
        assertEquals("김돌봄",rows.get("cg-new").get("displayName").asText());assertFalse(rows.get("cg-new").get("updatedAt").isNull());
        assertFalse(rows.get("cg-off").get("enabled").asBoolean());assertTrue(rows.get("cg-off").get("profileId").isNull());assertTrue(rows.get("cg-off").get("updatedAt").isNull());
        assertEquals(0,rows.get("cg-off").get("submissionCount").asInt());
        assertTrue(rows.get("author-only").get("displayName").isNull());assertTrue(rows.get("author-only").get("enabled").isNull());
        result=list(users);assertEquals(3,result.get("total").asInt());rows.clear();for(JsonNode row:result.get("items"))rows.put(row.get("memberId").asText(),row);
        assertEquals(new HashSet<>(Arrays.asList("usr-new","both","author-only")),rows.keySet());
        assertEquals(0,rows.get("usr-new").get("demandCount").asInt());assertEquals(1,rows.get("author-only").get("demandCount").asInt());
    }
    @Test public void qMatchesNameOrIdentifierPrefixWithEscapedWildcardsAndPagesConsistently()throws Exception {
        account("l1","m-1","김하나",true,"USER");account("l2","m-2","김둘",true,"USER");account("l3","x_%1","100%_이름",true,"USER");demand("kim-author",false,1000);
        assertEquals(2,list(users,"q","김").get("total").asInt());assertEquals(1,list(users,"q","김하").get("total").asInt());
        assertEquals(2,list(users,"q","m-").get("total").asInt());assertEquals(0,list(users,"q","-1").get("total").asInt());
        assertEquals(1,list(users,"q","x_%").get("total").asInt());assertEquals(1,list(users,"q","0%_").get("total").asInt());assertEquals(0,list(users,"q","%!").get("items").size());
        JsonNode page=list(users,"q","m-","size","1","page","1");assertEquals(2,page.get("total").asInt());assertEquals(1,page.get("items").size());assertEquals("m-2",page.get("items").get(0).get("memberId").asText());
        assertEquals("m-2",list(users,"sort","memberId,desc","q","m-","size","1").get("items").get(0).get("memberId").asText());
    }
    @Test public void caregiverDetailSummarizesStateAndLinksWithoutPersonalData()throws Exception {
        account("l1","cg-d","김돌봄",true,"CAREGIVER");profile("cg-d",2000);submission("cg-d",1,1500);
        JsonNode d=detail(caregivers,"cg-d");assertEquals("cg-d",d.get("memberId").asText());assertEquals("김돌봄",d.get("displayName").asText());assertTrue(d.get("enabled").asBoolean());
        assertTrue(d.get("profile").get("exists").asBoolean());assertEquals(1,d.get("submissions").get("count").asInt());
        assertEquals(0,d.get("review").get("currentApprovalCount").asInt());assertTrue(d.get("review").get("nextExpiry").isNull());
        assertFalse(d.get("publicProfile").get("published").asBoolean());assertEquals(0,d.get("matchRequests").get("total").asInt());
        assertEquals(0,d.get("activityReports").get("count").asInt());assertEquals(0,d.get("satisfactionReviews").get("count").asInt());
        assertTrue(d.get("links").toString().contains("/admin/match-requests"));assertFalse(d.has("voucher"));
        assertFalse(d.toString().contains("payload"));
        JsonNode accountOnly=null;account("l2","cg-acc","이름만",true,"CAREGIVER");accountOnly=detail(caregivers,"cg-acc");
        assertFalse(accountOnly.get("profile").get("exists").asBoolean());assertEquals(0,accountOnly.get("submissions").get("count").asInt());
    }
    @Test public void userDetailIncludesVoucherEligibilityAndCountsAndRejectsUnknownMembers()throws Exception {
        account("l1","usr-d","이용자",true,"USER");demand("usr-d",false,2000);child("usr-d",false);
        jdbc.update("insert into gcare_voucher_eligible_user (member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,?,?,?)",
            "usr-d","CAT","APPROVED",new Timestamp(1000),0,new Timestamp(1000));
        JsonNode d=detail(users,"usr-d");assertEquals(1,d.get("demands").get("count").asInt());assertEquals(1,d.get("children").get("count").asInt());
        assertTrue(d.get("voucher").get("registered").asBoolean());assertEquals("APPROVED",d.get("voucher").get("status").asText());assertTrue(d.get("voucher").get("eligibleToday").asBoolean());
        assertFalse(d.has("review"));assertEquals(0,d.get("matchRequests").get("total").asInt());
        for(String path:Arrays.asList(caregivers,users)) {
            mvc.perform(get(path+"/{id}","nobody").with(authentication(admin))).andExpect(status().isNotFound()).andExpect(content().string(containsString("MEMBER_NOT_FOUND")));
            mvc.perform(get(path+"/{id}","usr-d").with(authentication(member("o","S",MemberRole.USER)))).andExpect(status().isForbidden());
            mvc.perform(get(path+"/{id}","usr-d")).andExpect(status().isUnauthorized());
            mvc.perform(get(path+"/{id}","usr-d").with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        }
        mvc.perform(get(caregivers+"/{id}","usr-d").with(authentication(admin))).andExpect(status().isNotFound());
    }
}
