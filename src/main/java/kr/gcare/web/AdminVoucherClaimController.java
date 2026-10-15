package kr.gcare.web;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.security.SensitiveDataException;
import kr.gcare.service.*;
import kr.gcare.support.FileTransferResponses;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Administrator voucher claim list, detail and CSV export (ICARE-40). Role checks live in the service; the URL ACL also limits /api/admin to ADMIN. */
@RestController @Profile("persistence")
@RequestMapping("/api/admin/voucher-claims")
public class AdminVoucherClaimController {
    private final AdminVoucherClaimService service;
    public AdminVoucherClaimController(AdminVoucherClaimService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping(produces="application/json")
    public Map<String,Object> list(Authentication auth,@RequestParam(value="status",required=false)String status,@RequestParam(value="submittedFrom",required=false)Long from,
            @RequestParam(value="submittedTo",required=false)Long to,@RequestParam(value="memberId",required=false)String memberId,
            @RequestParam(value="categoryCode",required=false)String categoryCode,@RequestParam(value="q",required=false)String q,
            @RequestParam(value="sort",defaultValue="submittedAt,desc")String sort,@RequestParam(value="page",defaultValue="0")int page,@RequestParam(value="size",defaultValue="20")int size) {
        return service.list(auth,status,from,to,memberId,categoryCode,trim(q),sort,page,size);
    }
    @GetMapping(value="/{claimId}",produces="application/json")
    public Map<String,Object> detail(Authentication auth,@PathVariable("claimId")String claimId){return service.detail(auth,claimId);}

    @GetMapping("/export.csv")
    public void export(Authentication auth,@RequestParam(value="status",required=false)String status,@RequestParam(value="submittedFrom",required=false)Long from,
            @RequestParam(value="submittedTo",required=false)Long to,@RequestParam(value="memberId",required=false)String memberId,
            @RequestParam(value="categoryCode",required=false)String categoryCode,@RequestParam(value="q",required=false)String q,HttpServletResponse response) throws IOException {
        List<List<String>> rows=service.exportRows(auth,status,from,to,memberId,categoryCode,trim(q));
        FileTransferResponses.excelCsv(response,"voucher-claims-"+LocalDate.now(AdminVoucherClaimService.ZONE).toString().replace("-",""),AdminVoucherClaimService.EXPORT_HEADERS,rows);
    }
    private static String trim(String value){return value==null?null:value.trim();}

    @ExceptionHandler(VoucherClaimFailure.class) public ResponseEntity<Map<String,Object>> failure(VoucherClaimFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler(SensitiveDataException.class) public ResponseEntity<Map<String,Object>> protection(SensitiveDataException ignored){return error(503,"SENSITIVE_DATA_UNAVAILABLE");}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,Object>> input(Exception ignored){return error(400,AdminVoucherClaimService.INVALID_SEARCH);}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,Object>> storage(Exception ignored){return error(503,"VOUCHER_CLAIM_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,Object>> error(int status,String code) {
        HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");headers.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(Collections.<String,Object>singletonMap("code",code),headers,HttpStatus.valueOf(status));
    }
}
