package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.CareDemandFailure;
import kr.gcare.service.CareDemandInput;
import kr.gcare.service.CareDemandService;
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
public class CareDemandController {
    private final CareDemandService service;
    public CareDemandController(CareDemandService service) { this.service = service; }

    @ModelAttribute public void cache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/api/care-demands")
    public List<Map<String, Object>> list(Authentication authentication) { return service.list(authentication); }
    @GetMapping("/api/care-demands/form-policy")
    public Map<String,Object> formPolicy(Authentication authentication){return service.formPolicy(authentication);}

    @GetMapping("/api/care-demands/{demandId}")
    public Map<String, Object> detail(Authentication authentication, @PathVariable("demandId") String demandId,
            HttpServletResponse response) {
        Map<String, Object> demand = service.detail(authentication, demandId);
        response.setHeader("ETag", "\"" + demand.get("revision") + "\"");
        return demand;
    }

    @GetMapping("/api/care-demands/{demandId}/snapshots")
    public Map<String,Object> snapshots(Authentication authentication,@PathVariable("demandId") String demandId,
            @RequestParam(value="q",required=false) String q,@RequestParam(value="capturedFrom",required=false) String capturedFrom,
            @RequestParam(value="capturedTo",required=false) String capturedTo,@RequestParam(value="sort",required=false) String sort,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size) {
        return service.snapshots(authentication,demandId,q,capturedFrom,capturedTo,sort,page,size);
    }
    @GetMapping("/api/care-demands/{demandId}/snapshots/{snapshotId}")
    public Map<String,Object> snapshot(Authentication authentication,@PathVariable("demandId") String demandId,
            @PathVariable("snapshotId") String snapshotId) {
        return service.snapshot(authentication,demandId,snapshotId);
    }

    @PostMapping(value = "/api/care-demands", consumes = "application/json")
    public ResponseEntity<Map<String, Object>> create(Authentication authentication,
            @RequestHeader("Idempotency-Key") String key, @RequestBody CareDemandInput input, HttpServletRequest request) {
        Map<String, Object> demand = service.create(authentication, key, input);
        HttpHeaders headers = new HttpHeaders();
        headers.setLocation(URI.create(request.getContextPath() + "/api/care-demands/" + demand.get("demandId")));
        headers.setETag("\"" + demand.get("revision") + "\"");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(demand, headers, HttpStatus.CREATED);
    }

    @PutMapping(value = "/api/care-demands/{demandId}", consumes = "application/json")
    public Map<String, Object> replace(Authentication authentication, @PathVariable("demandId") String demandId,
            @RequestBody CareDemandInput input, HttpServletResponse response) {
        Map<String, Object> demand = service.replace(authentication, demandId, input);
        response.setHeader("ETag", "\"" + demand.get("revision") + "\"");
        return demand;
    }

    @DeleteMapping("/api/care-demands/{demandId}")
    public ResponseEntity<Void> archive(Authentication authentication, @PathVariable("demandId") String demandId,
            @RequestHeader("If-Match") String etag) {
        if (!etag.matches("\"[0-9]{1,19}\"")) throw new CareDemandFailure(400, "INVALID_DEMAND_REVISION");
        long revision;
        try { revision = Long.parseLong(etag.substring(1, etag.length() - 1)); }
        catch (NumberFormatException failure) { throw new CareDemandFailure(400, "INVALID_DEMAND_REVISION"); }
        service.archive(authentication, demandId, revision);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(CareDemandFailure.class)
    public ResponseEntity<Map<String, String>> failure(CareDemandFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "DEMAND_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_DEMAND_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "DEMAND_STORAGE_UNAVAILABLE"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
