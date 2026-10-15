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

/** ICARE-40: administrator voucher claim page. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class AdminVoucherClaimPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("vcp-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    @Test public void adminGetsKrdsTableWithFiltersDetailAndExport()throws Exception {
        mvc.perform(get("/admin/voucher-claims").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("admin-voucher-claims"))
            .andExpect(content().string(containsString("data-admin-voucher-claims")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/voucher-claims\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3/build/umd/index.production.js")))
            .andExpect(content().string(containsString("name=\"status\""))).andExpect(content().string(containsString("name=\"memberId\"")))
            .andExpect(content().string(containsString("name=\"categoryCode\""))).andExpect(content().string(containsString("name=\"q\"")))
            .andExpect(content().string(containsString("name=\"submittedFrom\""))).andExpect(content().string(containsString("data-export")))
            .andExpect(content().string(containsString("data-claim-detail")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("bootstrap"))));
    }
    @Test public void pageRejectsAnonymousAndOtherRoles()throws Exception {
        mvc.perform(get("/admin/voucher-claims")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get("/admin/voucher-claims").with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/voucher-claims").with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
    }
    @Test public void menuAndSitemapLinkToPage()throws Exception {
        for(String path:new String[]{"/admin","/sitemap"})
            mvc.perform(get(path).with(authentication(admin))).andExpect(status().isOk()).andExpect(content().string(containsString("href=\"/admin/voucher-claims\"")));
    }
}
