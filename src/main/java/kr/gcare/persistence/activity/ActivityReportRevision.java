package kr.gcare.persistence.activity;

import java.util.Date;
import javax.persistence.*;

/** Append-only history of an activity report (ICARE-31): the values that an edit replaced. revisionNo is the number of the replaced version, starting at 1. */
@Entity
@Table(name="gcare_activity_report_revision",uniqueConstraints=@UniqueConstraint(name="uk_activity_report_revision",columnNames={"match_request_id","revision_no"}))
public class ActivityReportRevision {
    @Id @Column(name="revision_id",length=36,updatable=false) private String revisionId;
    @Column(name="match_request_id",nullable=false,length=36,updatable=false) private String matchRequestId;
    @Column(name="revision_no",nullable=false,updatable=false) private int revisionNo;
    @Column(name="activity_flag",nullable=false,length=16,updatable=false) private String activityFlag;
    @Column(name="inactive_reason_code",length=32,updatable=false) private String inactiveReasonCode;
    @Column(name="editor_member_id",nullable=false,length=255,updatable=false) private String editorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="edited_at",nullable=false,updatable=false) private Date editedAt;
    protected ActivityReportRevision() { }
    public ActivityReportRevision(String revisionId,ActivityReport previous,int revisionNo,String editor,Date editedAt) {
        this.revisionId=revisionId;matchRequestId=previous.getMatchRequestId();this.revisionNo=revisionNo;activityFlag=previous.getActivityFlag();
        inactiveReasonCode=previous.getInactiveReasonCode();editorMemberId=editor;this.editedAt=new Date(editedAt.getTime());
    }
    public String getMatchRequestId(){return matchRequestId;}
    public int getRevisionNo(){return revisionNo;}
    public String getActivityFlag(){return activityFlag;}
    public String getInactiveReasonCode(){return inactiveReasonCode;}
    public Date getEditedAt(){return new Date(editedAt.getTime());}
}
