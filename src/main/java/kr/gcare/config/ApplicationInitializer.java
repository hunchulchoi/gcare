package kr.gcare.config;

import javax.servlet.Filter;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.servlet.support.AbstractAnnotationConfigDispatcherServletInitializer;

public class ApplicationInitializer extends AbstractAnnotationConfigDispatcherServletInitializer {
    /** ICARE-53 development assumption (30 minutes of inactivity), pending agreement with the agency. */
    public static final int SESSION_TIMEOUT_SECONDS = 30 * 60;
    /** Set -Dgcare.session.cookie-secure=false only for plain-HTTP local development. */
    public static final String COOKIE_SECURE_PROPERTY = "gcare.session.cookie-secure";

    // Servlet 3.1 has no session-timeout API, so a listener applies the explicit value to every new session.
    public static class SessionTimeoutListener implements javax.servlet.http.HttpSessionListener {
        @Override public void sessionCreated(javax.servlet.http.HttpSessionEvent event) {
            event.getSession().setMaxInactiveInterval(SESSION_TIMEOUT_SECONDS);
        }
        @Override public void sessionDestroyed(javax.servlet.http.HttpSessionEvent event) {}
    }

    public static void hardenSessionCookie(javax.servlet.SessionCookieConfig cookie, boolean secure) {
        cookie.setHttpOnly(true);
        cookie.setSecure(secure);
    }

    @Override public void onStartup(javax.servlet.ServletContext servletContext) throws javax.servlet.ServletException {
        hardenSessionCookie(servletContext.getSessionCookieConfig(),
            !"false".equalsIgnoreCase(System.getProperty(COOKIE_SECURE_PROPERTY)));
        servletContext.addListener(new SessionTimeoutListener());
        super.onStartup(servletContext);
    }
    @Override protected void customizeRegistration(javax.servlet.ServletRegistration.Dynamic registration) {
        registration.setMultipartConfig(multipartConfig());
    }
    public static javax.servlet.MultipartConfigElement multipartConfig() {
        int cap=kr.gcare.security.SensitiveFieldCipher.MAX_BINARY_BYTES;
        return new javax.servlet.MultipartConfigElement("",cap,cap+1024*1024,cap);
    }
    @Override protected Class<?>[] getRootConfigClasses() {
        return new Class<?>[] {SecurityConfig.class, PersistenceConfig.class};
    }

    @Override protected Class<?>[] getServletConfigClasses() {
        return new Class<?>[] {WebConfig.class};
    }

    @Override protected String[] getServletMappings() {
        return new String[] {"/"};
    }

    @Override protected Filter[] getServletFilters() {
        // Force UTF-8 for request decoding only. Forcing the response encoding makes Tomcat append
        // ";charset=UTF-8" to binary downloads; text responses declare their own charset.
        return new Filter[] {new CharacterEncodingFilter("UTF-8", true, false)};
    }
}
