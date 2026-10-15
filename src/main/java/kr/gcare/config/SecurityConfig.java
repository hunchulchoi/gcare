package kr.gcare.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import kr.gcare.security.AccessPolicy;
import javax.servlet.http.HttpServletRequest;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import kr.gcare.security.MemberAuthenticationProvider;
import kr.gcare.security.MemberAuthenticator;

@Configuration
@EnableWebSecurity
public class SecurityConfig extends WebSecurityConfigurerAdapter {
    @Bean public AccessPolicy accessPolicy() { return new AccessPolicy(); }

    private boolean isApi(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    // Local ID/password today; a platform SSO adapter implements the same MemberAuthenticator boundary later.
    @Autowired private ObjectProvider<MemberAuthenticator> memberAuthenticators;

    @Override
    protected void configure(AuthenticationManagerBuilder auth) {
        auth.authenticationProvider(new MemberAuthenticationProvider(memberAuthenticators::getIfAvailable));
    }

    private void configureLogin(HttpSecurity http) throws Exception {
        http.formLogin().loginPage("/login").usernameParameter("loginId").passwordParameter("password")
            .defaultSuccessUrl("/account").failureUrl("/login?error");
        http.sessionManagement().sessionFixation().changeSessionId();
        // Only full-page GET navigations are replayed after login; API and htmx requests are not.
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setRequestMatcher(new AndRequestMatcher(
            new AntPathRequestMatcher("/**", "GET"),
            new NegatedRequestMatcher(new AntPathRequestMatcher("/api/**")),
            new NegatedRequestMatcher(new RequestHeaderRequestMatcher("HX-Request"))));
        http.requestCache().requestCache(requestCache);
    }

    // ICARE-53/55: script-src has no 'unsafe-inline' (page scripts are external modules under /assets);
    // style 'unsafe-inline' covers htmx indicator styles, 'unsafe-eval' covers the standard Alpine.js build. See docs/access-control.md for the trade-off.
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; "
        + "script-src 'self' 'unsafe-eval' https://cdn.jsdelivr.net; "
        + "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net; "
        + "font-src 'self' https://cdn.jsdelivr.net; img-src 'self' data: blob: https://cdn.jsdelivr.net; connect-src 'self'; "
        + "object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

    private void configureHeaders(HttpSecurity http) throws Exception {
        http.headers().addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "no-referrer"))
            .contentSecurityPolicy(CONTENT_SECURITY_POLICY).and()
            .httpStrictTransportSecurity().maxAgeInSeconds(31536000).includeSubDomains(false);
    }

    @Override
    protected void configure(HttpSecurity http) throws Exception {
        configureHeaders(http);
        configureLogin(http);
        http.authorizeRequests()
            .antMatchers("/", "/login", "/assets/**").permitAll()
            .antMatchers(HttpMethod.POST, "/demo-login").permitAll()
            .antMatchers("/admin/**", "/api/admin/**", "/files/admin/**")
                .access("@accessPolicy.hasRole(authentication, 'ADMIN')")
            .antMatchers("/user/**", "/api/user/**", "/files/user/**")
                .access("@accessPolicy.hasRole(authentication, 'USER')")
            .antMatchers("/api/care-demands/**")
                .access("@accessPolicy.hasRole(authentication, 'USER')")
            .antMatchers("/api/children/**")
                .access("@accessPolicy.hasRole(authentication, 'USER')")
            .antMatchers("/api/match-requests/**")
                .access("@accessPolicy.hasRole(authentication, 'USER')")
            .antMatchers("/caregiver/**", "/api/caregiver/**", "/files/caregiver/**")
                .access("@accessPolicy.hasRole(authentication, 'CAREGIVER')")
            .anyRequest().access("@accessPolicy.isMember(authentication)")
            .and().exceptionHandling()
            .authenticationEntryPoint((request, response, failure) -> {
                String loginUrl = request.getContextPath() + "/login";
                if ("true".equalsIgnoreCase(request.getHeader("HX-Request"))) {
                    response.setStatus(401);
                    response.setHeader("HX-Redirect", loginUrl);
                } else if (isApi(request)) {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":\"AUTHENTICATION_REQUIRED\"}");
                } else {
                    response.sendRedirect(loginUrl);
                }
            })
            .accessDeniedHandler((request, response, failure) -> {
                response.setStatus(403);
                if (isApi(request)) {
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":\"ACCESS_DENIED\"}");
                } else {
                    response.setContentType("text/plain;charset=UTF-8");
                    response.getWriter().write("요청에 대한 접근 권한이 없습니다.");
                }
            })
            .and().logout()
            .logoutRequestMatcher(new OrRequestMatcher(
                new AntPathRequestMatcher("/logout", "POST"),
                new AntPathRequestMatcher("/api/session", "DELETE")))
            .logoutSuccessHandler((request, response, authentication) -> {
                if (isApi(request)) {
                    response.setStatus(204);
                    if ("true".equalsIgnoreCase(request.getHeader("HX-Request"))) {
                        response.setHeader("HX-Redirect", request.getContextPath() + "/");
                    }
                } else {
                    response.sendRedirect(request.getContextPath() + "/");
                }
            })
            .invalidateHttpSession(true).deleteCookies("JSESSIONID");
    }
}
