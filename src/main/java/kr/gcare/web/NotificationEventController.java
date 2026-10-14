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

@RestController @Profile("persistence") @RequestMapping(value="/api/admin/notification-events",produces="application/json")
public class NotificationEventController {
    private final NotificationEventService service;
    public NotificationEventController(NotificationEventService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,
            @RequestParam(value="sort",defaultValue="createdAt,desc") String sort,@RequestParam(value="eventKind",defaultValue="") String kind,
            @RequestParam(value="recipientMemberId",defaultValue="") String recipient){return service.list(auth,page,size,query,sort,kind,recipient);}
    @GetMapping("/{id}") public Map<String,Object> detail(Authentication auth,@PathVariable("id") String id){return service.detail(auth,id);}
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_NOTIFICATION_EVENT_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"NOTIFICATION_EVENT_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
