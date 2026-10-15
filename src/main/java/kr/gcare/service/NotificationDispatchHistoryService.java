package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.notification.NotificationDispatchHistoryRepository;
import kr.gcare.persistence.notification.NotificationTemplateDraft;
import kr.gcare.security.SensitiveFieldCipher;
import kr.gcare.persistence.notification.NotificationDispatchHistoryRepository.Filter;
import kr.gcare.security.AccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADMIN-only read model for dispatch history. Statistics use two bases, both over the dispatches selected by the same filter as the list:
 * dispatch-level (current status of each dispatch row, an SMS fallback counts as its own dispatch) and attempt-level (every append-only attempt row).
 */
@Service @Transactional(readOnly=true)
public class NotificationDispatchHistoryService {
    static final String INVALID="INVALID_NOTIFICATION_DISPATCH_REQUEST";
    private static final List<String> STATUSES=Arrays.asList("PENDING","SENDING","SENT","FAILED","GIVEN_UP","DEMO_SENT");
    private static final List<String> CHANNELS=Arrays.asList("ALIMTALK","SMS");
    private static final List<String> RESULTS=Arrays.asList("SENT","FAILED","NOT_SENT","DEMO");
    private static final List<String> SORTS=Arrays.asList("createdAt","updatedAt","attemptCount","status","channel");
    private static final long MIN_TIME=-62135596800000L,MAX_TIME=253402300799999L;
    private final NotificationDispatchHistoryRepository repository;private final AccessPolicy access;private final SensitiveFieldCipher cipher;
    public NotificationDispatchHistoryService(NotificationDispatchHistoryRepository repository,AccessPolicy access,SensitiveFieldCipher cipher){this.repository=repository;this.access=access;this.cipher=cipher;}

