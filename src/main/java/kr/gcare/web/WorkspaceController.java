package kr.gcare.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.MemberRole;
import kr.gcare.service.DashboardCard;
import kr.gcare.service.DashboardService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WorkspaceController {
    private final NavigationCatalog navigation;
    private final ObjectProvider<DashboardService> dashboards;
    @Autowired public WorkspaceController(NavigationCatalog navigation, ObjectProvider<DashboardService> dashboards) {
        this.navigation = navigation;
        this.dashboards = dashboards;
    }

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
        MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
        model.addAttribute("memberName", principal.getDisplayName());
        List<Map<String, Object>> cards = statusCards(role, principal.getMemberId());
        model.addAttribute("statusCards", cards);
        model.addAttribute("pendingSummary", pendingSummary(cards));
        model.addAttribute("steps", navigation.stepsFor(role));
        model.addAttribute("groups", navigation.groupsFor(role));
        model.addAttribute("menus", navigation.menusFor(role));
        model.addAttribute("childManagement", role == MemberRole.USER);
        model.addAttribute("menuLinks", navigation.linksFor(role));
        return "workspace";
    }

    /** One line naming the first card that needs action; null when there are no cards to judge from. */
    private String pendingSummary(List<Map<String, Object>> cards) {
        if (cards.isEmpty()) return null;
        List<Map<String, Object>> pending = new ArrayList<>();
        for (Map<String, Object> card : cards) if (Boolean.TRUE.equals(card.get("attention"))) pending.add(card);
        if (pending.isEmpty()) return "지금 처리할 일이 없습니다.";
        Map<String, Object> first = pending.get(0);
        return "지금 처리할 일: " + first.get("label") + " " + first.get("value") + (pending.size() > 1 ? " 외 " + (pending.size() - 1) + "개" : "");
    }

    /** Status cards with the page each one links to; empty when persistence is not available or the lookup fails. */
    private List<Map<String, Object>> statusCards(MemberRole role, String memberId) {
        List<Map<String, Object>> result = new ArrayList<>();
        DashboardService service = dashboards.getIfAvailable();
        if (service == null) return result;
        Map<String, String> links = navigation.linksFor(role);
        try {
            for (DashboardCard card : service.cardsFor(role, memberId)) {
                String path = links.get(card.getMenu());
                if (path == null) continue;
                Map<String, Object> view = new LinkedHashMap<>();
                view.put("label", card.getLabel()); view.put("value", card.getValue()); view.put("hint", card.getHint());
                view.put("path", path); view.put("icon", navigation.iconFor(card.getMenu())); view.put("attention", card.isAttention()); view.put("empty", card.isEmpty());
                result.add(view);
            }
        } catch (RuntimeException failure) {
            return new ArrayList<>();
        }
        return result;
    }
}
