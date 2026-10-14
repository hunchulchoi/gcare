package kr.gcare.web;
import javax.servlet.http.HttpServletResponse;
import javax.persistence.PersistenceException;
import kr.gcare.security.AccessPolicy;
import kr.gcare.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
@Controller
public class CalendarSlotPageController {
    private final AccessPolicy access;
    @Autowired(required=false) private CalendarSlotService service;
    public CalendarSlotPageController(AccessPolicy access){this.access=access;}
    @GetMapping("/caregiver/calendar") public String page(Authentication auth,Model model,HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"CAREGIVER"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{service.list(auth,"",null,null,"","STORED","startAt,asc",0,1);}
        catch(CalendarSlotFailure|ConsentFailure failure){unavailable(model,response,failure instanceof ConsentFailure?((ConsentFailure)failure).getStatus():((CalendarSlotFailure)failure).getStatus());}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "calendar-slots";
    }
    @GetMapping("/admin/calendar") public String adminPage(Authentication auth,Model model,HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{service.adminList(auth,"","",null,null,"","STORED","startAt,asc",0,1);}
        catch(CalendarSlotFailure failure){unavailable(model,response,failure.getStatus());}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "admin-calendar-slots";
    }
    @GetMapping("/admin/calendar/{slotId}/audit") public String auditPage(Authentication auth,@PathVariable String slotId,Model model,HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        if(!access.hasRole(auth,"ADMIN"))unavailable(model,response,403);
        else if(service==null)unavailable(model,response,503);
        else try{model.addAttribute("slot",service.adminDetail(auth,slotId));}
        catch(CalendarSlotFailure failure){unavailable(model,response,failure.getStatus());}
        catch(DataAccessException|PersistenceException|TransactionException failure){unavailable(model,response,503);}
        return "calendar-audit";
    }
    private void unavailable(Model model,HttpServletResponse response,int status){response.setStatus(status);model.addAttribute("unavailableMessage",status==403?"일정 이용에 필요한 권한과 동의를 확인해 주세요.":status==404?"일정을 찾을 수 없습니다.":status==400?"일정 식별자를 확인해 주세요.":"일정을 불러올 수 없습니다. 잠시 후 다시 시도해 주세요.");}
}
