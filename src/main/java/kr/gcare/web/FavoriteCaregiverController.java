package kr.gcare.web;

import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

/** USER favorite caregivers. PUT and DELETE are idempotent; the caller never supplies a member identifier. */
@RestController @Profile("persistence") @RequestMapping(produces="application/json")
public class FavoriteCaregiverController {
    private final FavoriteCaregiverService service;
    public FavoriteCaregiverController(FavoriteCaregiverService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping("/api/user/favorite-caregivers") public Map<String,Object> list(Authentication auth,@RequestParam Map<String,String> params){return service.list(auth,params);}
    @PutMapping("/api/user/favorite-caregivers/{caregiverId}") public Map<String,Object> add(Authentication auth,@PathVariable("caregiverId") String id) {
        try{return service.add(auth,id);}
        catch(DataIntegrityViolationException duplicate){return service.add(auth,id);} // concurrent add of the same pair: the unique key kept one row, so the repeat is a no-op
    }
    @DeleteMapping("/api/user/favorite-caregivers/{caregiverId}") @ResponseStatus(HttpStatus.NO_CONTENT) public void remove(Authentication auth,@PathVariable("caregiverId") String id){service.remove(auth,id);}
    @ExceptionHandler(CaregiverPublicProfileFailure.class) public ResponseEntity<Map<String,String>> failure(CaregiverPublicProfileFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class}) public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"FAVORITE_CAREGIVER_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
