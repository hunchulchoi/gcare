package kr.gcare.persistence.profile;

import java.util.Date;
import java.util.Set;
import java.util.LinkedHashSet;
import kr.gcare.persistence.credential.CredentialDoc;
import javax.persistence.*;

@Entity
@Table(name="gcare_profile_revision",uniqueConstraints={
    @UniqueConstraint(name="uk_profile_submission_no",columnNames={"member_id","submission_no"}),
    @UniqueConstraint(name="uk_profile_submission_key",columnNames={"member_id","request_key"}),
    @UniqueConstraint(name="uk_profile_source_revision",columnNames={"member_id","source_revision"})})
public class CaregiverProfileRevision {
    @ManyToMany
    @JoinTable(name="gcare_profile_submission_credential",joinColumns=@JoinColumn(name="submission_id"),inverseJoinColumns=@JoinColumn(name="credential_id"),
        uniqueConstraints=@UniqueConstraint(name="uk_profile_submission_credential",columnNames={"submission_id","credential_id"}))
    private Set<CredentialDoc> credentials=new LinkedHashSet<>();
    @Id @Column(name="submission_id",length=36,updatable=false) private String submissionId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="member_id",nullable=false,updatable=false) private CaregiverProfileWorking working;
    @Column(name="submission_no",nullable=false,updatable=false) private long submissionNo;
    @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Lob @Column(name="payload_enc",nullable=false,updatable=false) private byte[] payload;
    @Column(name="policy_version",nullable=false,length=64,updatable=false) private String policyVersion;
    @Column(name="required_fields",nullable=false,length=512,updatable=false) private String requiredFields;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="submitted_at",nullable=false,updatable=false) private Date submittedAt;
    protected CaregiverProfileRevision() { }
    public CaregiverProfileRevision(String id,CaregiverProfileWorking working,long number,String key,String policy,String required,byte[] encrypted,Set<CredentialDoc> selected) {
        submissionId=id;this.working=working;submissionNo=number;sourceRevision=working.getRevision();
        requestKey=key;policyVersion=policy;requiredFields=required;submittedAt=new Date();
        payload=encrypted.clone();
        credentials.addAll(selected);
    }
    public String getSubmissionId(){return submissionId;}
    public String getMemberId(){return working.getMemberId();}
    public long getSubmissionNo(){return submissionNo;}
    public long getSourceRevision(){return sourceRevision;}
    public byte[] getPayload(){return payload.clone();}
    public String getPolicyVersion(){return policyVersion;}
    public String getRequiredFields(){return requiredFields;}
    public Date getSubmittedAt(){return new Date(submittedAt.getTime());}
}