    public Map<String,Object> list(Authentication auth,String status,String channel,String eventKind,Long from,Long to,String recipient,String q,String sort,int page,int size) {
        admin(auth);Filter f=filter(status,channel,eventKind,from,to,recipient,q);
        String[] order=sort.split(",",-1);
        if(page<0||page>1000000||size<1||size>100||order.length!=2||!SORTS.contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new ReviewDecisionFailure(400,INVALID);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:repository.list(f,order[0],"desc".equals(order[1]),page,size)){Map<String,Object> item=summary(row);items.add(item);}
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(f));result.put("page",page);result.put("size",size);return result;
    }

    public Map<String,Object> detail(Authentication auth,String id) {
        admin(auth);
        List<Object[]> rows=repository.detail(id);if(rows.isEmpty())throw new ReviewDecisionFailure(404,"NOTIFICATION_DISPATCH_NOT_FOUND");
        Map<String,Object> result=summary(rows.get(0));
        List<Map<String,Object>> attempts=new ArrayList<>();
        for(Object[] a:repository.attempts(id)) {
            Map<String,Object> attempt=new LinkedHashMap<>();
            attempt.put("attemptId",a[0]);attempt.put("attemptNo",a[1]);attempt.put("parentAttemptId",a[2]);attempt.put("result",a[3]);attempt.put("resultCode",a[4]);
            attempt.put("resultMessage",a[5]==null?null:NotificationDispatchService.safeMessage((String)a[5]));attempt.put("vendorRef",a[6]);
            attempt.put("requestedAt",time(a[7]));attempt.put("finishedAt",time(a[8]));attempts.add(attempt);
        }
        List<Map<String,Object>> fallbacks=new ArrayList<>();
        for(Object[] r:repository.fallbacksOf(id)){Map<String,Object> m=new LinkedHashMap<>();m.put("dispatchId",r[0]);m.put("channel",r[1]);m.put("status",r[2]);fallbacks.add(m);}
        result.put("attempts",attempts);result.put("fallbackDispatches",fallbacks);return result;
    }

    /**
     * Demo preview generated on demand from the newest template for the event kind and channel; nothing is stored. The template has no variable syntax yet,
     * so its body is returned as written and business values are separate fields. Recipient identity, contact and addresses are never included.
     */
    public Map<String,Object> preview(Authentication auth,String id) {
        admin(auth);
        List<Object[]> rows=repository.detail(id);if(rows.isEmpty())throw new ReviewDecisionFailure(404,"NOTIFICATION_DISPATCH_NOT_FOUND");
        Map<String,Object> result=content((String)rows.get(0)[3],(String)rows.get(0)[4],null);result.put("dispatchId",id);return result;
    }

    /**
     * Demo notification content for an event kind and channel, shared by the admin preview and by the previews returned from business actions.
     * Contains no recipient identity or contact; {@code recipientRole} only selects the business link for kinds sent to either side.
     */
    public Map<String,Object> content(String kind,String channel,String recipientRole) {
        Map<String,Object> values=new LinkedHashMap<>();values.put("eventKind",kind);values.put("channel",channel);
        String label="알림",role=null,link=null;
        if("REVIEW_ITEM_DECIDED".equals(kind)){label="프로필 항목 심사 결과";role="CAREGIVER";link="/caregiver/profile";}
        else if("REVIEW_EXPIRY_NOTICE".equals(kind)){label="프로필 심사 승인 만료 안내";role="CAREGIVER";link="/caregiver/profile";}
        else if("ACTIVITY_REPORT_REMINDER".equals(kind)){label="돌봄 실적 입력 안내";role="CAREGIVER";link="/caregiver/match-requests";}
        else if("SATISFACTION_REVIEW_REMINDER".equals(kind)){label="만족도·후기 작성 안내";role="USER";link="/user/match-requests";}
        else if("VOUCHER_CLAIM_APPROVED".equals(kind)){label="바우처 청구 승인";role="USER";link="/user/voucher-claims";}
        else if("VOUCHER_CLAIM_REJECTED".equals(kind)){label="바우처 청구 반려";role="USER";link="/user/voucher-claims";}
        else if("VOUCHER_CLAIM_PAID".equals(kind)){label="바우처 지급 완료";role="USER";link="/user/voucher-claims";}
        else if("MATCH_REQUESTED".equals(kind)){label="돌봄 신청 도착";role="CAREGIVER";}
        else if("MATCH_APPROVED".equals(kind)){label="돌보미 수락";role="USER";}
        else if("MATCH_DECLINED".equals(kind)){label="돌보미 거절";role="USER";}
        else if("MATCH_CONFIRMED".equals(kind)){label="매칭 확정";role=recipientRole;}
        else if("MATCH_ADMIN_CANCELLED".equals(kind)){label="관리자 매칭 취소";role=recipientRole;}
        else if("MATCH_CONFIRM_REMINDER".equals(kind)){label="매칭 확정 안내";role=recipientRole;}
        else if("MATCH_AUTO_CANCELLED".equals(kind)){label="매칭 자동 취소";role=recipientRole;}
        else if("MATCH_CONFIRMED_CANCELLED".equals(kind)){label="확정 매칭 취소";role=recipientRole;}
        if(kind.startsWith("MATCH_")&&("USER".equals(role)||"CAREGIVER".equals(role)))link="USER".equals(role)?"/user/match-requests":"/caregiver/match-requests";
        if(role!=null)values.put("recipientRole",role);
        if(link!=null)values.put("linkPath",link);
        NotificationTemplateDraft template=repository.latestTemplate(kind,channel);
        Map<String,Object> result=new LinkedHashMap<>();result.put("demo",true);
        if(template==null) {
            result.put("template",null);result.put("title","[데모] "+label);result.put("body","등록된 발송 템플릿이 없어 기본 안내로 표시합니다. 자세한 내용은 서비스에서 확인해 주세요.");
        } else {
            Map<String,Object> ref=new LinkedHashMap<>();ref.put("templateCode",template.getTemplateCode());ref.put("templateVersion",template.getTemplateVersion());ref.put("name",template.getName());
            result.put("template",ref);result.put("title","[데모] "+template.getName());
            result.put("body",cipher.decrypt(template.getBody(),template.getTemplateId(),template.getCreatorMemberId(),"notificationTemplateBody"));
        }
        result.put("values",values);result.put("message","데모 버전입니다 — 실제로 발송되지 않습니다.");return result;
    }

    /** Counts of the dispatches that match the filter (dispatch-level) and of their attempts (attempt-level). Zero-filled for the known codes. */
    public Map<String,Object> stats(Authentication auth,String status,String channel,String eventKind,Long from,Long to,String recipient,String q) {
        admin(auth);Filter f=filter(status,channel,eventKind,from,to,recipient,q);
        Map<String,Object> result=new LinkedHashMap<>();
        Map<String,Long> byStatus=zero(STATUSES),byChannel=zero(CHANNELS),byKind=new LinkedHashMap<>(),attempts=zero(RESULTS);
        Map<String,Map<String,Long>> matrix=new LinkedHashMap<>();for(String c:CHANNELS)matrix.put(c,zero(STATUSES));
        for(Object[] r:repository.countBy(f,"d.status",null))byStatus.put((String)r[0],(Long)r[2]);
        for(Object[] r:repository.countBy(f,"d.channel",null))byChannel.put((String)r[0],(Long)r[2]);
        for(Object[] r:repository.countBy(f,"e.eventKind",null))byKind.put((String)r[0],(Long)r[2]);
        for(Object[] r:repository.countBy(f,"d.channel","d.status")){Map<String,Long> row=matrix.get((String)r[0]);if(row!=null)row.put((String)r[1],(Long)r[2]);}
        for(Object[] r:repository.attemptCounts(f))attempts.put((String)r[0],(Long)r[1]);
        result.put("total",repository.count(f));result.put("byStatus",byStatus);result.put("byChannel",byChannel);result.put("byEventKind",byKind);
        result.put("byChannelStatus",matrix);result.put("attemptsByResult",attempts);return result;
    }

    private Map<String,Object> summary(Object[] r) {
        Map<String,Object> item=new LinkedHashMap<>();
        item.put("dispatchId",r[0]);item.put("eventId",r[1]);item.put("businessSendKey",r[2]);item.put("eventKind",r[3]);item.put("channel",r[4]);item.put("recipientMemberId",r[5]);
        item.put("status",r[6]);item.put("attemptCount",r[7]);item.put("nextAttemptAt",time(r[8]));item.put("lastResultCode",r[9]);
        item.put("lastResultMessage",r[10]==null?null:NotificationDispatchService.safeMessage((String)r[10]));
        item.put("createdAt",time(r[11]));item.put("updatedAt",time(r[12]));item.put("fallbackOfDispatchId",r[13]);return item;
    }
    private Filter filter(String status,String channel,String eventKind,Long from,Long to,String recipient,String q) {
        if(!status.isEmpty()&&!STATUSES.contains(status)||!channel.isEmpty()&&!CHANNELS.contains(channel)||eventKind.length()>64||recipient.length()>255||q.length()>180
            ||invalid(from)||invalid(to)||from!=null&&to!=null&&from>=to)throw new ReviewDecisionFailure(400,INVALID);
        Filter f=new Filter();f.status=status.isEmpty()?null:status;f.channel=channel.isEmpty()?null:channel;f.eventKind=eventKind.isEmpty()?null:eventKind;
        f.recipientMemberId=recipient.isEmpty()?null:recipient;f.keyPrefix=q.isEmpty()?null:q.replace("!","!!").replace("%","!%").replace("_","!_")+"%";f.createdFrom=from;f.createdTo=to;return f;
    }
    private void admin(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new ReviewDecisionFailure(403,"ACCESS_DENIED");}
    private static Map<String,Long> zero(List<String> keys){Map<String,Long> map=new LinkedHashMap<>();for(String k:keys)map.put(k,0L);return map;}
    private static Long time(Object value){return value==null?null:((Date)value).getTime();}
    private static boolean invalid(Long value){return value!=null&&(value<MIN_TIME||value>MAX_TIME);}
}
