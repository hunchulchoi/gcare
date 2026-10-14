package kr.gcare.persistence.review;

import java.util.Date;
import javax.persistence.*;
import kr.gcare.persistence.profile.CaregiverProfileRevision;
import kr.gcare.persistence.credential.CredentialDoc;

@Entity @Table(name="gcare_review_decision",uniqueConstraints=@UniqueConstraint(name="uk_review_decision_item_no",columnNames={"submission_id","item_key","decision_no"}))
public class ReviewDecision {
    @Id @Column(name="decision_id",length=36,updatable=false) private String decisionId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="submission_id",nullable=false,updatable=false) private CaregiverProfileRevision submission;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="publication_id",nullable=false,updatable=false) private ReviewCategoryPublication publication;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="credential_id",updatable=false) private CredentialDoc credential;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="previous_decision_id",updatable=false) private ReviewDecision previous;
    @Column(name="item_key",nullable=false,length=73,updatable=false) private String itemKey;
    @Column(name="decision_no",nullable=false,updatable=false) private long decisionNo;
    @Column(nullable=false,length=16,updatable=false) private String result;
    @Lob @Column(name="reason_enc",nullable=false,updatable=false) private byte[] reason;
    @Column(name="policy_version",nullable=false,length=64,updatable=false) private String policyVersion;
    @Column(name="reviewer_member_id",nullable=false,length=255,updatable=false) private String reviewerMemberId;
    @Column(name="valid_from",length=10,updatable=false) private String validFrom;
    @Column(name="valid_to",length=10,updatable=false) private String validTo;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="decided_at",nullable=false,updatable=false) private Date decidedAt;
    protected ReviewDecision() { }
    public ReviewDecision(String id,CaregiverProfileRevision submission,ReviewCategoryPublication publication,CredentialDoc credential,
            ReviewDecision previous,String itemKey,long number,String result,byte[] reason,String policy,String reviewer,String from,String to) {
        decisionId=id;this.submission=submission;this.publication=publication;this.credential=credential;this.previous=previous;
        this.itemKey=itemKey;decisionNo=number;this.result=result;this.reason=reason.clone();policyVersion=policy;reviewerMemberId=reviewer;
        validFrom=from;validTo=to;decidedAt=new Date();
    }
    public String getDecisionId(){return decisionId;}
    public CaregiverProfileRevision getSubmission(){return submission;}
    public ReviewCategoryPublication getPublication(){return publication;}
    public String getCredentialId(){return credential==null?null:credential.getCredentialId();}
    public String getPreviousDecisionId(){return previous==null?null:previous.getDecisionId();}
    public long getDecisionNo(){return decisionNo;}
    public String getResult(){return result;}
    public byte[] getReason(){return reason.clone();}
    public String getPolicyVersion(){return policyVersion;}
    public String getReviewerMemberId(){return reviewerMemberId;}
    public String getValidFrom(){return validFrom;}
    public String getValidTo(){return validTo;}
    public Date getDecidedAt(){return new Date(decidedAt.getTime());}
}
