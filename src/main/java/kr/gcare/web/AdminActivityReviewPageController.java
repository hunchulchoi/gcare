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
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AdminActivityReviewPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private AdminActivityReviewService service;
    public AdminActivityReviewPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/admin/activity-reviews")
    public String page(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{service.list(auth,"","","",null,null,"","careEndAt,desc",false,0,1);}
        catch(MatchRequestFailure failure){unavailable(model,response,failure.getStatus()==403?403:503);}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "admin-activity-reviews";
    }
    private void unavailable(Model model,HttpServletResponse response,int status) {
        response.setStatus(status);model.addAttribute("unavailableMessage",status==403
            ?"실적·후기 조회에는 관리자 권한이 필요합니다.":"실적·후기 내역을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
