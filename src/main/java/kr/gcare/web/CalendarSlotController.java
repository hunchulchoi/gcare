package kr.gcare.web;
import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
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
@RequestMapping(value="/api/caregiver/calendar-slots",produces="application/json")
public class CalendarSlotController {
    private final CalendarSlotService service;
    public CalendarSlotController(CalendarSlotService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> list(Authentication auth,
        @RequestParam(value="q",defaultValue="") String search,@RequestParam(value="fromAt",required=false) Long from,@RequestParam(value="toAt",required=false) Long to,
        @RequestParam(value="kind",defaultValue="") String kind,@RequestParam(value="status",defaultValue="STORED") String status,
        @RequestParam(value="sort",defaultValue="startAt,asc") String sort,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size){return service.list(auth,search,from,to,kind,status,sort,page,size);}
    @GetMapping("/counts") public Map<String,Object> counts(Authentication auth,@RequestParam("boundaries") long[] boundaries,
        @RequestParam(value="q",defaultValue="") String search,@RequestParam(value="kind",defaultValue="") String kind,@RequestParam(value="status",defaultValue="STORED") String status){return service.counts(auth,boundaries,search,kind,status);}
    @GetMapping("/{slotId}") public Map<String,Object> detail(Authentication auth,@PathVariable String slotId,HttpServletResponse response){Map<String,Object> v=service.detail(auth,slotId);response.setHeader("ETag","\""+v.get("revision")+"\"");return v;}
    @PutMapping(value="/{slotId}",consumes="application/json") public ResponseEntity<Map<String,Object>> save(Authentication auth,@PathVariable String slotId,@RequestBody CalendarSlotInput input,HttpServletRequest request){CalendarSlotService.Saved saved=service.save(auth,slotId,input);HttpHeaders headers=new HttpHeaders();headers.setETag("\""+saved.value.get("revision")+"\"");headers.setCacheControl("no-store");if(saved.created)headers.setLocation(URI.create(request.getContextPath()+"/api/caregiver/calendar-slots/"+slotId));return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);}
    @DeleteMapping("/{slotId}") public ResponseEntity<Void> archive(Authentication auth,@PathVariable String slotId,@RequestHeader("If-Match") String etag){
        if(!etag.matches("\"[0-9]{1,19}\""))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");long revision;try{revision=Long.parseLong(etag.substring(1,etag.length()-1));}catch(NumberFormatException f){throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");}service.archive(auth,slotId,revision);return ResponseEntity.noContent().build();
    }
    @GetMapping("/{slotId}/history") public Map<String,Object> history(Authentication auth,@PathVariable String slotId,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size){return service.history(auth,slotId,page,size);}
    @GetMapping("/{slotId}/history/{snapshotId}") public Map<String,Object> snapshot(Authentication auth,@PathVariable String slotId,@PathVariable String snapshotId){return service.historyDetail(auth,slotId,snapshotId);}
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
