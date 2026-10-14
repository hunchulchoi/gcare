package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.match.AdminMatchRequestRepository;
import kr.gcare.security.AccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class AdminMatchRequestService {
    private final AdminMatchRequestRepository repository;private final AccessPolicy access;
    public AdminMatchRequestService(AdminMatchRequestRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
    public Map<String,Object> list(Authentication auth,String status,Long from,Long to,String sort,boolean nameFilterPresent,int page,int size) {
        if(!access.hasRole(auth,"ADMIN"))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        if(nameFilterPresent)throw new MatchRequestFailure(400,"INVALID_ADMIN_MATCH_FILTER");
        String[] order=sort.split(",",-1);
        if(page<0||page>1000000||size<1||size>100||!Arrays.asList("","REQUESTED","APPROVED","CONFIRMED","CANCELLED").contains(status)
            ||order.length!=2||!Arrays.asList("createdAt","updatedAt","careStartAt","careEndAt","status").contains(order[0])
            ||!Arrays.asList("asc","desc").contains(order[1])||invalidDate(from)||invalidDate(to)||from!=null&&to!=null&&from>=to)
            throw new MatchRequestFailure(400,"INVALID_ADMIN_MATCH_SEARCH");
        List<Map<String,Object>> items=new ArrayList<>();
        String[] fields={"matchRequestId","demandSnapshotId","memberId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause"};
        for(Object[] row:repository.list(status,from,to,order[0],"desc".equals(order[1]),page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();for(int i=0;i<fields.length;i++)item.put(fields[i],row[i]);items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(status,from,to));
        result.put("page",page);result.put("size",size);result.put("nameSearchAvailable",false);return result;
    }
    private boolean invalidDate(Long value){return value!=null&&(value < -62135596800000L||value > 253402300799999L);}
}
