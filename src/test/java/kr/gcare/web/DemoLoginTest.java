package kr.gcare.web;

import java.sql.Timestamp;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.LocalPasswordHashTool;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.WebApplicationContext;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** Demo build: one-click login per role for configured demo accounts, off unless explicitly configured. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class DemoLoginTest {
    private static final String PROPERTY = "gcare.demo.login-accounts";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;

    @Before public void setUp() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_local_account_role");
        jdbc.update("delete from gcare_local_account");
        String hash = LocalPasswordHashTool.hash(("synthetic-" + System.nanoTime()).toCharArray());
        Timestamp now = new Timestamp(System.currentTimeMillis());
        Object[][] rows = {{"demo-admin", "member-demo-admin", "데모 관리자", true, "ADMIN"},
            {"demo-user", "member-demo-user", "데모 이용자", true, "USER"},
            {"demo-off", "member-demo-off", "데모 비활성", false, "CAREGIVER"}};
        for (Object[] row : rows) {
            jdbc.update("insert into gcare_local_account (login_id, member_id, display_name, password_hash, enabled, created_at, updated_at) values (?,?,?,?,?,?,?)",
                row[0], row[1], row[2], hash, row[3], now, now);
            jdbc.update("insert into gcare_local_account_role (login_id, member_role) values (?,?)", row[0], row[4]);
        }
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @After public void clear() { System.clearProperty(PROPERTY); }

    @Test public void disabledByDefault() throws Exception {
        mvc.perform(get("/login")).andExpect(content().string(not(containsString("demo-login"))));
        mvc.perform(post("/demo-login").param("role", "ADMIN").with(csrf()))
            .andExpect(status().isNotFound()).andExpect(unauthenticated());
    }

    @Test public void loginPageShowsOneButtonPerConfiguredRoleWithoutSecrets() throws Exception {
        System.setProperty(PROPERTY, "ADMIN=demo-admin,USER=demo-user");
        mvc.perform(get("/login")).andExpect(status().isOk())
            .andExpect(content().string(containsString("action=\"/demo-login\"")))
            .andExpect(content().string(containsString("value=\"ADMIN\"")))
            .andExpect(content().string(containsString("value=\"USER\"")))
            .andExpect(content().string(not(containsString("value=\"CAREGIVER\""))))
            .andExpect(content().string(containsString("데모")))
            .andExpect(content().string(not(containsString("demo-admin"))));
    }

    @Test public void demoLoginAuthenticatesTheConfiguredAccountAndRotatesSession() throws Exception {
        System.setProperty(PROPERTY, "ADMIN=demo-admin,USER=demo-user");
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();
        MvcResult result = mvc.perform(post("/demo-login").param("role", "ADMIN").session(session).with(csrf()))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/account"))
            .andExpect(authenticated().withRoles("ADMIN")).andReturn();
        assertNotEquals(before, result.getRequest().getSession().getId());
        SecurityContext stored = (SecurityContext) result.getRequest().getSession()
            .getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertEquals("member-demo-admin", ((MemberPrincipal) stored.getAuthentication().getPrincipal()).getMemberId());
        mvc.perform(get("/admin/statistics").session((MockHttpSession) result.getRequest().getSession())).andExpect(status().isOk());
    }

    @Test public void unconfiguredRoleDisabledAccountOrRoleMismatchIsRejected() throws Exception {
        System.setProperty(PROPERTY, "ADMIN=demo-user,CAREGIVER=demo-off");
        for (String role : new String[] {"ADMIN", "CAREGIVER", "USER", "ROOT", ""}) {
            mvc.perform(post("/demo-login").param("role", role).with(csrf()))
                .andExpect(status().isNotFound()).andExpect(unauthenticated());
        }
    }

    @Test public void demoLoginRequiresCsrf() throws Exception {
        System.setProperty(PROPERTY, "ADMIN=demo-admin");
        mvc.perform(post("/demo-login").param("role", "ADMIN")).andExpect(status().isForbidden()).andExpect(unauthenticated());
    }
}
