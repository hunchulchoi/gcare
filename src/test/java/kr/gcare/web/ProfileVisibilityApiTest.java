package kr.gcare.web;

import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class ProfileVisibilityApiTest {
 @Autowired private WebApplicationContext context;@Autowired private DataSource source;
 private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();private Map<String,Object> policy;
 private final Authentication admin=member("visibility-admin","Synthetic",MemberRole.ADMIN);
 private final String root="/api/admin/profile-visibility";
 @Before public void setup(){
  mvc=webAppContextSetup(context).apply(springSecurity()).build();jdbc=new JdbcTemplate(source);policy=new HashMap<>();
  policy.put("gcare.profile.visibility-policy-version","synthetic-v1");policy.put("gcare.profile.visibility-allowed-fields","qualifications,careTypes,selfIntroduction");
  ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("synthetic-visibility",policy));
 }
 private String body(long revision,String version,String... fields)throws Exception{
  Map<String,Object> value=new LinkedHashMap<>();value.put("expectedRevision",revision);value.put("policyVersion",version);value.put("visibleFields",Arrays.asList(fields));return json.writeValueAsString(value);
 }
 private JsonNode save(long revision,String version,int expected,String... fields)throws Exception{
  return json.readTree(mvc.perform(put(root+"/current").with(authentication(admin)).with(csrf()).contentType("application/json").content(body(revision,version,fields)))
   .andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
 }
 private JsonNode read(String path)throws Exception{return json.readTree(mvc.perform(get(root+path).with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());}
 @Test public void draftsCanonicalizeFieldsPreserveHistoryAndReplayWithoutPublishing()throws Exception{
  mvc.perform(get(root+"/current").with(authentication(admin))).andExpect(status().isNotFound());
  JsonNode first=save(-1,"synthetic-v1",201,"selfIntroduction","qualifications");assertEquals(0,first.get("revision").asInt());assertFalse(first.get("effectiveForSearch").asBoolean());assertFalse(first.get("effectiveForDetail").asBoolean());
  assertEquals("qualifications",first.get("visibleFields").get(0).asText());assertEquals(first,save(-1,"synthetic-v1",200,"qualifications","selfIntroduction"));
  save(0,"synthetic-v1",200,"careTypes");save(0,"synthetic-v1",200,"careTypes");save(0,"synthetic-v1",409,"qualifications");
  JsonNode history=read("/history");assertEquals(2,history.get("total").asInt());assertEquals("visibility-admin",history.get("items").get(1).get("actorMemberId").asText());assertEquals(first.get("visibleFields"),history.get("items").get(1).get("visibleFields"));
  save(1,"synthetic-v1",200);assertEquals(0,read("/current").get("visibleFields").size());assertEquals(3,read("/history").get("total").asInt());
  mvc.perform(delete(root+"/current").with(authentication(admin)).with(csrf())).andExpect(status().isMethodNotAllowed());
 }
 @Test public void explicitPolicyAndPolicyChangeAreRequiredForEveryWrite()throws Exception{
  policy.remove("gcare.profile.visibility-policy-version");save(-1,"synthetic-v1",503,"careTypes");assertFalse(read("/form-policy").get("saveAvailable").asBoolean());
  policy.put("gcare.profile.visibility-policy-version","synthetic-v2");save(-1,"synthetic-v1",409,"careTypes");save(-1,"synthetic-v2",201,"careTypes");
  policy.remove("gcare.profile.visibility-allowed-fields");save(0,"synthetic-v2",503,"careTypes");assertEquals(1,read("/history").get("total").asInt());
  for(String fields:new String[]{"careTypes,careTypes","unknown","ownerId","careTypes,"}){policy.put("gcare.profile.visibility-allowed-fields",fields);save(0,"synthetic-v2",503);}
 }
 @Test public void rolesCsrfUnknownPropertiesAndDisallowedFieldsAreRejected()throws Exception{
  mvc.perform(get(root+"/current")).andExpect(status().isUnauthorized());
  for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})mvc.perform(get(root+"/history").with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
  mvc.perform(put(root+"/current").with(authentication(admin)).contentType("application/json").content(body(-1,"synthetic-v1","careTypes"))).andExpect(status().isForbidden());
  for(String field:new String[]{"birthYearMonth","ownerId","phone","credentialId","constructor","<script>"})save(-1,"synthetic-v1",400,field);
  save(-1,"synthetic-v1",400,"careTypes","careTypes");save(-2,"synthetic-v1",400,"careTypes");
  mvc.perform(put(root+"/current").with(authentication(admin)).with(csrf()).contentType("application/json").content("{\"expectedRevision\":-1,\"policyVersion\":\"synthetic-v1\",\"visibleFields\":[],\"active\":true}"))
   .andExpect(status().isBadRequest());assertEquals(0,read("/history").get("total").asInt());
 }
 @Test public void auditFailureRollsBackRuleAndHistorySupportsPagingFilterSort()throws Exception{
  save(-1,"synthetic-v1",201,"careTypes");jdbc.execute("alter table gcare_profile_visibility_event add constraint synthetic_visibility_failure check (source_revision=0)");
  save(0,"synthetic-v1",409,"qualifications");assertEquals(0,read("/current").get("revision").asInt());assertEquals("careTypes",read("/current").get("visibleFields").get(0).asText());
  jdbc.execute("alter table gcare_profile_visibility_event drop constraint synthetic_visibility_failure");
  save(0,"synthetic-v1",200,"qualifications");assertEquals(1,read("/history?size=1&page=1&sort=revision,asc").get("items").get(0).get("revision").asInt());
  assertEquals(2,read("/history?q=visibility-admin&policyVersion=synthetic-v1").get("total").asInt());assertEquals(0,read("/history?q=%25").get("total").asInt());
  mvc.perform(get(root+"/history").with(authentication(admin)).param("sort","visibleFields,asc")).andExpect(status().isBadRequest());
 }
 @Test public void serviceChecksTypedRoleAndHttpKeepsStrictJsonAndPaths()throws Exception{
  kr.gcare.service.ProfileVisibilityService service=context.getBean(kr.gcare.service.ProfileVisibilityService.class);
  Authentication forged=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("forged",null,Collections.singletonList(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));
  for(Authentication actor:Arrays.asList(forged,member("u","Synthetic",MemberRole.USER),member("c","Synthetic",MemberRole.CAREGIVER)))
   assertEquals(403,assertThrows(kr.gcare.service.ProfileVisibilityFailure.class,()->service.current(actor)).getStatus());
  mvc.perform(put(root+"/current").with(authentication(admin)).with(csrf()).accept("application/xml").contentType("application/json").content(body(-1,"synthetic-v1","careTypes"))).andExpect(status().isNotAcceptable());
  mvc.perform(get(root+"/current.json").with(authentication(admin))).andExpect(status().isNotFound());
  for(String content:Arrays.asList("{\"expectedRevision\":-1,\"policyVersion\":\"synthetic-v1\",\"visibleFields\":null}","{\"expectedRevision\":-1,\"policyVersion\":\"synthetic-v1\",\"visibleFields\":[null]}"))
   mvc.perform(put(root+"/current").with(authentication(admin)).with(csrf()).contentType("application/json").content(content)).andExpect(status().isBadRequest());
  mvc.perform(get(root+"/history").with(authentication(admin)).param("page","2147483647")).andExpect(status().isBadRequest());
  mvc.perform(get(root+"/history").with(authentication(admin)).param("q","bad\nquery")).andExpect(status().isBadRequest());
  mvc.perform(get(root+"/history").with(authentication(admin)).param("policyVersion","bad.version")).andExpect(status().isBadRequest());
  assertEquals(0,read("/history").get("total").asInt());
 }
 @Test public void concurrentEditsKeepOneWinnerAndOneImmutableHistoryPerRevision()throws Exception{
  save(-1,"synthetic-v1",201,"careTypes");
  java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(2),start=new java.util.concurrent.CountDownLatch(1);
  try{
   List<java.util.concurrent.Future<Integer>> results=new ArrayList<>();
   for(String field:Arrays.asList("qualifications","selfIntroduction"))results.add(pool.submit(()->{
    ready.countDown();assertTrue(start.await(10,java.util.concurrent.TimeUnit.SECONDS));
    return mvc.perform(put(root+"/current").with(authentication(admin)).with(csrf()).contentType("application/json").content(body(0,"synthetic-v1",field))).andReturn().getResponse().getStatus();
   }));
   assertTrue(ready.await(10,java.util.concurrent.TimeUnit.SECONDS));start.countDown();List<Integer> statuses=new ArrayList<>();
   for(java.util.concurrent.Future<Integer> result:results)statuses.add(result.get(10,java.util.concurrent.TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);
   assertEquals(1,read("/current").get("revision").asInt());assertEquals(2,read("/history").get("total").asInt());
  }finally{start.countDown();pool.shutdownNow();}
 }
 @Test public void editorPageIsAdminOnlyAndDeliversRawModuleAndHistoryTable()throws Exception{
  mvc.perform(get("/admin/profile-visibility").with(authentication(admin)))
   .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("data-profile-visibility")))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("data-visibility-filters")))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("@tanstack/table-core@8.21.3")));
  mvc.perform(get("/admin/profile-visibility").with(authentication(member("u","Synthetic",MemberRole.USER)))).andExpect(status().isForbidden());
  mvc.perform(get("/admin/review-categories").with(authentication(admin))).andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/admin/profile-visibility\"")));
 }
}
