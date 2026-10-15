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

/** USER caregiver search page; the table loads data from GET /api/caregivers. */
@Controller
public class CaregiverSearchPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private CaregiverSearchService service;
    @Autowired(required=false) private ConsentService consents;
    public CaregiverSearchPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/user/caregivers")
    public String page(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"USER"))unavailable(model,response,403);
        else if(service==null||consents==null)unavailable(model,response,503);
        else try{consents.requireRequiredConsents(auth);}
        catch(ConsentFailure failure){unavailable(model,response,failure.getStatus()==403?403:503);}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "caregiver-search";
    }
    private void unavailable(Model model,HttpServletResponse response,int status) {
        response.setStatus(status);model.addAttribute("unavailableMessage",status==403
            ?"돌보미 검색 이용에 필요한 권한과 필수 동의를 확인해 주세요.":"돌보미 검색을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
