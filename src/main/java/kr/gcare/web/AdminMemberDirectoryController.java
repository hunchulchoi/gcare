package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence") @RequestMapping(value="/api/admin",produces="application/json")
public class AdminMemberDirectoryController {
    private final AdminMemberDirectoryService service;
    public AdminMemberDirectoryController(AdminMemberDirectoryService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping("/caregivers") public Map<String,Object> caregivers(Authentication auth,@RequestParam(value="q",defaultValue="")String query,
        @RequestParam(value="sort",defaultValue="memberId,asc")String sort,@RequestParam(value="page",defaultValue="0")int page,
        @RequestParam(value="size",defaultValue="20")int size,HttpServletRequest request){return list(auth,true,query,sort,page,size,request);}
    @GetMapping("/care-users") public Map<String,Object> careUsers(Authentication auth,@RequestParam(value="q",defaultValue="")String query,
        @RequestParam(value="sort",defaultValue="memberId,asc")String sort,@RequestParam(value="page",defaultValue="0")int page,
        @RequestParam(value="size",defaultValue="20")int size,HttpServletRequest request){return list(auth,false,query,sort,page,size,request);}
    @GetMapping("/caregivers/{memberId:.+}") public Map<String,Object> caregiver(Authentication auth,@PathVariable("memberId")String memberId){return service.detail(auth,true,memberId);}
    @GetMapping("/care-users/{memberId:.+}") public Map<String,Object> careUser(Authentication auth,@PathVariable("memberId")String memberId){return service.detail(auth,false,memberId);}
    private Map<String,Object> list(Authentication auth,boolean caregiver,String query,String sort,int page,int size,HttpServletRequest request){
        return service.list(auth,caregiver,query,sort,request.getParameterMap().containsKey("name")||request.getParameterMap().containsKey("displayName"),page,size);
    }
    @ExceptionHandler(AdminMemberDirectoryFailure.class) public ResponseEntity<Map<String,String>> failure(AdminMemberDirectoryFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_ADMIN_DIRECTORY_SEARCH");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"ADMIN_DIRECTORY_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
