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

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/voucher-categories",produces="application/json")
public class VoucherCategoryController {
 private final VoucherCategoryService service;public VoucherCategoryController(VoucherCategoryService service){this.service=service;}
 @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
 @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,@RequestParam(value="status",defaultValue="STORED") String status,@RequestParam(value="sort",defaultValue="code,asc") String sort){return service.list(auth,page,size,query,status,sort);}
 @GetMapping("/{code}") public Map<String,Object> detail(Authentication auth,@PathVariable String code,HttpServletResponse response){Map<String,Object> value=service.detail(auth,code);response.setHeader("ETag","\""+value.get("revision")+"\"");return value;}
 @PutMapping(value="/{code}",consumes="application/json") public ResponseEntity<Map<String,Object>> save(Authentication auth,@PathVariable String code,@RequestBody VoucherCategoryInput input,HttpServletRequest request){VoucherCategoryService.Saved saved=service.save(auth,code,input);HttpHeaders headers=new HttpHeaders();headers.setETag("\""+saved.value.get("revision")+"\"");headers.setCacheControl("no-store");if(saved.created)headers.setLocation(URI.create(request.getContextPath()+"/api/admin/voucher-categories/"+code));return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);}
 @DeleteMapping("/{code}") public ResponseEntity<Void> archive(Authentication auth,@PathVariable String code,@RequestHeader("If-Match") String etag){if(!etag.matches("\"[0-9]{1,19}\""))throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_REVISION");long revision;try{revision=Long.parseLong(etag.substring(1,etag.length()-1));}catch(NumberFormatException failure){throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_REVISION");}service.archive(auth,code,revision);return ResponseEntity.noContent().build();}
 @GetMapping("/{code}/history") public Map<String,Object> history(Authentication auth,@PathVariable String code,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,@RequestParam(value="status",defaultValue="ALL") String status,@RequestParam(value="sort",defaultValue="revision,desc") String sort){return service.history(auth,code,page,size,query,status,sort);}
    @ExceptionHandler(VoucherCategoryFailure.class)
    public ResponseEntity<Map<String, String>> failure(VoucherCategoryFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "VOUCHER_CATEGORY_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_VOUCHER_CATEGORY_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "VOUCHER_CATEGORY_STORAGE_UNAVAILABLE"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
