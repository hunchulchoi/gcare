package kr.gcare.web;

import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.MemberRole;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WorkspaceController {
    private final NavigationCatalog navigation;
    @Autowired public WorkspaceController(NavigationCatalog navigation) { this.navigation = navigation; }

    /** Post-login landing: each role goes to its service home. */
    @GetMapping("/start") public String start(Authentication authentication) {
        return "redirect:" + navigation.homePathFor(authentication);
    }
    @GetMapping("/user") public String user(Authentication authentication, Model model) {
        return workspace(MemberRole.USER, "이용자", authentication, model);
    }
    @GetMapping("/caregiver") public String caregiver(Authentication authentication, Model model) {
        return workspace(MemberRole.CAREGIVER, "돌보미", authentication, model);
    }
    @GetMapping("/admin") public String admin(Authentication authentication, Model model) {
        return workspace(MemberRole.ADMIN, "관리자", authentication, model);
    }
    private String workspace(MemberRole role, String label, Authentication authentication, Model model) {
        model.addAttribute("workspaceLabel", label);
        model.addAttribute("memberName", ((MemberPrincipal) authentication.getPrincipal()).getDisplayName());
        model.addAttribute("steps", navigation.stepsFor(role));
        model.addAttribute("groups", navigation.groupsFor(role));
        model.addAttribute("menus", navigation.menusFor(role));
        model.addAttribute("childManagement", role == MemberRole.USER);
        model.addAttribute("menuLinks", navigation.linksFor(role));
        return "workspace";
    }
}
