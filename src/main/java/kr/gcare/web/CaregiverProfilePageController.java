package kr.gcare.web;

import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletRequest;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.CaregiverProfileFailure;
import kr.gcare.service.CaregiverProfileService;
import kr.gcare.service.ConsentFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import kr.gcare.service.ReviewDecisionService;
import kr.gcare.service.ReviewDecisionFailure;
import kr.gcare.service.CaregiverReviewService;

@Controller
public class CaregiverProfilePageController {
    private final AccessPolicy access;
    @Autowired(required = false) private CaregiverProfileService service;
    @Autowired(required = false) private ReviewDecisionService decisions;
    @Autowired(required = false) private CaregiverReviewService ownReviews;
    public CaregiverProfilePageController(AccessPolicy access) { this.access = access; }

    @GetMapping("/admin/profile-submissions")
    public String administrativePage(Authentication authentication,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(authentication,"ADMIN")) {
            response.setStatus(403);model.addAttribute("unavailableMessage","관리자 권한이 필요합니다.");
        } else if(service==null) {
            response.setStatus(503);model.addAttribute("unavailableMessage","제출 사전정보를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
        return "admin-profile-submissions";
    }
    @GetMapping("/admin/profile-submissions/{id}/review")
    public String review(Authentication auth,@PathVariable("id") String id,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        int status=200;
        if(!access.hasRole(auth,"ADMIN"))status=403;
        else if(decisions==null)status=503;
        else try {decisions.policy(auth,id);model.addAttribute("submissionId",id);}
        catch(ReviewDecisionFailure f){status=f.getStatus();}
        catch(DataAccessException|PersistenceException|TransactionException f){status=503;}
        if(status!=200){response.setStatus(status);model.addAttribute("unavailableMessage",status==404?"해당 제출본을 찾을 수 없습니다.":status==400?"제출 ID를 확인해 주세요.":"심사 서비스를 불러올 수 없습니다. 권한을 확인하고 다시 시도해 주세요.");}
        return "review-decisions";
    }
    @GetMapping("/caregiver/profile/submissions/{id}/review-results")
    public String ownResults(Authentication auth,@PathVariable("id") String id,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");int status=200;
        if(!access.hasRole(auth,"CAREGIVER"))status=403;
        else if(ownReviews==null)status=503;
        else try {
            java.util.Map<String,Object> policy=ownReviews.policy(auth,id);
            if(!Boolean.TRUE.equals(policy.get("resultsAvailable")))status=503;
            else model.addAttribute("submissionId",id);
        } catch(ReviewDecisionFailure f){status=f.getStatus();}
        catch(ConsentFailure f){status=f.getStatus();}
        catch(DataAccessException|PersistenceException|TransactionException f){status=503;}
        if(status!=200){response.setStatus(status);model.addAttribute("unavailableMessage",status==404?"해당 본인 제출본을 찾을 수 없습니다.":status==403?"결과 조회에 필요한 권한·동의를 확인해 주세요.":status==400?"제출 ID를 확인해 주세요.":"심사 결과 공개 정책과 지금은 조회할 수 없습니다. 잠시 후 다시 시도해 주세요.");}
        return "caregiver-review-results";
    }

    @GetMapping({"/caregiver/profile","/caregiver/profile/submissions"})
    public String page(Authentication authentication, Model model, HttpServletResponse response,HttpServletRequest request) {
        response.setHeader("Cache-Control", "no-store");
        if (!access.hasRole(authentication, "CAREGIVER")) {
            unavailable(model, response, 403);
        } else if (service == null) {
            unavailable(model, response, 503);
        } else {
            try {
                service.formPolicy(authentication);
            } catch (ConsentFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (CaregiverProfileFailure failure) {
                unavailable(model, response, failure.getStatus() == 403 ? 403 : 503);
            } catch (DataAccessException | PersistenceException | TransactionException failure) {
                unavailable(model, response, 503);
            }
        }
        return request.getRequestURI().endsWith("/submissions")?"profile-submissions":"caregiver-profile";
    }
    private void unavailable(Model model, HttpServletResponse response, int status) {
        response.setStatus(status);
        model.addAttribute("unavailableMessage", status == 403 ? "돌보미 사전정보 이용에 필요한 권한과 동의를 확인해 주세요."
            : "돌보미 사전정보를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
