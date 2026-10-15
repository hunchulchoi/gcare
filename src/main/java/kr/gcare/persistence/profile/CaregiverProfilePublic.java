package kr.gcare.persistence.profile;

import java.util.Date;
import javax.persistence.*;

/** Immutable approved public read model: fields allowed by the visibility rule at publish time, taken from one submitted revision. */
@Entity
@Table(name="gcare_profile_public",uniqueConstraints=@UniqueConstraint(name="uk_profile_public_version",columnNames={"member_id","version_no"}))
public class CaregiverProfilePublic {
    @Id @Column(name="public_id",length=36,updatable=false) private String publicId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="submission_id",nullable=false,updatable=false) private CaregiverProfileRevision submission;
    @Column(name="version_no",nullable=false,updatable=false) private long versionNo;
    @Column(name="rule_revision",nullable=false,updatable=false) private long ruleRevision;
    @Column(name="rule_policy_version",nullable=false,length=64,updatable=false) private String rulePolicyVersion;
    @Lob @Column(name="fields_enc",nullable=false,updatable=false) private byte[] fields;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="published_at",nullable=false,updatable=false) private Date publishedAt;
    protected CaregiverProfilePublic() { }
    public CaregiverProfilePublic(String id,CaregiverProfileRevision submission,long versionNo,long ruleRevision,String rulePolicyVersion,byte[] fields) {
        publicId=id;memberId=submission.getMemberId();this.submission=submission;this.versionNo=versionNo;this.ruleRevision=ruleRevision;
        this.rulePolicyVersion=rulePolicyVersion;this.fields=fields.clone();publishedAt=new Date();
    }
    public String getPublicId(){return publicId;}
    public String getMemberId(){return memberId;}
    public String getSubmissionId(){return submission.getSubmissionId();}
    public long getVersionNo(){return versionNo;}
    public long getRuleRevision(){return ruleRevision;}
    public String getRulePolicyVersion(){return rulePolicyVersion;}
    public byte[] getFields(){return fields.clone();}
    public Date getPublishedAt(){return new Date(publishedAt.getTime());}
}
