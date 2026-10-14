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
        JsonNode result=list(caregivers,"size","1");assertEquals(2,result.get("total").asInt());assertFalse(result.get("nameSearchAvailable").asBoolean());assertFalse(result.get("memberDirectoryAvailable").asBoolean());
        assertEquals("PROFILE_WORKING",result.get("source").asText());JsonNode row=result.get("items").get(0);
        fields(row,"memberId","profileId","revision","updatedAt","submissionCount","latestSubmittedAt");
        assertEquals("cg-a",row.get("memberId").asText());assertEquals(2,row.get("submissionCount").asInt());assertFalse(row.get("latestSubmittedAt").isNull());
        row=list(caregivers,"page","1","size","1").get("items").get(0);assertEquals("cg-b",row.get("memberId").asText());assertEquals(0,row.get("submissionCount").asInt());assertTrue(row.get("latestSubmittedAt").isNull());
        assertEquals(0,list(caregivers,"page","2","size","1").get("items").size());
    }
    @Test public void careUsersAreDistinctDemandOwnersWithIndependentChildCounts()throws Exception {
        demand("user-a",false,2000);demand("user-a",true,3000);demand("user-b",true,4000);
        child("user-a",false);child("user-a",false);child("user-a",true);child("child-only",false);
        JsonNode result=list(users);assertEquals(2,result.get("total").asInt());assertEquals("CARE_DEMAND_OWNERS",result.get("source").asText());
        JsonNode row=result.get("items").get(0);fields(row,"memberId","demandCount","activeDemandCount","updatedAt","childCount","activeChildCount");
        assertEquals("user-a",row.get("memberId").asText());assertEquals(2,row.get("demandCount").asInt());assertEquals(1,row.get("activeDemandCount").asInt());
        assertEquals(3,row.get("childCount").asInt());assertEquals(2,row.get("activeChildCount").asInt());
        row=result.get("items").get(1);assertEquals("user-b",row.get("memberId").asText());assertEquals(0,row.get("activeDemandCount").asInt());assertEquals(0,row.get("childCount").asInt());
    }
    @Test public void identifierSearchEscapesWildcardsAndSortingPrecedesPaging()throws Exception {
        for(String owner:Arrays.asList("a_%!","ab","cg-z")){profile(owner,2000);demand(owner,false,2000);}
        for(String path:Arrays.asList(caregivers,users)) {
            assertEquals(1,list(path,"q","_%!").get("total").asInt());assertEquals(1,list(path,"q","CG-Z").get("total").asInt());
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
}
