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
public class CaregiverSearchPageTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;
    private final Authentication user=member("search-page-owner","Synthetic",MemberRole.USER);
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);clear();
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @After public void cleanup(){if(jdbc!=null)clear();}
    private void clear(){jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");}
    @Test public void userGetsKrdsLiveTableWithContextPathUrlsAndSafeDialogs() throws Exception {
        mvc.perform(get("/gcare/user/caregivers").contextPath("/gcare").servletPath("/user/caregivers").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("caregiver-search"))
            .andExpect(content().string(containsString("<section data-caregiver-search")))
            .andExpect(content().string(containsString("data-api-url=\"/gcare/api/caregivers\"")))
            .andExpect(content().string(containsString("data-match-url=\"/gcare/api/match-requests\"")))
            .andExpect(content().string(containsString("data-demands-url=\"/gcare/api/care-demands\"")))
            .andExpect(content().string(containsString("csrf-token")))
            .andExpect(content().string(containsString("integrity=")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("data-caregiver-cards")))
            .andExpect(content().string(not(containsString("hx-confirm"))))
            .andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm("))))
            .andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("addressDetail"))));
    }
    @Test public void onlyUsersMayOpenThePage() throws Exception {
        mvc.perform(get("/user/caregivers").with(authentication(member("search-page-cg","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(get("/user/caregivers")).andExpect(status().is3xxRedirection());
    }
    @Test public void missingRequiredConsentShowsUnavailableMessageWithoutTable() throws Exception {
        Authentication other=member("search-page-noconsent","Synthetic",MemberRole.USER);
        mvc.perform(get("/user/caregivers").with(authentication(other))).andExpect(status().isForbidden())
            .andExpect(content().string(not(containsString("<section data-caregiver-search"))));
    }
}
