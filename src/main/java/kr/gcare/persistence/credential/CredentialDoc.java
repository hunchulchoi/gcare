package kr.gcare.persistence.credential;

import java.util.Date;
import javax.persistence.*;
import kr.gcare.persistence.profile.CaregiverProfileWorking;

@Entity
@Table(name="gcare_credential_doc",uniqueConstraints={
 @UniqueConstraint(name="uk_credential_version",columnNames={"member_id","document_type","document_version"}),
 @UniqueConstraint(name="uk_credential_key",columnNames={"member_id","request_key"})})
public class CredentialDoc {
 @Id @Column(name="credential_id",length=36,updatable=false) private String credentialId;
 @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="member_id",nullable=false,updatable=false) private CaregiverProfileWorking working;
 @Column(name="document_type",nullable=false,length=64,updatable=false) private String documentType;
 @Column(name="document_version",nullable=false,updatable=false) private long documentVersion;
 @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
 @Lob @Column(name="filename_enc",nullable=false,updatable=false) private byte[] filename;
 @Lob @Column(name="content_enc",nullable=false,updatable=false) private byte[] content;
 @Column(name="content_checksum",nullable=false,length=64,updatable=false) private String checksum;
 @Column(name="media_type",nullable=false,length=64,updatable=false) private String mediaType;
 @Column(name="byte_size",nullable=false,updatable=false) private long byteSize;
 @Column(name="scan_status",nullable=false,length=16) private String scanStatus;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
 @Version @Column(nullable=false) private Long revision;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
 protected CredentialDoc() { }
 public CredentialDoc(String id,CaregiverProfileWorking working,String type,long version,String key,byte[] filename,byte[] content,String checksum,String mediaType,long size) {
  credentialId=id;this.working=working;documentType=type;documentVersion=version;requestKey=key;this.filename=filename.clone();this.content=content.clone();
  this.checksum=checksum;this.mediaType=mediaType;byteSize=size;scanStatus="QUARANTINED";createdAt=new Date();
 }
 public String getCredentialId(){return credentialId;}
 public String getMemberId(){return working.getMemberId();}
 public String getScanStatus(){return scanStatus;}
 public String getDocumentType(){return documentType;}
 public String getChecksum(){return checksum;}
 public byte[] getFilename(){return filename.clone();}
 public byte[] getContent(){return content.clone();}
 public long getByteSize(){return byteSize;}
 public String getMediaType(){return mediaType;}
 public Long getRevision(){return revision;}
 public boolean isArchived(){return archivedAt!=null;}
 public void archive(){archivedAt=new Date();}
 public void rejectMalware(){scanStatus="REJECTED";}
 public boolean releaseQuarantine(){if(!"QUARANTINED".equals(scanStatus))return false;scanStatus="CLEAN";return true;}
}
