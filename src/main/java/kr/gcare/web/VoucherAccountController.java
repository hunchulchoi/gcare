package kr.gcare.web;

import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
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
@RequestMapping(produces="application/json")
public class VoucherAccountController {
    private final VoucherAccountService service;
    public VoucherAccountController(VoucherAccountService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping("/api/user/voucher-account")
    public Map<String,Object> own(Authentication auth){return service.own(auth);}

    @PutMapping(value="/api/user/voucher-account",consumes="application/json")
    public Map<String,Object> save(Authentication auth,@RequestBody VoucherAccountInput input){return service.save(auth,input);}

    @GetMapping("/api/admin/voucher-accounts/{memberId}")
    public Map<String,Object> adminDetail(Authentication auth,@PathVariable("memberId") String memberId){return service.adminDetail(auth,memberId);}

    @ExceptionHandler(VoucherAccountFailure.class)
    public ResponseEntity<Map<String,String>> failure(VoucherAccountFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"VOUCHER_ACCOUNT_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_VOUCHER_ACCOUNT_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"VOUCHER_ACCOUNT_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){
        return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));
    }
}
