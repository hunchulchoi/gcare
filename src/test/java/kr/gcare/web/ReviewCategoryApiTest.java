package kr.gcare.web;

import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import kr.gcare.service.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.core.env.*;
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
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class ReviewCategoryApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;
    private final Authentication admin=member("category-admin","Synthetic",MemberRole.ADMIN);
    private final ObjectMapper json=new ObjectMapper();
    private final String root="/api/admin/review-categories";
    @Before public void setup() { jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build(); }
    private String input(String name,String kind,long revision) {
        return "{\"name\":\""+name+"\",\"targetKind\":\""+kind+"\",\"expectedRevision\":"+revision+"}";
    }
    private JsonNode save(String code,String name,String kind,long revision,int status) throws Exception {
        return json.readTree(mvc.perform(put(root+"/"+code).with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input(name,kind,revision))).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    private JsonNode list(String query) throws Exception {
        return json.readTree(mvc.perform(get(root+query).with(authentication(admin))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }
    @Test public void savesDraftsIdempotentlyAndRecordsEveryRealChange() throws Exception {
        JsonNode created=save("synthetic","합성 기준","PROFILE",-1,201);assertFalse(created.get("active").asBoolean());
        assertEquals("DRAFT",created.get("status").asText());long revision=created.get("revision").asLong();
        assertEquals(revision,save("synthetic","합성 기준","PROFILE",-1,200).get("revision").asLong());
        JsonNode updated=save("synthetic","변경 기준","CREDENTIAL",revision,200);
        assertEquals(revision+1,updated.get("revision").asLong());
        save("synthetic","변경 기준","CREDENTIAL",revision,200);
        mvc.perform(put(root+"/synthetic").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("오래된 입력","PROFILE",revision))).andExpect(status().isConflict());
        mvc.perform(get(root+"/synthetic").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("ETag","\""+(revision+1)+"\""));
        JsonNode history=list("/synthetic/history?size=1&sort=revision,asc");
        assertEquals(2,history.get("total").asInt());assertEquals("CREATED",history.get("items").get(0).get("action").asText());
        assertEquals("합성 기준",history.get("items").get(0).get("name").asText());
        assertEquals("category-admin",history.get("items").get(0).get("actorMemberId").asText());
        assertEquals("UPDATED",list("/synthetic/history?size=1&page=1&sort=revision,asc").get("items").get(0).get("action").asText());
    }
    @Test public void filtersWholeResultAndArchivesWithoutErasingHistoryOrReusingCode() throws Exception {
        save("alpha","첫 합성","PROFILE",-1,201);save("beta","둘 합성","CREDENTIAL",-1,201);
        assertEquals(2,list("?size=1&sort=code,asc").get("total").asInt());
        assertEquals("beta",list("?size=1&page=1&sort=code,asc").get("items").get(0).get("code").asText());
        assertEquals(1,list("?targetKind=CREDENTIAL&q=합성").get("total").asInt());
        assertEquals(0,list("?q=%25").get("total").asInt());
        mvc.perform(delete(root+"/alpha").with(authentication(admin)).with(csrf()).header("If-Match","\"99\""))
            .andExpect(status().isPreconditionFailed());
        for(int repeat=0;repeat<2;repeat++)mvc.perform(delete(root+"/alpha").with(authentication(admin)).with(csrf())
            .header("If-Match","\"0\"")).andExpect(status().isNoContent());
        assertEquals(1,list("").get("total").asInt());assertEquals(1,list("?status=ARCHIVED").get("total").asInt());
        assertEquals(2,list("?status=ALL").get("total").asInt());assertEquals(2,list("/alpha/history").get("total").asInt());
        mvc.perform(put(root+"/alpha").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("복원","PROFILE",1))).andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_category where category_code='alpha'",Integer.class).intValue());
    }
    @Test public void rejectsUnauthorizedUnknownFieldsInvalidSearchAndAppliedCategoryEdits() throws Exception {
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).with(authentication(member("cg","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(put(root+"/no-csrf").with(authentication(admin)).contentType("application/json").content(input("합성","PROFILE",-1)))
            .andExpect(status().isForbidden());
        mvc.perform(put(root+"/bad").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("합성","PROFILE",-1).replace("\"name\":","\"active\":true,\"name\":"))).andExpect(status().isBadRequest());
        mvc.perform(put(root+"/bad").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("합성","UNKNOWN",-1))).andExpect(status().isBadRequest());
        for(String query:new String[]{"?sort=name;drop,asc","?status=APPROVED","?size=101","?targetKind=UNKNOWN"})
            mvc.perform(get(root+query).with(authentication(admin))).andExpect(status().isBadRequest());
        mvc.perform(get(root+"/missing").with(authentication(admin))).andExpect(status().isNotFound());
        save("applied","합성","PROFILE",-1,201);jdbc.update("update gcare_review_category set active=true where category_code='applied'");
        mvc.perform(put(root+"/applied").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("변경","PROFILE",0))).andExpect(status().isConflict());
        mvc.perform(delete(root+"/applied").with(authentication(admin)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isConflict());
        assertEquals(1,list("/applied/history").get("total").asInt());
    }
    @Test public void auditFailureRollsBackCategoryUpdate() throws Exception {
        save("rollback","이전 기준","PROFILE",-1,201);
        jdbc.execute("alter table gcare_review_category_event add constraint test_category_event_failure check (event_action <> 'UPDATED')");
        mvc.perform(put(root+"/rollback").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("남으면 안 되는 변경","PROFILE",0))).andExpect(status().isConflict());
        mvc.perform(get(root+"/rollback").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("이전 기준"))).andExpect(header().string("ETag","\"0\""));
        assertEquals(1,list("/rollback/history").get("total").asInt());
        jdbc.execute("alter table gcare_review_category_event add constraint test_category_archive_failure check (event_action <> 'ARCHIVED')");
        mvc.perform(delete(root+"/rollback").with(authentication(admin)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isConflict());
        assertEquals("DRAFT",list("?q=rollback").get("items").get(0).get("status").asText());
        assertEquals(1,list("/rollback/history").get("total").asInt());
    }
    @Test public void serviceEnforcesAdminAndRejectsInvalidIdentifiersAndRevisions() throws Exception {
        ReviewCategoryService service=context.getBean(ReviewCategoryService.class);
        Authentication caregiver=member("plain-caregiver","Synthetic",MemberRole.CAREGIVER);
        try { service.detail(caregiver,"synthetic");fail("Service must require administrator role"); }
        catch(ReviewCategoryFailure failure){assertEquals(403,failure.getStatus());}
        ReviewCategoryInput input=new ReviewCategoryInput();input.name="합성";input.targetKind="PROFILE";input.expectedRevision=-1L;
        try { service.save(caregiver,"synthetic",input);fail("Service must require administrator role"); }
        catch(ReviewCategoryFailure failure){assertEquals(403,failure.getStatus());}
        mvc.perform(put(root+"/bad.code").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("합성","PROFILE",-1))).andExpect(status().isBadRequest());
        mvc.perform(put(root+"/invalid").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input(" ","PROFILE",-1))).andExpect(status().isBadRequest());
        save("synthetic","합성","PROFILE",-1,201);
        mvc.perform(delete(root+"/synthetic").with(authentication(admin)).with(csrf()).header("If-Match","0"))
            .andExpect(status().isBadRequest());
        assertEquals(1,list("/synthetic/history?action=CREATED&q=category-admin").get("total").asInt());
        assertEquals(0,list("/synthetic/history?action=UPDATED").get("total").asInt());
    }
    @Test public void invalidIdSuffixCannotCreateAnotherCategoryOrOverrideJsonAcceptHeader() throws Exception {
        mvc.perform(put(root+"/alias.xml").with(authentication(admin)).with(csrf()).accept("application/json")
            .contentType("application/json").content(input("합성","PROFILE",-1)))
            .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/json"));
        assertEquals(0,list("?status=ALL").get("total").asInt());
        mvc.perform(get(root+".json").with(authentication(admin)).accept("application/json")).andExpect(status().isNotFound());
    }
    @Test public void unsupportedResponseFormatIsRejectedBeforeMutation() throws Exception {
        mvc.perform(put(root+"/unsupported").with(authentication(admin)).with(csrf()).accept("application/xml")
            .contentType("application/json").content(input("합성","PROFILE",-1))).andExpect(status().isNotAcceptable());
        assertEquals(0,list("?status=ALL").get("total").asInt());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_category_event",Integer.class).intValue());
    }
    @Test public void administratorPagesProvideDraftEditorAndFullHistoryTable() throws Exception {
        mvc.perform(get("/admin/review-categories").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("data-category-form")))
            .andExpect(content().string(containsString("data-category-publish")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(not(containsString("bootstrap"))));
        mvc.perform(get("/admin").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/admin/review-categories\"")));
        save("history-page","합성 화면","PROFILE",-1,201);
        mvc.perform(get("/admin/review-categories/history-page/history").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-category-history")))
            .andExpect(content().string(containsString("합성 화면")));
        mvc.perform(get("/admin/review-categories/missing/history").with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get("/admin/review-categories").with(authentication(member("cg","Synthetic",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden());
    }
    @Test public void publicationRequiresPolicyFreezesDefinitionAndReplaysOriginalSnapshot() throws Exception {
        save("publish","적용 합성 기준","PROFILE",-1,201);
        String request="{\"expectedRevision\":0,\"policyVersion\":\"synthetic-policy-v1\"}";
        mvc.perform(put(root+"/publish/publication").with(authentication(admin)).with(csrf()).contentType("application/json").content(request))
            .andExpect(status().isServiceUnavailable());
        assertFalse(list("/publish/publication-policy").get("publicationAvailable").asBoolean());
        Map<String,Object> policy=publicationPolicy();
        assertTrue(list("/publish/publication-policy").get("publicationAvailable").asBoolean());
        JsonNode published=json.readTree(mvc.perform(put(root+"/publish/publication").with(authentication(admin)).with(csrf())
            .contentType("application/json").content(request)).andExpect(status().isCreated())
            .andExpect(header().string("Location",startsWith(root+"/publish/publications/"))).andReturn().getResponse().getContentAsString());
        assertEquals("적용 합성 기준",published.get("name").asText());assertEquals(0,published.get("sourceRevision").asInt());
        assertEquals(1,published.get("appliedRevision").asInt());assertEquals("category-admin",published.get("actorMemberId").asText());
        assertEquals("APPLIED",list("?status=APPLIED").get("items").get(0).get("status").asText());
        assertFalse(list("/publish/publication-policy").get("publicationAvailable").asBoolean());
        policy.put("gcare.review.criteria-publication-policy-version","synthetic-policy-v2");
        mvc.perform(put(root+"/publish/publication").with(authentication(admin)).with(csrf()).contentType("application/json").content(request))
            .andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-policy-v1")));
        assertEquals(2,list("/publish/history").get("total").asInt());
        assertEquals("PUBLISHED",list("/publish/history?action=PUBLISHED").get("items").get(0).get("action").asText());
        mvc.perform(get(root+"/publish/publication").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(containsString("적용 합성 기준")));
        mvc.perform(get(root+"/publish/publications/"+published.get("publicationId").asText()).with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-policy-v1")));
        mvc.perform(get("/admin/review-categories/publish/publications/"+published.get("publicationId").asText()).with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("synthetic-policy-v1")))
            .andExpect(content().string(containsString("적용 합성 기준")));
        mvc.perform(get("/admin/review-categories/other/publications/"+published.get("publicationId").asText()).with(authentication(admin)))
            .andExpect(status().isNotFound());
        mvc.perform(get(root+"/other/publications/"+published.get("publicationId").asText()).with(authentication(admin)))
            .andExpect(status().isNotFound());
        mvc.perform(put(root+"/publish").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input("덮어쓰면 안 됨","PROFILE",1))).andExpect(status().isConflict());
        jdbc.update("update gcare_review_category set name='외부 변경',active=false where category_code='publish'");
        mvc.perform(get(root+"/publish/publications/"+published.get("publicationId").asText()).with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("적용 합성 기준")))
            .andExpect(content().string(not(containsString("외부 변경"))));
        mvc.perform(put(root+"/publish/publication").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content("{\"expectedRevision\":1,\"policyVersion\":\"synthetic-policy-v2\"}")).andExpect(status().isConflict());
    }
    private Map<String,Object> publicationPolicy() {
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.review.criteria-publication-policy-version","synthetic-policy-v1");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("category-publication-test-policy",policy));return policy;
    }
    @Test public void stalePublicationWrongPolicyArchivedAndUnknownBodyAreRejected() throws Exception {
        publicationPolicy();save("checks","합성","PROFILE",-1,201);
        for(String input:Arrays.asList("{\"expectedRevision\":99,\"policyVersion\":\"synthetic-policy-v1\"}",
                "{\"expectedRevision\":0,\"policyVersion\":\"other-policy\"}"))
            mvc.perform(put(root+"/checks/publication").with(authentication(admin)).with(csrf()).contentType("application/json").content(input))
                .andExpect(status().isConflict());
        String input="{\"expectedRevision\":0,\"policyVersion\":\"synthetic-policy-v1\"}";
        mvc.perform(put(root+"/checks/publication").with(authentication(admin)).contentType("application/json").content(input))
            .andExpect(status().isForbidden());
        mvc.perform(put(root+"/checks/publication").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input.replace("\"expectedRevision\":","\"actorMemberId\":\"forged\",\"expectedRevision\":"))).andExpect(status().isBadRequest());
        mvc.perform(delete(root+"/checks").with(authentication(admin)).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(put(root+"/checks/publication").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(input.replace(":0",":1"))).andExpect(status().isConflict());
        mvc.perform(get(root+"/checks/publication").with(authentication(admin))).andExpect(status().isNotFound());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_category_pub",Integer.class).intValue());
    }
    @Test public void publicationAuditFailureRollsBackAppliedFlagAndSnapshot() throws Exception {
        publicationPolicy();save("atomic","합성","PROFILE",-1,201);
        jdbc.execute("alter table gcare_review_category_event add constraint test_category_publication_failure check (event_action <> 'PUBLISHED')");
        mvc.perform(put(root+"/atomic/publication").with(authentication(admin)).with(csrf()).contentType("application/json")
            .content("{\"expectedRevision\":0,\"policyVersion\":\"synthetic-policy-v1\"}")).andExpect(status().isConflict());
        assertEquals("DRAFT",list("?q=atomic").get("items").get(0).get("status").asText());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_review_category_pub",Integer.class).intValue());
        assertEquals(1,list("/atomic/history").get("total").asInt());
    }
    @Test public void concurrentPublicationRetriesKeepOneSnapshotAndServiceChecksRole() throws Exception {
        publicationPolicy();save("race","합성 경합 기준","PROFILE",-1,201);
        ReviewCategoryPublicationInput input=new ReviewCategoryPublicationInput();input.expectedRevision=0L;input.policyVersion="synthetic-policy-v1";
        try { context.getBean(ReviewCategoryService.class).publish(member("cg","Synthetic",MemberRole.CAREGIVER),"race",input);fail("Administrator role required"); }
        catch(ReviewCategoryFailure failure){assertEquals(403,failure.getStatus());}
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(int index=0;index<2;index++)results.add(pool.submit(()->{
                start.await();return mvc.perform(put(root+"/race/publication").with(authentication(admin)).with(csrf()).contentType("application/json")
                    .content("{\"expectedRevision\":0,\"policyVersion\":\"synthetic-policy-v1\"}")).andReturn().getResponse().getStatus();
            }));
            start.countDown();Set<Integer> statuses=new HashSet<>();for(Future<Integer> result:results)statuses.add(result.get(10,TimeUnit.SECONDS));
            assertEquals(new HashSet<>(Arrays.asList(200,201)),statuses);
        } finally {pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);}
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_review_category_pub",Integer.class).intValue());
        assertEquals(2,list("/race/history").get("total").asInt());
        assertEquals(1,list("/race/history?action=PUBLISHED").get("total").asInt());
        mvc.perform(get(root+"/race/publication").with(authentication(member("cg","Synthetic",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden());
    }
}
