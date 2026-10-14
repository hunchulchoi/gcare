package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.ReviewExpiryFailure;
import kr.gcare.service.ReviewExpiryService;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/review-expiries",produces="application/json")
public class ReviewExpiryController {
    private final ReviewExpiryService service;
    public ReviewExpiryController(ReviewExpiryService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,
            @RequestParam(value="validToFrom",required=false) String validToFrom,@RequestParam(value="validToTo",required=false) String validToTo,
            @RequestParam(value="sort",defaultValue="validTo,asc") String sort) {
        return service.list(auth,page,size,query,validToFrom,validToTo,sort);
    }
    @ExceptionHandler(ReviewExpiryFailure.class) public ResponseEntity<Map<String,String>> failure(ReviewExpiryFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_REVIEW_EXPIRY_FILTER");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"REVIEW_EXPIRY_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
