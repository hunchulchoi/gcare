package kr.gcare.persistence.review;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity @Table(name="gcare_review_category_pub",uniqueConstraints=@UniqueConstraint(name="uk_review_category_pub_source",columnNames={"category_code","source_revision"}))
public class ReviewCategoryPublication {
    @Id @Column(name="publication_id",length=36,updatable=false) private String publicationId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="category_code",nullable=false,updatable=false) private ReviewCategoryDef category;
    @Column(nullable=false,length=128,updatable=false) private String name;
    @Column(name="target_kind",nullable=false,length=16,updatable=false) private String targetKind;
    @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
    @Column(name="applied_revision",nullable=false,updatable=false) private long appliedRevision;
    @Column(name="policy_version",nullable=false,length=64,updatable=false) private String policyVersion;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="applied_at",nullable=false,updatable=false) private Date appliedAt;
    protected ReviewCategoryPublication() { }
    public ReviewCategoryPublication(ReviewCategoryDef category,long sourceRevision,String policyVersion,String actor) {
        publicationId=UUID.randomUUID().toString();this.category=category;name=category.getName();targetKind=category.getTargetKind();
        this.sourceRevision=sourceRevision;appliedRevision=category.getRevision();this.policyVersion=policyVersion;actorMemberId=actor;appliedAt=new Date();
    }
    public String getPublicationId(){return publicationId;}
    public String getCode(){return category.getCode();}
    public String getName(){return name;}
    public String getTargetKind(){return targetKind;}
    public long getSourceRevision(){return sourceRevision;}
    public long getAppliedRevision(){return appliedRevision;}
    public String getPolicyVersion(){return policyVersion;}
    public String getActorMemberId(){return actorMemberId;}
    public Date getAppliedAt(){return new Date(appliedAt.getTime());}
}
