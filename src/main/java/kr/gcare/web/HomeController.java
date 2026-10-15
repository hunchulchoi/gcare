package kr.gcare.web;

import kr.gcare.security.MemberAuthenticator;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.service.DemoLoginService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.beans.factory.annotation.Autowired;

@Controller
public class HomeController {
    private final NavigationCatalog navigation;
    private final ObjectProvider<MemberAuthenticator> authenticators;
    private final ObjectProvider<DemoLoginService> demoLogins;
    @Autowired public HomeController(NavigationCatalog navigation, ObjectProvider<MemberAuthenticator> authenticators,
                                     ObjectProvider<DemoLoginService> demoLogins) {
        this.navigation = navigation;
        this.authenticators = authenticators;
        this.demoLogins = demoLogins;
    }
    @GetMapping("/")
    public String home() {
        return "home";
    }

    @GetMapping("/sitemap")
    public String sitemap(Authentication authentication,Model model,HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        model.addAttribute("sections",navigation.sectionsFor(authentication));
        return "sitemap";
    }

    @GetMapping("/login")
    public String login(@RequestParam(name = "error", required = false) String error,
                        HttpServletResponse response, Model model) {
        boolean available = authenticators.getIfAvailable() != null;
        if (!available) response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        model.addAttribute("loginAvailable", available);
        model.addAttribute("loginFailed", error != null);
        DemoLoginService demo = demoLogins.getIfAvailable();
        model.addAttribute("demoRoles", demo == null ? java.util.Collections.emptySet() : demo.configuredAccounts().keySet());
        return "login";
    }

    @GetMapping("/account")
    public String account(Authentication authentication, Model model) {
        MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
        model.addAttribute("memberName", principal.getDisplayName());
        model.addAttribute("roles", principal.getRoles());
        model.addAttribute("workspaces", navigation.workspacesFor(authentication));
        return "account";
    }
}
