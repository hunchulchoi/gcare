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
public class AdminStatisticsPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final Authentication admin=member("stat-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){mvc=webAppContextSetup(context).apply(springSecurity()).build();}
    @Test public void adminSeesFiltersCardsDistributionTablesAndCsvLinkWithoutInlineScript()throws Exception {
        mvc.perform(get("/admin/statistics").with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(view().name("admin-statistics"))
            .andExpect(content().string(containsString("<section data-admin-statistics")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/statistics\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("name=\"from\""))).andExpect(content().string(containsString("name=\"to\"")))
            .andExpect(content().string(containsString("name=\"regionCode\""))).andExpect(content().string(containsString("name=\"careType\"")))
            .andExpect(content().string(containsString("data-statistics-csv")))
            .andExpect(content().string(containsString("data-statistics-table=\"region\""))).andExpect(content().string(containsString("data-statistics-table=\"careType\"")))
            .andExpect(content().string(containsString("data-statistics-table=\"timeBucket\"")))
            .andExpect(content().string(containsString("data-statistics-kpis")))
            .andExpect(content().string(containsString("data-statistics-chart=\"region\""))).andExpect(content().string(containsString("data-statistics-chart=\"careType\"")))
            .andExpect(content().string(containsString("data-statistics-chart=\"timeBucket\"")))
            .andExpect(content().string(containsString("신청일")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))));
    }
    @Test public void otherRolesAndAnonymousAreRejected()throws Exception {
        mvc.perform(get("/admin/statistics")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin/statistics").header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.CAREGIVER})
            mvc.perform(get("/admin/statistics").with(authentication(member("stat-page-user","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/statistics").with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
    }
}
