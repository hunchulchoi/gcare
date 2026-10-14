package kr.gcare.web;

import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.NotificationEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class NotificationEventPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private NotificationEventService service;
    public NotificationEventPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/admin/notification-events")
    public String page(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN")){response.setStatus(403);model.addAttribute("unavailableMessage","관리자 권한이 필요합니다.");}
        else if(service==null){response.setStatus(503);model.addAttribute("unavailableMessage","이벤트 조회 서비스를 준비 중입니다.");}
        return "notification-events";
    }
}
