package kr.gcare.web;

import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
public class NotificationTemplatePageController {
    private final AccessPolicy access;
    @Autowired(required=false) private NotificationTemplateService service;
    public NotificationTemplatePageController(AccessPolicy access){this.access=access;}
    private boolean available(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN")){unavailable(model,response,403);return false;}
        if(service==null){unavailable(model,response,503);return false;}return true;
    }
    private void unavailable(Model model,HttpServletResponse response,int status){response.setStatus(status);model.addAttribute("unavailableMessage",status==403?"관리자 권한이 필요합니다.":status==404?"작성본 버전을 찾을 수 없습니다.":status==400?"코드와 버전을 확인해 주세요.":"템플릿 작성 서비스를 불러올 수 없습니다.");}
    @GetMapping("/admin/notification-templates") public String page(Authentication auth,Model model,HttpServletResponse response){available(auth,model,response);return "notification-templates";}
    @GetMapping("/admin/notification-templates/{code}/versions/{version}/history")
    public String history(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,Model model,HttpServletResponse response) {
        if(available(auth,model,response))try {service.list(auth,true,code,version,0,1,"","","ALL","sourceRevision,desc");model.addAttribute("templateCode",code);model.addAttribute("templateVersion",version);}
        catch(ReviewDecisionFailure f){unavailable(model,response,f.getStatus());}
        catch(DataAccessException|PersistenceException|TransactionException f){unavailable(model,response,503);}
        return "notification-template-history";
    }
}
