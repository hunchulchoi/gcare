package kr.gcare.web;

import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.ConsentFailure;
import kr.gcare.service.VoucherAccountFailure;
import kr.gcare.service.VoucherAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class VoucherAccountPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private VoucherAccountService service;
    public VoucherAccountPageController(AccessPolicy access){this.access=access;}

    @GetMapping("/user/voucher-account")
    public String userPage(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"USER")) unavailable(model,response,403,"입금계좌 이용에 필요한 권한과 동의를 확인해 주세요.");
        else if(service==null) unavailable(model,response,503,null);
        else try{service.own(auth);}
        catch(VoucherAccountFailure failure){
            if(failure.getStatus()==403) unavailable(model,response,403,"VOUCHER_ACCOUNT_NOT_ELIGIBLE".equals(failure.getCode())
                ?"바우처 지원 대상자로 승인된 이용자만 입금계좌를 관리할 수 있습니다."
                :"입금계좌 이용에 필요한 권한과 동의를 확인해 주세요.");
            else unavailable(model,response,503,null);
        }
        catch(ConsentFailure failure){unavailable(model,response,failure.getStatus()==403?403:503,failure.getStatus()==403?"입금계좌 이용에 필요한 필수 동의를 확인해 주세요.":null);}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503,null);}
        return "voucher-account";
    }

    @GetMapping("/admin/voucher-accounts")
    public String adminPage(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN")) unavailable(model,response,403,"입금계좌 조회에는 관리자 권한이 필요합니다.");
        else if(service==null) unavailable(model,response,503,null);
        return "admin-voucher-accounts";
    }

    private void unavailable(Model model,HttpServletResponse response,int status,String message) {
        response.setStatus(status);
        model.addAttribute("unavailableMessage",message!=null?message:"입금계좌를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
