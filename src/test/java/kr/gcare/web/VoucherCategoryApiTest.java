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
public class VoucherCategoryApiTest {
 @Autowired private WebApplicationContext context;@Autowired private DataSource dataSource;
 private MockMvc mvc;private JdbcTemplate jdbc;private final ObjectMapper json=new ObjectMapper();
 private final Authentication admin=member("voucher-admin","Test",MemberRole.ADMIN);private final String root="/api/admin/voucher-categories";
 @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();jdbc=new JdbcTemplate(dataSource);}
 private String input(String name,long revision)throws Exception{Map<String,Object> value=new LinkedHashMap<>();value.put("name",name);value.put("expectedRevision",revision);return json.writeValueAsString(value);}
 private JsonNode save(String code,String name,long revision,int expected)throws Exception{return json.readTree(mvc.perform(put(root+"/"+code).with(authentication(admin)).with(csrf()).contentType("application/json").content(input(name,revision))).andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());}
 private JsonNode read(String suffix)throws Exception{return json.readTree(mvc.perform(get(root+suffix).with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());}
 @Test public void definitionsKeepRevisionHistoryReplayAndConditionalArchive()throws Exception{
  JsonNode first=save("support-a","합성 분류 <literal>",-1,201);assertEquals(0,first.get("revision").asInt());assertFalse(first.get("effectiveForClaims").asBoolean());
  assertEquals(first,save("support-a","합성 분류 <literal>",-1,200));
  save("support-a","변경 분류",0,200);save("support-a","변경 분류",0,200);save("support-a","오래된 수정",0,409);
  JsonNode history=read("/support-a/history");assertEquals(2,history.get("total").asInt());assertEquals("합성 분류 <literal>",history.get("items").get(1).get("name").asText());assertEquals("voucher-admin",history.get("items").get(1).get("actorMemberId").asText());
  mvc.perform(delete(root+"/support-a").with(authentication(admin)).with(csrf()).header("If-Match","\"0\"")).andExpect(status().isPreconditionFailed());
  for(int index=0;index<2;index++)mvc.perform(delete(root+"/support-a").with(authentication(admin)).with(csrf()).header("If-Match","\"1\"")).andExpect(status().isNoContent());
  save("support-a","재사용",2,409);assertEquals(0,read("").get("total").asInt());assertEquals(1,read("?status=ARCHIVED").get("total").asInt());assertEquals(3,read("/support-a/history").get("total").asInt());
 }
 @Test public void boundaryRolesInputSearchAndResponseMediaDoNotCreateDefinitions()throws Exception{
  mvc.perform(get(root)).andExpect(status().isUnauthorized());mvc.perform(get(root).with(authentication(member("u","Test",MemberRole.USER)))).andExpect(status().isForbidden());
  mvc.perform(put(root+"/one").with(authentication(admin)).contentType("application/json").content(input("분류",-1))).andExpect(status().isForbidden());
  mvc.perform(put(root+"/one").with(authentication(admin)).with(csrf()).accept("application/xml").contentType("application/json").content(input("분류",-1))).andExpect(status().isNotAcceptable());
  save("bad.code","분류",-1,400);save("one"," ",-1,400);save("one","앞뒤 ",-1,400);save("one",String.join("",Collections.nCopies(129,"x")),-1,400);
  mvc.perform(put(root+"/one").with(authentication(admin)).with(csrf()).contentType("application/json").content("{\"name\":\"분류\",\"expectedRevision\":-1,\"amount\":1000}"))
   .andExpect(status().isBadRequest());
  save("one","합성 % 분류",-1,201);save("two","다른 분류",-1,201);
  assertEquals(1,json.readTree(mvc.perform(get(root).with(authentication(admin)).param("q","%").param("size","1"))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("total").asInt());
  assertEquals(1,read("?size=1&page=1&sort=name,asc").get("items").size());
  mvc.perform(get(root).with(authentication(admin)).param("sort","amount,asc")).andExpect(status().isBadRequest());
 }
 @Test public void historyFailureRollsBackSourceUpdateAndArchive()throws Exception{
  save("one","원본 분류",-1,201);jdbc.execute("alter table gcare_voucher_category_event add constraint test_voucher_revision check (source_revision=0)");
  save("one","실패 수정",0,409);assertEquals("원본 분류",read("/one").get("name").asText());assertEquals(0,read("/one").get("revision").asInt());
  mvc.perform(delete(root+"/one").with(authentication(admin)).with(csrf()).header("If-Match","\"0\"")).andExpect(status().isConflict());
  assertEquals("STORED",read("/one").get("status").asText());assertEquals(1,read("/one/history").get("total").asInt());
 }
 @Test public void competingEditsKeepOneRevisionAndTwoHistoryRows()throws Exception{
  save("one","원본",-1,201);java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
  try{List<java.util.concurrent.Future<Integer>> results=new ArrayList<>();for(String name:Arrays.asList("첫 수정","두번째 수정"))results.add(pool.submit(()->{gate.await();return mvc.perform(put(root+"/one").with(authentication(admin)).with(csrf()).contentType("application/json").content(input(name,0))).andReturn().getResponse().getStatus();}));
   gate.countDown();List<Integer> statuses=new ArrayList<>();for(java.util.concurrent.Future<Integer> value:results)statuses.add(value.get(10,java.util.concurrent.TimeUnit.SECONDS));Collections.sort(statuses);assertEquals(Arrays.asList(200,409),statuses);assertEquals(1,read("/one").get("revision").asInt());assertEquals(2,read("/one/history").get("total").asInt());
  }finally{pool.shutdownNow();}
  try{context.getBean(kr.gcare.service.VoucherCategoryService.class).detail(member("u","Test",MemberRole.USER),"one");fail("Service must reject USER before lookup");}catch(kr.gcare.service.VoucherCategoryFailure failure){assertEquals(403,failure.getStatus());}
 }
 @Test public void administratorPagesExposeCategoryEditorAndImmutableHistory()throws Exception{
  mvc.perform(get("/admin/voucher-categories").with(authentication(admin))).andExpect(status().isOk())
   .andExpect(header().string("Cache-Control","no-store"))
   .andExpect(content().string(containsString("data-voucher-categories")))
   .andExpect(content().string(containsString("data-category-form")))
   .andExpect(content().string(not(containsString("data-category-publish"))))
   .andExpect(content().string(not(containsString("name=\"targetKind\""))));
  save("page","분류 화면",-1,201);
  mvc.perform(get("/admin/voucher-categories/page/history").with(authentication(admin))).andExpect(status().isOk())
   .andExpect(content().string(containsString("data-category-history")))
   .andExpect(content().string(not(containsString("data-category-form"))));
  mvc.perform(get("/admin/voucher-categories/missing/history").with(authentication(admin))).andExpect(status().isNotFound());
  mvc.perform(get("/admin/voucher-categories/bad.code/history").with(authentication(admin))).andExpect(status().isBadRequest());
  mvc.perform(get("/admin/voucher-categories").with(authentication(member("u","Test",MemberRole.USER)))).andExpect(status().isForbidden());
  mvc.perform(get("/admin").with(authentication(admin))).andExpect(content().string(containsString("/admin/voucher-categories")));
 }

}
