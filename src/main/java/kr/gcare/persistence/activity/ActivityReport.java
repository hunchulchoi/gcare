package kr.gcare.persistence.activity;

import java.util.Date;
import javax.persistence.*;
import kr.gcare.persistence.match.MatchRequest;

@Entity @Table(name="gcare_activity_report")
public class ActivityReport {
    @Id @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @MapsId @OneToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="match_request_id",nullable=false,updatable=false) private MatchRequest request;
    @Column(name="reporter_member_id",nullable=false,length=255,updatable=false) private String reporterMemberId;
    @Column(name="activity_flag",nullable=false,length=16) private String activityFlag;
    @Column(name="inactive_reason_code",length=32) private String inactiveReasonCode;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="reported_at",nullable=false,updatable=false) private Date reportedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected ActivityReport() { }
    public ActivityReport(MatchRequest request,String reporter,String flag,String reason,Date now) {
        this.request=request;matchRequestId=request.getMatchRequestId();reporterMemberId=reporter;activityFlag=flag;inactiveReasonCode=reason;
        reportedAt=new Date(now.getTime());createdAt=new Date(now.getTime());updatedAt=new Date(now.getTime());
    }
    /** Replaces the current values; the caller has already stored the previous ones as a revision. */
    public void change(String flag,String reason,Date now){activityFlag=flag;inactiveReasonCode=reason;updatedAt=new Date(now.getTime());}
    public String getMatchRequestId(){return matchRequestId;}
    public String getReporterMemberId(){return reporterMemberId;}
    public String getActivityFlag(){return activityFlag;}
    public String getInactiveReasonCode(){return inactiveReasonCode;}
    public Date getReportedAt(){return new Date(reportedAt.getTime());}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}
