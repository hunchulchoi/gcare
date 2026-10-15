package kr.gcare.persistence.notification;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

/** Append-only record of one try of a dispatch. Never stores a contact number or message body. */
@Entity @Table(name="gcare_notification_attempt",uniqueConstraints=@UniqueConstraint(name="uk_notification_attempt_no",columnNames={"dispatch_id","attempt_no"}))
public class NotificationDispatchAttempt {
    public static final String SENT="SENT",FAILED="FAILED",NOT_SENT="NOT_SENT",DEMO="DEMO";
    @Id @Column(name="attempt_id",length=36,updatable=false) private String attemptId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="dispatch_id",nullable=false,updatable=false) private NotificationDispatch dispatch;
    @Column(name="attempt_no",nullable=false,updatable=false) private int attemptNo;
    @Column(name="parent_attempt_id",length=36,updatable=false) private String parentAttemptId;
    @Column(name="result",nullable=false,length=16,updatable=false) private String result;
    @Column(name="result_code",nullable=false,length=64,updatable=false) private String resultCode;
    @Column(name="result_message",length=200,updatable=false) private String resultMessage;
    @Column(name="vendor_ref",length=100,updatable=false) private String vendorRef;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="requested_at",nullable=false,updatable=false) private Date requestedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="finished_at",nullable=false,updatable=false) private Date finishedAt;
    protected NotificationDispatchAttempt() { }
    public NotificationDispatchAttempt(NotificationDispatch dispatch,int attemptNo,String parentAttemptId,String result,String code,String message,String vendorRef,Date requestedAt,Date finishedAt) {
        attemptId=UUID.randomUUID().toString();this.dispatch=dispatch;this.attemptNo=attemptNo;this.parentAttemptId=parentAttemptId;this.result=result;
        resultCode=code;resultMessage=message;this.vendorRef=vendorRef;this.requestedAt=requestedAt;this.finishedAt=finishedAt;
    }
    public String getAttemptId(){return attemptId;}
}
