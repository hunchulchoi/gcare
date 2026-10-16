package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.match.AdminActivityReviewRepository;
import kr.gcare.security.AccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class AdminActivityReviewService {
    private static final String INVALID="INVALID_ADMIN_ACTIVITY_REVIEW_SEARCH";
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    private final AdminActivityReviewRepository repository;private final AccessPolicy access;
    public AdminActivityReviewService(AdminActivityReviewRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}

    public Map<String,Object> list(Authentication auth,String activityReport,String review,String mismatch,Long from,Long to,String q,String sort,boolean nameFilterPresent,int page,int size) {
        if(!access.hasRole(auth,"ADMIN"))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        if(nameFilterPresent)throw new MatchRequestFailure(400,"INVALID_ADMIN_ACTIVITY_REVIEW_FILTER");
        String[] order=sort.split(",",-1);
        List<String> modes=Arrays.asList("","REGISTERED","MISSING");
        if(page<0||page>1000000||size<1||size>100||!modes.contains(activityReport)||!modes.contains(review)||q.length()>255||!Arrays.asList("","true","false").contains(mismatch)
            ||order.length!=2||!Arrays.asList("careEndAt","careStartAt").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1])
            ||invalidDate(from)||invalidDate(to)||from!=null&&to!=null&&from>=to)throw new MatchRequestFailure(400,INVALID);
        String prefix=q.isEmpty()?null:q.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        long now=System.currentTimeMillis();boolean mismatchOnly="true".equals(mismatch);
        List<Object[]> rows=repository.matches(now,activityReport,review,mismatchOnly,from,to,prefix,order[0],"desc".equals(order[1]),page,size);
        List<String> ids=new ArrayList<>();for(Object[] row:rows)ids.add((String)row[0]);
        Map<String,Object[]> reports=byId(repository.reports(ids)),reviews=byId(repository.reviews(ids));
        Set<String> partyIds=new HashSet<>();for(Object[] row:rows){partyIds.add((String)row[1]);partyIds.add((String)row[2]);}
        Map<String,String> names=labels.names(partyIds);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:rows) {
            Object[] report=reports.get(row[0]),satisfaction=reviews.get(row[0]);
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("matchRequestId",row[0]);item.put("memberId",row[1]);item.put("caregiverId",row[2]);item.put("memberName",names.get(row[1]));item.put("caregiverName",names.get(row[2]));item.put("careStartAt",row[3]);item.put("careEndAt",row[4]);
            Map<String,Object> activity=new LinkedHashMap<>();activity.put("registered",report!=null);
            activity.put("activityFlag",report==null?null:report[1]);activity.put("inactiveReasonCode",report==null?null:report[2]);activity.put("reportedAt",report==null?null:time(report[3]));
            Map<String,Object> survey=new LinkedHashMap<>();survey.put("registered",satisfaction!=null);
            survey.put("usageFlag",satisfaction==null?null:satisfaction[1]);survey.put("unusedReasonCode",satisfaction==null?null:satisfaction[2]);
            survey.put("score",satisfaction==null?null:satisfaction[3]);survey.put("completed",satisfaction==null?null:satisfaction[4]);survey.put("reviewedAt",satisfaction==null?null:time(satisfaction[5]));
            item.put("activityReport",activity);item.put("satisfactionReview",survey);
            String activityFlag=report==null?null:(String)report[1],usageFlag=satisfaction==null?null:(String)satisfaction[1];
            item.put("reportingStatus",status(activityFlag,usageFlag));item.put("mismatch",mismatch(activityFlag,usageFlag));
            items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(now,activityReport,review,mismatchOnly,from,to,prefix));
        result.put("page",page);result.put("size",size);result.put("nameSearchAvailable",false);return result;
    }
    /** Classification from docs/admin-activity-reviews.md section 1.1 (draft, not an agreed policy). */
    static String status(String activity,String usage) {
        if(activity==null&&usage==null)return "BOTH_PENDING";
        if(activity==null)return "CAREGIVER_PENDING";
        if(usage==null)return "USER_PENDING";
        if("ACTIVE".equals(activity))return "USED".equals(usage)?"MATCH_COMPLETED":"DISPUTED_ACTIVITY";
        return "UNUSED".equals(usage)?"MATCH_UNUSED":"DISPUTED_USAGE";
    }
    /** Display-only flag (docs/policy-consultation.md section 7): caregiver INACTIVE vs user USED, or caregiver ACTIVE vs user UNUSED. */
    static boolean mismatch(String activity,String usage) {
        return "INACTIVE".equals(activity)&&"USED".equals(usage)||"ACTIVE".equals(activity)&&"UNUSED".equals(usage);
    }
    private Map<String,Object[]> byId(List<Object[]> rows){Map<String,Object[]> map=new HashMap<>();for(Object[] row:rows)map.put((String)row[0],row);return map;}
    private long time(Object value){return ((Date)value).getTime();}
    private boolean invalidDate(Long value){return value!=null&&(value < -62135596800000L||value > 253402300799999L);}
}
