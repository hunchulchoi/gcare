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

@RestController @Profile("persistence") @RequestMapping(value="/api/admin/notification-templates",produces="application/json")
public class NotificationTemplateController {
    private final NotificationTemplateService service;
    public NotificationTemplateController(NotificationTemplateService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
        @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="channel",defaultValue="") String channel,@RequestParam(value="status",defaultValue="DRAFT") String status,
        @RequestParam(value="sort",defaultValue="templateCode,asc") String sort){return service.list(auth,false,null,0,page,size,query,channel,status,sort);}
    @GetMapping("/{code}/versions/{version}") public Map<String,Object> detail(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,HttpServletResponse response) {
        Map<String,Object> result=service.detail(auth,code,version);response.setHeader("ETag","\""+result.get("revision")+"\"");return result;
    }
    @PutMapping(value="/{code}/versions/{version}",consumes="application/json") public ResponseEntity<Map<String,Object>> save(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,@RequestBody NotificationTemplateInput input,HttpServletRequest request) {
        NotificationTemplateService.Saved saved=service.save(auth,code,version,input);HttpHeaders h=new HttpHeaders();h.setCacheControl("no-store");h.setETag("\""+saved.value.get("revision")+"\"");
        if(saved.created)h.setLocation(URI.create(request.getContextPath()+"/api/admin/notification-templates/"+code+"/versions/"+version));return new ResponseEntity<>(saved.value,h,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @DeleteMapping("/{code}/versions/{version}") public ResponseEntity<Void> archive(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,@RequestHeader("If-Match") String etag) {
        long revision;try {if(!etag.matches("\"[0-9]{1,19}\""))throw new NumberFormatException();revision=Long.parseLong(etag.substring(1,etag.length()-1));}catch(NumberFormatException f){throw new ReviewDecisionFailure(400,"INVALID_NOTIFICATION_TEMPLATE_REVISION");}
        service.archive(auth,code,version,revision);return ResponseEntity.noContent().build();
    }
    @GetMapping("/{code}/versions/{version}/history") public Map<String,Object> history(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,
        @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,
        @RequestParam(value="channel",defaultValue="") String channel,@RequestParam(value="status",defaultValue="ALL") String status,@RequestParam(value="sort",defaultValue="sourceRevision,desc") String sort) {
        return service.list(auth,true,code,version,page,size,query,channel,status,sort);
    }
    @GetMapping("/{code}/versions/{version}/history/{id}") public Map<String,Object> snapshot(Authentication auth,@PathVariable("code") String code,@PathVariable("version") int version,@PathVariable("id") String id){return service.snapshot(auth,code,version,id);}
    @ExceptionHandler(ReviewDecisionFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewDecisionFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class}) public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"NOTIFICATION_TEMPLATE_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_NOTIFICATION_TEMPLATE_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"NOTIFICATION_TEMPLATE_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
