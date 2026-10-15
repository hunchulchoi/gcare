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
public class AdminMemberDirectoryPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("directory-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    private final String[] paths={"/admin/caregivers","/admin/care-users"};
    @Test public void bothPagesProvideReadOnlyKrdsLiveSearchAndSourceLimits()throws Exception {
        for(String path:paths)mvc.perform(get(path).with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("admin-member-directory"))
            .andExpect(content().string(containsString("<section data-admin-directory")))
            .andExpect(content().string(containsString("data-api-url=\"/api"+path+"\"")))
            .andExpect(content().string(containsString("TableCore"))).andExpect(content().string(containsString("registerPageModules")))
            .andExpect(content().string(containsString("name=\"q\""))).andExpect(content().string(containsString("name=\"sort\"")))
            .andExpect(content().string(containsString("nameSearchAvailable"))).andExpect(content().string(containsString("이름 검색은 지원하지 않습니다")))
            .andExpect(content().string(not(containsString("name=\"name\"")))).andExpect(content().string(not(containsString("name=\"displayName\""))))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("addressDetail")))).andExpect(content().string(not(containsString("childPayload"))))
            .andExpect(content().string(not(containsString("method:'POST'"))));
        mvc.perform(get(paths[0]).with(authentication(admin))).andExpect(content().string(containsString("승인·활동 인력 명부가 아닙니다")));
        mvc.perform(get(paths[1]).with(authentication(admin))).andExpect(content().string(containsString("아이정보만 등록한 회원은 포함되지 않습니다")));
    }
    @Test public void bothPagesRejectOtherRolesAnonymousAndForgedAdmin()throws Exception {
        for(String path:paths) {
            mvc.perform(get(path)).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
            mvc.perform(get(path).header("HX-Request","true")).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
                mvc.perform(get(path).with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        }
    }
    @Test public void adminMenuAndSitemapLinkToBothDirectories()throws Exception {
        for(String path:new String[]{"/admin","/sitemap"})mvc.perform(get(path).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/admin/caregivers\"")))
            .andExpect(content().string(containsString("href=\"/admin/care-users\"")));
    }
    @Test public void missingPersistenceServiceReturnsUnavailableForBothPages()throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        MockMvc unavailable=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new AdminMemberDirectoryPageController(new kr.gcare.security.AccessPolicy()))
            .setViewResolvers(views).build();
        for(String path:paths)unavailable.perform(get(path).principal(admin)).andExpect(status().isServiceUnavailable())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(model().attributeExists("unavailableMessage"));
    }

}
