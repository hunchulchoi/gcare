package kr.gcare.web;

import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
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

@RunWith(SpringJUnit4ClassRunner.class) @DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class NotificationTemplateApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private kr.gcare.service.NotificationTemplateService service;
    private MockMvc mvc;private JdbcTemplate jdbc;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("template-admin","Synthetic",MemberRole.ADMIN);
    private final String root="/api/admin/notification-templates";
    @Before public void setup(){jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    private ObjectNode input(String body,long revision){ObjectNode n=json.createObjectNode();n.put("name","합성 알림 초안");n.put("channel","SMS");n.put("eventKind","REVIEW_ITEM_DECIDED");n.put("body",body);n.put("expectedRevision",revision);return n;}
    private JsonNode save(String code,int version,ObjectNode n,int status) throws Exception {
        return json.readTree(mvc.perform(put(root+"/"+code+"/versions/"+version).with(authentication(admin)).with(csrf()).contentType("application/json").content(n.toString()))
            .andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private JsonNode read(String suffix) throws Exception {return json.readTree(mvc.perform(get(root+suffix).with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());}
    @Test public void draftsPreserveTextEncryptBodiesAndKeepIndependentVersionsAndImmutableSnapshots() throws Exception {
        String body="본문 <literal>\n#{unknown}는 초안 그대로";
        JsonNode first=save("review",1,input(body,-1),201);assertEquals("DRAFT",first.get("status").asText());assertEquals(body,first.get("body").asText());
        assertEquals(first,save("review",1,input(body,-1),200));
        JsonNode updated=save("review",1,input("두번째 본문",0),200);assertEquals(1,updated.get("revision").asInt());
        save("review",2,input("독립 버전",-1),201);
        JsonNode history=read("/review/versions/1/history");assertEquals(2,history.get("total").asInt());
        String snapshot=history.get("items").get(1).get("snapshotId").asText();
        assertEquals(body,read("/review/versions/1/history/"+snapshot).get("body").asText());
        mvc.perform(get(root+"/review/versions/2/history/"+snapshot).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get(root+"/review/versions/1/history/bad.json").with(authentication(admin))).andExpect(status().isBadRequest());
        assertFalse(history.toString().contains(body));assertEquals("독립 버전",read("/review/versions/2").get("body").asText());
        byte[] encrypted=jdbc.queryForObject("select body_enc from gcare_notify_template where template_code='review' and template_version=1",byte[].class);
        assertFalse(new String(encrypted,java.nio.charset.StandardCharsets.UTF_8).contains("두번째 본문"));
        assertEquals(2,read("?size=1&sort=templateVersion,asc").get("total").asInt());assertEquals(1,read("?size=1&page=1").get("items").size());
        assertEquals(0,read("?channel=ALIMTALK").get("total").asInt());assertEquals(0,read("?q=%25").get("total").asInt());
    }
    @Test public void archivesConditionallyAndPreservesHistoryWithoutReusingArchivedVersion() throws Exception {
        save("review",1,input("초안",-1),201);
        mvc.perform(delete(root+"/review/versions/1").with(authentication(admin)).with(csrf()).header("If-Match","\"10\"")).andExpect(status().isPreconditionFailed());
        for(int i=0;i<2;i++)mvc.perform(delete(root+"/review/versions/1").with(authentication(admin)).with(csrf()).header("If-Match","\"0\"")).andExpect(status().isNoContent());
        assertEquals(0,read("").get("total").asInt());assertEquals(1,read("?status=ARCHIVED").get("total").asInt());assertEquals(2,read("/review/versions/1/history").get("total").asInt());
        save("review",1,input("재사용",1),409);save("review",2,input("새 버전",-1),201);
    }
    @Test public void rejectsRolesCsrfUnknownApprovalFieldsBadVersionsAndResponseMediaBeforeWriting() throws Exception {
        mvc.perform(get(root)).andExpect(status().isUnauthorized());mvc.perform(get(root).with(authentication(member("cg","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(put(root+"/review/versions/1").with(authentication(admin)).contentType("application/json").content(input("body",-1).toString())).andExpect(status().isForbidden());
        mvc.perform(put(root+"/review/versions/1").with(authentication(admin)).with(csrf()).accept("application/xml").contentType("application/json").content(input("body",-1).toString())).andExpect(status().isNotAcceptable());
        ObjectNode n=input("body",-1);n.put("approved",true);save("review",1,n,400);
        for(String code:Arrays.asList("bad.code","bad code"))save(code,1,input("body",-1),400);
        save("review",0,input("body",-1),400);save("review",1,input(" ",-1),400);
        n=input("body",-1);n.put("channel","EMAIL");save("review",1,n,400);
        for(String q:Arrays.asList("?status=APPROVED","?sort=body,asc","?size=101","?channel=EMAIL"))mvc.perform(get(root+q).with(authentication(admin))).andExpect(status().isBadRequest());
        assertEquals(0,read("").get("total").asInt());
        try {service.detail(member("cg","Synthetic",MemberRole.CAREGIVER),"review",1);fail("Service must require ADMIN before lookup");}
        catch(kr.gcare.service.ReviewDecisionFailure f){assertEquals(403,f.getStatus());}
    }
    @Test public void rollsBackSnapshotFailuresAndMetadataSurvivesBodyCorruption() throws Exception {
        save("review",1,input("원본",-1),201);
        jdbc.execute("alter table gcare_notify_template_history add constraint synthetic_template_history_fail check (source_revision<1)");
        save("review",1,input("롤백 대상",0),409);assertEquals("원본",read("/review/versions/1").get("body").asText());assertEquals(1,read("/review/versions/1/history").get("total").asInt());
        mvc.perform(delete(root+"/review/versions/1").with(authentication(admin)).with(csrf()).header("If-Match","\"0\"")).andExpect(status().isConflict());
        jdbc.update("update gcare_notify_template set body_enc=? where template_code='review'",new byte[]{1,2,3});
        assertEquals(1,read("").get("total").asInt());mvc.perform(get(root+"/review/versions/1").with(authentication(admin))).andExpect(status().isServiceUnavailable());
    }
    @Test public void concurrentDraftChangesAcceptOneRevisionAndPreserveOneSnapshotPerChange() throws Exception {
        save("review",1,input("원본",-1),201);
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch start=new CountDownLatch(1);
        try {
            Callable<Integer> a=()->{start.await();return mvc.perform(put(root+"/review/versions/1").with(authentication(admin)).with(csrf()).contentType("application/json").content(input("수정 A",0).toString())).andReturn().getResponse().getStatus();};
            Callable<Integer> b=()->{start.await();return mvc.perform(put(root+"/review/versions/1").with(authentication(admin)).with(csrf()).contentType("application/json").content(input("수정 B",0).toString())).andReturn().getResponse().getStatus();};
            Future<Integer> one=pool.submit(a),two=pool.submit(b);start.countDown();List<Integer> result=Arrays.asList(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS));Collections.sort(result);assertEquals(Arrays.asList(200,409),result);
            assertEquals(2,read("/review/versions/1/history").get("total").asInt());
        } finally {pool.shutdownNow();}
    }
    @Test public void templatePagesExposeOnlyAdministrativeDraftEditingAndReadOnlyHistory() throws Exception {
        save("review",1,input("합성 본문",-1),201);
        mvc.perform(get("/admin/notification-templates").with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-notification-template-editor"))).andExpect(content().string(org.hamcrest.Matchers.containsString("@tanstack/table-core@8.21.3")));
        mvc.perform(get("/admin/notification-templates/review/versions/1/history").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("data-notification-template-history")))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("data-notification-template-editor"))));
        mvc.perform(get("/admin/notification-templates/missing/versions/1/history").with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get("/admin/notification-templates").with(authentication(member("cg","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(authentication(admin))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/admin/notification-templates\"")));
    }
}
