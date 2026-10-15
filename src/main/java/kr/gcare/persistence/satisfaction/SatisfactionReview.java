package kr.gcare.persistence.satisfaction;

import java.util.Date;
import javax.persistence.*;
import kr.gcare.persistence.match.MatchRequest;

@Entity @Table(name="gcare_satisfaction_review")
public class SatisfactionReview {
    @Id @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @MapsId @OneToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="match_request_id",nullable=false,updatable=false) private MatchRequest request;
    @Column(name="reviewer_member_id",nullable=false,length=255,updatable=false) private String reviewerMemberId;
    @Column(name="caregiver_id",nullable=false,length=255,updatable=false) private String caregiverId;
    @Column(name="usage_flag",nullable=false,length=16) private String usageFlag;
    @Column(name="unused_reason_code",length=32) private String unusedReasonCode;
    @Column private Integer score;
    @Lob @Column(name="review_text_enc") private byte[] reviewText;
    @Column(nullable=false,updatable=false) private boolean completed;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="reviewed_at",nullable=false,updatable=false) private Date reviewedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="completed_at",nullable=false,updatable=false) private Date completedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected SatisfactionReview() { }
    public SatisfactionReview(MatchRequest request,String reviewer,String usage,String reason,Integer score,byte[] text,Date now) {
        this.request=request;matchRequestId=request.getMatchRequestId();reviewerMemberId=reviewer;caregiverId=request.getCaregiverId();
        usageFlag=usage;unusedReasonCode=reason;this.score=score;reviewText=text==null?null:text.clone();completed=true;
        reviewedAt=new Date(now.getTime());completedAt=new Date(now.getTime());createdAt=new Date(now.getTime());updatedAt=new Date(now.getTime());
    }
    /** Replaces the current values; the caller has already stored the previous ones as a revision. */
    public void change(String usage,String reason,Integer score,byte[] text,Date now){
        usageFlag=usage;unusedReasonCode=reason;this.score=score;reviewText=text==null?null:text.clone();updatedAt=new Date(now.getTime());}
    public String getMatchRequestId(){return matchRequestId;}
    public String getReviewerMemberId(){return reviewerMemberId;}
    public String getCaregiverId(){return caregiverId;}
    public String getUsageFlag(){return usageFlag;}
    public String getUnusedReasonCode(){return unusedReasonCode;}
    public Integer getScore(){return score;}
    public byte[] getReviewText(){return reviewText==null?null:reviewText.clone();}
    public boolean isCompleted(){return completed;}
    public Date getReviewedAt(){return new Date(reviewedAt.getTime());}
    public Date getCompletedAt(){return new Date(completedAt.getTime());}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}
