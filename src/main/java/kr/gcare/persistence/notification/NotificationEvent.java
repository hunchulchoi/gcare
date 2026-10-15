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
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="review_decision_id",nullable=false,unique=true,updatable=false) private ReviewDecision decision;
    @Column(name="recipient_member_id",nullable=false,length=255,updatable=false) private String recipientMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected NotificationEvent() { }
    public String getEventId(){return eventId;}
    public String getEventKind(){return eventKind;}
    public String getRecipientMemberId(){return recipientMemberId;}
    public NotificationEvent(ReviewDecision decision) {
        eventId=UUID.randomUUID().toString();eventKind="REVIEW_ITEM_DECIDED";businessSendKey=eventKind+":"+decision.getDecisionId();
        this.decision=decision;recipientMemberId=decision.getSubmission().getMemberId();createdAt=new Date();
    }
}
