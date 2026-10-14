package kr.gcare.web;

import java.util.Collections;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.CredentialFailure;
import kr.gcare.service.CredentialService;
import kr.gcare.service.ConsentFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class CredentialPageController {
    private final AccessPolicy access;
    @Autowired(required = false) private CredentialService service;
    public CredentialPageController(AccessPolicy access) { this.access = access; }

    @GetMapping("/caregiver/credentials")
    public String page(Authentication authentication, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        
        model.addAttribute("formPolicy", Collections.emptyMap());
        if (!access.hasRole(authentication, "CAREGIVER")) {
            unavailable(model, response, 403);
        } else if (service == null) {
            unavailable(model, response, 503);
        } else {
            try {
                
                model.addAttribute("formPolicy", service.formPolicy(authentication));
            } catch (ConsentFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (CredentialFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response, 503);
            }
        }
        return "credentials";
    }
    private void unavailable(Model model, HttpServletResponse response, int status) {
        response.setStatus(status);
        model.addAttribute("unavailableMessage", status == 403 ? "증빙 이용에 필요한 권한과 동의를 확인해 주세요."
            : "증빙을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
