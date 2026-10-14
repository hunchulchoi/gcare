package kr.gcare.web;

import java.util.Collections;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.ConsentFailure;
import kr.gcare.service.ConsentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class ConsentPageController {
    private final AccessPolicy accessPolicy;
    @Autowired(required = false) private ConsentService service;

    public ConsentPageController(AccessPolicy accessPolicy) { this.accessPolicy = accessPolicy; }

    @GetMapping("/account/consents")
    public String page(Authentication authentication, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("consents", Collections.emptyList());
        if (!accessPolicy.hasRole(authentication, "USER") && !accessPolicy.hasRole(authentication, "CAREGIVER")) {
            response.setStatus(403);
            model.addAttribute("unavailableMessage", "사용자 또는 돌보미 계정에서 동의를 관리할 수 있습니다.");
        } else if (service == null) {
            unavailable(model, response);
        } else {
            try {
                model.addAttribute("consents", service.ownConsents(authentication));
            } catch (ConsentFailure failure) {
                if (failure.getStatus() == 403) {
                    response.setStatus(403);
                    model.addAttribute("unavailableMessage", "동의를 관리할 수 있는 계정 권한을 확인해 주세요.");
                } else {
                    unavailable(model, response);
                }
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response);
            }
        }
        return "consents";
    }

    private void unavailable(Model model, HttpServletResponse response) {
        response.setStatus(503);
        model.addAttribute("unavailableMessage", "동의 항목을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }

    @GetMapping("/admin/consents")
    public String admin(Authentication authentication, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (!accessPolicy.hasRole(authentication, "ADMIN")) {
            response.setStatus(403);
            model.addAttribute("unavailableMessage", "관리자 권한이 필요합니다.");
        } else if (service == null) {
            unavailable(model, response);
        }
        return "admin-consents";
    }
}
