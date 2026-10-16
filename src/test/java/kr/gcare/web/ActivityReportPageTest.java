package kr.gcare.web;

import java.sql.Timestamp;
import javax.sql.DataSource;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class ActivityReportPageTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;
    private final Authentication caregiver=member("activity-page-owner","Synthetic",MemberRole.CAREGIVER);
    @Before public void setup(){
        JdbcTemplate jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(caregiver,"terms",1,ConsentState.AGREED,-1L);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @Test public void caregiverGetsOwnTableAndActivityFormWithGetCsrf()throws Exception {
        mvc.perform(get("/caregiver/activity-reports").with(authentication(caregiver)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("activity-reports"))
            .andExpect(content().string(containsString("<section data-activity-reports")))
            .andExpect(content().string(containsString("data-list-url=\"/api/caregiver/match-requests\"")))
            .andExpect(content().string(containsString("data-report-base-url=\"/api/caregiver/match-requests\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("/activity-report")))
            
            .andExpect(content().string(containsString("name=\"activityFlag\""))).andExpect(content().string(containsString("name=\"inactiveReasonCode\"")))
            .andExpect(content().string(containsString("기록용이며 귀책·제재를 판정하지 않습니다")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("addressDetail")))).andExpect(content().string(not(containsString("childPayload"))))
            .andExpect(content().string(not(containsString("name=\"activitySummary\""))));
    }
    @Test public void reportFormLivesInAKrdsModalInsteadOfBelowTheTable()throws Exception {
        mvc.perform(get("/caregiver/activity-reports").with(authentication(caregiver)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<section data-report-modal class=\"krds-modal record-modal\" role=\"dialog\" aria-modal=\"true\" aria-labelledby=\"report-modal-title\"")))
            .andExpect(content().string(containsString("data-report-modal-title")))
            .andExpect(content().string(containsString("data-report-cancel"))).andExpect(content().string(containsString("data-report-edit")))
            .andExpect(content().string(containsString("form=\"report-form\""))).andExpect(content().string(containsString("ico-popup-close")))
            .andExpect(content().string(containsString("data-report-feedback")))
            .andExpect(content().string(not(containsString("data-report-reload")))).andExpect(content().string(not(containsString("선택한 신청의 활동실적"))))
            .andExpect(content().string(not(containsString(" style=\""))));
    }
    @Test public void pageRejectsAnonymousOtherRolesAndForgedCaregiver()throws Exception {
        String path="/caregiver/activity-reports";
        mvc.perform(get(path)).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get(path).header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.ADMIN})
            mvc.perform(get(path).with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("forged").roles("CAREGIVER"))).andExpect(status().isForbidden());
    }
    @Test public void missingRequiredConsentDoesNotRenderWorkingTableOrForm()throws Exception {
        consents.changeOwn(caregiver,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/caregiver/activity-reports").with(authentication(caregiver))).andExpect(status().isForbidden())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(not(containsString("<section data-activity-reports"))));
    }
    @Test public void caregiverMenuAndSitemapLinkToActivityReports()throws Exception {
        for(String path:new String[]{"/caregiver","/sitemap"})mvc.perform(get(path).with(authentication(caregiver))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/caregiver/activity-reports\"")));
    }
    @Test public void missingPersistenceServicesReturnUnavailable()throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new ActivityReportPageController(new kr.gcare.security.AccessPolicy()))
            .setViewResolvers(views).build().perform(get("/caregiver/activity-reports").principal(caregiver))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(model().attributeExists("unavailableMessage"));
    }

}
