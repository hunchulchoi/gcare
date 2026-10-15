package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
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
import org.springframework.web.multipart.MultipartFile;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/voucher-eligible-users",produces="application/json")
public class VoucherEligibleUserController {
    private final VoucherEligibleUserService service;
    public VoucherEligibleUserController(VoucherEligibleUserService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping
    public Map<String,Object> list(Authentication auth,
            @RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,
            @RequestParam(value="categoryCode",defaultValue="") String categoryCode,
            @RequestParam(value="status",defaultValue="APPROVED") String status,
            @RequestParam(value="validOn",defaultValue="") String validOn,
            @RequestParam(value="sort",defaultValue="approvedAt,desc") String sort) {
        return service.list(auth,page,size,query,categoryCode,status,validOn,sort);
    }

    @GetMapping("/{memberId}")
    public Map<String,Object> detail(Authentication auth,@PathVariable String memberId,HttpServletResponse response) {
        Map<String,Object> value=service.detail(auth,memberId);
        response.setHeader("ETag","\""+value.get("revision")+"\"");
        return value;
    }

    @PutMapping(value="/{memberId}",consumes="application/json")
    public ResponseEntity<Map<String,Object>> update(Authentication auth,@PathVariable String memberId,@RequestBody VoucherEligibleUserInput input) {
        Map<String,Object> value=service.update(auth,memberId,input);
        HttpHeaders headers=new HttpHeaders();
        headers.setETag("\""+value.get("revision")+"\"");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(value,headers,HttpStatus.OK);
    }

    @DeleteMapping("/{memberId}")
    public ResponseEntity<Void> delete(Authentication auth,@PathVariable String memberId,@RequestHeader("If-Match") String etag) {
        if(!etag.matches("\"[0-9]{1,18}\"")) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_REVISION");
        service.delete(auth,memberId,Long.parseLong(etag.substring(1,etag.length()-1)));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(consumes="application/json")
    public ResponseEntity<Map<String,Object>> register(Authentication auth,@RequestBody VoucherEligibleUserInput input,HttpServletRequest request) {
        Map<String,Object> value=service.register(auth,input);
        HttpHeaders headers=new HttpHeaders();
        headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/admin/voucher-eligible-users/"+value.get("memberId")));
        return new ResponseEntity<>(value,headers,HttpStatus.CREATED);
    }

    @PostMapping(value="/uploads",consumes="multipart/form-data")
    public Map<String,Object> upload(Authentication auth,@RequestParam("file") MultipartFile file) {
        return service.upload(auth,file);
    }

    @ExceptionHandler(VoucherEligibleUserFailure.class)
    public ResponseEntity<Map<String,String>> failure(VoucherEligibleUserFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_ELIGIBLE_REQUEST");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"ELIGIBLE_WRITE_CONFLICT");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"ELIGIBLE_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){
        return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));
    }
}
