package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.criteria.*;
import kr.gcare.persistence.notification.NotificationDispatch;
import kr.gcare.persistence.notification.NotificationEvent;

public class ReviewExpirySearch {
    public static final String NOTICE_KIND="REVIEW_EXPIRY_NOTICE";
    public static final List<String> NOTICE_STATUSES=Arrays.asList("NONE","PENDING","NOTIFIED","FAILED");
    public static final List<String> SENT=Arrays.asList(NotificationDispatch.SENT,NotificationDispatch.DEMO_SENT);
    public static final List<String> FAILED=Arrays.asList(NotificationDispatch.FAILED,NotificationDispatch.GIVEN_UP);
    public final String query,validToFrom,validToTo,sort,noticeStatus;
    public final boolean descending;
    private String exactMember;
    public static String noticeKey(String memberId,String validTo){return NOTICE_KIND+":"+memberId+":"+validTo;}
    /** Exactly one caregiver's current approvals ending on {@code validTo}; used to validate notice targets. */
    public static ReviewExpirySearch forMember(String memberId,String validTo) {
        ReviewExpirySearch s=new ReviewExpirySearch("",validTo,validTo,"validTo,asc","");s.exactMember=memberId;return s;
    }
    public ReviewExpirySearch(String query,String validToFrom,String validToTo,String sort,String noticeStatus) {
        if(query==null||query.length()>128||validToFrom==null||validToTo==null
                ||!validToFrom.matches("\\d{4}-\\d{2}-\\d{2}")||!validToTo.matches("\\d{4}-\\d{2}-\\d{2}")
                ||validToTo.compareTo(validToFrom)<0||noticeStatus==null||!noticeStatus.isEmpty()&&!NOTICE_STATUSES.contains(noticeStatus))throw new IllegalArgumentException();
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!Arrays.asList("validTo","daysUntilExpiry","decidedAt","memberId").contains(order[0])
                ||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
        this.query=query.trim();this.validToFrom=validToFrom;this.validToTo=validToTo;this.noticeStatus=noticeStatus;
        // Days until expiry is validTo minus today, so ordering by it is ordering by validTo.
        this.sort="daysUntilExpiry".equals(order[0])?"validTo":order[0];descending="desc".equals(order[1]);
    }
    public Predicate[] conditions(CriteriaBuilder b,AbstractQuery<?> query,Root<ReviewDecision> r) {
        List<Predicate> result=new ArrayList<>();
        result.add(b.equal(r.get("result"),"APPROVE"));
        result.add(b.isNotNull(r.get("validTo")));
        result.add(CaregiverReviewSearch.latest(b,query,r));
        result.add(b.greaterThanOrEqualTo(r.<String>get("validTo"),validToFrom));
        result.add(b.lessThanOrEqualTo(r.<String>get("validTo"),validToTo));
        if(!this.query.isEmpty()) {
            String pattern="%"+this.query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            result.add(b.like(b.lower(r.get("submission").get("working").get("memberId")),pattern,'!'));
        }
        if(exactMember!=null)result.add(b.equal(r.get("submission").get("working").get("memberId"),exactMember));
        if(!noticeStatus.isEmpty())result.add(noticePredicate(b,query,r));
        return result.toArray(new Predicate[0]);
    }
    /** Notice status of the row's caregiver and validTo, derived from the events and dispatches stored under {@link #noticeKey}. */
    private Predicate noticePredicate(CriteriaBuilder b,AbstractQuery<?> query,Root<ReviewDecision> r) {
        Expression<String> key=b.concat(b.concat(b.concat(NOTICE_KIND+":",r.get("submission").get("working").<String>get("memberId")),":"),r.<String>get("validTo"));
        Predicate sent=b.exists(dispatch(b,query,key,SENT));
        if("NONE".equals(noticeStatus))return b.not(b.exists(event(b,query,key)));
        if("NOTIFIED".equals(noticeStatus))return sent;
        Predicate failed=b.exists(dispatch(b,query,key,FAILED));
        if("FAILED".equals(noticeStatus))return b.and(b.not(sent),failed);
        return b.and(b.exists(event(b,query,key)),b.not(sent),b.not(failed));
    }
    private Subquery<Integer> event(CriteriaBuilder b,AbstractQuery<?> query,Expression<String> key) {
        Subquery<Integer> sub=query.subquery(Integer.class);Root<NotificationEvent> e=sub.from(NotificationEvent.class);
        return sub.select(b.literal(1)).where(b.equal(e.get("businessSendKey"),key));
    }
    private Subquery<Integer> dispatch(CriteriaBuilder b,AbstractQuery<?> query,Expression<String> key,List<String> statuses) {
        Subquery<Integer> sub=query.subquery(Integer.class);Root<NotificationDispatch> d=sub.from(NotificationDispatch.class);
        return sub.select(b.literal(1)).where(b.equal(d.get("event").get("businessSendKey"),key),d.<String>get("status").in(statuses));
    }
}
