package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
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

@RestController @Profile("persistence")
@RequestMapping(value="/api/user/voucher-claims",produces="application/json")
public class VoucherClaimController {
    private final VoucherClaimService service;
    public VoucherClaimController(VoucherClaimService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping("/claimable") public Map<String,Object> claimable(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",required=false) String q,@RequestParam(value="sort",required=false) String sort) {
        return service.claimable(auth,page,size,q,sort);
    }
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="sort",required=false) String sort) {
        return service.list(auth,page,size,sort);
    }
    @GetMapping("/{claimId}") public Map<String,Object> detail(Authentication auth,@PathVariable("claimId") String claimId){return service.detail(auth,claimId);}

    @PostMapping(consumes="application/json") public ResponseEntity<Map<String,Object>> submit(Authentication auth,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody VoucherClaimInput input,HttpServletRequest request) {
        VoucherClaimService.Submitted result;
        try { result=service.submit(auth,key,input); }
        catch(DataIntegrityViolationException conflict) { result=service.afterConflict(auth,key,input); }
        HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/user/voucher-claims/"+result.value.get("claimId")));
        return new ResponseEntity<>(result.value,headers,result.created?HttpStatus.CREATED:HttpStatus.OK);
    }

    @PostMapping("/{claimId}/cancel") public Map<String,Object> cancel(Authentication auth,@PathVariable("claimId") String claimId){return service.cancel(auth,claimId);}

    @ExceptionHandler(VoucherClaimFailure.class) public ResponseEntity<Map<String,Object>> failure(VoucherClaimFailure failure) {
        Map<String,Object> body=new LinkedHashMap<>();body.put("code",failure.getCode());
        if(!failure.getMatchRequestIds().isEmpty())body.put("matchRequestIds",failure.getMatchRequestIds());
        return new ResponseEntity<>(body,HttpStatus.valueOf(failure.getStatus()));
    }
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,Object>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,Object>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,Object>> conflict(Exception ignored){return error(409,"VOUCHER_CLAIM_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,Object>> input(Exception ignored){return error(400,"INVALID_VOUCHER_CLAIM_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,Object>> storage(Exception ignored){return error(503,"VOUCHER_CLAIM_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,Object>> error(int status,String code){return new ResponseEntity<>(Collections.<String,Object>singletonMap("code",code),HttpStatus.valueOf(status));}
}
