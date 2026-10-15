package kr.gcare.persistence.satisfaction;

import java.util.Date;
import javax.persistence.*;

/** Append-only history of a satisfaction review (ICARE-32): the values that an edit replaced. The review text stays encrypted. */
@Entity
@Table(name="gcare_satisfaction_review_revision",uniqueConstraints=@UniqueConstraint(name="uk_satisfaction_review_revision",columnNames={"match_request_id","revision_no"}))
public class SatisfactionReviewRevision {
    @Id @Column(name="revision_id",length=36,updatable=false) private String revisionId;
    @Column(name="match_request_id",nullable=false,length=36,updatable=false) private String matchRequestId;
    @Column(name="revision_no",nullable=false,updatable=false) private int revisionNo;
    @Column(name="usage_flag",nullable=false,length=16,updatable=false) private String usageFlag;
    @Column(name="unused_reason_code",length=32,updatable=false) private String unusedReasonCode;
    @Column(updatable=false) private Integer score;
    @Lob @Column(name="review_text_enc",updatable=false) private byte[] reviewText;
    @Column(name="editor_member_id",nullable=false,length=255,updatable=false) private String editorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="edited_at",nullable=false,updatable=false) private Date editedAt;
    protected SatisfactionReviewRevision() { }
    public SatisfactionReviewRevision(String revisionId,SatisfactionReview previous,int revisionNo,String editor,Date editedAt) {
        this.revisionId=revisionId;matchRequestId=previous.getMatchRequestId();this.revisionNo=revisionNo;usageFlag=previous.getUsageFlag();
        unusedReasonCode=previous.getUnusedReasonCode();score=previous.getScore();reviewText=previous.getReviewText();editorMemberId=editor;this.editedAt=new Date(editedAt.getTime());
    }
    public String getMatchRequestId(){return matchRequestId;}
    public int getRevisionNo(){return revisionNo;}
    public String getUsageFlag(){return usageFlag;}
    public Integer getScore(){return score;}
    public byte[] getReviewText(){return reviewText==null?null:reviewText.clone();}
    public Date getEditedAt(){return new Date(editedAt.getTime());}
}
