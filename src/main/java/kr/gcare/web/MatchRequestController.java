package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.security.web.csrf.CsrfToken;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence") @RequestMapping(produces="application/json")
public class MatchRequestController {
    private final MatchRequestService service;
    public MatchRequestController(MatchRequestService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @PostMapping(value="/api/match-requests",consumes="application/json") public ResponseEntity<Map<String,Object>> create(Authentication auth,@RequestBody MatchRequestInput input) {
        return new ResponseEntity<>(service.create(auth,input),HttpStatus.CREATED);
    }
    @PostMapping("/api/match-requests/{matchRequestId}/cancel") public Map<String,Object> cancel(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody(required=false) MatchTransitionInput input){return service.cancel(auth,id,note(input));}
    @PostMapping("/api/caregiver/match-requests/{matchRequestId}/approve") public Map<String,Object> approve(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody(required=false) MatchTransitionInput input){return service.approve(auth,id,note(input));}
    @PostMapping("/api/caregiver/match-requests/{matchRequestId}/decline") public Map<String,Object> decline(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody(required=false) MatchTransitionInput input){return service.decline(auth,id,note(input));}
    @PostMapping("/api/match-requests/{matchRequestId}/confirm") public Map<String,Object> confirmUser(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody(required=false) MatchTransitionInput input){return service.confirmUser(auth,id,note(input));}
    @PostMapping("/api/caregiver/match-requests/{matchRequestId}/confirm") public Map<String,Object> confirmCaregiver(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody(required=false) MatchTransitionInput input){return service.confirmCaregiver(auth,id,note(input));}
    @PostMapping(value="/api/match-requests/{matchRequestId}/confirmed-cancel",consumes="application/json") public Map<String,Object> confirmedCancelUser(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody ConfirmedCancelInput input){return service.confirmedCancelUser(auth,id,input);}
    @PostMapping(value="/api/caregiver/match-requests/{matchRequestId}/confirmed-cancel",consumes="application/json") public Map<String,Object> confirmedCancelCaregiver(Authentication auth,
            @PathVariable("matchRequestId") String id,@RequestBody ConfirmedCancelInput input){return service.confirmedCancelCaregiver(auth,id,input);}
    @PostMapping("/api/caregiver/match-requests/{matchRequestId}/sensitive-access") public Map<String,Object> sensitiveAccess(Authentication auth,
            @PathVariable("matchRequestId") String id){return service.sensitiveAccess(auth,id);}
    /** POST, not GET: each successful call appends an access audit record, and GET must not change state. */
    @PostMapping("/api/caregiver/match-requests/{matchRequestId}/sensitive-details/views") public Map<String,Object> sensitiveDetails(Authentication auth,
            @PathVariable("matchRequestId") String id){return service.sensitiveDetails(auth,id);}
    @GetMapping("/api/match-requests") public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0")int page,
            @RequestParam(value="size",defaultValue="20")int size,@RequestParam(value="status",required=false)List<String> status,
            @RequestParam(value="from",required=false)Long from,@RequestParam(value="to",required=false)Long to,
            @RequestParam(value="q",required=false)String q,@RequestParam(value="sort",required=false)String sort){return service.list(auth,page,size,status,from,to,q,sort);}
    @GetMapping("/api/caregiver/match-requests") public Map<String,Object> caregiverList(Authentication auth,
            @RequestParam(value="page",defaultValue="0")int page,@RequestParam(value="size",defaultValue="20")int size,@RequestParam(value="status",required=false)List<String> status,
            @RequestParam(value="from",required=false)Long from,@RequestParam(value="to",required=false)Long to,
            @RequestParam(value="q",required=false)String q,@RequestParam(value="sort",required=false)String sort,HttpServletRequest request){
        // This resource explicitly requires a CSRF header for GET as well as the decision POSTs.
        CsrfToken token=(CsrfToken)request.getAttribute(CsrfToken.class.getName());
        String supplied=token==null?null:request.getHeader(token.getHeaderName());
        if(token==null||supplied==null||!MessageDigest.isEqual(token.getToken().getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new MatchRequestFailure(403,"ACCESS_DENIED");
        return service.caregiverList(auth,page,size,status,from,to,q,sort);
    }
    private static WorkNoteDraft note(MatchTransitionInput input){return input==null?null:input.note;}
    @ExceptionHandler(MatchRequestFailure.class) public ResponseEntity<Map<String,String>> failure(MatchRequestFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(kr.gcare.security.SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(Exception ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"MATCH_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_MATCH_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"MATCH_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
