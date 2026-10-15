package kr.gcare.web;

import java.io.IOException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.MemberAuthenticationProvider;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.service.DemoLoginService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Demo build one-click login; responds 404 unless the role has a configured, enabled demo account. */
@Controller
public class DemoLoginController {
    private final ObjectProvider<DemoLoginService> demoLogins;

    @Autowired public DemoLoginController(ObjectProvider<DemoLoginService> demoLogins) { this.demoLogins = demoLogins; }

    @PostMapping("/demo-login")
    public String login(@RequestParam(name = "role", required = false) String role,
                        HttpServletRequest request, HttpServletResponse response) throws IOException {
        DemoLoginService demo = demoLogins.getIfAvailable();
        MemberPrincipal principal = demo == null ? null : demo.login(role);
        if (principal == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return null;
        }
        if (request.getSession(false) != null) request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(MemberAuthenticationProvider.authenticated(principal));
        SecurityContextHolder.setContext(context);
        request.getSession(true).setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return "redirect:/account";
    }
}
