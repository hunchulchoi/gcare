package kr.gcare.web;

import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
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
public class AdminMatchRequestPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("match-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    @Test public void adminGetsKrdsLiveTableWithDetailAndCancelPanelWithSupportedFilters()throws Exception {
        mvc.perform(get("/admin/match-requests").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("admin-match-requests"))
            .andExpect(content().string(containsString("<section data-admin-match-requests")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/match-requests\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("name=\"status\""))).andExpect(content().string(containsString("name=\"fromAt\"")))
            .andExpect(content().string(containsString("name=\"toAt\""))).andExpect(content().string(containsString("name=\"sort\"")))
            .andExpect(content().string(containsString("data-match-detail"))).andExpect(content().string(containsString("data-match-cancel")))
            .andExpect(content().string(not(containsString("name=\"name\"")))).andExpect(content().string(not(containsString("name=\"displayName\""))))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("addressDetail")))).andExpect(content().string(not(containsString("childPayload"))))
            .andExpect(content().string(not(containsString("method:'POST'"))));
    }
    @Test public void pageRejectsAnonymousOtherRolesAndForgedAdmin()throws Exception {
        mvc.perform(get("/admin/match-requests")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin/match-requests").header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get("/admin/match-requests").with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/match-requests").with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
    }
    @Test public void menuAndSitemapLinkToHistory()throws Exception {
        for(String path:new String[]{"/admin","/sitemap"})
            mvc.perform(get(path).with(authentication(admin))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/admin/match-requests\"")));
    }
    @Test public void missingPersistenceServiceReturnsUnavailable()throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new AdminMatchRequestPageController(new kr.gcare.security.AccessPolicy()))
            .setViewResolvers(views).build().perform(get("/admin/match-requests").principal(admin))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(model().attributeExists("unavailableMessage"));
    }

}
