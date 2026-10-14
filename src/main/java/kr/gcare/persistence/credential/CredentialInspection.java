package kr.gcare.persistence.credential;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity @Table(name="gcare_credential_inspection",uniqueConstraints=@UniqueConstraint(name="uk_credential_inspection_key",columnNames={"member_id","request_key"}))
public class CredentialInspection {
 @Id @Column(name="inspection_id",length=36,updatable=false) private String inspectionId;
 @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
 @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="credential_id",nullable=false,updatable=false) private CredentialDoc credential;
 @Column(name="credential_id",insertable=false,updatable=false) private String credentialId;
 @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
 @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
 @Column(name="content_checksum",nullable=false,length=64,updatable=false) private String checksum;
 @Column(name="policy_version",nullable=false,length=64,updatable=false) private String policyVersion;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="started_at",nullable=false,updatable=false) private Date startedAt;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="finished_at") private Date finishedAt;
 @Column(name="outcome",nullable=false,length=32) private String outcome;
 @Column(name="failure_code",length=64) private String failureCode;
 @Version private Long revision;
 protected CredentialInspection(){ }
 public CredentialInspection(String owner,CredentialDoc doc,String key,String policy){inspectionId=UUID.randomUUID().toString();memberId=owner;credential=doc;credentialId=doc.getCredentialId();requestKey=key;policyVersion=policy;sourceRevision=doc.getRevision();checksum=doc.getChecksum();startedAt=new Date();outcome="PENDING";}
 public void complete(String result,String code){if(finishedAt!=null)throw new IllegalStateException("Inspection already completed");outcome=result;failureCode=code;finishedAt=new Date();}
 public String getInspectionId(){return inspectionId;}
 public String getCredentialId(){return credentialId;}
 public String getMemberId(){return memberId;}
 public long getSourceRevision(){return sourceRevision;}
 public String getChecksum(){return checksum;}
 public String getPolicyVersion(){return policyVersion;}
 public String getOutcome(){return outcome;}
 public String getFailureCode(){return failureCode;}
 public boolean isComplete(){return finishedAt!=null;}
 public Date getStartedAt(){return new Date(startedAt.getTime());}
 public Date getFinishedAt(){return finishedAt==null?null:new Date(finishedAt.getTime());}
}
