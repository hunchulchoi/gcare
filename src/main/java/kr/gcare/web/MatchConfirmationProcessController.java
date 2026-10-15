package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.MatchConfirmationProcessService;
import kr.gcare.service.MatchRequestFailure;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

/** ICARE-26: administrator run of the confirmation reminders and the automatic cancellation. The server clock decides the time; the request carries none. */
@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/match-confirmations",produces="application/json")
public class MatchConfirmationProcessController {
    private final MatchConfirmationProcessService service;
    public MatchConfirmationProcessController(MatchConfirmationProcessService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @PostMapping("/process") public Map<String,Object> process(Authentication auth){return service.process(auth);}
    /** Two runs creating the same notice at once: the unique business key rejects the second one; running again reports it as already notified. */
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"MATCH_CONFIRMATION_CONFLICT");}
    @ExceptionHandler(MatchRequestFailure.class) public ResponseEntity<Map<String,String>> failure(MatchRequestFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"MATCH_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
