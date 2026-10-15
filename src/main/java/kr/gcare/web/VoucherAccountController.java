package kr.gcare.web;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import javax.persistence.OptimisticLockException;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.*;
import kr.gcare.support.FileTransferResponses;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController @Profile("persistence")
@RequestMapping(produces="application/json")
public class VoucherAccountController {
    private final VoucherAccountService service;private final VoucherAccountProofService proofs;
    public VoucherAccountController(VoucherAccountService service,VoucherAccountProofService proofs){this.service=service;this.proofs=proofs;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping("/api/user/voucher-account")
    public Map<String,Object> own(Authentication auth){return service.own(auth);}

    @PutMapping(value="/api/user/voucher-account",consumes="application/json")
    public Map<String,Object> save(Authentication auth,@RequestBody VoucherAccountInput input){return service.save(auth,input);}

    @GetMapping("/api/admin/voucher-accounts/{memberId}")
    public Map<String,Object> adminDetail(Authentication auth,@PathVariable("memberId") String memberId){return service.adminDetail(auth,memberId);}

    @PostMapping(value="/api/user/voucher-account/proofs",consumes="multipart/form-data")
    public ResponseEntity<Map<String,Object>> uploadProof(Authentication auth,MultipartHttpServletRequest request) {
        CsrfToken csrf=(CsrfToken)request.getAttribute(CsrfToken.class.getName());
        Map<String,String[]> parameters=request.getParameterMap();
        boolean validParameters=parameters.isEmpty()||csrf!=null&&parameters.size()==1&&parameters.containsKey(csrf.getParameterName())&&parameters.get(csrf.getParameterName()).length==1;
        if(!validParameters||request.getMultiFileMap().size()!=1||request.getFiles("file").size()!=1) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_PROOF_MULTIPART");
        Map<String,Object> result=proofs.upload(auth,request.getFile("file"));
        HttpHeaders headers=new HttpHeaders();
        headers.setLocation(URI.create(request.getContextPath()+"/api/user/voucher-account/proofs/"+result.get("proofId")+"/content"));
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(result,headers,HttpStatus.CREATED);
    }

    @PostMapping("/api/user/voucher-account/proofs/{proofId}/inspection")
    public Map<String,Object> inspect(Authentication auth,@PathVariable("proofId") String proofId){return proofs.inspect(auth,proofId);}

    @GetMapping(value="/api/user/voucher-account/proofs/{proofId}/content",produces={"application/json","application/pdf","image/png","image/jpeg"})
    public void content(Authentication auth,@PathVariable("proofId") String proofId,@RequestParam(value="variant",required=false) String variant,HttpServletResponse response) throws IOException {
        write(response,proofs.own(auth,proofId,variant));
    }

    @GetMapping(value="/api/admin/voucher-accounts/{memberId}/proofs/{proofId}/content",produces={"application/json","application/pdf","image/png","image/jpeg"})
    public void adminContent(Authentication auth,@PathVariable("memberId") String memberId,@PathVariable("proofId") String proofId,
            @RequestParam(value="variant",required=false) String variant,HttpServletResponse response) throws IOException {
        write(response,proofs.adminContent(auth,memberId,proofId,variant));
    }

    private void write(HttpServletResponse response,VoucherAccountProofService.Content content) throws IOException {
        try { FileTransferResponses.attachment(response,content.mediaType,content.filename,content.body()); }
        finally { content.clear(); }
    }

    @ExceptionHandler(VoucherAccountFailure.class)
    public ResponseEntity<Map<String,String>> failure(VoucherAccountFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(ConsentFailure.class)
    public ResponseEntity<Map<String,String>> consent(ConsentFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(CredentialFailure.class)
    public ResponseEntity<Map<String,String>> upload(CredentialFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,String>> oversized(Exception ignored){return error(413,"CREDENTIAL_FILE_TOO_LARGE");}
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Map<String,String>> multipart(Exception ignored){return error(400,"INVALID_VOUCHER_PROOF_MULTIPART");}
    @ExceptionHandler(SensitiveDataException.class)
    public ResponseEntity<Map<String,String>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({OptimisticLockException.class,OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception ignored){return error(409,"VOUCHER_ACCOUNT_WRITE_CONFLICT");}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,String>> input(Exception ignored){return error(400,"INVALID_VOUCHER_ACCOUNT_REQUEST");}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,String>> storage(Exception ignored){return error(503,"VOUCHER_ACCOUNT_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,String>> error(int status,String code){
        return new ResponseEntity<>(Collections.singletonMap("code",code),HttpStatus.valueOf(status));
    }
}
