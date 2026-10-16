package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletRequest;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import kr.gcare.security.SensitiveDataException;
import org.springframework.dao.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/match-requests",produces="application/json")
public class AdminMatchRequestController {
    private final AdminMatchRequestService service;
    public AdminMatchRequestController(AdminMatchRequestService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="status",defaultValue="")String status,
        @RequestParam(value="fromAt",required=false)Long from,@RequestParam(value="toAt",required=false)Long to,
        @RequestParam(value="q",defaultValue="")String q,
        @RequestParam(value="sort",defaultValue="createdAt,desc")String sort,@RequestParam(value="page",defaultValue="0")int page,
        @RequestParam(value="size",defaultValue="20")int size,HttpServletRequest request){
        boolean nameFilterPresent=request.getParameterMap().containsKey("name")||request.getParameterMap().containsKey("displayName");
        return service.list(auth,status,from,to,q,sort,nameFilterPresent,page,size);
    }
    @GetMapping("/{matchRequestId}") public Map<String,Object> detail(Authentication auth,@PathVariable("matchRequestId")String id){return service.detail(auth,id);}
    @PostMapping(value="/{matchRequestId}/cancel",consumes="application/json") public Map<String,Object> cancel(Authentication auth,@PathVariable("matchRequestId")String id,
        @RequestBody(required=false)AdminMatchRequestCancelInput body){return service.cancel(auth,id,body);}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<Map<String,String>> unreadable(Exception ignored){return error(400,"INVALID_MATCH_ADMIN_CANCEL");}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockingFailureException.class,DataIntegrityViolationException.class}) public ResponseEntity<Map<String,String>> writeConflict(Exception ignored){return error(409,"MATCH_STATE_CONFLICT");}
    @ExceptionHandler(MatchRequestFailure.class) public ResponseEntity<Map<String,String>> failure(MatchRequestFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_ADMIN_MATCH_SEARCH");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"MATCH_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
