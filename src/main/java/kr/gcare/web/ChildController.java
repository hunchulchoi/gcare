package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.ChildFailure;
import kr.gcare.service.ChildInput;
import kr.gcare.service.ChildService;
import kr.gcare.service.ConsentFailure;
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
public class ChildController {
    private final ChildService service;
    public ChildController(ChildService service) { this.service = service; }

    @ModelAttribute public void cache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/api/children")
    public List<Map<String, Object>> list(Authentication authentication) { return service.list(authentication); }

    @GetMapping("/api/children/form-policy")
    public Map<String, Object> formPolicy(Authentication authentication) { return service.formPolicy(authentication); }

    @GetMapping("/api/children/{childId}")
    public Map<String, Object> detail(Authentication authentication, @PathVariable("childId") String childId,
            HttpServletResponse response) {
        Map<String, Object> child = service.detail(authentication, childId);
        response.setHeader("ETag", "\"" + child.get("revision") + "\"");
        return child;
    }

    @PostMapping(value = "/api/children", consumes = "application/json")
    public ResponseEntity<Map<String, Object>> create(Authentication authentication,
            @RequestHeader("Idempotency-Key") String key, @RequestBody ChildInput input, HttpServletRequest request) {
        Map<String, Object> child = service.create(authentication, key, input);
        HttpHeaders headers = new HttpHeaders();
        headers.setLocation(URI.create(request.getContextPath() + "/api/children/" + child.get("childId")));
        headers.setETag("\"" + child.get("revision") + "\"");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(child, headers, HttpStatus.CREATED);
    }

    @PutMapping(value = "/api/children/{childId}", consumes = "application/json")
    public Map<String, Object> replace(Authentication authentication, @PathVariable("childId") String childId,
            @RequestBody ChildInput input, HttpServletResponse response) {
        Map<String, Object> child = service.replace(authentication, childId, input);
        response.setHeader("ETag", "\"" + child.get("revision") + "\"");
        return child;
    }

    @DeleteMapping("/api/children/{childId}")
    public ResponseEntity<Void> archive(Authentication authentication, @PathVariable("childId") String childId,
            @RequestHeader("If-Match") String etag) {
        if (!etag.matches("\"[0-9]{1,19}\"")) throw new ChildFailure(400, "INVALID_CHILD_REVISION");
        long revision;
        try { revision = Long.parseLong(etag.substring(1, etag.length() - 1)); }
        catch (NumberFormatException failure) { throw new ChildFailure(400, "INVALID_CHILD_REVISION"); }
        service.archive(authentication, childId, revision);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ChildFailure.class)
    public ResponseEntity<Map<String, String>> failure(ChildFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "CHILD_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_CHILD_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "CHILD_STORAGE_UNAVAILABLE"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
