package kr.gcare.persistence.notification;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

/** One delivery of one business event to one recipient on one channel. Retries append attempts, never dispatches. */
@Entity @Table(name="gcare_notification_dispatch",
    uniqueConstraints=@UniqueConstraint(name="uk_notification_dispatch_target",columnNames={"event_id","recipient_member_id","channel"}),
    indexes=@Index(name="ix_notification_dispatch_due",columnList="status,next_attempt_at"))
public class NotificationDispatch {
    public static final String ALIMTALK="ALIMTALK",SMS="SMS";
    public static final String PENDING="PENDING",SENDING="SENDING",SENT="SENT",FAILED="FAILED",GIVEN_UP="GIVEN_UP",DEMO_SENT="DEMO_SENT";
    @Id @Column(name="dispatch_id",length=36,updatable=false) private String dispatchId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="event_id",nullable=false,updatable=false) private NotificationEvent event;
    @Column(name="channel",nullable=false,length=16,updatable=false) private String channel;
    @Column(name="recipient_member_id",nullable=false,length=255,updatable=false) private String recipientMemberId;
    /** Set only on an SMS fallback: the failed ALIMTALK dispatch it replaces. */
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="fallback_of_dispatch_id",updatable=false) private NotificationDispatch fallbackOf;
    @Column(name="status",nullable=false,length=16) private String status;
    @Column(name="attempt_count",nullable=false) private int attemptCount;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="next_attempt_at") private Date nextAttemptAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="claimed_at") private Date claimedAt;
    @Column(name="last_result_code",length=64) private String lastResultCode;
    @Column(name="last_result_message",length=200) private String lastResultMessage;
    @Version @Column(name="version",nullable=false) private long version;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected NotificationDispatch() { }
    public NotificationDispatch(NotificationEvent event,String recipientMemberId,String channel,NotificationDispatch fallbackOf,Date now) {
        dispatchId=UUID.randomUUID().toString();this.event=event;this.recipientMemberId=recipientMemberId;this.channel=channel;this.fallbackOf=fallbackOf;
        status=PENDING;nextAttemptAt=now;createdAt=now;updatedAt=now;
    }
    public String getDispatchId(){return dispatchId;}
    public String getChannel(){return channel;}
    public String getRecipientMemberId(){return recipientMemberId;}
    public String getStatus(){return status;}
    public int getAttemptCount(){return attemptCount;}
    public NotificationEvent getEvent(){return event;}
    /** Records the outcome of a finished attempt and releases the claim. */
    public void settle(String status,int attemptCount,Date nextAttemptAt,String code,String message,Date now) {
        this.status=status;this.attemptCount=attemptCount;this.nextAttemptAt=nextAttemptAt;lastResultCode=code;lastResultMessage=message;claimedAt=null;updatedAt=now;
    }
}
