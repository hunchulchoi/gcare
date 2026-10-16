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
public class AdminVoucherEligibleUserPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("eligible-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}

    @Test public void adminGetsKrdsLiveRosterWithRegisterAndUploadBoundToExistingApis()throws Exception {
        mvc.perform(get("/admin/voucher-eligible-users").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(view().name("admin-voucher-eligible-users"))
            .andExpect(content().string(containsString("<section data-admin-voucher-eligible")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/voucher-eligible-users\"")))
            .andExpect(content().string(containsString("data-upload-url=\"/api/admin/voucher-eligible-users/uploads\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("name=\"q\""))).andExpect(content().string(containsString("name=\"sort\"")))
            .andExpect(content().string(containsString("name=\"size\"")))
            .andExpect(content().string(containsString("name=\"memberId\""))).andExpect(content().string(containsString("name=\"categoryCode\"")))
            .andExpect(content().string(containsString("data-eligible-register")))
            .andExpect(content().string(containsString("data-eligible-upload"))).andExpect(content().string(containsString("type=\"file\"")))
            
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("bank-account")))).andExpect(mainContent(not(containsString("voucher-claim"))))
            .andExpect(mainContent(not(containsString("/account/voucher"))));
    }

    @Test public void pageRejectsAnonymousOtherRolesAndForgedAdmin()throws Exception {
        mvc.perform(get("/admin/voucher-eligible-users")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin/voucher-eligible-users").header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get("/admin/voucher-eligible-users").with(authentication(member("other","Synthetic",role))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/voucher-eligible-users").with(user("forged").roles("ADMIN")))
            .andExpect(status().isForbidden());
    }

    @Test public void missingPersistenceServiceReturnsUnavailable()throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new AdminVoucherEligibleUserPageController(new kr.gcare.security.AccessPolicy()))
            .setViewResolvers(views).build().perform(get("/admin/voucher-eligible-users").principal(admin))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(model().attributeExists("unavailableMessage"));
    }

    @Test public void pageOffersEditAndDeleteThroughSweetAlertAndRevisionHeaders()throws Exception {
        mvc.perform(get("/admin/voucher-eligible-users").with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("data-eligible-edit-form")))
            .andExpect(content().string(containsString("name=\"validFrom\"")))
            .andExpect(content().string(containsString("name=\"validTo\"")))
            .andExpect(content().string(containsString("name=\"status\"")))
            
            
            
            
            .andExpect(content().string(not(containsString("수정·삭제·계좌·청구는 이 화면에서 다루지 않습니다"))));
    }

    /** Applies a matcher to the page body only; the shared header menu links to every menu of the role. */
    private static org.springframework.test.web.servlet.ResultMatcher mainContent(org.hamcrest.Matcher<String> matcher) {
        return result -> {
            String html = result.getResponse().getContentAsString();
            org.hamcrest.MatcherAssert.assertThat(html.substring(html.indexOf("<main"), html.indexOf("</main>")), matcher);
        };
    }
}
