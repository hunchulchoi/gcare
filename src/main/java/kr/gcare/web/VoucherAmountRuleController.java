package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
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

@RestController
@Profile("persistence")
@RequestMapping(value="/api/admin/voucher-categories/{code}/amount-rules",produces="application/json")
public class VoucherAmountRuleController {
    private final VoucherAmountRuleService service;

    public VoucherAmountRuleController(VoucherAmountRuleService service){this.service=service;}

    @ModelAttribute
    public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping
    public Map<String,Object> list(Authentication auth,@PathVariable("code") String code,
            @RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="status",defaultValue="STORED") String status) {
        return service.list(auth,code,page,size,status);
    }

    @GetMapping("/{amountRuleId}")
    public Map<String,Object> detail(Authentication auth,@PathVariable("code") String code,@PathVariable String amountRuleId) {
        return service.detail(auth,code,amountRuleId);
    }

    @PostMapping(consumes="application/json")
    public ResponseEntity<Map<String,Object>> append(Authentication auth,@PathVariable("code") String code,
            @RequestBody VoucherAmountRuleInput input,HttpServletRequest request) {
        Map<String,Object> value=service.append(auth,code,input);
        HttpHeaders headers=new HttpHeaders();
        headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/admin/voucher-categories/"+code+"/amount-rules/"+value.get("amountRuleId")));
        return new ResponseEntity<>(value,headers,HttpStatus.CREATED);
    }

    @DeleteMapping("/{amountRuleId}")
    public ResponseEntity<Void> archive(Authentication auth,@PathVariable("code") String code,@PathVariable String amountRuleId) {
        service.archive(auth,code,amountRuleId);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(VoucherAmountRuleFailure.class)
    public ResponseEntity<Map<String,String>> failure(VoucherAmountRuleFailure failure) {
        return error(failure.getStatus(),failure.getCode());
    }

    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored) {
        return error(503,"SENSITIVE_DATA_UNAVAILABLE");
    }

    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored) {
        return error(409,"VOUCHER_AMOUNT_RULE_WRITE_CONFLICT");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored) {
        return error(400,"INVALID_VOUCHER_AMOUNT_REQUEST");
    }

    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored) {
        return error(503,"VOUCHER_AMOUNT_STORAGE_UNAVAILABLE");
    }

    private ResponseEntity<Map<String,String>> error(int status,String code) {
        return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));
    }
}
