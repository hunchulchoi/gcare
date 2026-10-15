package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.*;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class) @DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class NotificationDispatchHistoryApiTest {
    private static final String URL="/api/admin/notification-dispatches";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;private JdbcTemplate jdbc;private ApprovedCaregiverFixture fixture;private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("hist-admin","Synthetic",MemberRole.ADMIN);
    private String eventId,sentId,givenUpId,pendingId,smsId;

    @Before public void setUp() {
        mvc=webAppContextSetup(context).apply(springSecurity()).build();jdbc=new JdbcTemplate(dataSource);
        fixture=new ApprovedCaregiverFixture(context,jdbc);fixture.clearData();
        for(String table:Arrays.asList("gcare_consent_history","gcare_consent","gcare_consent_document"))jdbc.update("delete from "+table);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        fixture.approve("cg-1");
        eventId=jdbc.queryForObject("select event_id from gcare_notification_event",String.class);
        pendingId=jdbc.queryForObject("select dispatch_id from gcare_notification_dispatch",String.class);
        jdbc.update("update gcare_notification_dispatch set created_at=? where dispatch_id=?",utc(3000),pendingId);
        sentId=dispatch("cg-2","ALIMTALK","SENT",1,null,1000);
        givenUpId=dispatch("cg-3","ALIMTALK","GIVEN_UP",3,null,2000);
        smsId=dispatch("cg-3","SMS","SENT",1,givenUpId,2500);
        attempt(sentId,1,null,"SENT","OK",null,"vendor-1");
        String a1=attempt(givenUpId,1,null,"FAILED","VENDOR_TIMEOUT","timeout 010-1234-5678 x",null);
        String a2=attempt(givenUpId,2,a1,"FAILED","VENDOR_TIMEOUT","timeout",null);
        attempt(givenUpId,3,a2,"FAILED","INVALID_RECEIVER","bad",null);
        attempt(smsId,1,null,"SENT","OK",null,"vendor-sms");
    }
    @After public void tearDown(){fixture.cleanup();}

    /** Hibernate binds timestamps as UTC wall clock (hibernate.jdbc.time_zone), so raw JDBC fixtures must write the UTC wall clock. */
    private static Timestamp utc(long ms){return new Timestamp(ms-TimeZone.getDefault().getOffset(ms));}
    private String dispatch(String recipient,String channel,String status,int count,String fallbackOf,long created) {
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_notification_dispatch (dispatch_id,event_id,channel,recipient_member_id,fallback_of_dispatch_id,status,attempt_count,version,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?)",
            id,eventId,channel,recipient,fallbackOf,status,count,0,utc(created),utc(created));
        return id;
    }
    private String attempt(String dispatch,int no,String parent,String result,String code,String message,String vendorRef) {
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into gcare_notification_attempt (attempt_id,dispatch_id,attempt_no,parent_attempt_id,result,result_code,result_message,vendor_ref,requested_at,finished_at) values(?,?,?,?,?,?,?,?,?,?)",
            id,dispatch,no,parent,result,code,message,vendorRef,new Timestamp(10000+no),new Timestamp(10000+no));
        return id;
    }
    private JsonNode read(String path)throws Exception {
        MvcResult r=mvc.perform(get(URL+path).with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }
    private void bad(String path,int status,String code)throws Exception {
        MvcResult r=mvc.perform(get(URL+path).with(authentication(admin))).andExpect(status().is(status)).andReturn();
        assertEquals(code,json.readTree(r.getResponse().getContentAsString()).get("code").asText());
    }
    private Set<String> ids(JsonNode view){Set<String> ids=new HashSet<>();for(JsonNode item:view.get("items"))ids.add(item.get("dispatchId").asText());return ids;}
    private Set<String> set(String... ids){return new HashSet<>(Arrays.asList(ids));}

    @Test public void listsAllWithCountAndNoContactOrBody()throws Exception {
        JsonNode view=read("");
        assertEquals(set(pendingId,sentId,givenUpId,smsId),ids(view));assertEquals(4,view.get("total").asInt());assertEquals(0,view.get("page").asInt());assertEquals(20,view.get("size").asInt());
        JsonNode first=view.get("items").get(0);
        assertEquals(pendingId,first.get("dispatchId").asText());
        assertEquals("REVIEW_ITEM_DECIDED",first.get("eventKind").asText());assertTrue(first.get("businessSendKey").asText().startsWith("REVIEW_ITEM_DECIDED:"));
        assertEquals("cg-1",first.get("recipientMemberId").asText());assertEquals("PENDING",first.get("status").asText());
        String text=view.toString().toLowerCase();
        assertFalse(text.contains("phone"));assertFalse(text.contains("contact"));assertFalse(text.contains("messagebody"));
    }
    @Test public void filtersByStatusChannelRecipientKindAndKeyPrefix()throws Exception {
        assertEquals(set(sentId,smsId),ids(read("?status=SENT")));
        assertEquals(set(smsId),ids(read("?channel=SMS")));
        assertEquals(set(givenUpId,smsId),ids(read("?recipientMemberId=cg-3")));
        assertTrue(ids(read("?recipientMemberId=cg")).isEmpty());
        assertEquals(4,read("?eventKind=REVIEW_ITEM_DECIDED").get("total").asInt());assertEquals(0,read("?eventKind=OTHER").get("total").asInt());
        assertEquals(4,read("?q=REVIEW_ITEM").get("total").asInt());assertEquals(0,read("?q=NOPE").get("total").asInt());
        assertEquals(0,read("?q=%25").get("total").asInt());
        assertEquals(set(givenUpId,smsId),ids(read("?createdFrom=1500&createdTo=3000")));
        assertEquals(set(smsId),ids(read("?status=SENT&channel=SMS&createdFrom=1500")));
    }
    @Test public void sortsAndPagesConsistentlyWithCount()throws Exception {
        JsonNode asc=read("?sort=createdAt,asc&size=2");
        assertEquals(4,asc.get("total").asInt());assertEquals(2,asc.get("items").size());assertEquals(sentId,asc.get("items").get(0).get("dispatchId").asText());
        JsonNode page2=read("?sort=createdAt,asc&size=2&page=1");
        assertEquals(set(smsId,pendingId),ids(page2));assertEquals(4,page2.get("total").asInt());
        assertEquals(0,read("?page=5").get("items").size());
        assertEquals(givenUpId,read("?sort=attemptCount,desc&size=1").get("items").get(0).get("dispatchId").asText());
    }
    @Test public void rejectsInvalidInput()throws Exception {
        for(String q:new String[]{"?status=BOGUS","?channel=EMAIL","?sort=password,asc","?sort=createdAt,up","?size=0","?size=101","?page=-1",
            "?createdFrom=5&createdTo=5","?createdFrom=x"})bad(q,400,"INVALID_NOTIFICATION_DISPATCH_REQUEST");
    }
    @Test public void detailReturnsAttemptTimelineFallbackLinksAndMaskedMessages()throws Exception {
        JsonNode d=read("/"+givenUpId);
        assertEquals("GIVEN_UP",d.get("status").asText());assertEquals(3,d.get("attempts").size());
        JsonNode a1=d.get("attempts").get(0),a2=d.get("attempts").get(1);
        assertEquals(1,a1.get("attemptNo").asInt());assertTrue(a1.get("parentAttemptId").isNull());assertEquals(a1.get("attemptId").asText(),a2.get("parentAttemptId").asText());
        assertEquals("VENDOR_TIMEOUT",a1.get("resultCode").asText());assertFalse(a1.get("resultMessage").asText().contains("5678"));
        assertEquals(1,d.get("fallbackDispatches").size());assertEquals(smsId,d.get("fallbackDispatches").get(0).get("dispatchId").asText());
        assertTrue(d.get("fallbackOfDispatchId").isNull());
        JsonNode sms=read("/"+smsId);assertEquals(givenUpId,sms.get("fallbackOfDispatchId").asText());assertEquals("vendor-sms",sms.get("attempts").get(0).get("vendorRef").asText());
        assertEquals(0,read("/"+pendingId).get("attempts").size());
        assertFalse(d.toString().toLowerCase().contains("phone"));
    }
    @Test public void detailOfUnknownIdIs404()throws Exception { bad("/"+UUID.randomUUID(),404,"NOTIFICATION_DISPATCH_NOT_FOUND"); }
    @Test public void statsCountByStatusChannelKindAndAttemptResultUsingTheListFilters()throws Exception {
        JsonNode s=read("/stats");
        assertEquals(4,s.get("total").asInt());
        assertEquals(1,s.get("byStatus").get("PENDING").asInt());assertEquals(2,s.get("byStatus").get("SENT").asInt());assertEquals(1,s.get("byStatus").get("GIVEN_UP").asInt());
        assertEquals(0,s.get("byStatus").get("FAILED").asInt());assertEquals(0,s.get("byStatus").get("SENDING").asInt());
        assertEquals(3,s.get("byChannel").get("ALIMTALK").asInt());assertEquals(1,s.get("byChannel").get("SMS").asInt());
        assertEquals(4,s.get("byEventKind").get("REVIEW_ITEM_DECIDED").asInt());
        assertEquals(1,s.get("byChannelStatus").get("SMS").get("SENT").asInt());assertEquals(1,s.get("byChannelStatus").get("ALIMTALK").get("SENT").asInt());
        assertEquals(2,s.get("attemptsByResult").get("SENT").asInt());assertEquals(3,s.get("attemptsByResult").get("FAILED").asInt());assertEquals(0,s.get("attemptsByResult").get("NOT_SENT").asInt());
        JsonNode filtered=read("/stats?channel=SMS");
        assertEquals(1,filtered.get("total").asInt());assertEquals(1,filtered.get("byStatus").get("SENT").asInt());assertEquals(1,filtered.get("attemptsByResult").get("SENT").asInt());
        assertEquals(0,filtered.get("attemptsByResult").get("FAILED").asInt());
        assertEquals(read("?channel=SMS&createdFrom=0").get("total").asInt(),read("/stats?channel=SMS&createdFrom=0").get("total").asInt());
        bad("/stats?status=BOGUS",400,"INVALID_NOTIFICATION_DISPATCH_REQUEST");
    }
    @Test public void nonAdminsAndAnonymousAreDenied()throws Exception {
        for(String path:new String[]{"","/stats","/"+sentId}) {
            mvc.perform(get(URL+path).with(authentication(member("cg-1","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
            mvc.perform(get(URL+path).with(authentication(member("u-1","Synthetic",MemberRole.USER)))).andExpect(status().isForbidden());
            mvc.perform(get(URL+path)).andExpect(result -> assertNotEquals(200,result.getResponse().getStatus()));
        }
    }
}
