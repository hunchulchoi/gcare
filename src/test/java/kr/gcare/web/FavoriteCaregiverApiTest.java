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

/** ICARE-20: favorite caregiver list owned by the USER; targets must be currently approved with a public profile. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class FavoriteCaregiverApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private ProfileVisibilityService visibility;
    private MockMvc mvc;private JdbcTemplate jdbc;private ApprovedCaregiverFixture caregivers;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication user=member("fav-user","Test",MemberRole.USER);
    private final Authentication other=member("fav-other","Test",MemberRole.USER);
    private final Authentication admin=member("fav-admin","Test",MemberRole.ADMIN);
    private long ruleRevision=-1;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);clean();
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.profile.visibility-policy-version","vis-v1");
        policy.put("gcare.profile.visibility-allowed-fields","qualifications,careTypes,regionCodes,selfIntroduction,desiredHourlyRate,availableAgeBands,gender");
        policy.put("gcare.demand.required-fields","NONE");policy.put("gcare.child.required-fields","NONE");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("favorite-policy",policy));
        caregivers=new ApprovedCaregiverFixture(context,jdbc);caregivers.clearData();
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
        ProfileVisibilityInput input=new ProfileVisibilityInput();input.expectedRevision=ruleRevision;input.policyVersion="vis-v1";
        input.visibleFields=Arrays.asList("regionCodes","careTypes","qualifications","desiredHourlyRate","selfIntroduction");
        ruleRevision=((Number)visibility.save(admin,input).value.get("revision")).longValue();
    }
    @After public void cleanup() {
        if(caregivers!=null)caregivers.cleanup();
        if(jdbc!=null){clean();
            jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");}
        if(context!=null)((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().remove("favorite-policy");
    }
    private void clean(){jdbc.update("delete from gcare_favorite_caregiver");jdbc.update("delete from gcare_profile_visibility_event");jdbc.update("delete from gcare_profile_visibility_rule");}
    private void caregiver(String id,String rate) {
        caregivers.customizeProfile(i->{i.regionCodes=Arrays.asList("R1");i.careTypes=Arrays.asList("INFANT");i.desiredHourlyRate=new java.math.BigDecimal(rate);
            i.selfIntroduction="intro "+id;i.qualifications=Arrays.asList("nurse");i.availableAgeBands=Arrays.asList("INFANT");i.activityTime="secret-time";});
        caregivers.approve(id);
    }
    private MvcResult add(Authentication actor,String id,int expected) throws Exception {
        MockHttpServletRequestBuilder b=put("/api/user/favorite-caregivers/"+id).with(csrf());if(actor!=null)b=b.with(authentication(actor));
        return mvc.perform(b).andExpect(status().is(expected)).andReturn();
    }
    private MvcResult remove(Authentication actor,String id,int expected) throws Exception {
        MockHttpServletRequestBuilder b=delete("/api/user/favorite-caregivers/"+id).with(csrf());if(actor!=null)b=b.with(authentication(actor));
        return mvc.perform(b).andExpect(status().is(expected)).andReturn();
    }
    private JsonNode list(Authentication actor,String query,int expected) throws Exception {
        MockHttpServletRequestBuilder b=get("/api/user/favorite-caregivers"+(query.isEmpty()?"":"?"+query));if(actor!=null)b=b.with(authentication(actor));
        MvcResult r=mvc.perform(b).andExpect(status().is(expected)).andReturn();
        if(expected==401)return null;
        if(expected==200)assertEquals("no-store",r.getResponse().getHeader("Cache-Control"));
        return json.readTree(r.getResponse().getContentAsString());
    }
    private List<String> ids(JsonNode result){List<String> ids=new ArrayList<>();for(JsonNode item:result.get("items"))ids.add(item.get("caregiverId").asText());return ids;}
    private int rows(){return jdbc.queryForObject("select count(*) from gcare_favorite_caregiver",Integer.class);}
    private JsonNode body(MvcResult r) throws Exception {return json.readTree(r.getResponse().getContentAsString());}

    @Test public void addIsIdempotentAndReturnsFavoriteState() throws Exception {
        caregiver("fv-a","10000");
        JsonNode first=body(add(user,"fv-a",200));
        assertEquals("fv-a",first.get("caregiverId").asText());assertTrue(first.get("favorite").asBoolean());
        add(user,"fv-a",200);
        assertEquals(1,rows());
    }
    @Test public void onlyCurrentlyApprovedCaregiversWithPublicProfileCanBeAdded() throws Exception {
        caregivers.resubmit("fv-pending");
        caregiver("fv-supp","1");caregivers.decide("fv-supp","SUPPLEMENT",null,null);
        caregiver("fv-exp","1");caregivers.decide("fv-exp","APPROVE","2000-01-01","2000-12-31");
        for(String id:new String[]{"fv-pending","fv-supp","fv-exp","fv-unknown","fav-user"}) {
            MvcResult r=add(user,id,404);assertEquals("FAVORITE_CAREGIVER_NOT_FOUND",body(r).get("code").asText());
        }
        add(user,"-bad",400);
        assertEquals(0,rows());
    }
    @Test public void rolesAndCsrfAreEnforced() throws Exception {
        caregiver("fv-r","1");
        add(null,"fv-r",401);
        add(member("fv-cg","Test",MemberRole.CAREGIVER),"fv-r",403);add(admin,"fv-r",403);
        mvc.perform(put("/api/user/favorite-caregivers/fv-r").with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/user/favorite-caregivers/fv-r").with(authentication(user))).andExpect(status().isForbidden());
        list(null,"",401);list(member("fv-cg","Test",MemberRole.CAREGIVER),"",403);list(admin,"",403);
        Authentication noConsent=member("fav-noconsent","Test",MemberRole.USER);
        add(noConsent,"fv-r",403);list(noConsent,"",403);
        assertEquals(0,rows());
    }
    @Test public void removeIsIdempotentAndNeverTouchesAnotherUsersList() throws Exception {
        caregiver("fv-a","1");
        add(user,"fv-a",200);add(other,"fv-a",200);
        remove(user,"fv-a",204);remove(user,"fv-a",204);remove(user,"fv-never",204);
        assertEquals(1,rows());
        assertEquals(Collections.singletonList("fv-a"),ids(list(other,"",200)));
        assertEquals(0,list(user,"",200).get("total").asInt());
    }
    @Test public void listShowsPublicSummaryAndMarksCaregiversNoLongerApprovedAsUnavailableWithoutProfile() throws Exception {
        caregiver("fv-a","12000");caregiver("fv-b","9000");
        add(user,"fv-a",200);add(user,"fv-b",200);
        JsonNode result=list(user,"sort=caregiverId,asc",200);
        assertEquals(Arrays.asList("fv-a","fv-b"),ids(result));assertEquals(2,result.get("total").asInt());
        JsonNode a=result.get("items").get(0);
        assertEquals("AVAILABLE",a.get("status").asText());assertTrue(a.get("fields").has("regionCodes"));assertFalse(a.get("fields").has("activityTime"));
        assertEquals("2999-12-31",a.get("approval").get("validUntil").asText());assertTrue(a.has("createdAt"));
        assertFalse(result.toString().contains("secret-time"));
        caregivers.decide("fv-b","SUPPLEMENT",null,null);
        JsonNode after=list(user,"sort=caregiverId,asc",200);
        JsonNode b=after.get("items").get(1);
        assertEquals("fv-b",b.get("caregiverId").asText());assertEquals("UNAVAILABLE",b.get("status").asText());
        assertFalse(b.has("fields"));assertFalse(b.has("approval"));
        assertEquals(Collections.singletonList("fv-b"),ids(list(user,"status=UNAVAILABLE",200)));
        assertEquals(Collections.singletonList("fv-a"),ids(list(user,"status=AVAILABLE",200)));
        remove(user,"fv-b",204);assertEquals(Collections.singletonList("fv-a"),ids(list(user,"",200)));
    }
    @Test public void listSupportsSearchSortAndPagingOnTheServer() throws Exception {
        for(String id:new String[]{"fv-1","fv-2","fv-3"}){caregiver(id,"1000");add(user,id,200);Thread.sleep(5);}
        assertEquals(Arrays.asList("fv-3","fv-2","fv-1"),ids(list(user,"",200)));
        assertEquals(Arrays.asList("fv-1","fv-2","fv-3"),ids(list(user,"sort=createdAt,asc",200)));
        assertTrue(ids(list(user,"q=FV-2",200)).isEmpty());
        JsonNode page=list(user,"sort=caregiverId,asc&page=1&size=2",200);
        assertEquals(Collections.singletonList("fv-3"),ids(page));assertEquals(3,page.get("total").asInt());assertEquals(1,page.get("page").asInt());
        list(user,"sort=bogus,asc",400);list(user,"status=NOPE",400);list(user,"size=0",400);
    }
    @Test public void itemsCarryMaskedDisplayLabelAndSearchMatchesTheLabelNeverTheName() throws Exception {
        caregiver("fv-lbl-a","1000");caregiver("fv-lbl-b","1000");add(user,"fv-lbl-a",200);add(user,"fv-lbl-b",200);
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)",
            "fv-lbl-login","fv-lbl-a","김철수","x",true,new Timestamp(1000),new Timestamp(1000));
        try {
            JsonNode all=list(user,"sort=caregiverId,asc",200);
            assertEquals("김○○ 돌보미",all.get("items").get(0).get("displayLabel").asText());
            assertTrue(all.get("items").get(1).get("displayLabel").asText().matches("돌보미 \\d+"));
            assertFalse(all.toString().contains("김철수"));
            assertEquals(Collections.singletonList("fv-lbl-a"),ids(list(user,"q=김○○",200)));
        } finally {jdbc.update("delete from gcare_local_account where login_id=?","fv-lbl-login");}
    }
    @Test public void listIsCappedAtOneHundredFavorites() throws Exception {
        caregiver("fv-new","1");
        for(int i=0;i<100;i++)jdbc.update("insert into gcare_favorite_caregiver (favorite_id,member_id,caregiver_id,created_at) values(?,?,?,?)",
            UUID.randomUUID().toString(),"fav-user","gone-"+i,new Timestamp(System.currentTimeMillis()));
        MvcResult r=add(user,"fv-new",409);assertEquals("FAVORITE_LIMIT_REACHED",body(r).get("code").asText());
        remove(user,"gone-0",204);add(user,"fv-new",200);
        add(user,"fv-new",200);
    }
    @Test public void searchMarksFavoritesAndCanFilterToThem() throws Exception {
        caregiver("fv-a","1");caregiver("fv-b","1");
        add(user,"fv-a",200);add(other,"fv-b",200);
        JsonNode all=json.readTree(mvc.perform(get("/api/caregivers?sort=publishedAt,desc").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for(JsonNode item:all.get("items"))assertEquals(item.get("caregiverId").asText().equals("fv-a"),item.get("favorite").asBoolean());
        JsonNode only=json.readTree(mvc.perform(get("/api/caregivers?favoriteOnly=true").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(Collections.singletonList("fv-a"),ids(only));assertEquals(1,only.get("total").asInt());
        mvc.perform(get("/api/caregivers?favoriteOnly=maybe").with(authentication(user))).andExpect(status().isBadRequest());
    }
}
