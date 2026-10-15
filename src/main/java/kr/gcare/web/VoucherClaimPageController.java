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

/** Voucher claim page of the user (ICARE-39). Role, eligibility and consents are checked before the working table is rendered. */
@Controller
public class VoucherClaimPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private VoucherClaimService service;
    public VoucherClaimPageController(AccessPolicy access){this.access=access;}

    @GetMapping("/user/voucher-claims")
    public String page(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"USER"))unavailable(model,response,403,"바우처 청구에 필요한 권한과 동의를 확인해 주세요.");
        else if(service==null)unavailable(model,response,503,null);
        else try{service.claimable(auth,0,1,null,null);}
        catch(VoucherClaimFailure failure){unavailable(model,response,failure.getStatus()==403?403:503,
            "VOUCHER_CLAIM_NOT_ELIGIBLE".equals(failure.getCode())?"바우처 지원 대상자로 승인된 이용자만 청구할 수 있습니다.":"바우처 청구에 필요한 권한과 동의를 확인해 주세요.");}
        catch(ConsentFailure failure){unavailable(model,response,failure.getStatus()==403?403:503,"바우처 청구에 필요한 필수 동의를 확인해 주세요.");}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503,null);}
        return "voucher-claims";
    }

    private void unavailable(Model model,HttpServletResponse response,int status,String message) {
        response.setStatus(status);
        model.addAttribute("unavailableMessage",status==403?message:"바우처 청구를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
