package kr.gcare.service;

import java.time.LocalDate;
import java.util.*;
import kr.gcare.persistence.review.*;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewExpiryService {
    private final ReviewExpiryRepository repository;private final AccessPolicy access;
    public ReviewExpiryService(ReviewExpiryRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
    @Transactional(readOnly=true) public Map<String,Object> list(Authentication auth,int page,int size,String query,String validToFrom,String validToTo,String sort) {
        admin(auth);if(page<0||size<1||size>100)throw failure(400,"INVALID_REVIEW_EXPIRY_PAGE");
        ReviewExpirySearch search;try{search=new ReviewExpirySearch(query==null?"":query,validToFrom,validToTo,sort==null||sort.isEmpty()?"validTo,asc":sort);}
        catch(RuntimeException ignored){throw failure(400,"INVALID_REVIEW_EXPIRY_FILTER");}
        LocalDate today=LocalDate.now();List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:repository.list(search,page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("decisionId",row[0]);item.put("submissionId",row[1]);item.put("memberId",row[2]);
            item.put("categoryCode",row[3]);item.put("categoryPublicationId",row[4]);item.put("categoryName",row[5]);item.put("itemKey",row[6]);
            item.put("decisionNo",row[7]);item.put("result",row[8]);item.put("validFrom",row[9]);item.put("validTo",row[10]);item.put("decidedAt",row[11]);
            LocalDate validTo=LocalDate.parse((String)row[10]);item.put("expiryStatus",validTo.isBefore(today)?"EXPIRED":"EXPIRING");
            item.put("noticeStatus","NONE");items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(search));
        result.put("page",page);result.put("size",size);return result;
    }
    private void admin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw failure(403,"ACCESS_DENIED");
        if(!(auth.getPrincipal() instanceof MemberPrincipal))throw failure(403,"ACCESS_DENIED");
    }
    private ReviewExpiryFailure failure(int status,String code){return new ReviewExpiryFailure(status,code);}
}
