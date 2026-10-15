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
public class AdminMemberDirectoryPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private AdminMemberDirectoryService service;
    public AdminMemberDirectoryPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/admin/caregivers") public String caregivers(Authentication auth,Model model,HttpServletResponse response){return page(auth,true,model,response);}
    @GetMapping("/admin/care-users") public String careUsers(Authentication auth,Model model,HttpServletResponse response){return page(auth,false,model,response);}
    private String page(Authentication auth,boolean caregiver,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        model.addAttribute("caregiverDirectory",caregiver);model.addAttribute("directoryTitle",caregiver?"돌보미 현황":"수요자 현황");
        model.addAttribute("directoryApiPath",caregiver?"/api/admin/caregivers":"/api/admin/care-users");
        model.addAttribute("directoryPagePath",caregiver?"/admin/caregivers":"/admin/care-users");
        model.addAttribute("directorySource",caregiver?"ACCOUNTS_AND_PROFILE_WORKING":"ACCOUNTS_AND_CARE_DEMANDS");
        if(!access.hasRole(auth,"ADMIN"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{service.list(auth,caregiver,"","memberId,asc",false,0,1);}
        catch(AdminMemberDirectoryFailure failure){unavailable(model,response,failure.getStatus()==403?403:503);}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "admin-member-directory";
    }
    private void unavailable(Model model,HttpServletResponse response,int status) {
        response.setStatus(status);model.addAttribute("unavailableMessage",status==403
            ?"현황 조회에는 관리자 권한이 필요합니다.":"현황을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
