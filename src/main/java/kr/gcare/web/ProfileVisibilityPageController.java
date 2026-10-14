package kr.gcare.web;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.ProfileVisibilityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller public class ProfileVisibilityPageController {
 private final AccessPolicy access;
 @Autowired(required=false) private ProfileVisibilityService service;
 public ProfileVisibilityPageController(AccessPolicy access){this.access=access;}
 @GetMapping("/admin/profile-visibility") public String page(Authentication auth,Model model,HttpServletResponse response){
  response.setHeader("Cache-Control","no-store");int status=!access.hasRole(auth,"ADMIN")?403:service==null?503:200;
  if(status!=200){response.setStatus(status);model.addAttribute("unavailableMessage",status==403?"관리자 권한이 필요합니다.":"공개 범위 정보를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");}
  return "profile-visibility";
 }
}
