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
import org.springframework.web.bind.annotation.*;

@Controller
public class ReviewCategoryPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private ReviewCategoryService service;
    public ReviewCategoryPageController(AccessPolicy access){this.access=access;}
    private boolean available(Authentication auth,Model model,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        int status=!access.hasRole(auth,"ADMIN")?403:service==null?503:200;
        if(status!=200)unavailable(model,response,status);return status==200;
    }
    private void unavailable(Model model,HttpServletResponse response,int status) {
        response.setStatus(status);model.addAttribute("unavailableMessage",status==403?"관리자 권한이 필요합니다.":status==404?"카테고리를 찾을 수 없습니다.":status==400?"카테고리 코드를 확인해 주세요.":"심사 카테고리를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
    @GetMapping("/admin/review-categories") public String page(Authentication auth,Model model,HttpServletResponse response) {
        available(auth,model,response);return "review-categories";
    }
    @GetMapping("/admin/review-categories/{code}/history")
    public String history(Authentication auth,@PathVariable("code") String code,Model model,HttpServletResponse response) {
        if(available(auth,model,response)) {
            try { model.addAttribute("category",service.detail(auth,code)); }
            catch(ReviewCategoryFailure failure){unavailable(model,response,failure.getStatus());}
            catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        }
        return "review-category-history";
    }
    @GetMapping("/admin/review-categories/{code}/publications/{id}")
    public String publication(Authentication auth,@PathVariable("code") String code,@PathVariable("id") String id,Model model,HttpServletResponse response) {
        if(available(auth,model,response)) {
            try { model.addAttribute("publication",service.publication(auth,code,id)); }
            catch(ReviewCategoryFailure failure){unavailable(model,response,failure.getStatus());}
            catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        }
        return "review-category-publication";
    }
}
