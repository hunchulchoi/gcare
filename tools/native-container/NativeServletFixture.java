package kr.gcare.support;

import java.nio.file.*;
import java.sql.Timestamp;
import java.util.*;
import javax.servlet.*;
import javax.servlet.http.*;
import javax.sql.DataSource;
import org.apache.catalina.*;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextPersistenceFilter;
import org.springframework.web.filter.*;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.service.*;
import kr.gcare.persistence.consent.ConsentState;

/** Isolated native container fixture. Never included in product WAR; no operating SSO/DB. */
public class NativeServletFixture {
 @Configuration @EnableWebSecurity
 public static class FixtureSecurity extends SecurityConfig {
  @Override protected void configure(HttpSecurity http)throws Exception {
   super.configure(http);
   http.addFilterAfter(new OncePerRequestFilter(){
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws java.io.IOException,ServletException{
     SecurityContextHolder.getContext().setAuthentication(TestMembers.member("native-fixture-caregiver","합성 검증 돌보미",MemberRole.CAREGIVER));chain.doFilter(request,response);
    }
   },SecurityContextPersistenceFilter.class);
  }
 }
 public static void main(String[] args)throws Exception {
  Path base=Files.createTempDirectory("gcare-native-container-");Tomcat tomcat=new Tomcat();tomcat.setBaseDir(base.toString());tomcat.setPort(0);
  tomcat.getConnector().setProperty("address","127.0.0.1");
  Context container=tomcat.addContext("/gcare",Paths.get("src/main/webapp").toAbsolutePath().toString());container.setParentClassLoader(NativeServletFixture.class.getClassLoader());
  container.addMimeMapping("js","application/javascript");container.addMimeMapping("css","text/css");
  AnnotationConfigWebApplicationContext application=new AnnotationConfigWebApplicationContext();application.setServletContext(container.getServletContext());application.getEnvironment().setActiveProfiles("persistence");
  Map<String,Object> policy=new HashMap<>();policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","native-synthetic-v1");
  policy.put("gcare.credential.storage-mode","JPA_BLOB");policy.put("gcare.credential.document-types","QUALIFICATION,CAREER,CRIMINAL");
  policy.put("gcare.credential.allowed-formats","PDF");policy.put("gcare.credential.max-bytes","4096");policy.put("gcare.consent.credential-item-code","terms");policy.put("gcare.credential.deletion-mode","ARCHIVE");
  if(Arrays.asList(args).contains("--enable-image-credentials")){
   policy.put("gcare.credential.allowed-formats","PDF,PNG,JPEG");policy.put("gcare.credential.image-max-pixels","4");
   Files.write(base.resolve("synthetic.png"),TestImages.bytes("png",2,2));
   Files.write(base.resolve("synthetic.jpg"),TestImages.bytes("jpeg",2,2));
   Files.write(base.resolve("too-many-pixels.png"),TestImages.bytes("png",3,2));
  }
  application.getEnvironment().getPropertySources().addFirst(new MapPropertySource("native-synthetic-policy",policy));application.register(PersistenceTestConfig.class,FixtureSecurity.class,WebConfig.class);application.refresh();
  JdbcTemplate jdbc=new JdbcTemplate(application.getBean(DataSource.class));jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)","terms",1,"합성 문안","운영 문안 아님",true,"CAREGIVER",true,new Timestamp(0));
  org.springframework.security.core.Authentication actor=TestMembers.member("native-fixture-caregiver","합성 검증 돌보미",MemberRole.CAREGIVER);
  application.getBean(ConsentService.class).changeOwn(actor,"terms",1,ConsentState.AGREED,-1L);
  CaregiverProfileInput profile=new CaregiverProfileInput();profile.expectedRevision=-1L;profile.selfIntroduction="합성 작성본";application.getBean(CaregiverProfileService.class).replace(actor,profile);
  Wrapper servlet=Tomcat.addServlet(container,"dispatcher",new DispatcherServlet(application));servlet.setLoadOnStartup(1);servlet.setMultipartConfigElement(ApplicationInitializer.multipartConfig());container.addServletMappingDecoded("/","dispatcher");
  filter(container,"encoding",new CharacterEncodingFilter("UTF-8",true));filter(container,"security",new DelegatingFilterProxy("springSecurityFilterChain",application));
  Runtime.getRuntime().addShutdownHook(new Thread(()->{try{tomcat.stop();tomcat.destroy();}catch(Exception ignored){ }application.close();}));
  tomcat.start();System.out.println("NATIVE_BASE="+base);System.out.println("NATIVE_URL=http://127.0.0.1:"+tomcat.getConnector().getLocalPort()+"/gcare/caregiver/credentials");tomcat.getServer().await();
 }
 private static void filter(Context container,String name,Filter filter){FilterDef definition=new FilterDef();definition.setFilterName(name);definition.setFilter(filter);container.addFilterDef(definition);FilterMap mapping=new FilterMap();mapping.setFilterName(name);mapping.addURLPattern("/*");mapping.setDispatcher("REQUEST");container.addFilterMap(mapping);}
}
