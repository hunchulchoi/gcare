package kr.gcare.web;

import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import java.net.URI;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.CredentialFailure;
import kr.gcare.service.CredentialService;
import kr.gcare.service.ConsentFailure;
import kr.gcare.service.CredentialSelectionInput;
import kr.gcare.service.CredentialInspectionWorkflow;
import kr.gcare.service.CredentialInspectionTransactions;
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
public class CredentialController {
    private final CredentialService service;
    private final CredentialInspectionWorkflow workflow;
    private final CredentialInspectionTransactions inspections;
    private final kr.gcare.service.CredentialContentService contents;
    public CredentialController(CredentialService service,CredentialInspectionWorkflow workflow,CredentialInspectionTransactions inspections,kr.gcare.service.CredentialContentService contents) { this.service = service;this.workflow=workflow;this.inspections=inspections;this.contents=contents; }

    @ModelAttribute public void cache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @PostMapping(value="/api/caregiver/credentials/{type}/versions",consumes="multipart/form-data")
    public ResponseEntity<Map<String,Object>> upload(Authentication authentication,@PathVariable("type") String type,
            @RequestHeader("Idempotency-Key") String key,org.springframework.web.multipart.MultipartHttpServletRequest request) {
        org.springframework.security.web.csrf.CsrfToken csrf=(org.springframework.security.web.csrf.CsrfToken)request.getAttribute(org.springframework.security.web.csrf.CsrfToken.class.getName());
        Map<String,String[]> parameters=request.getParameterMap();
        boolean validParameters=parameters.isEmpty()||csrf!=null&&parameters.size()==1
            &&parameters.containsKey(csrf.getParameterName())&&parameters.get(csrf.getParameterName()).length==1;
        if(!validParameters||request.getMultiFileMap().size()!=1
                ||request.getFiles("file").size()!=1)throw new CredentialFailure(400,"INVALID_CREDENTIAL_MULTIPART");
        Map<String,Object> result=service.upload(authentication,type,key,request.getFile("file"));HttpHeaders headers=new HttpHeaders();
        headers.setLocation(URI.create(request.getContextPath()+"/api/caregiver/credentials/versions/"+result.get("credentialId")));
        headers.setCacheControl("no-store");return new ResponseEntity<>(result,headers,HttpStatus.CREATED);
    }
    @GetMapping("/api/caregiver/credentials")
    public Map<String,Object> list(Authentication authentication,@RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size,@RequestParam(value="q",defaultValue="") String q,
            @RequestParam(value="documentType",defaultValue="") String type,@RequestParam(value="scanStatus",defaultValue="") String status,
            @RequestParam(value="archive",defaultValue="ALL") String archive,@RequestParam(value="sort",defaultValue="createdAt,desc") String sort){return service.list(authentication,page,size,q,type,status,archive,sort);}
    @GetMapping("/api/caregiver/credentials/form-policy")
    public Map<String,Object> formPolicy(Authentication auth){return service.formPolicy(auth);}
    @GetMapping("/api/caregiver/credentials/versions/{id}")
    public Map<String,Object> detail(Authentication authentication,@PathVariable("id") String id){return service.detail(authentication,id);}
    @GetMapping(value="/api/caregiver/credentials/versions/{id}/content",produces={"application/json","application/pdf","image/png","image/jpeg"})
    public void content(Authentication authentication,@PathVariable("id") String id,@RequestParam(value="variant",required=false) String variant,HttpServletResponse response) throws java.io.IOException {
        write(response,contents.own(authentication,id,variant));
    }
    @GetMapping(value="/api/admin/profile-submissions/{submissionId}/credentials/{id}/content",produces={"application/json","application/pdf","image/png","image/jpeg"})
    public void submittedContent(Authentication authentication,@PathVariable("submissionId") String submission,@PathVariable("id") String id,@RequestParam(value="variant",required=false) String variant,HttpServletResponse response) throws java.io.IOException {
        write(response,contents.submitted(authentication,submission,id,variant));
    }
    private void write(HttpServletResponse response,kr.gcare.service.CredentialContentService.Content content) throws java.io.IOException {
        try {kr.gcare.support.FileTransferResponses.attachment(response,content.mediaType,content.filename,content.body());}
        finally {content.clear();}
    }
    @PostMapping(value="/api/caregiver/credentials/versions/{id}/inspections",consumes="application/json")
    public Map<String,Object> inspect(Authentication auth,@PathVariable("id") String id,@RequestHeader("Idempotency-Key") String key,@RequestBody kr.gcare.service.ProfileSubmissionInput input){
        if(input==null||input.expectedRevision==null||input.expectedRevision<0)throw new CredentialFailure(400,"INVALID_CREDENTIAL_REVISION");
        return workflow.inspect(auth,id,key,input.expectedRevision);
    }
    @GetMapping("/api/caregiver/credentials/versions/{id}/inspections")
    public Map<String,Object> inspectionHistory(Authentication auth,@PathVariable("id") String id,@RequestParam(value="page",defaultValue="0") int page,@RequestParam(value="size",defaultValue="20") int size,
            @RequestParam(value="q",defaultValue="") String q,@RequestParam(value="outcome",defaultValue="") String outcome,@RequestParam(value="policyVersion",defaultValue="") String policy,@RequestParam(value="sort",defaultValue="startedAt,desc") String sort){return inspections.history(auth,id,page,size,q,outcome,policy,sort);}
    @GetMapping("/api/caregiver/credentials/{type}/selection")
    public Map<String,Object> selection(Authentication auth,@PathVariable("type") String type){return service.selection(auth,type);}
    @PutMapping(value="/api/caregiver/credentials/{type}/selection",consumes="application/json")
    public Map<String,Object> select(Authentication auth,@PathVariable("type") String type,@RequestBody CredentialSelectionInput input){return service.select(auth,type,input);}
    @DeleteMapping("/api/caregiver/credentials/versions/{id}")
    public ResponseEntity<Void> archive(Authentication auth,@PathVariable("id") String id,@RequestHeader("If-Match") String etag){
        if(!etag.matches("\"[0-9]{1,19}\""))throw new CredentialFailure(400,"INVALID_CREDENTIAL_REVISION");
        long revision;
        try {revision=Long.parseLong(etag.substring(1,etag.length()-1));}
        catch(NumberFormatException failure){throw new CredentialFailure(400,"INVALID_CREDENTIAL_REVISION");}
        service.archive(auth,id,revision);return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(CredentialFailure.class)
    public ResponseEntity<Map<String, String>> failure(CredentialFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String, String>> consent(ConsentFailure failure) { return error(failure.getStatus(), failure.getCode()); }
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String, String>> protection(SensitiveDataException ignored) { return error(503, "SENSITIVE_DATA_UNAVAILABLE"); }
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, String>> conflict(Exception ignored) { return error(409, "CREDENTIAL_WRITE_CONFLICT"); }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    public ResponseEntity<Map<String, String>> input(Exception ignored) { return error(400, "INVALID_CREDENTIAL_REQUEST"); }
    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> storage(Exception ignored) { return error(503, "CREDENTIAL_STORAGE_UNAVAILABLE"); }
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,String>> oversized(Exception ignored) { return error(413,"CREDENTIAL_FILE_TOO_LARGE"); }
    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    public ResponseEntity<Map<String,String>> multipart(Exception ignored) { return error(400,"INVALID_CREDENTIAL_MULTIPART"); }
    private ResponseEntity<Map<String, String>> error(int status, String code) {
        return new ResponseEntity<>(Collections.singletonMap("code", code), HttpStatus.valueOf(status));
    }
}
