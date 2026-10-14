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
@RequestMapping(value="/api/admin/review-categories",produces="application/json")
public class ReviewCategoryController {
    private final ReviewCategoryService service;
    public ReviewCategoryController(ReviewCategoryService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="targetKind",defaultValue="") String kind,
            @RequestParam(value="status",defaultValue="DRAFT") String status,@RequestParam(value="sort",defaultValue="code,asc") String sort) {
        return service.list(auth,page,size,query,kind,status,sort);
    }
    @GetMapping("/{code}") public Map<String,Object> detail(Authentication auth,@PathVariable("code") String code,HttpServletResponse response) {
        Map<String,Object> result=service.detail(auth,code);response.setHeader("ETag","\""+result.get("revision")+"\"");return result;
    }
    @GetMapping("/{code}/publication-policy") public Map<String,Object> publicationPolicy(Authentication auth,@PathVariable("code") String code) {
        return service.publicationPolicy(auth,code);
    }
    @GetMapping("/{code}/publication") public Map<String,Object> publication(Authentication auth,@PathVariable("code") String code) {
        return service.publication(auth,code);
    }
    @GetMapping("/{code}/publications/{id}") public Map<String,Object> publication(Authentication auth,@PathVariable("code") String code,@PathVariable("id") String id) {
        return service.publication(auth,code,id);
    }
    @PutMapping(value="/{code}/publication",consumes="application/json")
    public ResponseEntity<Map<String,Object>> publish(Authentication auth,@PathVariable("code") String code,
            @RequestBody ReviewCategoryPublicationInput input,HttpServletRequest request) {
        ReviewCategoryService.Saved saved=service.publish(auth,code,input);HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/admin/review-categories/"+code+"/publications/"+saved.value.get("publicationId")));
        return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @PutMapping(value="/{code}",consumes="application/json")
    public ResponseEntity<Map<String,Object>> save(Authentication auth,@PathVariable("code") String code,@RequestBody ReviewCategoryInput input,HttpServletRequest request) {
        ReviewCategoryService.Saved saved=service.save(auth,code,input);HttpHeaders headers=new HttpHeaders();
        headers.setETag("\""+saved.value.get("revision")+"\"");headers.setCacheControl("no-store");
        if(saved.created)headers.setLocation(URI.create(request.getContextPath()+"/api/admin/review-categories/"+code));
        return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @DeleteMapping("/{code}") public ResponseEntity<Void> archive(Authentication auth,@PathVariable("code") String code,@RequestHeader("If-Match") String etag) {
        long revision;
        try { if(!etag.matches("\"[0-9]{1,19}\""))throw new NumberFormatException();revision=Long.parseLong(etag.substring(1,etag.length()-1)); }
        catch(NumberFormatException failure){throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_REVISION");}
        service.archive(auth,code,revision);return ResponseEntity.noContent().build();
    }
    @GetMapping("/{code}/history") public Map<String,Object> history(Authentication auth,@PathVariable("code") String code,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="action",defaultValue="") String action,
            @RequestParam(value="status",defaultValue="ALL") String status,@RequestParam(value="sort",defaultValue="revision,desc") String sort) {
        return service.history(auth,code,page,size,query,action,status,sort);
    }
    @ExceptionHandler(ReviewCategoryFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewCategoryFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"REVIEW_CATEGORY_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_REVIEW_CATEGORY_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"REVIEW_CATEGORY_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
