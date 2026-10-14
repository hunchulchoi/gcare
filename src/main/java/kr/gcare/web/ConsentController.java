package kr.gcare.web;

import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.persistence.consent.*;
import kr.gcare.service.ConsentFailure;
import kr.gcare.service.ConsentService;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.HandlerMapping;

@RestController
@RequestMapping(produces="application/json")
@Profile("persistence")
public class ConsentController {
    private final ConsentService service;
    public ConsentController(ConsentService service) { this.service = service; }

    public static class Change {
        public Integer documentVersion;
        public ConsentState state;
        public Long expectedRevision;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/api/me/consents")
    public List<Map<String, Object>> own(Authentication authentication) {
        return service.ownConsents(authentication);
    }

    @GetMapping("/api/me/consents/{itemCode}")
    public Map<String, Object> ownItem(Authentication authentication, @PathVariable String itemCode) {
        return service.ownConsent(authentication, itemCode);
    }

    @PutMapping(value = "/api/me/consents/{itemCode}", consumes = "application/json")
    public Consent change(Authentication authentication, @PathVariable String itemCode, @RequestBody Change change) {
        return service.changeOwn(authentication, itemCode, change.documentVersion, change.state, change.expectedRevision);
    }

    @GetMapping("/api/me/consents/{itemCode}/history")
    public List<ConsentHistory> ownHistory(Authentication authentication, @PathVariable String itemCode,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.ownHistory(authentication, itemCode, page, size);
    }

    @GetMapping("/api/admin/members/{memberId}/consents")
    public List<Consent> adminCurrent(Authentication authentication, @PathVariable String memberId) {
        return service.adminCurrent(authentication, memberId);
    }

    @GetMapping({"/api/admin/consents", "/api/admin/consent-history"})
    public Map<String, Object> adminPage(Authentication authentication, javax.servlet.http.HttpServletRequest request,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "memberId", defaultValue = "") String memberId,
            @RequestParam(value = "itemCode", defaultValue = "") String itemCode,
            @RequestParam(value = "state", required = false) ConsentState state,
            @RequestParam(value = "sort", defaultValue = "changedAt,desc") String sort,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        boolean history = "/api/admin/consent-history".equals(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        return service.adminPage(authentication, history, query, memberId, itemCode, state, sort, page, size);
    }

    @GetMapping("/api/admin/members/{memberId}/consents/{itemCode}/history")
    public List<ConsentHistory> adminHistory(Authentication authentication, @PathVariable String memberId,
            @PathVariable String itemCode, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.adminHistory(authentication, memberId, itemCode, page, size);
    }

    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> failure(ConsentFailure failure) {
        return error(failure.getStatus(), failure.getCode());
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class,
        DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) {
        return error(409, "CONSENT_WRITE_CONFLICT");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> invalidInput(Exception ignored) {
        return error(400, "INVALID_CONSENT_REQUEST");
    }

    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> unavailable(Exception ignored) {
        return error(503, "CONSENT_STORAGE_UNAVAILABLE");
    }

    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
