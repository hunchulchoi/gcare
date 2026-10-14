package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
import kr.gcare.service.*;
import kr.gcare.security.SensitiveDataException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/profile-submissions/{submissionId}/decisions",produces="application/json")
public class ReviewDecisionController {
    private final ReviewDecisionService service;
    public ReviewDecisionController(ReviewDecisionService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping("/policy") public Map<String,Object> policy(Authentication auth,@PathVariable("submissionId") String source){return service.policy(auth,source);}
    @GetMapping public Map<String,Object> history(Authentication auth,@PathVariable("submissionId") String source,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="result",defaultValue="") String result,
            @RequestParam(value="categoryCode",defaultValue="") String code,@RequestParam(value="sort",defaultValue="decidedAt,desc") String sort,
            @RequestParam(value="categoryPublicationId",defaultValue="") String publication,@RequestParam(value="credentialId",defaultValue="") String credential) {
        return service.history(auth,source,page,size,query,result,code,sort,publication,credential);
    }
    @GetMapping("/{id}") public Map<String,Object> detail(Authentication auth,@PathVariable("submissionId") String source,@PathVariable("id") String id){return service.detail(auth,source,id);}
    @PutMapping(value="/{id}",consumes="application/json") public ResponseEntity<Map<String,Object>> save(Authentication auth,@PathVariable("submissionId") String source,
            @PathVariable("id") String id,@RequestBody ReviewDecisionInput input,HttpServletRequest request) {
        ReviewDecisionService.Saved saved=service.save(auth,source,id,input);HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/admin/profile-submissions/"+source+"/decisions/"+id));
        return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"REVIEW_DECISION_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_REVIEW_DECISION_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"REVIEW_DECISION_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
