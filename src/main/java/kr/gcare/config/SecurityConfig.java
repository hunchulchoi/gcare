package kr.gcare.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import kr.gcare.security.AccessPolicy;
import javax.servlet.http.HttpServletRequest;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

@Configuration
@EnableWebSecurity
public class SecurityConfig extends WebSecurityConfigurerAdapter {
    @Bean public AccessPolicy accessPolicy() { return new AccessPolicy(); }

    private boolean isApi(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void configure(HttpSecurity http) throws Exception {
        http.headers().addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "no-referrer"));
        http.authorizeRequests()
            .antMatchers("/", "/login", "/assets/**").permitAll()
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
