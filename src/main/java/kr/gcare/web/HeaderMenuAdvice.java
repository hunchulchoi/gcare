package kr.gcare.web;

import java.util.Collections;
import java.util.List;
import javax.servlet.http.HttpServletRequest;
import kr.gcare.security.MemberPrincipal;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Supplies the role-based header main menu to every server-rendered page. */
@ControllerAdvice(annotations = Controller.class)
public class HeaderMenuAdvice {
    private final NavigationCatalog navigation;

    @Autowired public HeaderMenuAdvice(NavigationCatalog navigation) { this.navigation = navigation; }

    @ModelAttribute("headerMenus")
    public List<Map<String, Object>> headerMenus() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return navigation.headerMenusFor(authentication);
    }

    @ModelAttribute("breadcrumbTrail")
    public List<Map<String, String>> breadcrumbTrail(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return navigation.trailFor(authentication, path);
    }

    /** A map, not a plain string: simple model values are appended to redirect URLs as query parameters. */
    @ModelAttribute("headerMember")
    public Map<String, String> headerMember() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof MemberPrincipal)) return null;
        return Collections.singletonMap("name", ((MemberPrincipal) authentication.getPrincipal()).getDisplayName());
    }
}
