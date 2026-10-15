package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.notification.NotificationEventRepository;
import kr.gcare.security.AccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class NotificationEventService {
    private final NotificationEventRepository repository;
    private final AccessPolicy access;
    public NotificationEventService(NotificationEventRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
    private void admin(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new ReviewDecisionFailure(403,"ACCESS_DENIED");}
    public Map<String,Object> list(Authentication auth,int page,int size,String query,String sort,String kind,String recipient) {
        admin(auth);if(page<0||page>1000000||size<1||size>100||query==null||query.length()>128)throw new ReviewDecisionFailure(400,"INVALID_NOTIFICATION_EVENT_SEARCH");
        if(!Arrays.asList("","REVIEW_ITEM_DECIDED","MATCH_REQUESTED","MATCH_APPROVED","MATCH_DECLINED","MATCH_CONFIRMED","MATCH_ADMIN_CANCELLED","MATCH_CONFIRM_REMINDER","MATCH_AUTO_CANCELLED","MATCH_CONFIRMED_CANCELLED","REVIEW_EXPIRY_NOTICE","ACTIVITY_REPORT_REMINDER","SATISFACTION_REVIEW_REMINDER","VOUCHER_CLAIM_APPROVED","VOUCHER_CLAIM_REJECTED","VOUCHER_CLAIM_PAID").contains(kind)||recipient==null||recipient.length()>255||!recipient.equals(recipient.trim()))throw new ReviewDecisionFailure(400,"INVALID_NOTIFICATION_EVENT_FILTER");
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!Arrays.asList("createdAt","eventId","recipientMemberId").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new ReviewDecisionFailure(400,"INVALID_NOTIFICATION_EVENT_SORT");
        query=query.trim();List<Map<String,Object>> items=new ArrayList<>();for(Object[] row:repository.metadata(query,null,order[0],"desc".equals(order[1]),page,size,kind,recipient))items.add(item(row));
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(query,kind,recipient));result.put("page",page);result.put("size",size);return result;
    }
    public Map<String,Object> detail(Authentication auth,String id) {
        admin(auth);if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new ReviewDecisionFailure(400,"INVALID_NOTIFICATION_EVENT_ID");
        List<Object[]> rows=repository.metadata("",id,"createdAt",true,0,1,"","");if(rows.isEmpty())throw new ReviewDecisionFailure(404,"NOTIFICATION_EVENT_NOT_FOUND");return item(rows.get(0));
    }
    private Map<String,Object> item(Object[] row) {
        String[] names={"eventId","businessSendKey","eventKind","businessEventId","submissionId","recipientMemberId","createdAt"};
        Map<String,Object> item=new LinkedHashMap<>();for(int i=0;i<names.length;i++)item.put(names[i],row[i]);return item;
    }
}
