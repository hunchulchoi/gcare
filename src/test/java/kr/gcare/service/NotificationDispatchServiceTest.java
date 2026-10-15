package kr.gcare.service;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.persistence.notification.NotificationDispatchRepository;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberRole;
import kr.gcare.support.ApprovedCaregiverFixture;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;

import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@WebAppConfiguration
@ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class NotificationDispatchServiceTest {
    private static final String PROPS="notification-dispatch-test",CONTACT="01012345678";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private NotificationDispatchRepository repository;
    @Autowired private AccessPolicy access;
    @Autowired private NotificationDispatchService defaultService;
    private ConfigurableEnvironment env;private JdbcTemplate jdbc;private ApprovedCaregiverFixture fixture;private String eventId;
    private final Map<String,Object> props=new HashMap<>();
    private final Date base=new Date(System.currentTimeMillis()+24L*3600*1000);

    @Before public void setUp() {
        env=(ConfigurableEnvironment)context.getEnvironment();jdbc=new JdbcTemplate(dataSource);
        props.clear();env.getPropertySources().addFirst(new MapPropertySource(PROPS,props));
        fixture=new ApprovedCaregiverFixture(context,jdbc);fixture.clearData();
        for(String table:Arrays.asList("gcare_consent_history","gcare_consent","gcare_consent_document"))jdbc.update("delete from "+table);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms",1,"Test","Synthetic",true,"CAREGIVER",true,new java.sql.Timestamp(0));
        fixture.approve("cg-1");
        eventId=jdbc.queryForObject("select event_id from gcare_notification_event",String.class);
    }
    @After public void tearDown(){env.getPropertySources().remove(PROPS);fixture.cleanup();}

    private NotificationDispatchService service(NotificationSender sender,boolean resolverConfigured,final String contact) {
        return new NotificationDispatchService(tm,repository,env,access,sender,new NotificationContactResolver() {
            public boolean isConfigured(){return resolverConfigured;}
            public Optional<String> resolve(String memberId,String channel){return Optional.ofNullable(contact);}
        });
    }
    private static Date plusMinutes(Date d,int minutes){return new Date(d.getTime()+minutes*60_000L);}
    private int count(String table){return jdbc.queryForObject("select count(*) from "+table,Integer.class);}

    private static class FakeSender implements NotificationSender {
        final AtomicInteger calls=new AtomicInteger();final Deque<SendResult> script=new ArrayDeque<>();volatile long sleepMillis;volatile RuntimeException toThrow;
        public boolean isEnabled(){return true;}
        public synchronized SendResult send(SendRequest request) {
            calls.incrementAndGet();
            if(sleepMillis>0)try{Thread.sleep(sleepMillis);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(toThrow!=null)throw toThrow;
            return script.isEmpty()?SendResult.sent("vendor-"+calls.get()):script.poll();
        }
    }

    @Test public void eventCreationWritesOnePendingAlimtalkDispatchForItsRecipientInTheSameTransaction() {
        assertEquals(1,count("gcare_notification_event"));assertEquals(1,count("gcare_notification_dispatch"));
        Map<String,Object> row=jdbc.queryForMap("select * from gcare_notification_dispatch");
        assertEquals("ALIMTALK",row.get("CHANNEL"));assertEquals("cg-1",row.get("RECIPIENT_MEMBER_ID"));assertEquals("PENDING",row.get("STATUS"));
        assertEquals(eventId,row.get("EVENT_ID"));assertEquals(0,count("gcare_notification_attempt"));
    }

    @Test public void ensureDispatchIsIdempotentUnderConcurrency() throws Exception {
        final NotificationDispatchService service=service(new FakeSender(),true,CONTACT);
        ExecutorService pool=Executors.newFixedThreadPool(8);final CountDownLatch start=new CountDownLatch(1);List<Future<String>> results=new ArrayList<>();
        for(int i=0;i<8;i++)results.add(pool.submit(new Callable<String>(){public String call()throws Exception{start.await();return service.ensureDispatch(eventId,"cg-1","SMS");}}));
        start.countDown();Set<String> ids=new HashSet<>();for(Future<String> f:results)ids.add(f.get(30,TimeUnit.SECONDS));pool.shutdown();
        assertEquals(1,ids.size());assertEquals(2,count("gcare_notification_dispatch"));
        assertEquals(ids.iterator().next(),service.ensureDispatch(eventId,"cg-1","SMS"));
        assertEquals(ids.iterator().next(),jdbc.queryForObject("select dispatch_id from gcare_notification_dispatch where channel='SMS'",String.class));
    }

    @Test public void retriesAppendAttemptsNeverNewDispatchesAndStopAtTheConfiguredMaximum() {
        FakeSender sender=new FakeSender();for(int i=0;i<3;i++)sender.script.add(NotificationSender.SendResult.retryable("VENDOR_TIMEOUT","timeout"));
        NotificationDispatchService service=service(sender,true,CONTACT);
        assertEquals(1,service.processDue(base,10).retrying);
        assertEquals("FAILED",jdbc.queryForObject("select status from gcare_notification_dispatch",String.class));
        assertEquals(0,service.processDue(plusMinutes(base,4),10).claimed);
        assertEquals(1,service.processDue(plusMinutes(base,5),10).retrying);
        assertEquals(0,service.processDue(plusMinutes(base,19),10).claimed);
        assertEquals(1,service.processDue(plusMinutes(base,20),10).givenUp);
        assertEquals(1,count("gcare_notification_dispatch"));assertEquals(3,count("gcare_notification_attempt"));
        assertEquals("GIVEN_UP",jdbc.queryForObject("select status from gcare_notification_dispatch",String.class));
        assertEquals(3,jdbc.queryForObject("select attempt_count from gcare_notification_dispatch",Integer.class).intValue());
        assertEquals(0,service.processDue(plusMinutes(base,600),10).claimed);assertEquals(3,sender.calls.get());
        assertEquals(Arrays.asList(1,2,3),jdbc.queryForList("select attempt_no from gcare_notification_attempt order by attempt_no",Integer.class));
        assertEquals(2,jdbc.queryForObject("select count(parent_attempt_id) from gcare_notification_attempt",Integer.class).intValue());
    }

    @Test public void concurrentProcessDueSendsExactlyOnce() throws Exception {
        final FakeSender sender=new FakeSender();sender.sleepMillis=150;final NotificationDispatchService service=service(sender,true,CONTACT);
        ExecutorService pool=Executors.newFixedThreadPool(6);final CountDownLatch start=new CountDownLatch(1);List<Future<Integer>> results=new ArrayList<>();
        for(int i=0;i<6;i++)results.add(pool.submit(new Callable<Integer>(){public Integer call()throws Exception{start.await();return service.processDue(base,10).claimed;}}));
        start.countDown();int claimed=0;for(Future<Integer> f:results)claimed+=f.get(60,TimeUnit.SECONDS);pool.shutdown();
        assertEquals(1,claimed);assertEquals(1,sender.calls.get());assertEquals(1,count("gcare_notification_attempt"));
        assertEquals("SENT",jdbc.queryForObject("select status from gcare_notification_dispatch",String.class));
    }

    @Test public void disabledDefaultsFailClosedWithoutSendingOrThrowing() {
        props.put("gcare.notification.sender","disabled");
        NotificationDispatchService.Summary summary=defaultService.processDue(base,10);
        assertEquals(1,summary.claimed);assertEquals(1,summary.notSent);assertEquals(0,summary.sent);
        Map<String,Object> attempt=jdbc.queryForMap("select * from gcare_notification_attempt");
        assertEquals("NOT_SENT",attempt.get("RESULT"));assertEquals("SENDER_DISABLED",attempt.get("RESULT_CODE"));
        Map<String,Object> dispatch=jdbc.queryForMap("select * from gcare_notification_dispatch");
        assertEquals("PENDING",dispatch.get("STATUS"));assertEquals(0,((Number)dispatch.get("ATTEMPT_COUNT")).intValue());
        assertEquals(0,defaultService.processDue(base,10).claimed);
        assertEquals(1,defaultService.processDue(plusMinutes(base,15),10).notSent);
    }

    @Test public void unconfiguredContactSourceIsNotSentAndDoesNotBurnAttempts() {
        FakeSender sender=new FakeSender();NotificationDispatchService service=service(sender,false,null);
        assertEquals(1,service.processDue(base,10).notSent);assertEquals(0,sender.calls.get());
        assertEquals("CONTACT_SOURCE_UNCONFIGURED",jdbc.queryForObject("select result_code from gcare_notification_attempt",String.class));
    }

    @Test public void missingContactIsPermanentAndNotRetried() {
        FakeSender sender=new FakeSender();NotificationDispatchService service=service(sender,true,null);
        assertEquals(1,service.processDue(base,10).givenUp);assertEquals(0,sender.calls.get());
        assertEquals("CONTACT_UNAVAILABLE",jdbc.queryForObject("select last_result_code from gcare_notification_dispatch",String.class));
    }

    @Test public void smsFallbackIsCreatedOnceAfterAlimtalkIsGivenUpAndLinkedToIt() {
        props.put("gcare.notification.dispatch.sms-fallback-enabled","true");
        FakeSender sender=new FakeSender();sender.script.add(NotificationSender.SendResult.permanent("INVALID_RECEIVER","not a kakao user"));
        NotificationDispatchService service=service(sender,true,CONTACT);
        assertEquals(1,service.processDue(base,10).givenUp);
        assertEquals(2,count("gcare_notification_dispatch"));
        Map<String,Object> sms=jdbc.queryForMap("select * from gcare_notification_dispatch where channel='SMS'");
        assertEquals(jdbc.queryForObject("select dispatch_id from gcare_notification_dispatch where channel='ALIMTALK'",String.class),sms.get("FALLBACK_OF_DISPATCH_ID"));
        assertEquals(eventId,sms.get("EVENT_ID"));
        assertEquals(1,service.processDue(base,10).sent);
        assertEquals(2,sender.calls.get());assertEquals(2,count("gcare_notification_dispatch"));
        assertEquals("SENT",jdbc.queryForObject("select status from gcare_notification_dispatch where channel='SMS'",String.class));
        assertEquals(0,service.processDue(plusMinutes(base,600),10).claimed);assertEquals(2,count("gcare_notification_dispatch"));
    }

    @Test public void noFallbackWhenNotConfigured() {
        FakeSender sender=new FakeSender();sender.script.add(NotificationSender.SendResult.permanent("INVALID_RECEIVER","x"));
        service(sender,true,CONTACT).processDue(base,10);assertEquals(1,count("gcare_notification_dispatch"));
    }

    @Test public void vendorMessagesAndExceptionsNeverPersistTheContactOrLongNumbers() {
        FakeSender sender=new FakeSender();sender.script.add(NotificationSender.SendResult.retryable("VENDOR_ERROR","bad receiver "+CONTACT+" rejected"));
        NotificationDispatchService service=service(sender,true,CONTACT);service.processDue(base,10);
        sender.toThrow=new IllegalStateException("socket error for "+CONTACT);service.processDue(plusMinutes(base,5),10);
        for(String table:Arrays.asList("gcare_notification_attempt","gcare_notification_dispatch"))
            for(Map<String,Object> row:jdbc.queryForList("select * from "+table))
                for(Object value:row.values())assertFalse(table+" leaked contact",String.valueOf(value).contains(CONTACT));
        assertEquals("SEND_EXCEPTION",jdbc.queryForList("select result_code from gcare_notification_attempt order by attempt_no",String.class).get(1));
        assertFalse(new NotificationSender.SendRequest("d",1,"SMS","K",CONTACT).toString().contains(CONTACT));
    }

    private static Date seoul(int d,int h,int m){return Date.from(java.time.LocalDateTime.of(2030,1,d,h,m).atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant());}
    @Test public void reminderDispatchesInQuietHoursAreDeferredWithoutAttemptAndSentWhenAllowed() {
        jdbc.update("update gcare_notification_event set event_kind='ACTIVITY_REPORT_REMINDER'");
        Date night=seoul(2,22,30),morning=seoul(3,8,0);
        FakeSender sender=new FakeSender();NotificationDispatchService service=service(sender,true,CONTACT);
        NotificationDispatchService.Summary deferred=service.processDue(night,10);
        assertEquals(1,deferred.deferred);assertEquals(0,deferred.sent);assertEquals(0,sender.calls.get());
        assertEquals(0,count("gcare_notification_attempt"));
        Map<String,Object> row=jdbc.queryForMap("select * from gcare_notification_dispatch");
        assertEquals("PENDING",row.get("STATUS"));assertEquals(0,((Number)row.get("ATTEMPT_COUNT")).intValue());
        assertEquals(0,service.processDue(plusMinutes(morning,-1),10).claimed);
        assertEquals(1,service.processDue(morning,10).sent);assertEquals(1,sender.calls.get());
    }
    @Test public void nonReminderDispatchesAreNotDeferredByQuietHours() {
        FakeSender sender=new FakeSender();
        assertEquals(1,service(sender,true,CONTACT).processDue(seoul(2,22,30),10).sent);
    }

    @Test public void staleClaimsAreReleasedForRetryWithoutCountingAnAttempt() {
        final String id=jdbc.queryForObject("select dispatch_id from gcare_notification_dispatch",String.class);
        assertEquals(Integer.valueOf(1),new org.springframework.transaction.support.TransactionTemplate(tm).execute(status -> repository.claim(id,base)));
        FakeSender sender=new FakeSender();NotificationDispatchService service=service(sender,true,CONTACT);
        assertEquals(0,service.processDue(plusMinutes(base,9),10).claimed);
        assertEquals(1,service.processDue(plusMinutes(base,11),10).sent);assertEquals(1,sender.calls.get());
    }

    @Test public void processDueEndpointIsAdminOnlyAndCsrfProtected() throws Exception {
        props.put("gcare.notification.sender","disabled");
        MockMvc mvc=webAppContextSetup(context).apply(springSecurity()).build();
        Authentication admin=member("dispatch-admin","Synthetic",MemberRole.ADMIN),caregiver=member("cg-1","Synthetic",MemberRole.CAREGIVER);
        mvc.perform(post("/api/admin/notification-dispatches/process-due").with(authentication(caregiver)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/notification-dispatches/process-due").with(authentication(admin))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/notification-dispatches/process-due").with(authentication(admin))).andExpect(status().isMethodNotAllowed());
        String body=mvc.perform(post("/api/admin/notification-dispatches/process-due").with(authentication(admin)).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        assertEquals(1,json.get("claimed").asInt());assertEquals(1,json.get("notSent").asInt());
        assertEquals("SENDER_DISABLED",jdbc.queryForObject("select result_code from gcare_notification_attempt",String.class));
    }
}
