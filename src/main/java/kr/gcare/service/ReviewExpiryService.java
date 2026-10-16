package kr.gcare.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import kr.gcare.persistence.notification.NotificationEvent;
import kr.gcare.persistence.notification.NotificationEventRepository;
import kr.gcare.persistence.review.*;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewExpiryService {
    static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final ReviewExpiryRepository repository;private final AccessPolicy access;private final NotificationEventRepository events;private final ActionNotifier notifier;private final MemberLabels labels;
    public ReviewExpiryService(ReviewExpiryRepository repository,AccessPolicy access,NotificationEventRepository events,ActionNotifier notifier,MemberLabels labels) {
        this.repository=repository;this.access=access;this.events=events;this.notifier=notifier;this.labels=labels;
    }
    @Transactional(readOnly=true) public Map<String,Object> list(Authentication auth,int page,int size,String query,String validToFrom,String validToTo,String sort,String noticeStatus) {
        admin(auth);if(page<0||size<1||size>100)throw failure(400,"INVALID_REVIEW_EXPIRY_PAGE");
        ReviewExpirySearch search;try{search=new ReviewExpirySearch(query==null?"":query,validToFrom,validToTo,sort==null||sort.isEmpty()?"validTo,asc":sort,noticeStatus==null?"":noticeStatus);}
        catch(RuntimeException ignored){throw failure(400,"INVALID_REVIEW_EXPIRY_FILTER");}
        LocalDate today=LocalDate.now(SEOUL);List<Map<String,Object>> items=new ArrayList<>();
        List<Object[]> rows=repository.list(search,page,size);Set<String> keys=new HashSet<>();
        for(Object[] row:rows)keys.add(ReviewExpirySearch.noticeKey((String)row[2],(String)row[10]));
        Map<String,Set<String>> notices=repository.noticeStatuses(keys);
        Set<String> memberIds=new LinkedHashSet<>();for(Object[] row:rows)memberIds.add((String)row[2]);
        Map<String,String> names=labels.names(memberIds);Map<String,Integer> ordinals=new HashMap<>();
        for(Object[] row:rows) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("decisionId",row[0]);item.put("submissionId",row[1]);item.put("memberId",row[2]);
            ordinals.putIfAbsent((String)row[2],ordinals.size()+1);item.put("memberLabel",MemberLabels.label(names.get((String)row[2]),"돌보미",ordinals.get((String)row[2])));
            item.put("categoryCode",row[3]);item.put("categoryPublicationId",row[4]);item.put("categoryName",row[5]);item.put("itemKey",row[6]);
            item.put("decisionNo",row[7]);item.put("result",row[8]);item.put("validFrom",row[9]);item.put("validTo",row[10]);item.put("decidedAt",row[11]);
            LocalDate validTo=LocalDate.parse((String)row[10]);item.put("expiryStatus",validTo.isBefore(today)?"EXPIRED":"EXPIRING");
            item.put("daysUntilExpiry",ChronoUnit.DAYS.between(today,validTo));
            item.put("noticeStatus",noticeStatus(notices.get(ReviewExpirySearch.noticeKey((String)row[2],(String)row[10]))));items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(search));
        result.put("page",page);result.put("size",size);return result;
    }
    /** NONE without an event, NOTIFIED once any dispatch was sent, FAILED when only failed dispatches remain, otherwise PENDING. */
    static String noticeStatus(Set<String> dispatchStatuses) {
        if(dispatchStatuses==null)return "NONE";
        for(String status:dispatchStatuses)if(ReviewExpirySearch.SENT.contains(status))return "NOTIFIED";
        for(String status:dispatchStatuses)if(ReviewExpirySearch.FAILED.contains(status))return "FAILED";
        return "PENDING";
    }
    /**
     * Records one REVIEW_EXPIRY_NOTICE event per selected caregiver and expiry date (business key REVIEW_EXPIRY_NOTICE:{memberId}:{validTo}).
     * A key that already exists is reported as ALREADY_NOTIFIED and creates nothing, so repeated submission cannot duplicate a notice.
     */
    @Transactional public Map<String,Object> notify(Authentication auth,ReviewExpiryNoticeInput input) {
        admin(auth);
        if(input==null||input.targets==null||input.targets.isEmpty()||input.targets.size()>100)throw failure(400,"INVALID_REVIEW_EXPIRY_NOTICE");
        Map<String,ReviewExpiryNoticeInput.Target> unique=new LinkedHashMap<>();
        for(ReviewExpiryNoticeInput.Target t:input.targets) {
            if(t==null||t.memberId==null||t.memberId.isEmpty()||t.memberId.length()>148||t.validTo==null||!t.validTo.matches("\\d{4}-\\d{2}-\\d{2}"))throw failure(400,"INVALID_REVIEW_EXPIRY_NOTICE");
            try{LocalDate.parse(t.validTo);}catch(RuntimeException ignored){throw failure(400,"INVALID_REVIEW_EXPIRY_NOTICE");}
            unique.put(ReviewExpirySearch.noticeKey(t.memberId,t.validTo),t);
        }
        Map<String,Set<String>> existing=repository.noticeStatuses(unique.keySet());
        List<Map<String,Object>> results=new ArrayList<>();int created=0;Map<String,Object> preview=null;
        for(Map.Entry<String,ReviewExpiryNoticeInput.Target> entry:unique.entrySet()) {
            ReviewExpiryNoticeInput.Target t=entry.getValue();String outcome;
            if(existing.containsKey(entry.getKey()))outcome="ALREADY_NOTIFIED";
            else if(!repository.hasCurrentExpiry(t.memberId,t.validTo))outcome="NOT_CURRENT";
            else {
                NotificationEvent event=new NotificationEvent(ReviewExpirySearch.NOTICE_KIND,entry.getKey(),t.memberId,null,null);
                events.insert(event);created++;outcome="CREATED";
                // Every notice has the same content, so one preview represents the whole batch.
                if(preview==null)preview=notifier.preview(event.getEventId(),ReviewExpirySearch.NOTICE_KIND,"CAREGIVER");
            }
            Map<String,Object> row=new LinkedHashMap<>();row.put("memberId",t.memberId);row.put("validTo",t.validTo);row.put("outcome",outcome);results.add(row);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("results",results);result.put("created",created);result.put("skipped",results.size()-created);
        result.put("notificationPreviews",preview==null?Collections.emptyList():Collections.singletonList(preview));return result;
    }
    private void admin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw failure(403,"ACCESS_DENIED");
        if(!(auth.getPrincipal() instanceof MemberPrincipal))throw failure(403,"ACCESS_DENIED");
    }
    private ReviewExpiryFailure failure(int status,String code){return new ReviewExpiryFailure(status,code);}
}
