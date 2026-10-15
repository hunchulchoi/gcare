package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.NextDayNoticeFailure;
import kr.gcare.service.NextDayNoticeService;
import kr.gcare.service.NextDayReminderInput;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/next-day-notices",produces="application/json")
public class NextDayNoticeController {
    private final NextDayNoticeService service;
    public NextDayNoticeController(NextDayNoticeService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @PostMapping("/process") public Map<String,Object> process(Authentication auth,@RequestParam(value="date",required=false) String date){return service.process(auth,date);}
    @PostMapping(value="/reminders",consumes="application/json") public Map<String,Object> reminders(Authentication auth,@RequestBody NextDayReminderInput input){return service.remind(auth,input);}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<Map<String,String>> unreadable(Exception ignored){return error(400,"INVALID_NEXT_DAY_REMINDER");}
    /** Two runs creating the same reminder at once: the unique business key rejects the second one; running again reports it as already notified. */
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"NEXT_DAY_NOTICE_CONFLICT");}
    @ExceptionHandler(NextDayNoticeFailure.class) public ResponseEntity<Map<String,String>> failure(NextDayNoticeFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"NEXT_DAY_NOTICE_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
