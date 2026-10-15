package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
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

/** ADMIN-only manual trigger for the dispatch worker (no scheduler is configured). */
@RestController @Profile("persistence") @RequestMapping(value="/api/admin/notification-dispatches",produces="application/json")
public class NotificationDispatchController {
    private final NotificationDispatchService service;
    public NotificationDispatchController(NotificationDispatchService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @PostMapping("/process-due") public Map<String,Object> processDue(Authentication auth,@RequestParam(value="limit",defaultValue="50") int limit) {
        NotificationDispatchService.Summary s=service.processDue(auth,limit);Map<String,Object> result=new LinkedHashMap<>();
        result.put("claimed",s.claimed);result.put("sent",s.sent);result.put("retrying",s.retrying);result.put("givenUp",s.givenUp);result.put("notSent",s.notSent);result.put("demo",s.demo);return result;
    }
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_NOTIFICATION_DISPATCH_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"NOTIFICATION_DISPATCH_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
