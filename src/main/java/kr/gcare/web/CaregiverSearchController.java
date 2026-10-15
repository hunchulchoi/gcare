package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

/** GET /api/caregivers: approved caregiver search for USER members. Read-only; conditions are query parameters. */
@RestController @Profile("persistence") @RequestMapping(produces="application/json")
public class CaregiverSearchController {
    private final CaregiverSearchService service;
    public CaregiverSearchController(CaregiverSearchService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping("/api/caregivers") public Map<String,Object> search(Authentication auth,@RequestParam Map<String,String> params){return service.search(auth,params);}
    @ExceptionHandler(CaregiverPublicProfileFailure.class) public ResponseEntity<Map<String,String>> failure(CaregiverPublicProfileFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"CAREGIVER_SEARCH_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
