package kr.gcare.web;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import javax.persistence.*;
import javax.servlet.http.*;
import kr.gcare.service.*;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.support.FileTransferResponses;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.*;

/** Attachments of work notes. Identifiers are in the path; file names and content never appear in a URL. */
@RestController @Profile("persistence")
@RequestMapping(value="/api/work-notes/{noteId}/attachments")
public class WorkNoteAttachmentController {
    private final WorkNoteAttachmentService service;
    public WorkNoteAttachmentController(WorkNoteAttachmentService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @PostMapping(consumes="multipart/form-data",produces="application/json")
    public ResponseEntity<Map<String,Object>> upload(Authentication auth,@PathVariable("noteId") String noteId,@RequestHeader("Idempotency-Key") String key,
            MultipartHttpServletRequest request) {
        org.springframework.security.web.csrf.CsrfToken csrf=(org.springframework.security.web.csrf.CsrfToken)request.getAttribute(org.springframework.security.web.csrf.CsrfToken.class.getName());
        Map<String,String[]> parameters=request.getParameterMap();
        boolean validParameters=parameters.isEmpty()||csrf!=null&&parameters.size()==1&&parameters.containsKey(csrf.getParameterName())&&parameters.get(csrf.getParameterName()).length==1;
        if(!validParameters||request.getMultiFileMap().size()!=1||request.getFiles("file").size()!=1)throw new WorkNoteFailure(400,"INVALID_WORK_NOTE_ATTACHMENT");
        WorkNoteAttachmentService.Saved saved=service.upload(auth,noteId,key,request.getFile("file"));
        HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");
        headers.setLocation(URI.create(request.getContextPath()+"/api/work-notes/"+noteId+"/attachments/"+saved.value.get("attachmentId")+"/content"));
        return new ResponseEntity<>(saved.value,headers,saved.created?HttpStatus.CREATED:HttpStatus.OK);
    }
    @PostMapping(value="/{id}/inspection",produces="application/json")
    public Map<String,Object> inspect(Authentication auth,@PathVariable("noteId") String noteId,@PathVariable("id") String id){return service.inspect(auth,noteId,id);}
    @GetMapping(value="/{id}/content",produces={"application/json","application/pdf","image/png","image/jpeg"})
    public void content(Authentication auth,@PathVariable("noteId") String noteId,@PathVariable("id") String id,
            @RequestParam(value="variant",required=false) String variant,HttpServletResponse response) throws IOException {
        WorkNoteAttachmentService.Content content=service.download(auth,noteId,id,variant);
        try {FileTransferResponses.attachment(response,content.mediaType,content.filename,content.body());}
        finally {content.clear();}
    }

    @ExceptionHandler(WorkNoteFailure.class) public ResponseEntity<Map<String,String>> failure(WorkNoteFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(ConsentFailure.class) public ResponseEntity<Map<String,String>> consent(ConsentFailure f){return error(f.getStatus(),f.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"WORK_NOTE_ATTACHMENT_WRITE_CONFLICT");}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_WORK_NOTE_ATTACHMENT");}
    @ExceptionHandler(MaxUploadSizeExceededException.class) public ResponseEntity<Map<String,String>> oversized(Exception ignored){return error(413,"WORK_NOTE_ATTACHMENT_TOO_LARGE");}
    @ExceptionHandler(MultipartException.class) public ResponseEntity<Map<String,String>> multipart(Exception ignored){return error(400,"INVALID_WORK_NOTE_ATTACHMENT");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"WORK_NOTE_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));}
}
