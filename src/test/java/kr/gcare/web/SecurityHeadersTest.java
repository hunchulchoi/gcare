package kr.gcare.web;

import javax.servlet.SessionCookieConfig;
import javax.servlet.http.HttpSessionEvent;
import kr.gcare.config.ApplicationInitializer;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** ICARE-53: transport and browser hardening headers plus session cookie/timeout configuration. */
@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class SecurityHeadersTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;

    @Before public void setUp() { mvc = webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test public void httpsResponsesCarryHstsWithoutSubdomainsOrPreload() throws Exception {
        mvc.perform(get("/login").secure(true))
            .andExpect(header().string("Strict-Transport-Security", "max-age=31536000"));
    }

    @Test public void plainHttpResponsesCarryNoHsts() throws Exception {
        mvc.perform(get("/login")).andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test public void pageResponsesCarryContentSecurityPolicyAndFramingDefaults() throws Exception {
        mvc.perform(get("/login"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Content-Security-Policy", allOf(
                containsString("default-src 'self'"), containsString("object-src 'none'"),
                containsString("base-uri 'self'"), containsString("form-action 'self'"),
                containsString("frame-ancestors 'none'"), containsString("connect-src 'self'"),
                containsString("script-src 'self' 'unsafe-eval' https://cdn.jsdelivr.net;"),
                not(containsString("script-src 'self' 'unsafe-inline'")),
                containsString("style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net"),
                containsString("font-src 'self' https://cdn.jsdelivr.net"),
                // KRDS component CSS loads its icons (select arrows, checkboxes) from the pinned CDN.
                containsString("img-src 'self' data: blob: https://cdn.jsdelivr.net;"))));
    }

    private static final class RecordingCookieConfig implements SessionCookieConfig {
        boolean httpOnly, secure;
        public void setName(String name) {} public String getName() { return null; }
        public void setDomain(String d) {} public String getDomain() { return null; }
        public void setPath(String p) {} public String getPath() { return null; }
        public void setComment(String c) {} public String getComment() { return null; }
        public void setHttpOnly(boolean v) { httpOnly = v; } public boolean isHttpOnly() { return httpOnly; }
        public void setSecure(boolean v) { secure = v; } public boolean isSecure() { return secure; }
        public void setMaxAge(int m) {} public int getMaxAge() { return -1; }
    }

    @Test public void sessionCookieIsHttpOnlyAndSecureByDefault() {
        RecordingCookieConfig cookie = new RecordingCookieConfig();
        ApplicationInitializer.hardenSessionCookie(cookie, true);
        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.isSecure());
    }

    @Test public void secureFlagCanBeDisabledForPlainHttpDevelopmentButHttpOnlyStays() {
        RecordingCookieConfig cookie = new RecordingCookieConfig();
        ApplicationInitializer.hardenSessionCookie(cookie, false);
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.isSecure());
    }

    @Test public void newSessionsGetExplicitThirtyMinuteTimeout() {
        MockHttpSession session = new MockHttpSession();
        new ApplicationInitializer.SessionTimeoutListener().sessionCreated(new HttpSessionEvent(session));
        assertEquals(1800, session.getMaxInactiveInterval());
    }
}
