package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

/** Bank book copy of one account version. Stored encrypted; released only after the antivirus inspection marked it CLEAN. */
@Entity
@Table(name="gcare_voucher_account_proof",uniqueConstraints=@UniqueConstraint(name="uk_voucher_proof_no",columnNames={"version_id","proof_no"}))
public class VoucherAccountProof {
    public static final String QUARANTINED="QUARANTINED",CLEAN="CLEAN",REJECTED="REJECTED";
    @Id @Column(name="proof_id",length=36,updatable=false) private String proofId;
    @Column(name="version_id",nullable=false,length=36,updatable=false) private String versionId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="proof_no",nullable=false,updatable=false) private int proofNo;
    @Lob @Column(name="filename_enc",nullable=false,updatable=false) private byte[] filename;
    @Lob @Column(name="content_enc",nullable=false,updatable=false) private byte[] content;
    @Column(name="content_checksum",nullable=false,length=64,updatable=false) private String checksum;
    @Column(name="media_type",nullable=false,length=64,updatable=false) private String mediaType;
    @Column(name="byte_size",nullable=false,updatable=false) private long byteSize;
    @Column(name="scan_status",nullable=false,length=16) private String scanStatus;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Version @Column(nullable=false) private Long revision;
    protected VoucherAccountProof() { }
    public VoucherAccountProof(String proofId,String versionId,String memberId,int proofNo,byte[] filename,byte[] content,String checksum,String mediaType,long byteSize){
        this.proofId=proofId;this.versionId=versionId;this.memberId=memberId;this.proofNo=proofNo;this.filename=filename.clone();this.content=content.clone();
        this.checksum=checksum;this.mediaType=mediaType;this.byteSize=byteSize;scanStatus=QUARANTINED;createdAt=new Date();
    }
    /** Only a quarantined proof can be decided; returns false when it was already decided. */
    public boolean decide(boolean malware){
        if(!QUARANTINED.equals(scanStatus)) return false;
        scanStatus=malware?REJECTED:CLEAN;return true;
    }
    public String getProofId(){return proofId;}
    public String getVersionId(){return versionId;}
    public String getMemberId(){return memberId;}
    public int getProofNo(){return proofNo;}
    public byte[] getFilename(){return filename.clone();}
    public byte[] getContent(){return content.clone();}
    public String getChecksum(){return checksum;}
    public String getMediaType(){return mediaType;}
    public long getByteSize(){return byteSize;}
    public String getScanStatus(){return scanStatus;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Long getRevision(){return revision;}
}
