package kr.gcare.web;

import java.sql.Timestamp;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.LocalPasswordHashTool;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.support.PersistenceTestConfig;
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

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class LoginFlowTest {
    private static final String SECRET = "synthetic-login-" + System.nanoTime();
    private static final String GENERIC_FAILURE = "아이디 또는 비밀번호가 올바르지 않습니다.";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    private MockMvc mvc;

    @Before public void setUp() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_local_account_role");
        jdbc.update("delete from gcare_local_account");
        String hash = LocalPasswordHashTool.hash(SECRET.toCharArray());
        Timestamp now = new Timestamp(System.currentTimeMillis());
        for (Object[] row : new Object[][] {{"flow-user", "member-flow-1", "합성 이용자", true}, {"flow-off", "member-flow-2", "합성 비활성", false}}) {
            jdbc.update("insert into gcare_local_account (login_id, member_id, display_name, password_hash, enabled, created_at, updated_at) values (?,?,?,?,?,?,?)",
                row[0], row[1], row[2], hash, row[3], now, now);
            jdbc.update("insert into gcare_local_account_role (login_id, member_role) values (?,?)", row[0], "USER");
        }
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(String id, String password) {
        return post("/login").param("loginId", id).param("password", password).with(csrf());
    }

    @Test public void loginPageRendersAccessibleKrdsFormWithCsrf() throws Exception {
        mvc.perform(get("/login"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(content().string(containsString("method=\"post\"")))
            .andExpect(content().string(containsString("action=\"/login\"")))
            .andExpect(content().string(containsString("<label for=\"login-id\"")))
            .andExpect(content().string(containsString("<label for=\"login-password\"")))
            .andExpect(content().string(containsString("autocomplete=\"username\"")))
            .andExpect(content().string(containsString("autocomplete=\"current-password\"")))
            .andExpect(content().string(containsString("type=\"password\"")))
            .andExpect(content().string(containsString("name=\"_csrf\"")))
            .andExpect(content().string(containsString("krds-input")))
            .andExpect(content().string(containsString("SSO")))
            .andExpect(content().string(not(containsString(GENERIC_FAILURE))))
            .andExpect(content().string(not(containsString("통합 로그인 연계 준비 중"))))
            .andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("alert("))));
    }

    @Test public void validLoginAuthenticatesMemberAndRotatesSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();
        MvcResult result = mvc.perform(login("flow-user", SECRET).session(session))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/account"))
            .andExpect(authenticated().withRoles("USER")).andReturn();
        assertNotEquals("Session ID must change on login", before, result.getRequest().getSession().getId());
        SecurityContext stored = (SecurityContext) result.getRequest().getSession()
            .getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        MemberPrincipal principal = (MemberPrincipal) stored.getAuthentication().getPrincipal();
        assertEquals("member-flow-1", principal.getMemberId());
        assertNull(stored.getAuthentication().getCredentials());
    }

    @Test public void loginRequiresCsrf() throws Exception {
        mvc.perform(post("/login").param("loginId", "flow-user").param("password", SECRET))
            .andExpect(status().isForbidden()).andExpect(unauthenticated());
    }

    @Test public void wrongPasswordUnknownIdAndDisabledAccountShareGenericFailure() throws Exception {
        String[][] attempts = {{"flow-user", SECRET + "x"}, {"nobody", SECRET}, {"flow-off", SECRET}, {"", ""}};
        for (String[] attempt : attempts) {
            mvc.perform(login(attempt[0], attempt[1]))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login?error")).andExpect(unauthenticated());
        }
        mvc.perform(get("/login").param("error", ""))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString(GENERIC_FAILURE)))
            .andExpect(content().string(containsString("role=\"alert\"")))
            .andExpect(content().string(containsString("aria-describedby=\"login-error\"")))
            .andExpect(content().string(containsString("aria-invalid=\"true\"")))
            .andExpect(content().string(not(containsString("flow-off"))))
            .andExpect(content().string(not(containsString("Disabled"))));
    }

    @Test public void loginReturnsToOriginallyRequestedPage() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/sitemap").session(session)).andExpect(redirectedUrl("/login"));
        mvc.perform(login("flow-user", SECRET).session(session))
            .andExpect(status().isFound()).andExpect(redirectedUrl("http://localhost/sitemap"));
    }

    @Test public void apiAndHtmxRequestsAreNotReplayedAfterLogin() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/children").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/sitemap").header("HX-Request", "true").session(session))
            .andExpect(status().isUnauthorized()).andExpect(header().string("HX-Redirect", "/login"));
        mvc.perform(login("flow-user", SECRET).session(session)).andExpect(redirectedUrl("/account"));
    }

    @Test public void contextPathIsPreservedForLoginRedirects() throws Exception {
        mvc.perform(post("/gcare/login").contextPath("/gcare").servletPath("/login")
                .param("loginId", "flow-user").param("password", SECRET + "x").with(csrf()))
            .andExpect(redirectedUrl("/gcare/login?error"));
        mvc.perform(get("/gcare/login").contextPath("/gcare").servletPath("/login"))
            .andExpect(content().string(containsString("action=\"/gcare/login\"")));
    }

    @Test public void logoutInvalidatesAuthenticatedSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        MvcResult login = mvc.perform(login("flow-user", SECRET).session(session)).andReturn();
        MockHttpSession authenticatedSession = (MockHttpSession) login.getRequest().getSession();
        mvc.perform(get("/account").session(authenticatedSession)).andExpect(status().isOk());
        mvc.perform(post("/logout").session(authenticatedSession).with(csrf()))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/")).andExpect(unauthenticated());
        assertTrue(authenticatedSession.isInvalid());
        mvc.perform(get("/account")).andExpect(redirectedUrl("/login"));
    }
}
