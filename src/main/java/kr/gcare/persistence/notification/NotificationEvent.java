package kr.gcare.persistence.notification;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;
import kr.gcare.persistence.review.ReviewDecision;

@Entity @Table(name="gcare_notification_event",uniqueConstraints=@UniqueConstraint(name="uk_notification_business_key",columnNames="business_send_key"))
public class NotificationEvent {
    @Id @Column(name="event_id",length=36,updatable=false) private String eventId;
    @Column(name="business_send_key",nullable=false,length=180,updatable=false) private String businessSendKey;
    @Column(name="event_kind",nullable=false,length=64,updatable=false) private String eventKind;
    /** Set for review events only. Uniqueness of one event per business occurrence is carried by the business send key. */
    @ManyToOne(fetch=FetchType.LAZY)
    @JoinColumn(name="review_decision_id",updatable=false) private ReviewDecision decision;
    /** Set for matching events only: the request and the match transition event that caused this notification. */
    @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @Column(name="match_event_id",length=36,updatable=false) private String matchEventId;
    /** Set for voucher claim events only (ICARE-40/41): the claim whose approval, rejection or payment is notified. */
    @Column(name="voucher_claim_id",length=36,updatable=false) private String voucherClaimId;
    @Column(name="recipient_member_id",nullable=false,length=255,updatable=false) private String recipientMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected NotificationEvent() { }
    public String getEventId(){return eventId;}
    public String getEventKind(){return eventKind;}
    public String getRecipientMemberId(){return recipientMemberId;}
    /** Matching event. The key is {@code MATCH_<STAGE>:<matchEventId>} (optionally suffixed) so one transition never notifies twice. */
    public NotificationEvent(String kind,String businessSendKey,String recipientMemberId,String matchRequestId,String matchEventId) {
        eventId=UUID.randomUUID().toString();eventKind=kind;this.businessSendKey=businessSendKey;this.recipientMemberId=recipientMemberId;
        this.matchRequestId=matchRequestId;this.matchEventId=matchEventId;createdAt=new Date();
    }
    /** Voucher claim event. The key is {@code VOUCHER_CLAIM_<APPROVED|REJECTED|PAID>:<claimId>}, so one decision never notifies twice. */
    public static NotificationEvent voucherClaim(String kind,String businessSendKey,String recipientMemberId,String claimId) {
        NotificationEvent event=new NotificationEvent(kind,businessSendKey,recipientMemberId,null,null);event.voucherClaimId=claimId;return event;
    }
    public NotificationEvent(ReviewDecision decision) {
        eventId=UUID.randomUUID().toString();eventKind="REVIEW_ITEM_DECIDED";businessSendKey=eventKind+":"+decision.getDecisionId();
        this.decision=decision;recipientMemberId=decision.getSubmission().getMemberId();createdAt=new Date();
    }
}
