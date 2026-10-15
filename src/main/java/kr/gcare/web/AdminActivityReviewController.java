package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/activity-reviews",produces="application/json")
public class AdminActivityReviewController {
    private final AdminActivityReviewService service;
    public AdminActivityReviewController(AdminActivityReviewService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,@RequestParam(value="activityReport",defaultValue="")String activityReport,
        @RequestParam(value="review",defaultValue="")String review,@RequestParam(value="mismatch",defaultValue="")String mismatch,@RequestParam(value="careEndFrom",required=false)Long from,
        @RequestParam(value="careEndTo",required=false)Long to,@RequestParam(value="q",defaultValue="")String q,
        @RequestParam(value="sort",defaultValue="careEndAt,desc")String sort,@RequestParam(value="page",defaultValue="0")int page,
        @RequestParam(value="size",defaultValue="20")int size,HttpServletRequest request){
        boolean nameFilterPresent=request.getParameterMap().containsKey("name")||request.getParameterMap().containsKey("displayName");
        return service.list(auth,activityReport,review,mismatch,from,to,q.trim(),sort,nameFilterPresent,page,size);
    }
    @ExceptionHandler(MatchRequestFailure.class) public ResponseEntity<Map<String,String>> failure(MatchRequestFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"ACTIVITY_REVIEW_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
