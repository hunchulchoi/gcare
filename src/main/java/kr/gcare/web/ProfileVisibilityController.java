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

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/profile-visibility",produces="application/json")
public class ProfileVisibilityController {
 private final ProfileVisibilityService service;public ProfileVisibilityController(ProfileVisibilityService service){this.service=service;}
 @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
 @GetMapping("/form-policy") public Map<String,Object> policy(Authentication auth){return service.policy(auth);}
 @GetMapping("/current") public Map<String,Object> current(Authentication auth,HttpServletResponse response){Map<String,Object> value=service.current(auth);response.setHeader("ETag","\""+value.get("revision")+"\"");return value;}
 @PutMapping(value="/current",consumes="application/json") public ResponseEntity<Map<String,Object>> save(Authentication auth,@RequestBody ProfileVisibilityInput input,HttpServletRequest request){
  ProfileVisibilityService.Saved saved=service.save(auth,input);HttpHeaders headers=new HttpHeaders();headers.setETag("\""+saved.value.get("revision")+"\"");headers.setCacheControl("no-store");
  if(saved.created)headers.setLocation(URI.create(request.getContextPath()+"/api/admin/profile-visibility/current"));return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
 }
 @GetMapping("/history") public Map<String,Object> history(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,@RequestParam(value="policyVersion",defaultValue="") String policy,@RequestParam(value="sort",defaultValue="revision,desc") String sort){return service.history(auth,page,size,query,policy,sort);}
 @ExceptionHandler(ProfileVisibilityFailure.class) public ResponseEntity<Map<String,String>> failure(ProfileVisibilityFailure failure){return error(failure.getStatus(),failure.getCode());}
 @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class}) public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"PROFILE_VISIBILITY_WRITE_CONFLICT");}
 @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_PROFILE_VISIBILITY_REQUEST");}
 @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"PROFILE_VISIBILITY_STORAGE_UNAVAILABLE");}
 private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
