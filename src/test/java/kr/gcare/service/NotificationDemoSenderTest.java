package kr.gcare.service;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.MemberRole;
import kr.gcare.support.*;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** The demo sender records attempts as DEMO, sends nothing, never touches a contact, and previews are generated on demand and not stored. */
@RunWith(SpringJUnit4ClassRunner.class) @DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class NotificationDemoSenderTest {
    private static final String PROPS="notification-demo-test",URL="/api/admin/notification-dispatches";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private NotificationDispatchService service;
    @Autowired private NotificationTemplateService templates;
    private ConfigurableEnvironment env;private JdbcTemplate jdbc;private ApprovedCaregiverFixture fixture;private MockMvc mvc;private String dispatchId;
    private final Map<String,Object> props=new HashMap<>();private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("demo-admin","Synthetic",MemberRole.ADMIN);
    private final Date base=new Date(System.currentTimeMillis()+24L*3600*1000);

    @Before public void setUp() {
        env=(ConfigurableEnvironment)context.getEnvironment();props.clear();env.getPropertySources().addFirst(new MapPropertySource(PROPS,props));
        jdbc=new JdbcTemplate(dataSource);mvc=webAppContextSetup(context).apply(springSecurity()).build();
        fixture=new ApprovedCaregiverFixture(context,jdbc);fixture.clearData();
        for(String table:Arrays.asList("gcare_notify_template_history","gcare_notify_template"))jdbc.update("delete from "+table);
        for(String table:Arrays.asList("gcare_consent_history","gcare_consent","gcare_consent_document"))jdbc.update("delete from "+table);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        fixture.approve("cg-1");
        dispatchId=jdbc.queryForObject("select dispatch_id from gcare_notification_dispatch",String.class);
    }
    @After public void tearDown(){env.getPropertySources().remove(PROPS);fixture.cleanup();}
    private JsonNode read(String path,int status)throws Exception {
        return json.readTree(mvc.perform(get(URL+path).with(authentication(admin))).andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }
    private void template(String body)throws Exception {
        NotificationTemplateInput in=new NotificationTemplateInput();in.name="Review result";in.channel="ALIMTALK";in.eventKind="REVIEW_ITEM_DECIDED";in.body=body;in.expectedRevision=-1L;
        templates.save(admin,"review-result",1,in);
    }

    @Test public void demoIsTheDefaultAndRecordsADistinctResultWithoutContactLookupOrSending() {
        NotificationDispatchService.Summary summary=service.processDue(base,10);
        assertEquals(1,summary.claimed);assertEquals(1,summary.demo);assertEquals(0,summary.sent);assertEquals(0,summary.notSent);
        Map<String,Object> attempt=jdbc.queryForMap("select * from gcare_notification_attempt");
        assertEquals("DEMO",attempt.get("RESULT"));assertEquals("DEMO",attempt.get("RESULT_CODE"));assertNull(attempt.get("VENDOR_REF"));
        Map<String,Object> dispatch=jdbc.queryForMap("select * from gcare_notification_dispatch");
        assertEquals("DEMO_SENT",dispatch.get("STATUS"));assertEquals(1,((Number)dispatch.get("ATTEMPT_COUNT")).intValue());
        assertEquals(0,service.processDue(new Date(base.getTime()+86400000L),10).claimed);assertEquals(1,jdbc.queryForObject("select count(*) from gcare_notification_attempt",Integer.class).intValue());
    }
    @Test public void disabledSettingStillFailsClosed() {
        props.put("gcare.notification.sender","disabled");
        NotificationDispatchService.Summary summary=service.processDue(base,10);
        assertEquals(1,summary.notSent);assertEquals(0,summary.demo);
        assertEquals("SENDER_DISABLED",jdbc.queryForObject("select result_code from gcare_notification_attempt",String.class));
        assertEquals("PENDING",jdbc.queryForObject("select status from gcare_notification_dispatch",String.class));
    }
    @Test public void statsCountDemoSeparatelyFromRealSuccess()throws Exception {
        service.processDue(base,10);
        JsonNode s=read("/stats",200);
        assertEquals(0,s.get("byStatus").get("SENT").asInt());assertEquals(1,s.get("byStatus").get("DEMO_SENT").asInt());
        assertEquals(0,s.get("attemptsByResult").get("SENT").asInt());assertEquals(1,s.get("attemptsByResult").get("DEMO").asInt());
        assertEquals(1,read("?status=DEMO_SENT",200).get("total").asInt());
    }
    @Test public void processDueEndpointReportsDemoCount()throws Exception {
        JsonNode r=json.readTree(mvc.perform(post(URL+"/process-due").with(authentication(admin)).with(csrf())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,r.get("demo").asInt());assertEquals(0,r.get("sent").asInt());
    }
    @Test public void previewRendersTheLatestTemplateOnDemandMarkedDemoWithoutStoringAnything()throws Exception {
        template("Your review result is ready.");
        int before=jdbc.queryForObject("select count(*) from gcare_notification_attempt",Integer.class);
        JsonNode p=read("/"+dispatchId+"/preview",200);
        assertTrue(p.get("demo").asBoolean());assertEquals("Your review result is ready.",p.get("body").asText());assertFalse(p.get("title").asText().isEmpty());
        assertEquals("REVIEW_ITEM_DECIDED",p.get("values").get("eventKind").asText());assertEquals("CAREGIVER",p.get("values").get("recipientRole").asText());
        assertEquals("/caregiver/profile",p.get("values").get("linkPath").asText());assertEquals("review-result",p.get("template").get("templateCode").asText());
        assertEquals(before,jdbc.queryForObject("select count(*) from gcare_notification_attempt",Integer.class).intValue());
        String text=p.toString().toLowerCase();assertFalse(text.contains("phone"));assertFalse(text.contains("contact"));assertFalse(text.contains("cg-1"));
    }
    @Test public void previewWithoutATemplateStillReturnsADemoNoticeAndUnknownOrNonAdminIsRejected()throws Exception {
        JsonNode p=read("/"+dispatchId+"/preview",200);
        assertTrue(p.get("demo").asBoolean());assertTrue(p.get("template").isNull());assertFalse(p.get("body").asText().isEmpty());
        assertEquals("NOTIFICATION_DISPATCH_NOT_FOUND",read("/"+UUID.randomUUID()+"/preview",404).get("code").asText());
        mvc.perform(get(URL+"/"+dispatchId+"/preview").with(authentication(member("cg-1","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
    }
}
