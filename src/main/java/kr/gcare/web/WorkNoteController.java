package kr.gcare.web;

import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
import kr.gcare.service.*;
import kr.gcare.security.SensitiveDataException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Append-only work-note timeline. There is intentionally no update or delete mapping. */
@RestController @Profile("persistence")
@RequestMapping(value="/api/work-notes",produces="application/json")
public class WorkNoteController {
    private final WorkNoteService service;
    public WorkNoteController(WorkNoteService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
    @GetMapping public Map<String,Object> timeline(Authentication auth,@RequestParam("subjectType") String type,@RequestParam("subjectId") String subjectId,
            @RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size) {
        return service.timeline(auth,type,subjectId,page,size);
    }
    @GetMapping("/{noteId}") public Map<String,Object> detail(Authentication auth,@PathVariable("noteId") String noteId){return service.detail(auth,noteId);}
    @PostMapping(consumes="application/json") public ResponseEntity<Map<String,Object>> append(Authentication auth,@RequestHeader("Idempotency-Key") String key,
            @RequestBody WorkNoteInput input,HttpServletRequest request) {
        WorkNoteService.Saved saved=service.append(auth,key,input);HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/work-notes/"+saved.value.get("noteId")));
        return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @ExceptionHandler(WorkNoteFailure.class) public ResponseEntity<Map<String,String>> failure(WorkNoteFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"WORK_NOTE_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_WORK_NOTE_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"WORK_NOTE_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
