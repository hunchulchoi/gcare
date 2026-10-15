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
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class MatchRequestPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private MatchRequestService service;
    public MatchRequestPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/user/match-requests")
    public String page(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"USER"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{service.list(auth,0,1);}
        catch(ConsentFailure failure){unavailable(model,response,failure.getStatus()==403?403:503);}
        catch(MatchRequestFailure failure){unavailable(model,response,failure.getStatus()==403?403:503);}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "match-requests";
    }
    /** Work-note timeline of one request. Only its own parties see the page; anyone else gets the same 404 as for a missing request. */
    @GetMapping("/user/match-requests/{matchRequestId}/work-notes")
    public String workNotes(Authentication auth,@PathVariable("matchRequestId") String id,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        model.addAttribute("listPath","/user/match-requests");
        if(service==null||!service.isParty(auth,id,"USER")) {
            response.setStatus(404);model.addAttribute("unavailableMessage","신청을 찾을 수 없습니다.");
        } else model.addAttribute("matchRequestId",id);
        return "match-request-work-notes";
    }
    private void unavailable(Model model,HttpServletResponse response,int status) {
        response.setStatus(status);model.addAttribute("unavailableMessage",status==403
            ?"신청 내역 이용에 필요한 권한과 동의를 확인해 주세요.":"신청 내역을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
