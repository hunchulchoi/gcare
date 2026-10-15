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

/** ADMIN-only dispatch history and statistics (read-only). The id pattern keeps {@code /process-due} out of the detail mapping. */
@RestController @Profile("persistence") @RequestMapping(value="/api/admin/notification-dispatches",produces="application/json")
public class NotificationDispatchHistoryController {
    private final NotificationDispatchHistoryService service;
    public NotificationDispatchHistoryController(NotificationDispatchHistoryService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="status",defaultValue="") String status,@RequestParam(value="channel",defaultValue="") String channel,
        @RequestParam(value="eventKind",defaultValue="") String eventKind,@RequestParam(value="createdFrom",required=false) Long from,@RequestParam(value="createdTo",required=false) Long to,
        @RequestParam(value="recipientMemberId",defaultValue="") String recipient,@RequestParam(value="q",defaultValue="") String q,@RequestParam(value="sort",defaultValue="createdAt,desc") String sort,
        @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size) {
        return service.list(auth,status,channel,eventKind,from,to,recipient,q.trim(),sort,page,size);
    }
    @GetMapping("/stats") public Map<String,Object> stats(Authentication auth,@RequestParam(value="status",defaultValue="") String status,@RequestParam(value="channel",defaultValue="") String channel,
        @RequestParam(value="eventKind",defaultValue="") String eventKind,@RequestParam(value="createdFrom",required=false) Long from,@RequestParam(value="createdTo",required=false) Long to,
        @RequestParam(value="recipientMemberId",defaultValue="") String recipient,@RequestParam(value="q",defaultValue="") String q) {
        return service.stats(auth,status,channel,eventKind,from,to,recipient,q.trim());
    }
    @GetMapping("/{id:[0-9a-fA-F-]{36}}") public Map<String,Object> detail(Authentication auth,@PathVariable("id") String id){return service.detail(auth,id);}
    @GetMapping("/{id:[0-9a-fA-F-]{36}}/preview") public Map<String,Object> preview(Authentication auth,@PathVariable("id") String id){return service.preview(auth,id);}
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_NOTIFICATION_DISPATCH_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"NOTIFICATION_DISPATCH_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
