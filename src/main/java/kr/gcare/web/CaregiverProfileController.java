package kr.gcare.web;

import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletRequest;
import java.net.URI;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.CaregiverProfileFailure;
import kr.gcare.service.CaregiverProfileInput;
import kr.gcare.service.CaregiverProfileService;
import kr.gcare.service.ConsentFailure;
import kr.gcare.service.ProfileSubmissionInput;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping(produces="application/json")
@Profile("persistence")
public class CaregiverProfileController {
    private final CaregiverProfileService service;
    public CaregiverProfileController(CaregiverProfileService service) { this.service = service; }

    @ModelAttribute public void cache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/api/caregiver/profile")
    public Map<String,Object> own(Authentication authentication,HttpServletResponse response) {
        Map<String,Object> result=service.own(authentication);
        response.setHeader("ETag","\""+result.get("revision")+"\"");return result;
    }
    @PutMapping(value="/api/caregiver/profile",consumes="application/json")
    public Map<String,Object> replace(Authentication authentication,@RequestBody CaregiverProfileInput input,HttpServletResponse response) {
        Map<String,Object> result=service.replace(authentication,input);
        response.setHeader("ETag","\""+result.get("revision")+"\"");return result;
    }
    @DeleteMapping("/api/caregiver/profile")
    public ResponseEntity<Void> clear(Authentication authentication,@RequestHeader("If-Match") String etag) {
        if(!etag.matches("\"[0-9]{1,19}\""))throw new CaregiverProfileFailure(400,"INVALID_PROFILE_REVISION");
        long revision;
        try { revision=Long.parseLong(etag.substring(1,etag.length()-1)); }
        catch(NumberFormatException failure) { throw new CaregiverProfileFailure(400,"INVALID_PROFILE_REVISION"); }
        service.clear(authentication,revision);return ResponseEntity.noContent().build();
    }
    @GetMapping("/api/caregiver/profile/form-policy")
    public Map<String,Object> formPolicy(Authentication authentication) { return service.formPolicy(authentication); }
    @PostMapping(value="/api/caregiver/profile/submissions",consumes="application/json")
    public ResponseEntity<Map<String,Object>> submit(Authentication authentication,@RequestHeader("Idempotency-Key") String key,
            @RequestBody ProfileSubmissionInput input,HttpServletRequest request) {
        Map<String,Object> result=service.submit(authentication,key,input);HttpHeaders headers=new HttpHeaders();
        headers.setLocation(URI.create(request.getContextPath()+"/api/caregiver/profile/submissions/"+result.get("submissionId")));
        headers.setCacheControl("no-store");return new ResponseEntity<>(result,headers,HttpStatus.CREATED);
    }
    @GetMapping("/api/caregiver/profile/submissions")
    public Map<String,Object> submissions(Authentication authentication,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String query,
            @RequestParam(value="policyVersion",defaultValue="") String policyVersion,
            @RequestParam(value="sourceRevision",required=false) Long sourceRevision,
            @RequestParam(value="sort",defaultValue="submissionNo,desc") String sort) {
        return service.submissions(authentication,page,size,query,policyVersion,sourceRevision,sort);
    }
    @GetMapping("/api/caregiver/profile/submissions/{submissionId}")
    public Map<String,Object> submission(Authentication authentication,@PathVariable("submissionId") String id) {
        return service.submission(authentication,id);
    }
    @GetMapping("/api/admin/profile-submissions")
    public Map<String,Object> administrativeSubmissions(Authentication authentication,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String query,@RequestParam(value="memberId",defaultValue="") String memberId,
            @RequestParam(value="policyVersion",defaultValue="") String policyVersion,
            @RequestParam(value="submittedFrom",defaultValue="") String submittedFrom,
            @RequestParam(value="submittedBefore",defaultValue="") String submittedBefore,
            @RequestParam(value="sort",defaultValue="submittedAt,desc") String sort) {
        return service.adminSubmissions(authentication,page,size,query,memberId,policyVersion,submittedFrom,submittedBefore,sort);
    }
    @GetMapping("/api/admin/profile-submissions/{submissionId}")
    public Map<String,Object> administrativeSubmission(Authentication authentication,@PathVariable("submissionId") String id) {
        return service.adminSubmission(authentication,id);
    }

    @ExceptionHandler(CaregiverProfileFailure.class)
    public ResponseEntity<Map<String, String>> failure(CaregiverProfileFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "PROFILE_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_PROFILE_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "PROFILE_STORAGE_UNAVAILABLE"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
