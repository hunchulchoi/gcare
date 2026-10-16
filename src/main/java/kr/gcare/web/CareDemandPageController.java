package kr.gcare.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.CareDemandFailure;
import kr.gcare.service.CareDemandService;
import kr.gcare.service.ConsentFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import java.util.Map;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class CareDemandPageController {
    private final AccessPolicy access;
    @Autowired(required = false) private CareDemandService service;
    public CareDemandPageController(AccessPolicy access) { this.access = access; }

    @GetMapping("/user/care-demands")
    public String page(Authentication authentication, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("demands", Collections.emptyList());
        model.addAttribute("demandCards", Collections.emptyList());
        model.addAttribute("formPolicy", Collections.emptyMap());
        if (!access.hasRole(authentication, "USER")) {
            unavailable(model, response, 403);
        } else if (service == null) {
            unavailable(model, response, 503);
        } else {
            try {
                List<Map<String, Object>> demands = service.list(authentication);
                List<Map<String, Object>> cards = new ArrayList<>();
                for (Map<String, Object> demand : demands) cards.add(CareDemandCards.of(demand));
                model.addAttribute("demands", demands);
                model.addAttribute("demandCards", cards);
                model.addAttribute("formPolicy", service.formPolicy(authentication));
            } catch (ConsentFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (CareDemandFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response, 503);
            }
        }
        return "care-demands";
    }

    @GetMapping("/user/care-demands/{demandId}/snapshots")
    public String snapshots(Authentication authentication, @PathVariable("demandId") String demandId,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size,
            Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("demandId", demandId);
        model.addAttribute("snapshots", Collections.emptyMap());
        model.addAttribute("demand", Collections.emptyMap());
        if (!access.hasRole(authentication, "USER")) {
            unavailable(model, response, 403);
        } else if (service == null) {
            unavailable(model, response, 503);
        } else {
            try {
                model.addAttribute("demand", service.detail(authentication, demandId));
                model.addAttribute("snapshots", service.snapshots(authentication, demandId, page, size));
            } catch (ConsentFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (CareDemandFailure failure) {
                unavailable(model, response, failure.getStatus());
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response, 503);
            }
        }
        return "care-demand-snapshots";
    }

    private void unavailable(Model model, HttpServletResponse response, int status) {
        response.setStatus(status);
        String message = status == 403 ? "돌봄 수요 이용에 필요한 권한과 동의를 확인해 주세요."
            : status == 404 ? "해당 돌봄 수요를 찾을 수 없습니다."
            : "돌봄 수요를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.";
        model.addAttribute("unavailableMessage", message);
    }
}
