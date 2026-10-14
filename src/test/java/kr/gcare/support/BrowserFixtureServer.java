package kr.gcare.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import kr.gcare.config.*;
import kr.gcare.service.ConsentService;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.support.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.FileSystemResourceLoader;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** Local browser fixture with synthetic actors and an isolated H2 database. Never package as product code. */
public class BrowserFixtureServer {
  public static void main(String[] args) throws Exception {
    AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    context.setServletContext(new MockServletContext("src/main/webapp", new FileSystemResourceLoader()) { public String getMimeType(String file) { if(file.endsWith(".js")) return "application/javascript"; if(file.endsWith(".css")) return "text/css"; return super.getMimeType(file); } });
    context.getEnvironment().setActiveProfiles("persistence");
    Map<String,Object> policy = new HashMap<>();
    policy.put("gcare.consent.sensitive-item-code", "sensitive");
    policy.put("gcare.child.required-fields", "gender,relation,birthYearMonth");
    policy.put("gcare.child.deletion-mode", "ARCHIVE");
    policy.put("gcare.consent.address-item-code", "terms");
    policy.put("gcare.demand.required-fields", "addressDetail,regionCode,careType");
    policy.put("gcare.demand.deletion-mode", "ARCHIVE");
    policy.put("gcare.profile.required-fields", "gender,birthYearMonth,qualifications,emergencyCareAvailable");
    policy.put("gcare.profile.submission-policy-version", "browser-synthetic-v1");
    policy.put("gcare.profile.deletion-mode", "CLEAR_WORKING");
    policy.put("gcare.credential.storage-mode","JPA_BLOB");policy.put("gcare.credential.document-types","QUALIFICATION,CAREER,CRIMINAL");
    policy.put("gcare.credential.allowed-formats","PDF");policy.put("gcare.credential.max-bytes","4096");
    if(Arrays.asList(args).contains("--enable-image-credentials")){
      policy.put("gcare.credential.allowed-formats","PDF,PNG,JPEG");policy.put("gcare.credential.image-max-pixels","4");
    }
    if(Arrays.asList(args).contains("--enable-profile-visibility")){
      policy.put("gcare.profile.visibility-policy-version","browser-synthetic-v1");
      policy.put("gcare.profile.visibility-allowed-fields","qualifications,careTypes,selfIntroduction");
    }
    policy.put("gcare.consent.credential-item-code","terms");policy.put("gcare.credential.deletion-mode","ARCHIVE");
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("browser-synthetic-policy", policy));
    context.register(PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class);
    context.refresh();
    context.getBean(org.thymeleaf.spring4.templateresolver.SpringResourceTemplateResolver.class).setCacheable(false);
    Authentication user = TestMembers.member("browser-fixture-user", "검증용 회원", MemberRole.USER);
    Authentication admin = TestMembers.member("browser-fixture-admin", "검증용 관리자", MemberRole.ADMIN);
    Authentication caregiver = TestMembers.member("browser-fixture-caregiver", "검증용 돌보미", MemberRole.CAREGIVER);
    JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));
    for (String code : Arrays.asList("terms", "sensitive")) {
      jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
          code,1,"브라우저 검증용 문안", "합성 테스트 문안. 운영 동의 문안이 아닙니다.",code.equals("terms"),"BOTH",true,new Timestamp(0));
      context.getBean(ConsentService.class).changeOwn(user,code,1,ConsentState.AGREED,-1L);
      context.getBean(ConsentService.class).changeOwn(caregiver,code,1,ConsentState.AGREED,-1L);
    }
    MockMvc mvc = webAppContextSetup(context).apply(springSecurity()).build();
    if(Arrays.asList(args).contains("--seed-profile-visibility")){
      kr.gcare.service.ProfileVisibilityService visibility=context.getBean(kr.gcare.service.ProfileVisibilityService.class);
      for(int index=0;index<24;index++){
        kr.gcare.service.ProfileVisibilityInput input=new kr.gcare.service.ProfileVisibilityInput();input.expectedRevision=(long)index-1;
        input.policyVersion="browser-synthetic-v1";input.visibleFields=Collections.singletonList(Arrays.asList("qualifications","careTypes","selfIntroduction").get(index%3));
        visibility.save(admin,input);
      }
    }
    if(Arrays.asList(args).contains("--seed-voucher-categories")) {
      kr.gcare.service.VoucherCategoryService categories=context.getBean(kr.gcare.service.VoucherCategoryService.class);
      Authentication administrator=TestMembers.member("browser-fixture-admin","Synthetic",MemberRole.ADMIN);
      for(int index=0;index<23;index++) {
        kr.gcare.service.VoucherCategoryInput input=new kr.gcare.service.VoucherCategoryInput();input.name="합성 지원 분류 "+index;input.expectedRevision=-1L;
        categories.save(administrator,String.format("support-%02d",index),input);
      }
      for(int revision=0;revision<21;revision++) {
        kr.gcare.service.VoucherCategoryInput input=new kr.gcare.service.VoucherCategoryInput();input.name="합성 변경 "+revision;input.expectedRevision=(long)revision;
        categories.save(administrator,"support-00",input);
      }
      categories.archive(administrator,"support-22",0);
    }
    if(Arrays.asList(args).contains("--seed-notification-templates")) {
      kr.gcare.service.NotificationTemplateService templates=context.getBean(kr.gcare.service.NotificationTemplateService.class);
      for(int version=1;version<=23;version++) {
        kr.gcare.service.NotificationTemplateInput input=new kr.gcare.service.NotificationTemplateInput();input.expectedRevision=-1L;input.name="합성 템플릿 "+version;
        input.channel=version%2==0?"ALIMTALK":"SMS";input.eventKind="REVIEW_ITEM_DECIDED";input.body="합성 본문 <literal>\n#{unknown} · 버전 "+version;
        templates.save(admin,"browser-template",version,input);
      }
      for(int revision=0;revision<21;revision++) {
        kr.gcare.service.NotificationTemplateInput input=new kr.gcare.service.NotificationTemplateInput();input.expectedRevision=(long)revision;input.name="합성 변경 "+revision;
        input.channel="SMS";input.eventKind="REVIEW_ITEM_DECIDED";input.body="합성 본문 <literal>\n#{unknown} · 변경 "+revision;templates.save(admin,"browser-template",1,input);
      }
    }
    if(Arrays.asList(args).contains("--enable-review-publication"))
      policy.put("gcare.review.criteria-publication-policy-version","browser-synthetic-publication-v1");
    if(Arrays.asList(args).contains("--enable-owner-review-results"))
      policy.put("gcare.review.owner-results-policy-version","browser-synthetic-owner-results-v1");
    if(Arrays.asList(args).contains("--enable-review-decisions")) {
      policy.put("gcare.review.criteria-publication-policy-version","browser-synthetic-publication-v1");
      policy.put("gcare.review.decision-policy-version","browser-synthetic-decision-v1");
      policy.put("gcare.review.decision-authority","ROLE_ADMIN");policy.put("gcare.review.approval-validity-mode","EXPLICIT_RANGE");
      kr.gcare.service.ReviewCategoryService categories=context.getBean(kr.gcare.service.ReviewCategoryService.class);
      for(String kind:Arrays.asList("PROFILE","CREDENTIAL")) {
        String code="PROFILE".equals(kind)?"browser-profile":"browser-file";
        kr.gcare.service.ReviewCategoryInput definition=new kr.gcare.service.ReviewCategoryInput();definition.expectedRevision=-1L;definition.name="합성 심사 "+kind;definition.targetKind=kind;
        categories.save(admin,code,definition);kr.gcare.service.ReviewCategoryPublicationInput published=new kr.gcare.service.ReviewCategoryPublicationInput();published.expectedRevision=0L;published.policyVersion="browser-synthetic-publication-v1";categories.publish(admin,code,published);
      }
    }
    if(Arrays.asList(args).contains("--seed-review-categories")) {
      kr.gcare.service.ReviewCategoryService categories=context.getBean(kr.gcare.service.ReviewCategoryService.class);
      for(int index=0;index<23;index++) {
        kr.gcare.service.ReviewCategoryInput input=new kr.gcare.service.ReviewCategoryInput();
        input.name="합성 기준 "+index;input.targetKind=index%2==0?"PROFILE":"CREDENTIAL";input.expectedRevision=-1L;
        categories.save(admin,String.format(java.util.Locale.ROOT,"sample-%02d",index),input);
      }
      for(int revision=0;revision<21;revision++) {
        kr.gcare.service.ReviewCategoryInput input=new kr.gcare.service.ReviewCategoryInput();
        input.name="합성 변경 "+revision;input.targetKind="PROFILE";input.expectedRevision=(long)revision;
        categories.save(admin,"sample-00",input);
      }
      categories.archive(admin,"sample-21",0);
      jdbc.update("update gcare_review_category set active=true where category_code='sample-22'");
    }
    if(Arrays.asList(args).contains("--seed-profiles")) {
      kr.gcare.service.CaregiverProfileService profiles=context.getBean(kr.gcare.service.CaregiverProfileService.class);
      for(int index=0;index<23;index++) {
        Authentication actor=index==22?TestMembers.member("browser-other-caregiver","합성 다른 돌보미",MemberRole.CAREGIVER):caregiver;
        if(index==22)context.getBean(ConsentService.class).changeOwn(actor,"terms",1,ConsentState.AGREED,-1L);
        kr.gcare.service.CaregiverProfileInput input=new kr.gcare.service.CaregiverProfileInput();
        input.expectedRevision=index==0||index==22?-1L:(long)index-1;input.gender="합성 값";input.birthYearMonth="1970-05";
        input.qualifications=Collections.singletonList("합성 자격");input.emergencyCareAvailable=false;
        input.selfIntroduction="제출 사본 "+index+" <literal>";
        long revision=((Number)profiles.replace(actor,input).get("revision")).longValue();
        policy.put("gcare.profile.submission-policy-version",index==21?"browser-synthetic-v2":"browser-synthetic-v1");
        kr.gcare.service.ProfileSubmissionInput submission=new kr.gcare.service.ProfileSubmissionInput();submission.expectedRevision=revision;
        String id=(String)profiles.submit(actor,UUID.randomUUID().toString(),submission).get("submissionId");
        jdbc.update("update gcare_profile_revision set submitted_at=? where submission_id=?",Timestamp.valueOf(index<10?"2026-10-01 00:00:00":"2026-10-02 00:00:00"),id);
      }
    }
    if(Arrays.asList(args).contains("--seed-review-decisions")) {
      String source=jdbc.queryForObject("select submission_id from gcare_profile_revision where member_id=? and submission_no=1",String.class,"browser-fixture-caregiver");
      kr.gcare.service.ReviewDecisionService decisions=context.getBean(kr.gcare.service.ReviewDecisionService.class);
      String publication=(String)context.getBean(kr.gcare.service.ReviewCategoryService.class).publication(admin,"browser-profile").get("publicationId"),previous=null;
      for(int index=0;index<23;index++) {
        kr.gcare.service.ReviewDecisionInput input=new kr.gcare.service.ReviewDecisionInput();input.categoryCode="browser-profile";input.categoryPublicationId=publication;
        input.expectedPreviousDecisionId=previous;input.policyVersion="browser-synthetic-decision-v1";input.result=index==0?"APPROVE":index%2==0?"REJECT":"SUPPLEMENT";input.reason="합성 사유 "+index+" <literal>";
        if(index==0){input.validFrom="2026-10-01";input.validTo="2027-09-30";}
        previous=(String)decisions.save(admin,source,UUID.randomUUID().toString(),input).value.get("decisionId");
      }
      System.out.println("REVIEW_SUBMISSION_ID="+source);
      String fileSource=jdbc.queryForObject("select submission_id from gcare_profile_revision where member_id=? and submission_no=2",String.class,"browser-fixture-caregiver");
      Map<String,Object> uploaded=context.getBean(kr.gcare.service.CredentialService.class).upload(caregiver,"QUALIFICATION",UUID.randomUUID().toString(),
        new MockMultipartFile("file","합성-심사.pdf","application/pdf","%PDF-1.7\nsynthetic\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
      // Fixture-only association models evidence returned to quarantine after submission.
      jdbc.update("insert into gcare_profile_submission_credential (submission_id,credential_id) values(?,?)",fileSource,uploaded.get("credentialId"));
      System.out.println("REVIEW_FILE_SUBMISSION_ID="+fileSource);
    }
    if(Arrays.asList(args).contains("--seed-credentials")) {
      kr.gcare.service.CaregiverProfileInput input=new kr.gcare.service.CaregiverProfileInput();input.expectedRevision=-1L;input.selfIntroduction="합성 검증 작성본";
      context.getBean(kr.gcare.service.CaregiverProfileService.class).replace(caregiver,input);
      String sampleId=null;
      for(String type:Arrays.asList("QUALIFICATION","QUALIFICATION","CAREER")){
        Map<String,Object> uploaded=context.getBean(kr.gcare.service.CredentialService.class).upload(caregiver,type,UUID.randomUUID().toString(),
          new MockMultipartFile("file","합성-"+type+".pdf","application/pdf","%PDF-1.7\nsynthetic\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        if(sampleId==null)sampleId=(String)uploaded.get("credentialId");
      }
      for(int index=0;index<22;index++){
        policy.put("gcare.credential.scanner.policy-version",index==21?"synthetic-v2":"synthetic-v1");
        kr.gcare.service.CredentialInspectionTransactions phases=context.getBean(kr.gcare.service.CredentialInspectionTransactions.class);
        kr.gcare.persistence.credential.CredentialInspection inspection=phases.begin(caregiver,sampleId,UUID.randomUUID().toString(),0);
        phases.finish(caregiver,inspection.getInspectionId(),null,"CREDENTIAL_SCANNER_UNAVAILABLE");
      }
      System.out.println("INSPECTION_SAMPLE_ID="+sampleId);
    }
    MockHttpSession session = new MockHttpSession();
    if(Arrays.asList(args).contains("--seed-calendar")) {
      kr.gcare.service.CalendarSlotService slots=context.getBean(kr.gcare.service.CalendarSlotService.class);
      long start=java.time.LocalDate.now().withDayOfMonth(1).atTime(10,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
      for(int index=0;index<23;index++) {
        kr.gcare.service.CalendarSlotInput input=new kr.gcare.service.CalendarSlotInput();input.kind=index%2==0?"AVAILABLE":"BLOCKED";
        input.startAt=start+index*60000;input.endAt=input.startAt+3600000;input.expectedRevision=-1L;input.reason=index%2==0?null:"합성 불가 <literal> 사유";
        slots.save(caregiver,UUID.randomUUID().toString(),input);
      }
      Authentication other=TestMembers.member("browser-second-caregiver","합성 다른 돌보미",MemberRole.CAREGIVER);
      context.getBean(ConsentService.class).changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
      kr.gcare.service.CalendarSlotInput otherSlot=new kr.gcare.service.CalendarSlotInput();otherSlot.kind="BLOCKED";otherSlot.startAt=start+86400000L;
      otherSlot.endAt=otherSlot.startAt+3600000;otherSlot.expectedRevision=-1L;otherSlot.reason="관리자 화면에 표시하지 않는 합성 사유";
      slots.save(other,UUID.randomUUID().toString(),otherSlot);
    }
    if(Arrays.asList(args).contains("--seed-calendar-audit")) {
      kr.gcare.service.CalendarSlotService slots=context.getBean(kr.gcare.service.CalendarSlotService.class);
      String id=jdbc.queryForList("select slot_id from gcare_calendar_slot where member_id=? and kind='BLOCKED' order by start_at",String.class,"browser-fixture-caregiver").get(0);
      Map<String,Object> source=slots.adminDetail(admin,id);
      for(int revision=0;revision<21;revision++) {
        kr.gcare.service.AdminCalendarCorrectionInput input=new kr.gcare.service.AdminCalendarCorrectionInput();
        input.startAt=((Number)source.get("startAt")).longValue()+revision+1;input.endAt=((Number)source.get("endAt")).longValue();input.expectedRevision=(long)revision;input.changeReason="합성 정정 <literal> "+revision;
        slots.adminCorrect(admin,id,input);
      }
    }
    if(Arrays.asList(args).contains("--seed-calendar-volume")) {
      long first=java.time.LocalDate.now().withDayOfMonth(1).atTime(10,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
      List<Object[]> sources=new ArrayList<>(),histories=new ArrayList<>();Timestamp occurred=new Timestamp(System.currentTimeMillis());
      for(int index=0;index<5001;index++){
        String id=UUID.randomUUID().toString();sources.add(new Object[]{id,"browser-fixture-caregiver","AVAILABLE",first,first+3600000,0L,occurred});
        histories.add(new Object[]{UUID.randomUUID().toString(),id,0L,"AVAILABLE",first,first+3600000,"STORED","CREATED",occurred});
      }
      jdbc.batchUpdate("insert into gcare_calendar_slot (slot_id,member_id,kind,start_at,end_at,revision,updated_at) values(?,?,?,?,?,?,?)",sources);
      jdbc.batchUpdate("insert into gcare_calendar_history (snapshot_id,slot_id,source_revision,kind,start_at,end_at,status,action,occurred_at) values(?,?,?,?,?,?,?,?,?)",histories);
    }
    if(Arrays.asList(args).contains("--seed-calendar-boundaries")) {
      kr.gcare.service.CalendarSlotService slots=context.getBean(kr.gcare.service.CalendarSlotService.class);
      java.time.LocalDate month=java.time.LocalDate.now().withDayOfMonth(1);
      long first=month.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
      long next=month.plusMonths(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
      for(long[] interval:new long[][]{{first-1000,first},{next,next+1000}}){
        kr.gcare.service.CalendarSlotInput input=new kr.gcare.service.CalendarSlotInput();input.kind="BLOCKED";input.startAt=interval[0];input.endAt=interval[1];input.expectedRevision=-1L;input.reason="월 경계 밖 합성 일정";
        slots.save(caregiver,UUID.randomUUID().toString(),input);
      }
    }
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.setExecutor(Executors.newSingleThreadExecutor());
    server.createContext("/", exchange -> {
      try {
        String path = exchange.getRequestURI().getPath();
        String logical = path.startsWith("/gcare") ? path.substring(6) : path;
        Authentication actor = logical.startsWith("/admin") || logical.startsWith("/api/admin") ? admin
            : logical.startsWith("/caregiver") || logical.startsWith("/api/caregiver") ? caregiver : user;
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(HttpMethod.valueOf(exchange.getRequestMethod()), exchange.getRequestURI())
            .session(session).with(authentication(actor));
        if (path.startsWith("/gcare/")) request.contextPath("/gcare").servletPath(logical);
        exchange.getRequestHeaders().forEach((key,values) -> { if (!key.equalsIgnoreCase("Host")) request.header(key,values.toArray()); });
        java.io.ByteArrayOutputStream input = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096]; int read;
        while ((read = exchange.getRequestBody().read(buffer)) != -1) input.write(buffer,0,read);
        request.content(input.toByteArray());
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        byte[] body = response.getContentAsByteArray();
        for (String name : response.getHeaderNames()) {
          if (!name.equalsIgnoreCase("Content-Length")) for (String value : response.getHeaders(name)) exchange.getResponseHeaders().add(name,value);
        }
        boolean empty = response.getStatus()==204 || exchange.getRequestMethod().equals("HEAD");
        exchange.sendResponseHeaders(response.getStatus(), empty ? -1 : body.length);
        if (!empty) exchange.getResponseBody().write(body);
        System.out.println(exchange.getRequestMethod()+" "+logical+" "+response.getStatus());
      } catch (Exception failure) {
        byte[] body = "fixture request failed".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(500,body.length);exchange.getResponseBody().write(body);
        System.out.println("FIXTURE_ERROR="+failure.getClass().getSimpleName());
      } finally { exchange.close(); }
    });
    Runtime.getRuntime().addShutdownHook(new Thread(() -> { server.stop(0);context.close(); }));
    server.start();
    System.out.println("FIXTURE_URL=http://127.0.0.1:"+server.getAddress().getPort()+"/gcare/user/children");
  }
}
