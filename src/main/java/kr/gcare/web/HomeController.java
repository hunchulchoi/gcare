package kr.gcare.web;

import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.beans.factory.annotation.Autowired;

@Controller
public class HomeController {
    private final NavigationCatalog navigation;
    @Autowired public HomeController(NavigationCatalog navigation) { this.navigation = navigation; }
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
    public String login(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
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
