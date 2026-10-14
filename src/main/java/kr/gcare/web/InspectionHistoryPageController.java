package kr.gcare.web;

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
public class InspectionHistoryPageController {
    private final AccessPolicy access;
    @Autowired(required = false) private CredentialService service;
    public InspectionHistoryPageController(AccessPolicy access) { this.access = access; }

    @GetMapping("/caregiver/credentials/versions/{id}/inspections")
    public String page(Authentication authentication, Model model, HttpServletResponse response,@org.springframework.web.bind.annotation.PathVariable("id") String id) {
        response.setHeader("Cache-Control", "no-store");
        if (!access.hasRole(authentication, "CAREGIVER")) {
            unavailable(model, response, 403);
        } else if (service == null) {
            unavailable(model, response, 503);
        } else {
            try {
                model.addAttribute("credential", service.detail(authentication,id));
            } catch (ConsentFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (CredentialFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : failure.getStatus() == 404 ? 404 : 503);
            } catch (kr.gcare.security.SensitiveDataException failure) {
                unavailable(model,response,503);
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response, 503);
            }
        }
        return "inspection-history";
    }
    private void unavailable(Model model, HttpServletResponse response, int status) {
        response.setStatus(status);
        model.addAttribute("unavailableMessage", status == 403 ? "증빙 이용에 필요한 권한과 동의를 확인해 주세요."
            : status==404?"증빙을 찾을 수 없습니다.":"증빙을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
