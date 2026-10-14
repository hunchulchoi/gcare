package kr.gcare.web;

import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WorkspaceController {
    private final NavigationCatalog navigation;
    @Autowired public WorkspaceController(NavigationCatalog navigation) { this.navigation = navigation; }

    @GetMapping("/user") public String user(Model model) {
        return workspace(MemberRole.USER, "이용자", model);
    }
    @GetMapping("/caregiver") public String caregiver(Model model) {
        return workspace(MemberRole.CAREGIVER, "돌보미", model);
    }
    @GetMapping("/admin") public String admin(Model model) {
        return workspace(MemberRole.ADMIN, "관리자", model);
    }
    private String workspace(MemberRole role, String label, Model model) {
        model.addAttribute("workspaceLabel", label);
        model.addAttribute("menus", navigation.menusFor(role));
        model.addAttribute("childManagement", role == MemberRole.USER);
        model.addAttribute("menuLinks", navigation.linksFor(role));
        return "workspace";
    }
}
