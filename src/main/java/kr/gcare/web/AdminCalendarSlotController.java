package kr.gcare.web;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController @Profile("persistence")
@RequestMapping(value="/api/admin/calendar-slots",produces="application/json")
public class AdminCalendarSlotController {
    private final CalendarSlotService service;
    public AdminCalendarSlotController(CalendarSlotService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,
        @RequestParam(value="memberId",defaultValue="") String memberId,@RequestParam(value="q",defaultValue="") String search,
        @RequestParam(value="fromAt",required=false) Long from,@RequestParam(value="toAt",required=false) Long to,
        @RequestParam(value="kind",defaultValue="") String kind,@RequestParam(value="status",defaultValue="STORED") String status,
        @RequestParam(value="sort",defaultValue="startAt,asc") String sort,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size){return service.adminList(auth,memberId,search,from,to,kind,status,sort,page,size);}
    @GetMapping("/counts") public Map<String,Object> counts(Authentication auth,@RequestParam(value="memberId",defaultValue="") String memberId,@RequestParam("boundaries") long[] boundaries,
        @RequestParam(value="q",defaultValue="") String search,@RequestParam(value="kind",defaultValue="") String kind,@RequestParam(value="status",defaultValue="STORED") String status){return service.adminCounts(auth,memberId,boundaries,search,kind,status);}
    @GetMapping("/{slotId}") public Map<String,Object> detail(Authentication auth,@PathVariable String slotId){return service.adminDetail(auth,slotId);}
    @PutMapping(value="/{slotId}",consumes="application/json") public ResponseEntity<Map<String,Object>> correct(Authentication auth,@PathVariable String slotId,@RequestBody AdminCalendarCorrectionInput input){Map<String,Object> value=service.adminCorrect(auth,slotId,input);HttpHeaders headers=new HttpHeaders();headers.setETag("\""+value.get("revision")+"\"");headers.setCacheControl("no-store");return new ResponseEntity<>(value,headers,HttpStatus.OK);}
    @DeleteMapping(value="/{slotId}",consumes="application/json") public ResponseEntity<Void> archive(Authentication auth,@PathVariable String slotId,@RequestHeader("If-Match") String etag,@RequestBody AdminCalendarArchiveInput input){
        if(!etag.matches("\"[0-9]{1,19}\""))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");long revision;try{revision=Long.parseLong(etag.substring(1,etag.length()-1));}catch(NumberFormatException failure){throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");}service.adminArchive(auth,slotId,revision,input);return ResponseEntity.noContent().build();
    }
    @GetMapping("/{slotId}/audit") public Map<String,Object> audit(Authentication auth,@PathVariable String slotId,@RequestParam(value="q",defaultValue="") String query,@RequestParam(value="action",defaultValue="") String action,@RequestParam(value="sort",defaultValue="revision,desc") String sort,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size){return service.adminAuditList(auth,slotId,query,action,sort,page,size);}
    @GetMapping("/{slotId}/audit/{auditId}") public Map<String,Object> auditDetail(Authentication auth,@PathVariable String slotId,@PathVariable String auditId){return service.adminAuditDetail(auth,slotId,auditId);}
    @ExceptionHandler(CalendarSlotFailure.class)
    public ResponseEntity<Map<String, String>> failure(CalendarSlotFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "CALENDAR_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_CALENDAR_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "CALENDAR_STORAGE_UNAVAILABLE"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
