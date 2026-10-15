package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.*;
import kr.gcare.security.SensitiveDataException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController @Profile("persistence")
@RequestMapping(value="/api/user/match-requests/{matchRequestId}/satisfaction-review",produces="application/json")
public class SatisfactionReviewController {
    private final SatisfactionReviewService service;
    public SatisfactionReviewController(SatisfactionReviewService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @PostMapping(consumes="application/json") public ResponseEntity<Map<String,Object>> create(Authentication auth,
        @PathVariable("matchRequestId")String id,@RequestBody SatisfactionReviewInput input,HttpServletRequest request) {
        Map<String,Object> result=service.create(auth,id,input);
        return ResponseEntity.created(URI.create(request.getContextPath()+"/api/user/match-requests/"+id+"/satisfaction-review")).body(result);
    }
    @PutMapping(consumes="application/json") public Map<String,Object> update(Authentication auth,@PathVariable("matchRequestId")String id,@RequestBody SatisfactionReviewInput input){return service.update(auth,id,input);}
    @GetMapping public Map<String,Object> get(Authentication auth,@PathVariable("matchRequestId")String id){return service.get(auth,id);}
    @ExceptionHandler(SatisfactionReviewFailure.class) public ResponseEntity<Map<String,String>> failure(SatisfactionReviewFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_SATISFACTION_REVIEW_INPUT");}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(Exception ignored){return error(503,"SATISFACTION_REVIEW_PROTECTION_UNAVAILABLE");}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> duplicate(Exception ignored){return error(409,"SATISFACTION_REVIEW_ALREADY_EXISTS");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"SATISFACTION_REVIEW_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
