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

@RestController @Profile("persistence")
@RequestMapping(value="/api/caregiver/profile/submissions/{submissionId}/review-results",produces="application/json")
public class CaregiverReviewController {
    private final CaregiverReviewService service;
    public CaregiverReviewController(CaregiverReviewService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping("/policy") public Map<String,Object> policy(Authentication auth,@PathVariable("submissionId") String id){return service.policy(auth,id);}
    @GetMapping public Map<String,Object> list(Authentication auth,@PathVariable("submissionId") String id,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="result",defaultValue="") String result,
            @RequestParam(value="categoryCode",defaultValue="") String code,@RequestParam(value="sort",defaultValue="decidedAt,desc") String sort,
            @RequestParam(value="view",defaultValue="CURRENT") String view){return service.list(auth,id,page,size,query,result,code,sort,view);}
    @GetMapping("/{id}") public Map<String,Object> detail(Authentication auth,@PathVariable("submissionId") String source,@PathVariable("id") String id){return service.detail(auth,source,id);}
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_REVIEW_DECISION_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"REVIEW_DECISION_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
