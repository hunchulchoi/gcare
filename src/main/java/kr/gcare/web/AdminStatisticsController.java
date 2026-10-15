package kr.gcare.web;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import javax.persistence.PersistenceException;
import javax.servlet.http.HttpServletResponse;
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

/** ADMIN-only operational statistics (ICARE-44/45): summary, distributions and CSV with the same filters. Read only. */
@RestController @Profile("persistence")
@RequestMapping("/api/admin/statistics")
public class AdminStatisticsController {
    private final OperationalStatisticsService service;
    public AdminStatisticsController(OperationalStatisticsService service){this.service=service;}
    @ModelAttribute public void cache(HttpServletResponse response){response.setHeader("Cache-Control","no-store");}

    @GetMapping(value="/summary",produces="application/json")
    public Map<String,Object> summary(Authentication auth,@RequestParam(value="from",required=false)String from,@RequestParam(value="to",required=false)String to,
            @RequestParam(value="regionCode",required=false)String regionCode,@RequestParam(value="careType",required=false)String careType) {
        return service.summary(auth,from,to,regionCode,careType);
    }
    @GetMapping(value="/distribution",produces="application/json")
    public Map<String,Object> distribution(Authentication auth,@RequestParam("dimension")String dimension,@RequestParam(value="from",required=false)String from,
            @RequestParam(value="to",required=false)String to,@RequestParam(value="regionCode",required=false)String regionCode,@RequestParam(value="careType",required=false)String careType) {
        return service.distribution(auth,dimension,from,to,regionCode,careType);
    }
    @GetMapping("/export.csv")
    public void export(Authentication auth,@RequestParam(value="from",required=false)String from,@RequestParam(value="to",required=false)String to,
            @RequestParam(value="regionCode",required=false)String regionCode,@RequestParam(value="careType",required=false)String careType,HttpServletResponse response) throws IOException {
        List<List<String>> rows=service.exportRows(auth,from,to,regionCode,careType);
        FileTransferResponses.excelCsv(response,"operational-statistics-"+LocalDate.now(OperationalStatisticsService.ZONE).toString().replace("-",""),OperationalStatisticsService.EXPORT_HEADERS,rows);
    }

    @ExceptionHandler(OperationalStatisticsFailure.class) public ResponseEntity<Map<String,Object>> failure(OperationalStatisticsFailure failure){return error(failure.getStatus(),failure.getCode());}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,ServletRequestBindingException.class})
    public ResponseEntity<Map<String,Object>> input(Exception ignored){return error(400,OperationalStatisticsService.INVALID_FILTER);}
    @ExceptionHandler({DataAccessException.class,PersistenceException.class,TransactionException.class})
    public ResponseEntity<Map<String,Object>> storage(Exception ignored){return error(503,"STATISTICS_STORAGE_UNAVAILABLE");}
    private ResponseEntity<Map<String,Object>> error(int status,String code) {
        HttpHeaders headers=new HttpHeaders();headers.setCacheControl("no-store");headers.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(Collections.<String,Object>singletonMap("code",code),headers,HttpStatus.valueOf(status));
    }
}
