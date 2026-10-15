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
public class AdminActivityReviewPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("ar-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    @Test public void adminGetsReadOnlyKrdsTableWithQuickFiltersAndDisabledPromptNotice()throws Exception {
        mvc.perform(get("/admin/activity-reviews").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("admin-activity-reviews"))
            .andExpect(content().string(containsString("data-admin-activity-reviews")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/activity-reviews\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3/build/umd/index.production.js")))
            .andExpect(content().string(containsString("name=\"activityReport\""))).andExpect(content().string(containsString("name=\"review\"")))
            .andExpect(content().string(containsString("name=\"q\""))).andExpect(content().string(containsString("name=\"careEndFrom\"")))
            .andExpect(content().string(containsString("data-quick-filter=\"activityReport\""))).andExpect(content().string(containsString("data-quick-filter=\"review\"")))
            .andExpect(content().string(containsString("독려 발송"))).andExpect(content().string(containsString("ICARE-42")))
            .andExpect(content().string(containsString("data-prompt-disabled")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("bootstrap")))).andExpect(content().string(not(containsString("name=\"name\""))))
            .andExpect(content().string(not(containsString("method:'POST'"))));
    }
    @Test public void pageRejectsAnonymousOtherRolesAndForgedAdmin()throws Exception {
        mvc.perform(get("/admin/activity-reviews")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin/activity-reviews").header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get("/admin/activity-reviews").with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/activity-reviews").with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
    }
    @Test public void menuAndSitemapLinkToPage()throws Exception {
        for(String path:new String[]{"/admin","/sitemap"})
            mvc.perform(get(path).with(authentication(admin))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/admin/activity-reviews\"")));
    }
}
